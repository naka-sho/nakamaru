use fancy_regex::Regex;

#[derive(Clone, Default, PartialEq)]
pub struct Query {
    pub term: String,
    pub replacement: String,
    pub regex: bool,
    pub exact: bool,
}
pub type Hit = (i32, i32);
pub struct Index {
    pub query: Query,
    hits: Vec<Hit>,
}

impl Query {
    fn compile(&self) -> Result<Regex, String> {
        if self.term.is_empty() {
            return Err("検索文字列を入力してください。".into());
        }
        let pat = if self.regex {
            self.term.clone()
        } else {
            regex::escape(&self.term)
        };
        Regex::new(&format!("(?m{}){}", if self.exact { "" } else { "i" }, pat))
            .map_err(|e| e.to_string())
    }
    pub fn index(&self, text: &str) -> Result<Index, String> {
        let mut hits = Vec::new();
        let (mut byte, mut offset) = (0, 0);
        for m in self.compile()?.find_iter(text) {
            let m = m.map_err(|e| e.to_string())?;
            offset += text[byte..m.start()].chars().count() as i32;
            let end = offset + m.as_str().chars().count() as i32;
            hits.push((offset, end));
            offset = end;
            byte = m.end();
        }
        Ok(Index {
            query: self.clone(),
            hits,
        })
    }
    pub fn replace(&self, text: &str, one: Option<Hit>) -> Result<(String, usize), String> {
        let mut result = String::new();
        let mut pos = 0;
        let mut count = 0;
        let target = one.map(|(a, b)| {
            let byte = |n: i32| {
                text.char_indices()
                    .nth(n as usize)
                    .map_or(text.len(), |x| x.0)
            };
            (byte(a), byte(b))
        });
        let re = self.compile()?;
        // Keep Java-style numbered references unambiguous before Japanese text.
        let template = regex::Regex::new(r"\$([0-9]+)")
            .unwrap()
            .replace_all(&self.replacement, |c: &regex::Captures| {
                format!("${{{}}}", &c[1])
            });
        if self.regex {
            fancy_regex::Expander::default()
                .check(&template, &re)
                .map_err(|e| e.to_string())?;
        }
        for cap in re.captures_iter(text) {
            let cap = cap.map_err(|e| e.to_string())?;
            let m = cap.get(0).unwrap();
            if let Some(pair) = target {
                if pair != (m.start(), m.end()) {
                    continue;
                }
            } else {
                result.push_str(&text[pos..m.start()]);
            }
            if self.regex {
                cap.expand(&template, &mut result)
            } else {
                result.push_str(&self.replacement)
            }
            count += 1;
            if target.is_some() {
                break;
            }
            pos = m.end();
        }
        if target.is_none() {
            result.push_str(&text[pos..])
        }
        Ok((result, count))
    }
}

impl Index {
    pub fn next(&self, (a, b): Hit, prev: bool) -> Option<Hit> {
        if prev {
            let i = self.hits.partition_point(|&(_, end)| end <= a);
            self.hits[..i]
                .iter()
                .rev()
                .find(|&&h| h != (a, a))
                .or(self.hits.last())
                .copied()
        } else {
            let i = self.hits.partition_point(|&(start, _)| start < b);
            self.hits[i..]
                .iter()
                .find(|&&h| h != (b, b))
                .or(self.hits.first())
                .copied()
        }
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn japanese() {
        let q = Query {
            term: "(日本)語".into(),
            replacement: "$1語版".into(),
            regex: true,
            exact: false,
        };
        let s = "😃日本語と日本語";
        let index = q.index(s).unwrap();
        assert_eq!(index.next((1, 4), false), Some((5, 8)));
        assert_eq!(index.next((1, 4), true), Some((5, 8)));
        assert_eq!(
            q.replace(s, None).unwrap(),
            ("😃日本語版と日本語版".into(), 2)
        );
        assert_eq!(q.replace(s, Some((1, 4))).unwrap(), ("日本語版".into(), 1));
    }
}
