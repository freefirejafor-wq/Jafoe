use crate::models::{
    EpisodeInfo, HomeFeed, HomeSection, MediaDetail, MediaItem, SeasonInfo, StreamOption,
    StreamsResult,
};
use futures_util::future::join_all;
use regex::Regex;
use reqwest::Client;
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::time::Duration;

const SEARCH_API_URL: &str = "https://search.pingora.fyi/collections/post/documents/search";
const HOSTS: &[&str] = &[
    "https://new19.hdhub4u.cl",
    "https://hdhub4u.eat",
    "https://hdhub4u.ms",
    "https://hdhub4u.hot",
];
const UA: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

#[derive(Debug, Clone)]
struct LinkCandidate {
    label: String,
    quality: String,
    quality_rank: i32,
    url: String,
    episode_number: i32,
}

fn unescape_html(raw: &str) -> String {
    raw.replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .trim()
        .to_string()
}

fn strip_tags(raw: &str) -> String {
    let re = Regex::new(r"<[^>]+>").unwrap();
    let stripped = re.replace_all(raw, " ");
    let ws = Regex::new(r"\s+").unwrap();
    ws.replace_all(&unescape_html(&stripped), " ")
        .trim()
        .to_string()
}

fn rot13(input: &str) -> String {
    input
        .chars()
        .map(|c| match c {
            'a'..='m' | 'A'..='M' => ((c as u8) + 13) as char,
            'n'..='z' | 'N'..='Z' => ((c as u8) - 13) as char,
            _ => c,
        })
        .collect()
}

fn b64_val(b: u8) -> Option<u8> {
    match b {
        b'A'..=b'Z' => Some(b - b'A'),
        b'a'..=b'z' => Some(b - b'a' + 26),
        b'0'..=b'9' => Some(b - b'0' + 52),
        b'+' | b'-' => Some(62),
        b'/' | b'_' => Some(63),
        _ => None,
    }
}

fn b64_decode_utf8(raw: &str) -> Option<String> {
    let filtered: Vec<u8> = raw
        .bytes()
        .filter(|b| !b.is_ascii_whitespace() && *b != b'=')
        .collect();
    let mut out = Vec::with_capacity(filtered.len() * 3 / 4);
    let mut i = 0;
    while i + 1 < filtered.len() {
        let a = b64_val(filtered[i])?;
        let b = b64_val(filtered[i + 1])?;
        out.push((a << 2) | (b >> 4));
        if i + 2 < filtered.len() {
            let c = b64_val(filtered[i + 2])?;
            out.push(((b & 0x0F) << 4) | (c >> 2));
            if i + 3 < filtered.len() {
                let d = b64_val(filtered[i + 3])?;
                out.push(((c & 0x03) << 6) | d);
            }
        }
        i += 4;
    }
    String::from_utf8(out).ok()
}

