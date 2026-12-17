mod dialog;
mod editor;
mod file;
mod markdown;
mod search;
use editor::Doc;
use file::*;
use gtk::{gio, glib, prelude::*};
use ksni::blocking::TrayMethods;
use search::Query;
use std::{
    cell::{Cell, RefCell},
    path::PathBuf,
    rc::Rc,
};

struct Tray(async_channel::Sender<bool>);
impl ksni::Tray for Tray {
    fn id(&self) -> String {
        "nakamaru".into()
    }
    fn title(&self) -> String {
        "nakamaru".into()
    }
    fn icon_pixmap(&self) -> Vec<ksni::Icon> {
        let mut data = Vec::new();
        for y in 0..24 {
            for x in 0..24 {
                let white = (6..19).contains(&y)
                    && ((5..8).contains(&x)
                        || (16..19).contains(&x)
                        || (y < 9 && (7..17).contains(&x)));
                data.extend_from_slice(if white {
                    &[255, 255, 255, 255]
                } else {
                    &[255, 36, 91, 161]
                });
            }
        }
        vec![ksni::Icon {
            width: 24,
            height: 24,
            data,
        }]
    }
    fn activate(&mut self, _: i32, _: i32) {
        let _ = self.0.try_send(false);
    }
    fn menu(&self) -> Vec<ksni::MenuItem<Self>> {
        [("nakamaru を表示", false), ("終了", true)]
            .into_iter()
            .map(|(name, quit)| {
                ksni::menu::StandardItem {
                    label: name.into(),
                    activate: Box::new(move |s: &mut Self| {
                        let _ = s.0.try_send(quit);
                    }),
                    ..Default::default()
                }
                .into()
            })
            .collect()
    }
}

