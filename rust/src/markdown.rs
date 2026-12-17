use pulldown_cmark::{Event::*, Options, Parser, Tag, TagEnd};
use std::fmt::Write;

pub fn blocks(text: &str) -> Vec<String> {
    let mut result = Vec::new();
    let mut depth = 0usize;
    let mut out = String::new();
    let mut lists = Vec::new();
    let mut table_head = false;
    let esc = |s: &str| gtk::glib::markup_escape_text(&s.replace('\0', "�"));
    for event in Parser::new_ext(
        text,
        Options::ENABLE_TABLES | Options::ENABLE_STRIKETHROUGH | Options::ENABLE_TASKLISTS,
    ) {
        match &event {
            Start(_) => depth += 1,
            End(_) => depth -= 1,
            _ => {}
        }
        match event {
            Start(tag) => match tag {
                Tag::Heading { level, .. } => {
                    let size = match level as u8 {
                        1 => "xx-large",
                        2 => "x-large",
                        _ => "large",
                    };
                    let _ = write!(
                        out,
                        "<span foreground=\"#164a83\" size=\"{size}\" weight=\"bold\">"
                    );
                }
                Tag::Strong => out.push_str("<b>"),
                Tag::Emphasis => out.push_str("<i>"),
                Tag::Strikethrough => out.push_str("<s>"),
                Tag::Link { .. } => {
                    out.push_str("<span foreground=\"#175aab\" underline=\"single\">")
                }
                Tag::Image { .. } => out.push_str("[画像] "),
                Tag::CodeBlock(_) => {
                    out.push_str("<span font_family=\"monospace\" background=\"#eef3fa\">")
                }
                Tag::BlockQuote(_) => out.push_str("<span foreground=\"#51637b\">┃ "),
                Tag::List(start) => lists.push(start),
                Tag::Item => {
                    out.push_str(&"    ".repeat(lists.len().saturating_sub(1)));
                    if let Some(Some(i)) = lists.last_mut() {
                        let _ = write!(out, "{i}. ");
                        *i += 1;
                    } else {
                        out.push_str("• ");
                    }
                }
                Tag::TableHead => {
                    table_head = true;
                    out.push_str("<span background=\"#e6effa\" weight=\"bold\">");
                }
                Tag::TableCell => out.push_str("│  "),
                _ => {}
            },
            End(tag) => match tag {
                TagEnd::Heading(_) => out.push_str("</span>\n\n"),
                TagEnd::Paragraph => out.push_str("\n\n"),
                TagEnd::Strong => out.push_str("</b>"),
                TagEnd::Emphasis => out.push_str("</i>"),
                TagEnd::Strikethrough => out.push_str("</s>"),
                TagEnd::Link | TagEnd::BlockQuote(_) => out.push_str("</span>"),
                TagEnd::CodeBlock => out.push_str("</span>\n"),
                TagEnd::List(_) => {
                    lists.pop();
                    out.push('\n');
                }
                TagEnd::Item => {
                    if !out.ends_with('\n') {
                        out.push('\n');
                    }
                }
                TagEnd::TableHead => {
                    table_head = false;
                    out.pop();
                    out.push_str("</span>\n");
                }
                TagEnd::TableCell => out.push('\t'),
                TagEnd::TableRow if !table_head => {
                    out.pop();
                    out.push('\n');
                }
                TagEnd::Table => out.push('\n'),
                _ => {}
            },
            Text(s) | Html(s) | InlineHtml(s) => out.push_str(&esc(&s)),
            Code(s) => {
                let _ = write!(
                    out,
                    "<span font_family=\"monospace\" background=\"#eef3fa\">{}</span>",
                    esc(&s)
                );
            }
            SoftBreak => out.push(' '),
            HardBreak => out.push('\n'),
            Rule => out.push_str("────────────────────────\n"),
            TaskListMarker(v) => out.push_str(if v { "☑ " } else { "☐ " }),
            _ => {}
        }
        if depth == 0 && !out.is_empty() {
            result.push(std::mem::take(&mut out));
        }
    }
    result
}
#[test]
fn safe_markup() {
    let s =
        blocks("# 日本語\n\n![alt](file:///tmp/test) <b>x</b>\n\n|a|b|\n|---|---|\n|1|2|").concat();
    assert!(
        s.contains("日本語")
            && !s.contains("file://")
            && s.contains("&lt;b&gt;")
            && s.contains("│")
    );
    gtk::pango::parse_markup(&s, '\0').unwrap();
}