fn decode_greenmotors_target(html: &str) -> String {
    let re = Regex::new(r#"s\(\s*['"]o['"]\s*,\s*['"]([A-Za-z0-9+/=_-]+)['"]"#).unwrap();
    let Some(encoded) = re.captures(html).and_then(|c| c.get(1)).map(|m| m.as_str()) else {
        return String::new();
    };
    let Some(s1) = b64_decode_utf8(encoded) else {
        return String::new();
    };
    let Some(s2) = b64_decode_utf8(&s1) else {
        return String::new();
    };
    let s3 = rot13(&s2);
    let Some(json_str) = b64_decode_utf8(&s3) else {
        return String::new();
    };
    let Ok(val) = serde_json::from_str::<Value>(&json_str) else {
        return String::new();
    };
    let o_val = val.get("o").and_then(|x| x.as_str()).unwrap_or("").trim();
    if o_val.is_empty() {
        return String::new();
    }
    b64_decode_utf8(o_val).unwrap_or_default().trim().to_string()
}

fn clean_display_title(raw: &str) -> String {
    let noise = Regex::new(
        r"(?i)\s*(?:\||–|—)?\s*(?:DS4K|TRUE\s*WEB-DL|WEB-DL|WEBRip|BluRay|HDRip|DVDRip|IMAX|V\d+\s*HQ-HDTC|HQ-HDTC|HDTC|HDTS|HDCAM|4K|2160p|1080p|720p|480p|x264|x265|HEVC|10Bit|DD5\.1|DD2\.0|Atmos|Dual\s*Audio|Multi\s*Audio|Full\s*Movie|All\s*Episodes|Full\s*Series|Full\s*Season|ESub|HC-ESub|CLEAN|UNRATED|UNCUT|Hindi|English|Tamil|Telugu|Punjabi|Bengali|Studio-Dub|ORG|\[[^\]]*]).*$",
    )
    .unwrap();
    let cleaned = noise.replace(raw, "").trim().to_string();
    let trimmed = cleaned.trim_matches(|c: char| c == ' ' || c == '-' || c == '|' || c == ':');
    if trimmed.len() >= 2 {
        trimmed.to_string()
    } else {
        raw.trim().to_string()
    }
}

fn normalize_permalink(raw: &str) -> String {
    let t = raw.trim();
    if t.is_empty() {
        return String::new();
    }
    if t.starts_with("http://") || t.starts_with("https://") {
        return t.to_string();
    }
    if t.starts_with('/') {
        format!("{}{}", HOSTS[0], t)
    } else {
        format!("{}/{}", HOSTS[0], t)
    }
}

fn parse_pingora_response(val: &Value, safe_mode: bool) -> Vec<MediaItem> {
    let Some(hits) = val.get("hits").and_then(|x| x.as_array()) else {
        return Vec::new();
    };
    let year_re = Regex::new(r"\b(19\d{2}|20\d{2})\b").unwrap();
    let season_re = Regex::new(r"(?i)(?:\(\s*Season\s*\d{1,2}\s*\)|\bSeason\s*\d{1,2}\b|\bS\d{1,2}\b)").unwrap();
    let fourk_re = Regex::new(r"(?i)\b(4k|2160p|uhd)\b").unwrap();
    let mut out = Vec::with_capacity(hits.len());

    for hit in hits {
        let Some(doc) = hit.get("document") else {
            continue;
        };
        let raw_title = doc
            .get("post_title")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim();
        if raw_title.is_empty() {
            continue;
        }
        let lower_raw = raw_title.to_lowercase();
        if lower_raw.contains("trailer") || lower_raw.contains("recap") {
            continue;
        }

        let categories: Vec<String> = doc
            .get("category")
            .and_then(|x| x.as_array())
            .map(|arr| {
                arr.iter()
                    .filter_map(|v| v.as_str().map(|s| s.trim().to_string()))
                    .filter(|s| !s.is_empty())
                    .collect()
            })
            .unwrap_or_default();

        let is_adult = lower_raw.contains("18+")
            || categories
                .iter()
                .any(|c| c.to_lowercase().contains("18+") || c.to_lowercase().contains("adult"));
        if safe_mode && is_adult {
            continue;
        }

        let raw_id = doc
            .get("id")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        let permalink = normalize_permalink(doc.get("permalink").and_then(|x| x.as_str()).unwrap_or(""));
        let poster = doc
            .get("post_thumbnail")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if permalink.is_empty() || poster.is_empty() {
            continue;
        }

        let is_series = season_re.is_match(raw_title)
            || lower_raw.contains("all episodes")
            || lower_raw.contains("full series")
            || categories.iter().any(|c| {
                let cl = c.to_lowercase();
                cl.contains("web-series") || cl.contains("tv-shows")
            });
        let is_anime = categories.iter().any(|c| {
            let cl = c.to_lowercase();
            cl == "animated" || cl.contains("anime") || cl.contains("crunchyroll")
        }) && (lower_raw.contains("anime") || lower_raw.contains("season"));

        let media_type = if is_anime {
            "ANIME"
        } else if is_series {
            "SERIES"
        } else {
            "MOVIE"
        }
        .to_string();

        let quality_badge = if fourk_re.is_match(raw_title) {
            "4K".to_string()
        } else {
            "HD".to_string()
        };

        let language_badge = if lower_raw.contains("dual audio") {
            "Dual Audio".to_string()
        } else if lower_raw.contains("bengali") || lower_raw.contains("bangla") {
            "Bangla".to_string()
        } else if lower_raw.contains("hindi") {
            "Hindi".to_string()
        } else if lower_raw.contains("english") {
            "English".to_string()
        } else {
            String::new()
        };

        let year = year_re
            .captures(raw_title)
            .and_then(|c| c.get(1))
            .map(|m| m.as_str().to_string())
            .or_else(|| {
                doc.get("post_date")
                    .and_then(|x| x.as_str())
                    .and_then(|d| year_re.captures(d))
                    .and_then(|c| c.get(1))
                    .map(|m| m.as_str().to_string())
            })
            .unwrap_or_default();

        let clean_genres: Vec<String> = categories
            .iter()
            .filter(|c| {
                let cl = c.to_lowercase();
                !cl.contains("300mb") && !cl.contains("hd movies") && !cl.contains("web-series")
            })
            .take(4)
            .cloned()
            .collect();

        let id = if raw_id.is_empty() {
            format!("hd4u_{:x}", md5::compute(permalink.as_bytes()))
        } else {
            format!("hd4u_{}", raw_id)
        };

        out.push(MediaItem {
            id,
            title: clean_display_title(raw_title),
            poster_url: poster.clone(),
            backdrop_url: poster,
            media_type,
            rating: String::new(),
            year,
            country: String::new(),
            genres: clean_genres,
            description: String::new(),
            source: "hdhub4u".to_string(),
            detail_path: permalink,
            quality_badge,
            language_badge,
            view_count_text: String::new(),
            duration_text: String::new(),
            rank: None,
            update_badge: String::new(),
            accent_color_hex: String::new(),
        });
    }
    out
}

async fn query_pingora(
    client: &Client,
    q: &str,
    page: i32,
    per_page: i32,
    filter_by: &str,
    sort_by: &str,
    safe_mode: bool,
) -> Vec<MediaItem> {
    let p_str = page.max(1).to_string();
    let pp_str = per_page.clamp(6, 36).to_string();
    let mut qp = vec![
        ("q", q),
        ("query_by", "post_title,category,stars"),
        ("page", p_str.as_str()),
        ("per_page", pp_str.as_str()),
    ];
    if !filter_by.is_empty() {
        qp.push(("filter_by", filter_by));
    }
    if !sort_by.is_empty() {
        qp.push(("sort_by", sort_by));
    }

    let Ok(resp) = client
        .get(SEARCH_API_URL)
        .timeout(Duration::from_secs(7))
        .query(&qp)
        .header("User-Agent", UA)
        .header("Accept", "application/json")
        .header("Referer", format!("{}/", HOSTS[0]))
        .send()
        .await
    else {
        return Vec::new();
    };
    if !resp.status().is_success() {
        return Vec::new();
    }
    let Ok(val) = resp.json::<Value>().await else {
        return Vec::new();
    };
    parse_pingora_response(&val, safe_mode)
}

pub async fn fetch_home(client: &Client) -> HomeFeed {
    let (latest_4k, latest_movies, latest_series) = tokio::join!(
        query_pingora(client, "2160p", 1, 18, "", "sort_by_date:desc", true),
        query_pingora(client, "*", 1, 20, "category:=`HD Movies`", "sort_by_date:desc", true),
        query_pingora(client, "*", 1, 18, "category:=`WEB-Series`", "sort_by_date:desc", true),
    );

    let mut sections = Vec::new();
    if !latest_4k.is_empty() {
        sections.push(HomeSection {
            id: "hd4u_4k_uhd".to_string(),
            title: "4K Ultra HD (HDHub4u)".to_string(),
            items: latest_4k.clone(),
            category_path: "4k".to_string(),
            is_ranked: false,
        });
    }
    if !latest_movies.is_empty() {
        sections.push(HomeSection {
            id: "hd4u_latest_movies".to_string(),
            title: "HDHub4u Latest Movies".to_string(),
            items: latest_movies.clone(),
            category_path: "movie".to_string(),
            is_ranked: false,
        });
    }
    if !latest_series.is_empty() {
        sections.push(HomeSection {
            id: "hd4u_web_series".to_string(),
            title: "HDHub4u Web Series".to_string(),
            items: latest_series,
            category_path: "series".to_string(),
            is_ranked: false,
        });
    }

    HomeFeed {
        banners: latest_4k.iter().take(4).cloned().collect(),
        trending_items: latest_movies.into_iter().take(12).collect(),
        sections,
    }
}

pub async fn search(client: &Client, query: &str, page: i32) -> Vec<MediaItem> {
    let clean = query.trim();
    if clean.len() < 2 {
        return Vec::new();
    }
    query_pingora(client, clean, page, 24, "", "", false).await
}

pub async fn fetch_catalog(client: &Client, category: &str, page: i32) -> Vec<MediaItem> {
    let cat = category.trim().to_lowercase();
    match cat.as_str() {
        "4k" | "uhd" => query_pingora(client, "2160p", page, 24, "", "sort_by_date:desc", true).await,
        "series" => query_pingora(client, "*", page, 24, "category:=`WEB-Series`", "sort_by_date:desc", true).await,
        "anime" => query_pingora(client, "Anime", page, 24, "", "sort_by_date:desc", true).await,
        "drama" | "dramas" => query_pingora(client, "Korean", page, 24, "", "sort_by_date:desc", true).await,
        "bangla" | "bengali" => query_pingora(client, "Bengali", page, 24, "", "sort_by_date:desc", true).await,
        "adult18" | "18+" => query_pingora(client, "18+", page, 24, "", "sort_by_date:desc", false).await,
        _ => query_pingora(client, "*", page, 24, "category:=`HD Movies`", "sort_by_date:desc", true).await,
    }
}

pub async fn fetch_platform(client: &Client, platform: &str, page: i32) -> Vec<MediaItem> {
    let p = platform.trim().to_lowercase();
    let (q, filter) = match p.as_str() {
        "netflix" => ("*", "category:=`Netflix`"),
        "prime" | "primevideo" | "amazon" => ("*", "category:=`Amazon Prime Video`"),
        "disney" | "disney+" | "disneyplus" | "jiohotstar" | "hotstar" => ("*", "category:=`Disney+ Hotstar`"),
        "apple" | "appletv" | "appletv+" => ("Apple TV", ""),
        "zee5" => ("*", "category:=`ZEE5`"),
        "sonyliv" => ("*", "category:=`SonyLIV`"),
        "hoichoi" => ("Hoichoi", ""),
        "chorki" => ("Chorki", ""),
        "crunchyroll" => ("Crunchyroll", ""),
        "hulu" => ("Hulu", ""),
        "viu" => ("Viu", ""),
        "vivamax" => ("Vivamax", ""),
        _ => (platform.trim(), ""),
    };
    let mut items = query_pingora(client, q, page, 20, filter, "sort_by_date:desc", p != "vivamax").await;
    if items.is_empty() && !filter.is_empty() {
        items = query_pingora(client, platform.trim(), page, 20, "", "sort_by_date:desc", p != "vivamax").await;
    }
    items
}

async fn fetch_detail_html(client: &Client, detail_url: &str) -> String {
    let normalized = normalize_permalink(detail_url);
    if normalized.is_empty() {
        return String::new();
    }
    let path_part = url::Url::parse(&normalized)
        .ok()
        .map(|u| u.path().to_string())
        .unwrap_or_else(|| "/".to_string());

    let mut urls = vec![normalized];
    for host in HOSTS {
        let alt = format!("{}{}", host, path_part);
        if !urls.contains(&alt) {
            urls.push(alt);
        }
    }

    for url in urls {
        if let Ok(resp) = client
            .get(&url)
            .timeout(Duration::from_secs(7))
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            .send()
            .await
        {
            if resp.status().is_success() {
                if let Ok(html) = resp.text().await {
                    if html.len() > 2000 && !html.to_lowercase().contains("just a moment...") {
                        return html;
                    }
                }
            }
        }
    }
    String::new()
}

fn extract_link_candidates(html: &str) -> Vec<LinkCandidate> {
    let anchor_re = Regex::new(r#"(?is)<a[^>]+href="(https?://[^"]+)"[^>]*>(.*?)</a>"#).unwrap();
    let ep_re = Regex::new(r"(?i)\b(?:ep(?:isode)?)\s*[-:.#]?\s*(\d{1,3})\b").unwrap();
    let sxxexx_re = Regex::new(r"(?i)\bS\d{1,2}\s*E(\d{1,3})\b").unwrap();
    let archive_re = Regex::new(r"(?i)\b(?:pack|zip|rar|7z|tar|gz|iso)\b|\.(?:zip|rar|7z|tar|gz|iso)\b").unwrap();

    let mut seen = HashSet::new();
    let mut out = Vec::new();
    for cap in anchor_re.captures_iter(html) {
        let url = cap.get(1).map(|m| unescape_html(m.as_str())).unwrap_or_default();
        if url.is_empty() || !seen.insert(url.clone()) {
            continue;
        }
        let lu = url.to_lowercase();
        if lu.contains("/packs/") || lu.contains("/pack/") {
            continue;
        }
        let supported = lu.contains("hubdrive.")
            || lu.contains("hubcloud.")
            || lu.contains("hubcdn.")
            || lu.contains("pixeldrain.com")
            || lu.contains("r2.cloudflarestorage.com")
            || lu.contains("greenmotors.")
            || lu.contains("hblinks.");
        if !supported {
            continue;
        }
        let raw_label = strip_tags(cap.get(2).map(|m| m.as_str()).unwrap_or(""));
        if raw_label.is_empty() || archive_re.is_match(&raw_label) || archive_re.is_match(&lu) {
            continue;
        }
        let ll = raw_label.to_lowercase();
        let (quality, rank) = if ll.contains("2160") || ll.contains("4k") || ll.contains("uhd") {
            ("4K 2160p".to_string(), 400)
        } else if ll.contains("1080") {
            ("1080p".to_string(), 300)
        } else if ll.contains("720") {
            ("720p".to_string(), 200)
        } else if ll.contains("480") {
            ("480p".to_string(), 100)
        } else {
            ("1080p".to_string(), 250)
        };
        let ep_num = sxxexx_re
            .captures(&raw_label)
            .and_then(|c| c.get(1))
            .and_then(|m| m.as_str().parse::<i32>().ok())
            .or_else(|| {
                ep_re
                    .captures(&raw_label)
                    .and_then(|c| c.get(1))
                    .and_then(|m| m.as_str().parse::<i32>().ok())
            })
            .unwrap_or(0);

        out.push(LinkCandidate {
            label: raw_label,
            quality,
            quality_rank: rank,
            url,
            episode_number: ep_num,
        });
    }
    out
}

fn is_blocked_non_video(url: &str) -> bool {
    let lu = url.to_lowercase();
    let path = lu.split('?').next().unwrap_or("");
    path.ends_with(".html")
        || path.ends_with(".htm")
        || path.ends_with(".php")
        || path.ends_with(".css")
        || path.ends_with(".js")
        || path.ends_with(".zip")
        || path.ends_with(".rar")
        || path.ends_with(".7z")
        || path.ends_with(".jpg")
        || path.ends_with(".png")
        || lu.contains("bootstrap")
        || lu.contains("jquery")
        || lu.contains("greenmotors")
        || lu.contains("t.me/")
        || lu.contains("telegram")
}

fn mirror_speed_score(url: &str) -> i32 {
    let lu = url.to_lowercase();
    if lu.contains(".m3u8") {
        110
    } else if lu.contains("fsl-lover") || lu.contains("fsl.gigabytes") || lu.contains("fsl.") {
        100
    } else if lu.contains("10gbps") || lu.contains("workers.dev/") {
        95
    } else if lu.contains("pixeldrain.com/api/file/") || lu.contains("pixeldrain.dev/api/file/") {
        90
    } else if lu.contains("hubcdn.") {
        80
    } else if lu.contains("r2.cloudflarestorage.com") {
        65
    } else {
        50
    }
}

fn extract_playable_from_html(html: &str) -> Vec<String> {
    let href_re = Regex::new(r#"(?i)href="(https?://[^"]+)""#).unwrap();
    let mut seen = HashSet::new();
    let mut urls = Vec::new();
    for cap in href_re.captures_iter(html) {
        let u = unescape_html(cap.get(1).map(|m| m.as_str()).unwrap_or(""));
        if u.is_empty() || is_blocked_non_video(&u) {
            continue;
        }
        let lu = u.to_lowercase();
        let path = lu.split('?').next().unwrap_or("");
        if lu.contains("r2.cloudflarestorage.com")
            || lu.contains("pixeldrain.com/api/file/")
            || lu.contains("pixeldrain.dev/api/file/")
            || lu.contains("fsl-lover")
            || lu.contains("fsl.gigabytes")
            || lu.contains("fsl.")
            || lu.contains("10gbps")
            || lu.contains("workers.dev/")
            || path.ends_with(".mp4")
            || path.ends_with(".mkv")
            || path.ends_with(".m3u8")
            || path.ends_with(".webm")
        {
            if seen.insert(u.clone()) {
                urls.push(u);
            }
        }
    }
    urls.sort_by(|a, b| mirror_speed_score(b).cmp(&mirror_speed_score(a)));
    urls
}

async fn http_get_text(client: &Client, url: &str, referer: &str) -> String {
    let mut req = client
        .get(url)
        .timeout(Duration::from_secs(6))
        .header("User-Agent", UA)
        .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
    if !referer.is_empty() {
        req = req.header("Referer", referer);
    }
    match req.send().await {
        Ok(resp) if resp.status().is_success() => resp.text().await.unwrap_or_default(),
        _ => String::new(),
    }
}

async fn resolve_hubdrive_or_hubcloud(client: &Client, start_url: &str) -> Vec<String> {
    let lower = start_url.to_lowercase();
    if lower.contains("r2.cloudflarestorage.com")
        || lower.ends_with(".mp4")
        || lower.ends_with(".mkv")
        || lower.ends_with(".m3u8")
    {
        return vec![start_url.to_string()];
    }

    let mut hubcloud_url = start_url.to_string();
    if lower.contains("hubdrive.") {
        let hd_html = http_get_text(client, start_url, &format!("{}/", HOSTS[0])).await;
        let direct = extract_playable_from_html(&hd_html);
        if !direct.is_empty() {
            return direct;
        }
        let hc_re = Regex::new(r#"(?i)href="(https?://[^"]*hubcloud\.[^"]+)""#).unwrap();
        if let Some(u) = hc_re
            .captures(&hd_html)
            .and_then(|c| c.get(1))
            .map(|m| unescape_html(m.as_str()))
        {
            hubcloud_url = u;
        } else {
            return Vec::new();
        }
    }

    let hc_html = http_get_text(client, &hubcloud_url, "https://hubdrive.blog/").await;
    if hc_html.is_empty() {
        return Vec::new();
    }
    let title_re = Regex::new(r"(?is)<title[^>]*>(.*?)</title>").unwrap();
    if let Some(t) = title_re.captures(&hc_html).and_then(|c| c.get(1)).map(|m| m.as_str().to_lowercase()) {
        if t.contains(".zip") || t.contains(".rar") || t.contains(".7z") {
            return Vec::new();
        }
    }
    let direct_hc = extract_playable_from_html(&hc_html);
    if !direct_hc.is_empty() {
        return direct_hc;
    }

    // Fixed regex with trailing [^"']* so ?host=hubcloud&id=...&token=... ALWAYS matches!
    let step2_re = Regex::new(
        r#"(?i)(?:href|url)\s*[:=]\s*["'](https?://[^"']*(?:gamerxyt\.com|hubcloud\.php|hubcloud\.[^"']*/box/[^"']*\?t=)[^"']*)["']"#,
    )
    .unwrap();
    let Some(step2_url) = step2_re
        .captures(&hc_html)
        .and_then(|c| c.get(1))
        .map(|m| unescape_html(m.as_str()))
    else {
        return Vec::new();
    };

    let step2_html = http_get_text(client, &step2_url, &hubcloud_url).await;
    let direct_s2 = extract_playable_from_html(&step2_html);
    if !direct_s2.is_empty() {
        return direct_s2;
    }

    let step3_re = Regex::new(r#"(?i)(?:href|url)\s*[:=]\s*["'](https?://[^"']*(?:gamerxyt\.com|hubcloud\.php)[^"']*)["']"#).unwrap();
    if let Some(step3_url) = step3_re
        .captures(&step2_html)
        .and_then(|c| c.get(1))
        .map(|m| unescape_html(m.as_str()))
    {
        let step3_html = http_get_text(client, &step3_url, &step2_url).await;
        return extract_playable_from_html(&step3_html);
    }

    Vec::new()
}

pub async fn resolve_direct_video_urls(client: &Client, candidate_url: &str) -> Vec<String> {
    let mut current_url = candidate_url.to_string();
    if current_url.to_lowercase().contains("greenmotors.") {
        let gm_html = http_get_text(client, &current_url, &format!("{}/", HOSTS[0])).await;
        let decoded = decode_greenmotors_target(&gm_html);
        if decoded.starts_with("http") {
            current_url = decoded;
        } else {
            return Vec::new();
        }
    }

    if current_url.to_lowercase().contains("hblinks.") {
        let hb_html = http_get_text(client, &current_url, "https://greenmotors.cc/").await;
        let direct_hb = extract_playable_from_html(&hb_html);
        if !direct_hb.is_empty() {
            return direct_hb;
        }
        let inner_re = Regex::new(r#"(?i)href="(https?://[^"]*(?:hubcloud\.|hubdrive\.|hubcdn\.)[^"]+)""#).unwrap();
        let mut seen = HashSet::new();
        let mut inner_links: Vec<String> = inner_re
            .captures_iter(&hb_html)
            .filter_map(|c| c.get(1).map(|m| unescape_html(m.as_str())))
            .filter(|u| {
                let lu = u.to_lowercase();
                !lu.contains("/packs/") && !lu.contains("/pack/") && seen.insert(u.clone())
            })
            .collect();
        inner_links.sort_by_key(|u| {
            let lu = u.to_lowercase();
            if lu.contains("hubcloud.") {
                0
            } else if lu.contains("hubcdn.") {
                1
            } else {
                2
            }
        });
        inner_links.truncate(4);

        let futs = inner_links
            .iter()
            .map(|u| resolve_hubdrive_or_hubcloud(client, u));
        let results = join_all(futs).await;
        let mut merged_seen = HashSet::new();
        let mut merged = Vec::new();
        for list in results {
            for u in list {
                if merged_seen.insert(u.clone()) {
                    merged.push(u);
                }
            }
        }
        merged.sort_by(|a, b| mirror_speed_score(b).cmp(&mirror_speed_score(a)));
        return merged;
    }

    resolve_hubdrive_or_hubcloud(client, &current_url).await
}

pub async fn get_detail(client: &Client, item: &MediaItem) -> MediaDetail {
    let html = fetch_detail_html(client, &item.detail_path).await;
    if html.is_empty() {
        return MediaDetail {
            item: item.clone(),
            synopsis: item.description.clone(),
            ..Default::default()
        };
    }

    let imdb_re = Regex::new(r"(?i)IMDb\s*Rating\s*:?\s*</?[^>]*>\s*([0-9]\.[0-9])").unwrap();
    let rating = imdb_re
        .captures(&html)
        .and_then(|c| c.get(1))
        .map(|m| m.as_str().to_string())
        .unwrap_or_default();

    let syn_re = Regex::new(r"(?is)(?:STORYLINE|Synopsis|Description)\s*:?\s*</[^>]+>\s*<p[^>]*>(.*?)</p>").unwrap();
    let synopsis = syn_re
        .captures(&html)
        .and_then(|c| c.get(1))
        .map(|m| strip_tags(m.as_str()))
        .filter(|s| s.len() >= 20)
        .unwrap_or_else(|| item.description.clone());

    let candidates = extract_link_candidates(&html);
    let mut ep_nums: Vec<i32> = candidates
        .iter()
        .filter(|c| c.episode_number > 0)
        .map(|c| c.episode_number)
        .collect();
    ep_nums.sort_unstable();
    ep_nums.dedup();

    let season_re = Regex::new(r"(?i)(?:Season\s*(\d{1,2})|\bS(\d{1,2})\b)").unwrap();
    let season_num = season_re
        .captures(&item.title)
        .and_then(|c| c.get(1).or_else(|| c.get(2)))
        .and_then(|m| m.as_str().parse::<i32>().ok())
        .unwrap_or(1);

    let seasons = if !item.media_type.eq_ignore_ascii_case("MOVIE") && !ep_nums.is_empty() {
        vec![SeasonInfo {
            season_number: season_num,
            title: format!("Season {}", season_num),
            episodes: ep_nums
                .into_iter()
                .map(|ep| EpisodeInfo {
                    season: season_num,
                    episode: ep,
                    title: format!("Episode {}", ep),
                })
                .collect(),
        }]
    } else {
        Vec::new()
    };

    let mut out_item = item.clone();
    if out_item.rating.is_empty() {
        out_item.rating = rating;
    }
    if out_item.description.is_empty() {
        out_item.description = synopsis.clone();
    }

    MediaDetail {
        item: out_item,
        synopsis,
        seasons,
        ..Default::default()
    }
}

pub async fn get_streams(client: &Client, item: &MediaItem, _se: i32, ep: i32) -> StreamsResult {
    let html = fetch_detail_html(client, &item.detail_path).await;
    if html.is_empty() {
        return StreamsResult::default();
    }

    let all_candidates = extract_link_candidates(&html);
    if all_candidates.is_empty() {
        return StreamsResult::default();
    }

    let is_movie = item.media_type.eq_ignore_ascii_case("MOVIE") && ep <= 0;
    let target: Vec<LinkCandidate> = if !is_movie && ep > 0 {
        let matched: Vec<LinkCandidate> = all_candidates
            .iter()
            .filter(|c| c.episode_number == ep)
            .cloned()
            .collect();
        if !matched.is_empty() {
            matched
        } else if all_candidates.iter().all(|c| c.episode_number == 0) && ep == 1 {
            all_candidates
        } else {
            Vec::new()
        }
    } else {
        let zero: Vec<LinkCandidate> = all_candidates
            .iter()
            .filter(|c| c.episode_number == 0)
            .cloned()
            .collect();
        if zero.is_empty() {
            all_candidates
        } else {
            zero
        }
    };

    let mut sorted = target;
    sorted.sort_by(|a, b| b.quality_rank.cmp(&a.quality_rank));
    sorted.truncate(4);

    let futs = sorted
        .iter()
        .map(|cand| async move { (cand.clone(), resolve_direct_video_urls(client, &cand.url).await) });
    let resolved = join_all(futs).await;

    let mut seen_urls = HashSet::new();
    let mut streams = Vec::new();
    for (cand, urls) in resolved {
        for (idx, video_url) in urls.into_iter().take(4).enumerate() {
            if !seen_urls.insert(video_url.clone()) {
                continue;
            }
            let decoded_lower = urlencoding::decode(&video_url)
                .unwrap_or_else(|_| video_url.clone().into())
                .to_lowercase();
            let quality = if decoded_lower.contains("2160p") || decoded_lower.contains(".4k.") {
                "4K 2160p".to_string()
            } else if decoded_lower.contains("1080p") {
                "1080p".to_string()
            } else if decoded_lower.contains("720p") {
                "720p".to_string()
            } else if decoded_lower.contains("480p") {
                "480p".to_string()
            } else {
                cand.quality.clone()
            };
            let format = if decoded_lower.contains(".m3u8") {
                "HLS"
            } else if decoded_lower.contains(".mkv") {
                "MKV"
            } else {
                "MP4"
            }
            .to_string();
            let mut headers = HashMap::new();
            headers.insert("User-Agent".to_string(), UA.to_string());
            streams.push(StreamOption {
                id: format!("hd4u_{}_{}", quality, idx),
                label: format!("{} • HDHub4u", quality),
                quality,
                url: video_url,
                format,
                headers,
            });
        }
    }

    StreamsResult {
        streams,
        captions: Vec::new(),
    }
}