struct Ui {
    window: gtk::ApplicationWindow,
    tabs: gtk::Notebook,
    docs: RefCell<Vec<Rc<Doc>>>,
    serial: Cell<usize>,
    status: gtk::Label,
    format: gtk::Label,
    preview: gtk::Button,
    query: RefCell<Query>,
    tray: RefCell<Option<ksni::blocking::Handle<Tray>>>,
}
impl Ui {
    fn new(app: &gtk::Application) -> Rc<Self> {
        if let Some(settings) = gtk::Settings::default() {
            settings.set_gtk_application_prefer_dark_theme(false);
        }
        let window = gtk::ApplicationWindow::builder()
            .application(app)
            .default_width(1100)
            .default_height(740)
            .title("nakamaru")
            .build();
        let tabs = gtk::Notebook::builder()
            .scrollable(true)
            .hexpand(true)
            .vexpand(true)
            .build();
        let ui = Rc::new(Self {
            window,
            tabs,
            docs: RefCell::default(),
            serial: Cell::new(0),
            status: gtk::Label::new(None),
            format: gtk::Label::new(None),
            preview: gtk::Button::with_label("プレビュー"),
            query: RefCell::default(),
            tray: RefCell::default(),
        });
        let css = gtk::CssProvider::new();
        css.load_from_string(include_str!("theme.css"));
        gtk::style_context_add_provider_for_display(
            &WidgetExt::display(&ui.window),
            &css,
            gtk::STYLE_PROVIDER_PRIORITY_APPLICATION,
        );
        let column = gtk::Box::new(gtk::Orientation::Vertical, 0);
        ui.window.set_child(Some(&column));
        let menu = gio::Menu::new();
        let tools = gtk::Box::new(gtk::Orientation::Horizontal, 3);
        tools.add_css_class("tools");
        for (name, items) in MENUS {
            let sub = gio::Menu::new();
            for &(id, label, key, tool) in *items {
                let action = gio::SimpleAction::new(id, None);
                let weak = Rc::downgrade(&ui);
                action.connect_activate(move |_, _| {
                    if let Some(u) = weak.upgrade() {
                        u.action(id)
                    }
                });
                ui.window.add_action(&action);
                let detailed = format!("win.{id}");
                app.set_accels_for_action(&detailed, &[key]);
                sub.append(Some(label), Some(&detailed));
                if tool {
                    let b = if id == "preview" {
                        ui.preview.clone()
                    } else {
                        gtk::Button::with_label(label)
                    };
                    b.set_action_name(Some(&detailed));
                    b.set_focus_on_click(false);
                    b.set_tooltip_text(Some(&format!(
                        "{label}  {}",
                        key.replace("<Control>", "Ctrl+")
                            .replace("<Shift>", "Shift+")
                    )));
                    tools.append(&b);
                }
            }
            menu.append_submenu(Some(name), &sub);
        }
        column.append(&gtk::PopoverMenuBar::from_model(Some(&menu)));
        column.append(&tools);
        column.append(&ui.tabs);
        let bottom = gtk::Box::new(gtk::Orientation::Horizontal, 8);
        bottom.add_css_class("status");
        ui.status.set_hexpand(true);
        ui.status.set_xalign(0.);
        bottom.append(&ui.status);
        bottom.append(&ui.format);
        column.append(&bottom);
        let weak = Rc::downgrade(&ui);
        ui.tabs.connect_switch_page(move |_, _, _| {
            let weak = weak.clone();
            glib::idle_add_local_once(move || {
                if let Some(u) = weak.upgrade() {
                    u.focus()
                }
            });
        });
        let weak = Rc::downgrade(&ui);
        ui.window.connect_close_request(move |w| {
            if let Some(u) = weak.upgrade() {
                if u.tray.borrow().is_some() {
                    w.set_visible(false)
                } else {
                    u.quit()
                }
            }
            glib::Propagation::Stop
        });
        ui.blank();
        ui
    }
    fn start_tray(self: &Rc<Self>) {
        if self.tray.borrow().is_some() {
            return;
        }
        let (tx, rx) = async_channel::unbounded();
        match Tray(tx).spawn() {
            Ok(handle) => {
                self.tray.replace(Some(handle));
            }
            Err(e) => {
                eprintln!("トレイを利用できません: {e}");
                return;
            }
        }
        let weak = Rc::downgrade(self);
        glib::spawn_future_local(async move {
            while let Ok(quit) = rx.recv().await {
                let Some(ui) = weak.upgrade() else { break };
                ui.window.present();
                ui.focus();
                if quit {
                    ui.quit();
                }
            }
        });
    }
    fn current(&self) -> Option<Rc<Doc>> {
        self.docs
            .borrow()
            .get(self.tabs.current_page()? as usize)
            .cloned()
    }
    fn focus(&self) {
        if let Some(doc) = self.current() {
            doc.view.grab_focus();
            self.refresh();
        }
    }
    fn refresh(&self) {
        let Some(d) = self.current() else { return };
        let name = format!(
            "{}{}",
            if d.buf.is_modified() { "* " } else { "" },
            d.name()
        );
        if d.label.text() != name {
            d.label.set_text(&name);
        }
        let title = format!("{name} - nakamaru");
        if self.window.title().as_deref() != Some(&title) {
            self.window.set_title(Some(&title));
        }
        if d.visible() {
            self.preview.add_css_class("on")
        } else {
            self.preview.remove_css_class("on")
        }
        let i = d.buf.iter_at_offset(d.buf.cursor_position());
        let (a, b) = d.selection();
        let selection = if a != b {
            format!("    {} 文字選択中", b - a)
        } else {
            String::new()
        };
        self.status.set_text(&format!(
            "{} 行    {} 列       全 {} 行{}",
            i.line() + 1,
            i.line_offset() + 1,
            d.buf.line_count(),
            selection
        ));
        let f = d.fmt.get();
        self.format.set_text(&format!(
            "{}     |     {}     |     {} pt",
            ENCS[f.enc],
            EOLS[f.eol],
            d.size.get()
        ));
    }
    fn blank(self: &Rc<Self>) {
        self.add(None, "", Format::default())
    }
    fn add(self: &Rc<Self>, path: Option<PathBuf>, text: &str, fmt: Format) {
        let d = Doc::new(self, path, text, fmt);
        if d.path.borrow().is_none() {
            self.serial.set(self.serial.get() + 1);
            d.root
                .set_widget_name(&format!("無題{}", self.serial.get()));
        }
        let tab = gtk::Box::new(gtk::Orientation::Horizontal, 5);
        tab.append(&d.label);
        d.label.set_ellipsize(gtk::pango::EllipsizeMode::Middle);
        d.label.set_width_chars(14);
        d.label.set_max_width_chars(36);
        if let Some(p) = d.path.borrow().as_ref() {
            tab.set_tooltip_text(Some(&p.to_string_lossy()));
        }
        let close = gtk::Button::from_icon_name("window-close-symbolic");
        close.add_css_class("flat");
        close.set_tooltip_text(Some("タブを閉じる"));
        tab.append(&close);
        let weak = Rc::downgrade(self);
        let wd = Rc::downgrade(&d);
        close.connect_clicked(move |_| {
            if let (Some(ui), Some(d)) = (weak.upgrade(), wd.upgrade()) {
                ui.close(&d)
            }
        });
        self.docs.borrow_mut().push(d.clone());
        let page = self.tabs.append_page(&d.root, Some(&tab));
        self.tabs.set_current_page(Some(page));
        self.focus();
    }
    fn open(self: &Rc<Self>, path: PathBuf, choice: Option<usize>) {
        let path = path.canonicalize().unwrap_or(path);
        let existing = self
            .docs
            .borrow()
            .iter()
            .position(|d| d.path.borrow().as_ref() == Some(&path));
        if let Some(i) = existing {
            self.tabs.set_current_page(Some(i as u32));
            self.focus();
            return;
        }
        match file::read(&path, choice) {
            Err(e) => self.message(&format!("開けませんでした。\n{}\n{e}", path.display())),
            Ok((text, fmt)) => {
                if self.tabs.n_pages() == 1
                    && self
                        .current()
                        .is_some_and(|d| d.path.borrow().is_none() && !d.buf.is_modified())
                {
                    self.tabs.remove_page(Some(0));
                    self.docs.borrow_mut().clear();
                }
                self.add(Some(path), &text, fmt)
            }
        }
    }
    fn close(self: &Rc<Self>, d: &Rc<Doc>) {
        let Some(index) = self.tabs.page_num(&d.root) else {
            return;
        };
        if !self.confirm(d) {
            return;
        }
        self.tabs.remove_page(Some(index));
        self.docs.borrow_mut().remove(index as usize);
        if self.tabs.n_pages() == 0 {
            self.blank()
        }
        self.focus();
    }
    fn quit(&self) {
        let docs = self.docs.borrow().clone();
        for (i, d) in docs.iter().enumerate() {
            if d.buf.is_modified() {
                self.tabs.set_current_page(Some(i as u32));
                if !self.confirm(d) {
                    return;
                }
            }
        }
        self.tray.take();
        self.window.application().unwrap().quit();
    }
    fn action(self: &Rc<Self>, id: &str) {
        let Some(d) = self.current() else { return };
        let buf = &d.buf;
        match id {
            "new" => self.blank(),
            "open" => self.choose(),
            "save" | "saveas" => {
                self.save(&d, id == "saveas");
            }
            "close" => self.close(&d),
            "quit" => self.quit(),
            "undo" => buf.undo(),
            "redo" => buf.redo(),
            "cut" => buf.cut_clipboard(&d.view.clipboard(), true),
            "copy" => buf.copy_clipboard(&d.view.clipboard()),
            "paste" => buf.paste_clipboard(&d.view.clipboard(), None, true),
            "all" => buf.select_range(&buf.end_iter(), &buf.start_iter()),
            "find" | "replace" => self.search_dialog(&d, id == "replace"),
            "down" | "up" => self.find(&d, id == "up"),
            "jump" => self.jump(&d),
            "in" | "out" | "reset" => {
                d.zoom(match id {
                    "in" => 2,
                    "out" => -2,
                    _ => 0,
                });
                self.refresh();
            }
            "preview" => {
                d.manual.set(Some(!d.visible()));
                d.auto_preview();
                self.refresh();
            }
            "next" | "prev" => {
                let n = self.tabs.n_pages();
                let i = self.tabs.current_page().unwrap();
                self.tabs
                    .set_current_page(Some((i + if id == "next" { 1 } else { n - 1 }) % n));
                self.focus();
            }
            "about" => self.message("nakamaru 2.0\nRust / GTK 4\n日本語テキストエディタ"),
            _ => {}
        }
    }
}

