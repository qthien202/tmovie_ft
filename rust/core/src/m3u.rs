//! Extended M3U channel lists (was parseM3u in LiveTvScreen.kt): `#EXTINF:-1 tvg-logo="…" http-user-agent="…",Name`,
//! optional `#EXTVLCOPT:http-…` lines, then the URL. Names lose their "(1080p)" / "[Geo-blocked]" tags.
//! iptv-org's index is ~11k channels, so this is plain string scanning: no regex, one pass.

#[derive(Debug, Default, PartialEq)]
pub struct Channel {
    pub name: String,
    pub logo: Option<String>,
    pub url: String,
    pub user_agent: Option<String>,
    pub referrer: Option<String>,
    pub geo_blocked: bool,
    /// ISO code from iptv-org's `tvg-id` ("VTV1.vn@SD" → "vn").
    pub country: Option<String>,
    /// `group-title` split on ";"; iptv-org's "Undefined" counts as none.
    pub categories: Vec<String>,
}

/// `key="value"`, the first one on the line; blank counts as missing.
fn attr<'a>(line: &'a str, key: &str) -> Option<&'a str> {
    let at = line.find(&format!("{key}=\""))? + key.len() + 2;
    let v = &line[at..at + line[at..].find('"')?];
    (!v.trim().is_empty()).then_some(v)
}

/// Drops every `[…]` / `(…)` group (closed by the first `]` or `)`) with the spaces before it.
fn strip_tags(name: &str) -> String {
    let mut out = String::with_capacity(name.len());
    let mut rest = name;
    while let Some(i) = rest.find(['[', '(']) {
        match rest[i + 1..].find([']', ')']) {
            Some(j) => {
                out.push_str(rest[..i].trim_end());
                rest = &rest[i + 1 + j + 1..];
            }
            None => break,
        }
    }
    out.push_str(rest);
    out
}

pub fn parse(text: &str) -> Vec<Channel> {
    let mut out = vec![];
    let (mut info, mut ua, mut referrer): (Option<&str>, Option<String>, Option<String>) = (None, None, None);
    for raw in text.split(['\n', '\r']) {
        let line = raw.trim();
        if line.starts_with("#EXTINF") {
            info = Some(line);
            ua = attr(line, "http-user-agent").map(String::from);
            referrer = attr(line, "http-referrer").map(String::from);
        } else if let Some(v) = line.strip_prefix("#EXTVLCOPT:http-user-agent=") {
            ua = Some(v.into());
        } else if let Some(v) = line.strip_prefix("#EXTVLCOPT:http-referrer=") {
            referrer = Some(v.into());
        } else if line.is_empty() || line.starts_with('#') {
        } else if let Some(i) = info.take() {
            // The name follows the last attribute (`…",Name`); attributes may hold commas themselves.
            let name = match i.rfind("\",") { Some(q) => &i[q + 2..], None => i.split_once(',').map_or(i, |(_, n)| n) };
            let clean = strip_tags(name);
            let clean = clean.trim();
            out.push(Channel {
                name: if clean.is_empty() { name.into() } else { clean.into() },
                logo: attr(i, "tvg-logo").map(String::from),
                url: line.into(),
                user_agent: ua.take(),
                referrer: referrer.take(),
                geo_blocked: name.contains("[Geo-blocked]"),
                country: attr(i, "tvg-id")
                    .map(|id| id.split('@').next().unwrap_or(""))
                    .and_then(|id| id.rsplit_once('.').map(|(_, c)| c.to_lowercase()))
                    .filter(|c| c.chars().count() == 2),
                categories: attr(i, "group-title").map_or(vec![], |g| {
                    g.split(';').map(str::trim).filter(|c| !c.is_empty() && *c != "Undefined").map(String::from).collect()
                }),
            });
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Same case as M3uTest.kt.
    #[test]
    fn names_attributes_and_options() {
        let list = parse(
            "#EXTM3U\n\
             #EXTINF:-1 tvg-id=\"A.vn\" tvg-logo=\"https://x/a.png\" group-title=\"General\",An Giang TV 1 (1080p) [Geo-blocked]\n\
             https://a/live.m3u8\n\
             #EXTINF:-1 tvg-logo=\"\" http-user-agent=\"Mozilla/5.0 (KHTML, like Gecko)\" group-title=\"Sports\",Sport, One\n\
             #EXTVLCOPT:http-referrer=https://ref/\n\
             https://b/chunklist\n\
             #EXTINF:-1,Plain\n\
             http://c/p.m3u8\n",
        );
        assert_eq!(list.iter().map(|c| c.name.as_str()).collect::<Vec<_>>(), ["An Giang TV 1", "Sport, One", "Plain"]);
        assert_eq!(list[0].logo.as_deref(), Some("https://x/a.png"));
        assert!(list[0].geo_blocked);
        assert_eq!(list[1].logo, None);
        assert_eq!(list[1].user_agent.as_deref(), Some("Mozilla/5.0 (KHTML, like Gecko)"));
        assert_eq!(list[1].referrer.as_deref(), Some("https://ref/"));
        assert_eq!(list[1].url, "https://b/chunklist");
        assert_eq!(list[0].country.as_deref(), Some("vn"));
        assert_eq!(list[0].categories, ["General"]);
        assert_eq!(list[2].country, None);
    }

    #[test]
    fn tags_only_name_keeps_the_original() {
        let list = parse("#EXTINF:-1,(Test)\nhttp://x\n#EXTINF:-1 group-title=\"Undefined\",News [x\nhttp://y\n");
        assert_eq!(list[0].name, "(Test)");
        assert_eq!(list[1].name, "News [x");
        assert!(list[1].categories.is_empty());
    }
}
