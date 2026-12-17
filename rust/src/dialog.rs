// GTK 4 file choosers embed encoding and newline options in the same dialog.
#![allow(deprecated)]
use super::*;
use gtk::{Dialog, FileChooserAction as Mode, ResponseType as R};

fn run(dialog: &impl IsA<Dialog>) -> R {
    let dialog = dialog.as_ref();
    let event_loop = glib::MainLoop::new(None, false);
    let answer = Rc::new(Cell::new(R::Cancel));
    let result = answer.clone();
    let stop = event_loop.clone();
    dialog.connect_response(move |_, r| {
        result.set(r);
        stop.quit()
    });
    dialog.present();
    event_loop.run();
    dialog.hide();
    answer.get()
}
fn combo(names: &[&str], i: usize) -> gtk::ComboBoxText {
    let c = gtk::ComboBoxText::new();
    for n in names {
        c.append_text(n)
    }
    c.set_active(Some(i as u32));
    c
}
impl Ui {
    fn dialog(&self, title: &str, buttons: &[(&str, R)]) -> Dialog {
        let d = Dialog::builder()
            .title(title)
            .transient_for(&self.window)
            .modal(true)
            .default_width(420)
            .build();
        let body = d.content_area();
        body.set_spacing(10);
        body.set_margin_start(16);
        body.set_margin_end(16);
        body.set_margin_top(16);
        body.set_margin_bottom(16);
        d.add_buttons(buttons);
        d.set_default_response(R::Ok);
        d
    }
    pub fn message(&self, msg: &str) {
        let d = self.dialog("nakamaru", &[("閉じる", R::Ok)]);
        let label = gtk::Label::new(Some(msg));
        label.set_wrap(true);
        label.set_selectable(true);
        d.content_area().append(&label);
        run(&d);
        d.close();
    }
    pub fn choose(self: &Rc<Self>) {
        let d = gtk::FileChooserDialog::new(
            Some("開く"),
            Some(&self.window),
            Mode::Open,
            &[("キャンセル", R::Cancel), ("開く", R::Accept)],
        );
        d.set_select_multiple(true);
        d.set_modal(true);
        d.set_default_response(R::Accept);
        let c = combo(&ENCS, 0);
        c.prepend_text("文字コードを自動判定");
        c.set_active(Some(0));
        d.content_area().append(&c);
        if run(&d) == R::Accept {
            let files = d.files();
            let choice = (c.active().unwrap_or(0) as usize).checked_sub(1);
            for i in 0..files.n_items() {
                if let Some(p) = files
                    .item(i)
                    .and_downcast::<gio::File>()
                    .and_then(|f| f.path())
                {
                    self.open(p, choice)
                }
            }
        }
        d.close();
    }
    pub fn save(&self, doc: &Rc<Doc>, as_new: bool) -> bool {
        let mut path = doc.path.borrow().clone();
        let mut fmt = doc.fmt.get();
        if as_new || path.is_none() {
            let d = gtk::FileChooserDialog::new(
                Some("名前を付けて保存"),
                Some(&self.window),
                Mode::Save,
                &[("キャンセル", R::Cancel), ("保存", R::Accept)],
            );
            d.set_modal(true);
            d.set_default_response(R::Accept);
            if let Some(p) = &path {
                let _ = d.set_file(&gio::File::for_path(p));
            } else {
                d.set_current_name("無題.txt");
            }
            let enc = combo(&ENCS, fmt.enc);
            let eol = combo(&EOLS, fmt.eol);
            let row = gtk::Box::new(gtk::Orientation::Horizontal, 10);
            row.append(&gtk::Label::new(Some("文字コード")));
            row.append(&enc);
            row.append(&gtk::Label::new(Some("改行")));
            row.append(&eol);
            d.content_area().append(&row);
            let response = run(&d);
            path = d.file().and_then(|f| f.path());
            d.close();
            if response != R::Accept {
                return false;
            }
            fmt = Format {
                enc: enc.active().unwrap_or(0) as usize,
                eol: eol.active().unwrap_or(0) as usize,
            };
        }
        let Some(p) = path else { return false };
        let p = p.canonicalize().unwrap_or(p);
        if self
            .docs
            .borrow()
            .iter()
            .any(|other| !Rc::ptr_eq(other, doc) && other.path.borrow().as_ref() == Some(&p))
        {
            self.message("別のタブで開いているファイルです。");
            return false;
        }
        if let Err(e) = file::write(&p, &doc.text(), fmt) {
            self.message(&format!("保存できませんでした。\n{e}"));
            return false;
        }
        let renamed = doc.path.borrow().as_ref() != Some(&p);
        doc.path.replace(Some(p));
        doc.fmt.set(fmt);
        doc.buf.set_modified(false);
        if renamed {
            doc.auto_preview()
        }
        self.refresh();
        true
    }
    pub fn confirm(&self, doc: &Rc<Doc>) -> bool {
        if !doc.buf.is_modified() {
            return true;
        }
        let d = self.dialog(
            "変更の確認",
            &[
                ("キャンセル", R::Cancel),
                ("保存しない", R::No),
                ("保存", R::Ok),
            ],
        );
        d.content_area().append(&gtk::Label::new(Some(&format!(
            "{} の変更を保存しますか？",
            doc.name()
        ))));
        let answer = run(&d);
        d.close();
        answer == R::No || answer == R::Ok && self.save(doc, false)
    }
    pub fn jump(&self, doc: &Doc) {
        let d = self.dialog(
            "指定行へ移動",
            &[("キャンセル", R::Cancel), ("移動", R::Ok)],
        );
        let spin = gtk::SpinButton::with_range(1., doc.buf.line_count() as f64, 1.);
        spin.set_value((doc.buf.iter_at_offset(doc.buf.cursor_position()).line() + 1) as f64);
        d.content_area().append(&spin);
        if run(&d) == R::Ok {
            spin.update();
            if let Some(i) = doc.buf.iter_at_line(spin.value_as_int() - 1) {
                doc.select((i.offset(), i.offset()))
            }
        }
        d.close();
    }
    pub fn search_dialog(&self, doc: &Doc, replace: bool) {
        let mut q = self.query.borrow().clone();
        if let Some((a, b)) = doc.buf.selection_bounds() {
            if a.line() == b.line() && (!replace || q.term.is_empty()) {
                q.term = doc.buf.text(&a, &b, true).into()
            }
        }
        let d = self.dialog(
            if replace { "置換" } else { "検索" },
            &[("キャンセル", R::Cancel)],
        );
        let term = gtk::Entry::builder()
            .text(&q.term)
            .activates_default(true)
            .placeholder_text("検索する文字列")
            .build();
        let value = gtk::Entry::builder()
            .text(&q.replacement)
            .placeholder_text("置換後の文字列")
            .build();
        let regex = gtk::CheckButton::with_label("正規表現");
        regex.set_active(q.regex);
        let exact = gtk::CheckButton::with_label("大文字と小文字を区別");
        exact.set_active(q.exact);
        let body = d.content_area();
        body.append(&term);
        if replace {
            body.append(&value);
            d.add_buttons(&[("すべて置換", R::Apply), ("置換して次へ", R::Yes)]);
        } else {
            d.add_button("上候補", R::Other(1));
        }
        body.append(&regex);
        body.append(&exact);
        d.add_button("下候補", R::Ok);
        d.set_default_response(R::Ok);
        term.grab_focus();
        term.select_region(0, -1);
        let response = run(&d);
        d.close();
        if !matches!(response, R::Ok | R::Other(1) | R::Yes | R::Apply) {
            return;
        }
        let q = Query {
            term: term.text().into(),
            replacement: value.text().into(),
            regex: regex.is_active(),
            exact: exact.is_active(),
        };
        self.query.replace(q.clone());
        if matches!(response, R::Yes | R::Apply) {
            let all = response == R::Apply;
            let selection = doc.selection();
            match q.replace(&doc.text(), (!all).then_some(selection)) {
                Err(e) => {
                    self.message(&e);
                    return;
                }
                Ok((s, count)) => {
                    if count > 0 {
                        doc.replace(
                            if all {
                                (0, doc.buf.char_count())
                            } else {
                                selection
                            },
                            &s,
                        )
                    }
                    if all {
                        if count > 0 {
                            doc.select((0, 0))
                        }
                        self.status.set_text(&format!("{count} 件置換しました"));
                        return;
                    }
                }
            }
        }
        self.find(doc, response == R::Other(1));
    }
    pub fn find(&self, doc: &Doc, prev: bool) {
        let q = self.query.borrow().clone();
        if q.term.is_empty() {
            self.search_dialog(doc, false);
            return;
        }
        if doc.index.borrow().as_ref().is_none_or(|i| i.query != q) {
            match q.index(&doc.text()) {
                Ok(index) => {
                    doc.index.replace(Some(index));
                }
                Err(e) => {
                    self.message(&e);
                    return;
                }
            }
        }
        let hit = doc
            .index
            .borrow()
            .as_ref()
            .unwrap()
            .next(doc.selection(), prev);
        if let Some(range) = hit {
            doc.select(range)
        } else {
            self.status.set_text("見つかりませんでした。")
        }
    }
}