type Item = (&'static str, &'static str, &'static str, bool);
const MENUS: &[(&str, &[Item])] = &[
    (
        "ファイル(_F)",
        &[
            ("new", "新規作成", "<Control>n", true),
            ("open", "開く", "<Control>o", true),
            ("save", "上書き保存", "<Control>s", true),
            ("saveas", "名前を付けて保存", "<Control><Shift>s", false),
            ("close", "閉じる", "<Control>w", false),
            ("quit", "終了", "<Alt>F4", false),
        ],
    ),
    (
        "編集(_E)",
        &[
            ("undo", "元に戻す", "<Control>z", true),
            ("redo", "やり直し", "<Control>y", true),
            ("cut", "切り取り", "<Control>x", false),
            ("copy", "コピー", "<Control>c", false),
            ("paste", "貼り付け", "<Control>v", false),
            ("all", "すべて選択", "<Control>a", false),
        ],
    ),
    (
        "検索(_S)",
        &[
            ("find", "検索", "<Control>f", true),
            ("down", "下候補", "F3", true),
            ("up", "上候補", "<Shift>F3", true),
            ("replace", "置換", "<Control>h", true),
            ("jump", "指定行へ移動", "<Control>g", false),
        ],
    ),
    (
        "表示(_V)",
        &[
            ("in", "拡大", "<Control>equal", false),
            ("out", "縮小", "<Control>minus", false),
            ("reset", "標準サイズ", "<Control>0", false),
            ("preview", "Markdownプレビュー", "<Control><Shift>m", true),
        ],
    ),
    (
        "ウィンドウ(_W)",
        &[
            ("next", "次のタブ", "<Control>Page_Down", false),
            ("prev", "前のタブ", "<Control>Page_Up", false),
        ],
    ),
    ("ヘルプ(_H)", &[("about", "バージョン情報", "F1", false)]),
];

fn main() -> glib::ExitCode {
    let app = gtk::Application::builder()
        .application_id("io.nakamaru.Editor")
        .flags(gio::ApplicationFlags::HANDLES_COMMAND_LINE)
        .build();
    let state = std::cell::OnceCell::new();
    app.connect_command_line(move |app, line| {
        let ui = state.get_or_init(|| Ui::new(app));
        let args = line.arguments();
        let flag = args.get(1).and_then(|a| a.to_str()).unwrap_or("");
        let resident = matches!(flag, "--startup" | "--show");
        if resident {
            ui.start_tray()
        }
        for arg in args
            .iter()
            .skip(if resident || flag == "--" { 2 } else { 1 })
        {
            if let Some(path) = line.create_file_for_arg(arg).path() {
                ui.open(path, None)
            }
        }
        if flag != "--startup" || ui.tray.borrow().is_none() {
            ui.window.present();
            ui.focus()
        }
        glib::ExitCode::SUCCESS
    });
    app.run()
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    #[allow(deprecated)]
    #[ignore = "requires a graphical session"]
    fn desktop() {
        gtk::init().unwrap();
        let app = gtk::Application::builder()
            .flags(gio::ApplicationFlags::NON_UNIQUE)
            .build();
        app.register(None::<&gio::Cancellable>).unwrap();
        let ui = Ui::new(&app);
        ui.window.present();
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("例.md");
        std::fs::write(&path, "# 見出し\n\n日本語\n").unwrap();
        ui.open(path.clone(), None);
        ui.open(path.clone(), None);
        assert_eq!(ui.tabs.n_pages(), 1);
        let d = ui.current().unwrap();
        assert!(d.visible());
        ui.query.borrow_mut().term = "日本".into();
        ui.action("down");
        assert_eq!(d.selection(), (7, 9));
        d.replace((7, 9), "編集");
        assert!(d.buf.is_modified());
        assert!(d.text().contains("編集語"));
        glib::timeout_add_local_once(std::time::Duration::from_millis(80), || {
            for w in gtk::Window::list_toplevels() {
                if let Some(d) = w.downcast_ref::<gtk::Dialog>() {
                    d.response(gtk::ResponseType::Cancel);
                }
            }
        });
        ui.action("close");
        assert!(Rc::ptr_eq(&ui.current().unwrap(), &d));
        ui.action("undo");
        assert!(d.text().contains("日本語"));
        ui.action("redo");
        assert!(d.text().contains("編集語"));
        assert!(ui.save(&d, false));
        assert_eq!(
            std::fs::read_to_string(path).unwrap(),
            "# 見出し\n\n編集語\n"
        );
        ui.action("preview");
        assert!(!d.visible());
        ui.action("preview");
        assert!(d.visible());
        ui.blank();
        ui.action("close");
        assert_eq!(ui.tabs.n_pages(), 1);
        let ctx = glib::MainContext::default();
        let end = std::time::Instant::now() + std::time::Duration::from_secs(3);
        loop {
            while ctx.pending() {
                ctx.iteration(false);
            }
            if d.preview_text().contains("編集語") {
                break;
            }
            assert!(std::time::Instant::now() < end);
            std::thread::sleep(std::time::Duration::from_millis(15));
        }
        ui.window.destroy();
    }
}
