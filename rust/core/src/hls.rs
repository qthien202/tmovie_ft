//! Strips the ads stream providers splice into HLS media playlists (was HlsAdFilter.kt and functions/hls.js).
//!
//! KKPhim / OPhim streams insert ads as runs of segments wrapped in `#EXT-X-DISCONTINUITY` tags, served from
//! a different path than the film itself (`convertv8/x.ts` among bare `abc123.ts`). This drops every
//! discontinuity block whose segments all come from a directory other than the film's, and the tags around
//! them. Master playlists and playlists without discontinuities pass through, and nothing is removed if it
//! would cut more than a quarter of the running time.

use std::collections::HashMap;

const DISCONTINUITY: &str = "#EXT-X-DISCONTINUITY";

struct Block<'a> {
    lines: Vec<&'a str>,
}

impl Block<'_> {
    fn segments(&self) -> impl Iterator<Item = &str> + '_ { self.lines.iter().copied().filter(|l| !l.trim().is_empty() && !l.starts_with('#')) }
    fn duration(&self) -> f64 {
        self.lines.iter().filter_map(|l| l.strip_prefix("#EXTINF:")).map(|d| d.split(',').next().unwrap_or("").trim().parse().unwrap_or(0.0)).sum()
    }
}

/// "" for "abc.ts", "convertv8" for "convertv8/x.ts".
fn dir_of(segment: &str) -> &str {
    let path = segment.split('?').next().unwrap_or("");
    path.rfind('/').map_or("", |i| &path[..i])
}

/// The playlist without its ads, or None when it stays as it is.
pub fn clean(playlist: &str) -> Option<String> {
    if playlist.contains("#EXT-X-STREAM-INF") || !playlist.contains(DISCONTINUITY) { return None; }
    let lines: Vec<&str> = playlist.split('\n').map(|l| l.strip_suffix('\r').unwrap_or(l)).collect();
    let header_end = lines.iter().position(|l| l.starts_with("#EXTINF") || *l == DISCONTINUITY)?;
    let (header, body) = lines.split_at(header_end);
    let end_list = body.iter().any(|l| l.trim() == "#EXT-X-ENDLIST");

    // Split the body into blocks at each discontinuity.
    let mut blocks = vec![];
    let mut cur = vec![];
    for &line in body {
        match line.trim() {
            DISCONTINUITY => if !cur.is_empty() { blocks.push(Block { lines: std::mem::take(&mut cur) }) },
            "#EXT-X-ENDLIST" => {}
            _ => cur.push(line),
        }
    }
    if !cur.is_empty() { blocks.push(Block { lines: cur }); }

    // The film's segments live in the directory that holds the most segments (first such on a tie).
    let mut counts: HashMap<&str, (usize, usize)> = HashMap::new();
    for (i, s) in blocks.iter().flat_map(|b| b.segments()).enumerate() {
        counts.entry(dir_of(s)).or_insert((0, i)).0 += 1;
    }
    let main = counts.iter().max_by(|a, b| a.1 .0.cmp(&b.1 .0).then(b.1 .1.cmp(&a.1 .1)))?.0.to_string();
    let keep = |b: &Block| b.segments().next().is_none() || b.segments().any(|s| dir_of(s) == main);
    let dropped: f64 = blocks.iter().filter(|b| !keep(b)).map(|b| b.duration()).sum();
    if blocks.iter().all(|b| keep(b)) { return None; }
    let total: f64 = blocks.iter().map(|b| b.duration()).sum();
    if total <= 0.0 || dropped > total / 4.0 { return None; }

    // Rejoin; a discontinuity only between two kept blocks.
    let mut out: Vec<&str> = header.to_vec();
    let kept = blocks.iter().filter(|b| keep(b) && b.lines.iter().any(|l| !l.trim().is_empty()));
    for (i, b) in kept.enumerate() {
        if i > 0 { out.push(DISCONTINUITY); }
        out.extend(b.lines.iter().filter(|l| !l.trim().is_empty()));
    }
    if end_list { out.push("#EXT-X-ENDLIST"); }
    Some(out.join("\n") + "\n")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn drops_ad_blocks_only() {
        let p = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na1.ts\n#EXTINF:6,\na2.ts\n#EXTINF:6,\na3.ts\n#EXTINF:6,\na4.ts\n\
                 #EXT-X-DISCONTINUITY\n#EXTINF:3,\nconvertv8/ad1.ts\n#EXTINF:3,\nconvertv8/ad2.ts\n#EXT-X-DISCONTINUITY\n\
                 #EXTINF:6,\na5.ts\n#EXTINF:6,\na6.ts\n#EXT-X-ENDLIST\n";
        let out = clean(p).unwrap();
        assert!(!out.contains("convertv8"));
        assert_eq!(out.matches(DISCONTINUITY).count(), 1);
        assert!(out.contains("a1.ts") && out.contains("a6.ts") && out.ends_with("#EXT-X-ENDLIST\n"));
    }

    #[test]
    fn leaves_masters_clean_lists_and_big_cuts() {
        assert_eq!(clean("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nv.m3u8\n"), None);
        assert_eq!(clean("#EXTM3U\n#EXTINF:6,\na.ts\n#EXT-X-ENDLIST\n"), None);
        // The "ad" would be half the running time: kept.
        assert_eq!(clean("#EXTM3U\n#EXTINF:6,\na.ts\n#EXTINF:6,\nb.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:12,\nx/ad.ts\n"), None);
    }

    #[test]
    fn crlf_and_query_strings() {
        let p = "#EXTM3U\r\n#EXTINF:6,\r\nseg/1.ts?t=1\r\n#EXTINF:6,\r\nseg/2.ts?t=1\r\n#EXTINF:6,\r\nseg/3.ts\r\n#EXTINF:6,\r\nseg/4.ts\r\n#EXT-X-DISCONTINUITY\r\n#EXTINF:2,\r\nads/1.ts\r\n";
        let out = clean(p).unwrap();
        assert!(!out.contains("ads/") && !out.contains('\r'));
    }
}
