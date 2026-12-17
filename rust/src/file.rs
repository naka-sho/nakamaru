use encoding_rs::{EUC_JP, SHIFT_JIS, UTF_8, UTF_16BE, UTF_16LE};
use std::{
    fs,
    io::{self, Write},
    path::Path,
};

pub const ENCS: [&str; 6] = [
    "UTF-8",
    "UTF-8 BOM",
    "Windows-31J",
    "EUC-JP",
    "UTF-16LE BOM",
    "UTF-16BE BOM",
];
pub const EOLS: [&str; 3] = ["LF", "CRLF", "CR"];
const BREAKS: [&str; 3] = ["\n", "\r\n", "\r"];
const BOM: [&[u8]; 6] = [b"", b"\xef\xbb\xbf", b"", b"", b"\xff\xfe", b"\xfe\xff"];
#[derive(Clone, Copy, Default, Debug, PartialEq)]
pub struct Format {
    pub enc: usize,
    pub eol: usize,
}

pub fn read(path: &Path, choice: Option<usize>) -> io::Result<(String, Format)> {
    let bytes = fs::read(path)?;
    let enc = choice.unwrap_or_else(|| {
        [1, 4, 5]
            .into_iter()
            .find(|&i| bytes.starts_with(BOM[i]))
            .unwrap_or_else(|| {
                if std::str::from_utf8(&bytes).is_ok() {
                    0
                } else {
                    2
                }
            })
    });
    let raw = bytes.strip_prefix(BOM[enc]).unwrap_or(&bytes);
    let text = [UTF_8, UTF_8, SHIFT_JIS, EUC_JP, UTF_16LE, UTF_16BE][enc]
        .decode_without_bom_handling_and_without_replacement(raw)
        .ok_or_else(|| io::Error::other("文字コードを指定して開き直してください。"))?;
    if text.contains('\0') {
        return Err(io::Error::other("バイナリファイルは開けません。"));
    }
    let eol = match text.find('\r') {
        None => 0,
        Some(i) if text[i..].starts_with("\r\n") => 1,
        _ => 2,
    };
    let out = if eol == 0 {
        text.into_owned()
    } else {
        text.replace("\r\n", "\n").replace('\r', "\n")
    };
    Ok((out, Format { enc, eol }))
}

pub fn write(path: &Path, text: &str, fmt: Format) -> io::Result<()> {
    let normalized;
    let s = if fmt.eol == 0 {
        text
    } else {
        normalized = text.replace('\n', BREAKS[fmt.eol]);
        &normalized
    };
    let mut tmp = tempfile::NamedTempFile::new_in(path.parent().unwrap_or(Path::new(".")))?;
    tmp.write_all(BOM[fmt.enc])?;
    match fmt.enc {
        0 | 1 => tmp.write_all(s.as_bytes())?,
        2 | 3 => {
            let encoding = if fmt.enc == 2 { SHIFT_JIS } else { EUC_JP };
            let (bytes, _, errors) = encoding.encode(s);
            if errors
                || encoding
                    .decode_without_bom_handling_and_without_replacement(&bytes)
                    .as_deref()
                    != Some(s)
            {
                return Err(io::Error::other(
                    "変換できない文字があります。UTF-8で保存してください。",
                ));
            }
            tmp.write_all(&bytes)?;
        }
        _ => {
            let mut writer = io::BufWriter::new(tmp.as_file_mut());
            for c in s.encode_utf16() {
                let b = if fmt.enc == 4 {
                    c.to_le_bytes()
                } else {
                    c.to_be_bytes()
                };
                writer.write_all(&b)?;
            }
            writer.flush()?;
        }
    }
    if let Ok(meta) = fs::metadata(path) {
        tmp.as_file().set_permissions(meta.permissions())?;
    }
    tmp.as_file().sync_all()?;
    tmp.persist(path)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn round_trip() {
        let dir = tempfile::tempdir().unwrap();
        let p = dir.path().join("例.txt");
        for enc in 0..6 {
            for eol in 0..3 {
                let fmt = Format { enc, eol };
                write(&p, "日本語\nテスト", fmt).unwrap();
                assert_eq!(
                    read(&p, (enc == 3).then_some(enc)).unwrap(),
                    ("日本語\nテスト".into(), fmt)
                );
            }
        }
        let old = fs::read(&p).unwrap();
        assert!(write(&p, "🎉", Format { enc: 2, eol: 0 }).is_err());
        assert_eq!(old, fs::read(&p).unwrap());
    }
}
