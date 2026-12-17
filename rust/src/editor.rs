use crate::{Ui, file::*, markdown, search::*};
use gtk::{glib, prelude::*};
use sourceview5::{Buffer, View, prelude::*};
use std::{
    cell::{Cell, RefCell},
    path::PathBuf,
    rc::Rc,
};

pub struct Doc {
    pub buf: Buffer,
    pub view: View,
    pub root: gtk::Paned,
    pub label: gtk::Label,
    pub path: RefCell<Option<PathBuf>>,
    pub fmt: Cell<Format>,
    pub size: Cell<i32>,
    pub index: RefCell<Option<Index>>,
    pub manual: Cell<Option<bool>>,
    preview: gtk::TextView,
    shown: RefCell<Vec<(String, i32)>>,
    timer: RefCell<Option<glib::SourceId>>,
    generation: Cell<u64>,
    ruler: gtk::DrawingArea,
    eof: gtk::DrawingArea,
    css: gtk::CssProvider,
}
impl Doc {
    pub fn new(ui: &Rc<Ui>, path: Option<PathBuf>, text: &str, fmt: Format) -> Rc<Self> {
        let buf = Buffer::new(None);
        buf.set_enable_undo(false);
        buf.set_text(text);
        buf.set_enable_undo(true);
        buf.set_modified(false);
        buf.place_cursor(&buf.start_iter());
        let view = View::with_buffer(&buf);
        view.set_show_line_numbers(true);
        view.set_highlight_current_line(true);
        view.set_tab_width(4);
        view.set_monospace(true);
        view.set_left_margin(7);
        view.set_right_margin(62);
        view.set_top_margin(4);
        view.add_css_class("editor");
        let css = gtk::CssProvider::new();
        // Scope the zoom provider to this editor, not other tabs.
        #[allow(deprecated)]
        view.style_context()
            .add_provider(&css, gtk::STYLE_PROVIDER_PRIORITY_APPLICATION + 1);
        let scroll = gtk::ScrolledWindow::builder()
            .hexpand(true)
            .vexpand(true)
            .child(&view)
            .build();
        let overlay = gtk::Overlay::new();
        overlay.set_child(Some(&scroll));
        let eof = gtk::DrawingArea::new();
        eof.set_can_target(false);
        overlay.add_overlay(&eof);
        let ruler = gtk::DrawingArea::new();
        ruler.set_content_height(25);
        let left = gtk::Box::new(gtk::Orientation::Vertical, 0);
        left.append(&ruler);
        left.append(&overlay);
        let root = gtk::Paned::new(gtk::Orientation::Horizontal);
        root.set_start_child(Some(&left));
        root.set_wide_handle(true);
        let preview = gtk::TextView::builder()
            .editable(false)
            .cursor_visible(false)
            .wrap_mode(gtk::WrapMode::WordChar)
            .left_margin(18)
            .right_margin(16)
            .top_margin(15)
            .bottom_margin(20)
            .build();
        let mut stops = gtk::pango::TabArray::new(12, true);
        for i in 0..12 {
            stops.set_tab(i, gtk::pango::TabAlign::Left, 170 * (i + 1));
        }
        preview.set_tabs(&stops);
        preview.buffer().set_enable_undo(false);
        let right = gtk::Box::new(gtk::Orientation::Vertical, 0);
        let title = gtk::Label::new(Some("  Markdown プレビュー"));
        title.set_xalign(0.);
        title.add_css_class("ruler");
        right.append(&title);
        right.append(
            &gtk::ScrolledWindow::builder()
                .child(&preview)
                .hexpand(true)
                .vexpand(true)
                .build(),
        );
        root.set_end_child(Some(&right));
        right.set_visible(false);
        let d = Rc::new(Self {
            buf,
            view,
            root,
            label: gtk::Label::new(None),
            path: RefCell::new(path),
            fmt: Cell::new(fmt),
            size: Cell::new(14),
            index: RefCell::new(None),
            manual: Cell::new(None),
            preview,
            shown: RefCell::default(),
            timer: RefCell::new(None),
            generation: Cell::new(0),
            ruler,
            eof,
            css,
        });
        d.zoom(0);
        let weak = Rc::downgrade(&d);
        let u = Rc::downgrade(ui);
        d.buf.connect_changed(move |_| {
            if let Some(d) = weak.upgrade() {
                d.index.take();
                d.schedule();
                d.eof.queue_draw();
                if let Some(ui) = u.upgrade() {
                    ui.refresh();
                }
            }
        });
        let weak = Rc::downgrade(&d);
        let u = Rc::downgrade(ui);
        d.buf.connect_cursor_position_notify(move |_| {
            if let Some(d) = weak.upgrade() {
                d.ruler.queue_draw();
                if let Some(ui) = u.upgrade() {
                    ui.refresh();
                }
            }
        });
        let u = Rc::downgrade(ui);
        d.buf.connect_modified_changed(move |_| {
            if let Some(ui) = u.upgrade() {
                ui.refresh()
            }
        });
        for adj in [scroll.hadjustment(), scroll.vadjustment()] {
            let weak = Rc::downgrade(&d);
            adj.connect_value_changed(move |_| {
                if let Some(d) = weak.upgrade() {
                    d.eof.queue_draw();
                    d.ruler.queue_draw();
                }
            });
        }
        let weak = Rc::downgrade(&d);
        d.ruler.set_draw_func(move |_, cr, w, h| {
            if let Some(d) = weak.upgrade() {
                cr.set_source_rgb(0.96, 0.97, 0.99);
                let _ = cr.paint();
                let width = d.view.create_pango_layout(Some("0")).pixel_size().0.max(1);
                let left =
                    sourceview5::prelude::ViewExt::gutter(&d.view, gtk::TextWindowType::Left)
                        .width()
                        + d.view.left_margin();
                let x = d.view.visible_rect().x();
                cr.set_source_rgb(0.3, 0.4, 0.55);
                cr.set_font_size(11.);
                for i in (x / width).max(0)..(x + w) / width + 1 {
                    let px = (left + i * width - x) as f64;
                    cr.move_to(px, h as f64);
                    cr.line_to(px, if i % 5 == 0 { 17. } else { 21. });
                    let _ = cr.stroke();
                    if i % 10 == 0 {
                        cr.move_to(px - 3., 13.);
                        let _ = cr.show_text(&i.to_string());
                    }
                }
                let caret = d
                    .view
                    .iter_location(&d.buf.iter_at_offset(d.buf.cursor_position()));
                let px = (left + caret.x() - x - d.view.left_margin()) as f64;
                cr.set_source_rgb(0.1, 0.35, 0.7);
                cr.move_to(px - 5., 16.);
                cr.line_to(px + 5., 16.);
                cr.line_to(px, 24.);
                let _ = cr.fill();
            }
        });
        let weak = Rc::downgrade(&d);
        d.eof.set_draw_func(move |_, cr, _, h| {
            if let Some(d) = weak.upgrade() {
                let rect = d.view.visible_rect();
                let (last, _) = d.view.line_at_y(rect.y() + rect.height());
                if last.line() + 1 < d.buf.line_count() {
                    return;
                }
                let r = d.view.iter_location(&d.buf.end_iter());
                let (x, y) =
                    d.view
                        .buffer_to_window_coords(gtk::TextWindowType::Widget, r.x(), r.y());
                if y >= 0 && y < h && x >= 0 {
                    cr.set_source_rgb(0.14, 0.36, 0.65);
                    cr.set_font_size(12.);
                    cr.move_to((x + 4) as f64, (y + r.height() - 4) as f64);
                    let _ = cr.show_text("[EOF]");
                }
            }
        });
        d.auto_preview();
        d
    }
    pub fn name(&self) -> String {
        self.path
            .borrow()
            .as_ref()
            .and_then(|p| p.file_name())
            .map(|s| s.to_string_lossy().into_owned())
            .unwrap_or_else(|| self.root.widget_name().to_string())
    }
    pub fn text(&self) -> glib::GString {
        self.buf
            .text(&self.buf.start_iter(), &self.buf.end_iter(), true)
    }
    pub fn selection(&self) -> Hit {
        self.buf
            .selection_bounds()
            .map(|(a, b)| (a.offset(), b.offset()))
            .unwrap_or_else(|| {
                let p = self.buf.cursor_position();
                (p, p)
            })
    }
    pub fn select(&self, (a, b): Hit) {
        self.buf
            .select_range(&self.buf.iter_at_offset(b), &self.buf.iter_at_offset(a));
        self.view
            .scroll_to_mark(&self.buf.get_insert(), 0.1, false, 0., 0.);
    }
    pub fn replace(&self, (a, b): Hit, s: &str) {
        self.buf.begin_user_action();
        let mut start = self.buf.iter_at_offset(a);
        self.buf.delete(&mut start, &mut self.buf.iter_at_offset(b));
        self.buf.insert(&mut start, s);
        self.buf.place_cursor(&start);
        self.buf.end_user_action();
    }
    pub fn zoom(&self, delta: i32) {
        let size = if delta == 0 {
            14
        } else {
            (self.size.get() + delta).clamp(8, 64)
        };
        self.size.set(size);
        self.css
            .load_from_string(&format!("textview {{font-size:{size}pt;}}"));
        self.ruler.queue_draw();
        self.eof.queue_draw();
    }
    pub fn visible(&self) -> bool {
        self.root.end_child().unwrap().get_visible()
    }
    pub fn auto_preview(self: &Rc<Self>) {
        let on = self.manual.get().unwrap_or_else(|| {
            matches!(
                self.path
                    .borrow()
                    .as_ref()
                    .and_then(|p| p.extension())
                    .unwrap_or_default()
                    .to_string_lossy()
                    .to_lowercase()
                    .as_str(),
                "md" | "markdown" | "mdown" | "mkd"
            )
        });
        self.root.end_child().unwrap().set_visible(on);
        if on {
            self.root.set_position(if self.root.width() > 0 {
                self.root.width() / 2
            } else {
                540
            });
        }
        self.schedule();
    }
    // Offsets in GTK count Unicode characters, not UTF-8 bytes or markup tags.
    fn update_blocks(&self, blocks: Vec<String>) {
        let buf = self.preview.buffer();
        let mut shown = self.shown.borrow_mut();
        let first = shown
            .iter()
            .zip(&blocks)
            .take_while(|((a, _), b)| a == *b)
            .count();
        let tail = shown[first..]
            .iter()
            .rev()
            .zip(blocks[first..].iter().rev())
            .take_while(|((a, _), b)| a == *b)
            .count();
        let end = shown.len() - tail;
        if first == end && first + tail == blocks.len() {
            return;
        }
        let offset: i32 = shown[..first].iter().map(|b| b.1).sum();
        let removed: i32 = shown[first..end].iter().map(|b| b.1).sum();
        let mut iter = buf.iter_at_offset(offset);
        if removed > 0 {
            buf.delete(&mut iter, &mut buf.iter_at_offset(offset + removed));
        }
        let changes = blocks
            .into_iter()
            .skip(first)
            .rev()
            .skip(tail)
            .rev()
            .map(|block| {
                let before = iter.offset();
                buf.insert_markup(&mut iter, &block);
                (block, iter.offset() - before)
            });
        shown.splice(first..end, changes);
    }
    fn schedule(self: &Rc<Self>) {
        let id = self.generation.get() + 1;
        self.generation.set(id);
        if let Some(timer) = self.timer.take() {
            timer.remove()
        }
        if !self.visible() {
            return;
        }
        let weak = Rc::downgrade(self);
        let timer =
            glib::timeout_add_local_once(std::time::Duration::from_millis(180), move || {
                let Some(d) = weak.upgrade() else { return };
                d.timer.take();
                let text = d.text().to_string();
                glib::spawn_future_local(async move {
                    let Ok(markup) =
                        gtk::gio::spawn_blocking(move || markdown::blocks(&text)).await
                    else {
                        return;
                    };
                    if let Some(d) = weak.upgrade().filter(|d| d.generation.get() == id) {
                        let adj = d.preview.vadjustment().unwrap();
                        let y = adj.value();
                        d.update_blocks(markup);
                        glib::idle_add_local_once(move || adj.set_value(y));
                    }
                });
            });
        self.timer.replace(Some(timer));
    }
}

#[cfg(test)]
impl Doc {
    pub fn preview_text(&self) -> glib::GString {
        let buf = self.preview.buffer();
        buf.text(&buf.start_iter(), &buf.end_iter(), true)
    }
}
