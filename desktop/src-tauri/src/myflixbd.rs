use crate::hdhub4u;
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

const BASE_URL: &str = "https://myflixbd.to";
const UA: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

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
    let ws = Regex::new(r"\s+").unwrap();
    ws.replace_all(&unescape_html(&re.replace_all(raw, " ")), " ")
        .trim()
        .to_string()
}

fn clean_title(raw: &str) -> String {
    let re = Regex::new(
        r"(?i)\s*(?:WEB-DL|WEBRip|BluRay|HDRip|4K|2160p|1080p|720p|480p|x264|x265|HEVC|Dual\s*Audio|Hindi|Bengali|Bangla|English|\[[^\]]*]).*$",
    )
    .unwrap();
    let cleaned = re.replace(raw, "").trim().to_string();
    let trimmed = cleaned.trim_matches(|c: char| c == ' ' || c == '-' || c == '|' || c == ':');
    if trimmed.len() >= 2 {
        trimmed.to_string()
    } else {
        raw.trim().to_string()
    }
}

fn parse_wp_posts(val: &Value) -> Vec<MediaItem> {
    let Some(arr) = val.as_array() else {
        return Vec::new();
    };
    let year_re = Regex::new(r"\b(19\d{2}|20\d{2})\b").unwrap();
    let season_re = Regex::new(r"(?i)\b(?:season|s)\s*\d{1,2}\b").unwrap();
    let img_re = Regex::new(r#"(?i)<img[^>]+src="(https?://[^"]+)""#).unwrap();
    let mut out = Vec::with_capacity(arr.len());

    for post in arr {
        let id_num = post.get("id").and_then(|x| x.as_i64()).unwrap_or(0);
        let raw_title = strip_tags(
            post.pointer("/title/rendered")
                .and_then(|x| x.as_str())
                .unwrap_or(""),
        );
        let link = post
            .get("link")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if raw_title.is_empty() || link.is_empty() {
            continue;
        }
        let content_html = post
            .pointer("/content/rendered")
            .and_then(|x| x.as_str())
            .unwrap_or("");
        let poster = post
            .pointer("/_embedded/wp:featuredmedia/0/source_url")
            .and_then(|x| x.as_str())
            .map(|s| s.trim().to_string())
            .filter(|s| s.starts_with("http"))
            .or_else(|| {
                img_re
                    .captures(content_html)
                    .and_then(|c| c.get(1))
                    .map(|m| unescape_html(m.as_str()))
            })
            .unwrap_or_default();
        if poster.is_empty() {
            continue;
        }

        let lower = raw_title.to_lowercase();
        let media_type = if season_re.is_match(&raw_title) || lower.contains("series") || lower.contains("episode") {
            "SERIES"
        } else {
            "MOVIE"
        }
        .to_string();
        let year = year_re
            .captures(&raw_title)
            .and_then(|c| c.get(1))
            .map(|m| m.as_str().to_string())
            .unwrap_or_default();
        let lang = if lower.contains("bangla") || lower.contains("bengali") {
            "Bangla".to_string()
        } else if lower.contains("dual") {
            "Dual Audio".to_string()
        } else if lower.contains("hindi") {
            "Hindi".to_string()
        } else {
            String::new()
        };

        out.push(MediaItem {
            id: format!("mfbd_{}", id_num),
            title: clean_title(&raw_title),
            poster_url: poster.clone(),
            backdrop_url: poster,
            media_type,
            rating: String::new(),
            year,
            country: String::new(),
            genres: Vec::new(),
            description: String::new(),
            source: "myflixbd".to_string(),
            detail_path: link,
            quality_badge: if lower.contains("4k") || lower.contains("2160") {
                "4K".to_string()
            } else {
                "HD".to_string()
            },
            language_badge: lang,
            view_count_text: String::new(),
            duration_text: String::new(),
            rank: None,
            update_badge: String::new(),
            accent_color_hex: String::new(),
        });
    }
    out
}

async fn wp_query(client: &Client, query: &str, page: i32, per_page: i32) -> Vec<MediaItem> {
    let p_str = page.max(1).to_string();
    let pp_str = per_page.clamp(6, 24).to_string();
    let mut qp = vec![
        ("page", p_str.as_str()),
        ("per_page", pp_str.as_str()),
        ("_embed", "1"),
    ];
    if !query.trim().is_empty() {
        qp.push(("search", query.trim()));
    }
    let Ok(resp) = client
        .get(format!("{}/wp-json/wp/v2/posts", BASE_URL))
        .timeout(Duration::from_secs(7))
        .query(&qp)
        .header("User-Agent", UA)
        .header("Accept", "application/json")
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
    parse_wp_posts(&val)
}

pub async fn fetch_home(client: &Client) -> HomeFeed {
    let latest = wp_query(client, "", 1, 20).await;
    let mut sections = Vec::new();
    if !latest.is_empty() {
        sections.push(HomeSection {
            id: "mfbd_latest".to_string(),
            title: "MyFlixBD Latest Releases".to_string(),
            items: latest.clone(),
            category_path: "bangla".to_string(),
            is_ranked: false,
        });
    }
    HomeFeed {
        banners: latest.iter().take(3).cloned().collect(),
        trending_items: latest,
        sections,
    }
}

pub async fn search(client: &Client, query: &str, page: i32) -> Vec<MediaItem> {
    if query.trim().len() < 2 {
        return Vec::new();
    }
    wp_query(client, query, page, 20).await
}

async fn fetch_page_html(client: &Client, url: &str) -> String {
    if url.trim().is_empty() {
        return String::new();
    }
    match client
        .get(url)
        .timeout(Duration::from_secs(8))
        .header("User-Agent", UA)
        .header("Referer", format!("{}/", BASE_URL))
        .send()
        .await
    {
        Ok(resp) if resp.status().is_success() => resp.text().await.unwrap_or_default(),
        _ => String::new(),
    }
}

pub async fn get_detail(client: &Client, item: &MediaItem) -> MediaDetail {
    let html = fetch_page_html(client, &item.detail_path).await;
    if html.is_empty() {
        return MediaDetail {
            item: item.clone(),
            synopsis: item.description.clone(),
            ..Default::default()
        };
    }

    let ep_re = Regex::new(r"(?i)\b(?:episode|ep)\s*[-:.#]?\s*(\d{1,3})\b").unwrap();
    let mut eps: Vec<i32> = ep_re
        .captures_iter(&html)
        .filter_map(|c| c.get(1).and_then(|m| m.as_str().parse::<i32>().ok()))
        .filter(|&n| (1..=120).contains(&n))
        .collect();
    eps.sort_unstable();
    eps.dedup();

    let season_re = Regex::new(r"(?i)\b(?:season|s)\s*(\d{1,2})\b").unwrap();
    let season_num = season_re
        .captures(&item.title)
        .and_then(|c| c.get(1))
        .and_then(|m| m.as_str().parse::<i32>().ok())
        .unwrap_or(1);

    let seasons = if !item.media_type.eq_ignore_ascii_case("MOVIE") && !eps.is_empty() {
        vec![SeasonInfo {
            season_number: season_num,
            title: format!("Season {}", season_num),
            episodes: eps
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

    MediaDetail {
        item: item.clone(),
        synopsis: item.description.clone(),
        seasons,
        ..Default::default()
    }
}

pub async fn get_streams(client: &Client, item: &MediaItem, se: i32, ep: i32) -> StreamsResult {
    let html = fetch_page_html(client, &item.detail_path).await;
    if html.is_empty() {
        return StreamsResult::default();
    }

    let mut streams = Vec::new();
    let mut seen = HashSet::new();

    // 1. Direct m3u8 / mp4 links embedded in page or player iframe
    let direct_re = Regex::new(r#"(?i)(https?://[^"'\s<>]+\.(?:m3u8|mp4)(?:\?[^"'\s<>]*)?)"#).unwrap();
    for (idx, cap) in direct_re.captures_iter(&html).enumerate() {
        let u = unescape_html(cap.get(1).map(|m| m.as_str()).unwrap_or(""));
        if u.is_empty() || !seen.insert(u.clone()) {
            continue;
        }
        let fmt = if u.to_lowercase().contains(".m3u8") { "HLS" } else { "MP4" };
        let mut headers = HashMap::new();
        headers.insert("User-Agent".to_string(), UA.to_string());
        headers.insert("Referer".to_string(), item.detail_path.clone());
        streams.push(StreamOption {
            id: format!("mfbd_dir_{}", idx),
            label: format!("HD • MyFlixBD ({})", fmt),
            quality: "1080p".to_string(),
            url: u,
            format: fmt.to_string(),
            headers,
        });
    }

    // 2. Follow iframe player URL (with s/ep rewrite for series)
    let iframe_re = Regex::new(r#"(?i)<iframe[^>]+src="(https?://[^"]+)""#).unwrap();
    let sep_re = Regex::new(r"(?i)/s\d+/ep\d+").unwrap();
    for cap in iframe_re.captures_iter(&html).take(2) {
        let mut iframe_url = unescape_html(cap.get(1).map(|m| m.as_str()).unwrap_or(""));
        if iframe_url.is_empty() || iframe_url.contains("youtube") || iframe_url.contains("facebook") {
            continue;
        }
        if !item.media_type.eq_ignore_ascii_case("MOVIE") && ep > 0 && sep_re.is_match(&iframe_url) {
            let repl = format!("/s{}/ep{}", se.max(1), ep);
            iframe_url = sep_re.replace(&iframe_url, repl.as_str()).to_string();
        }
        let iframe_html = fetch_page_html(client, &iframe_url).await;
        for (idx, m) in direct_re.captures_iter(&iframe_html).enumerate() {
            let u = unescape_html(m.get(1).map(|x| x.as_str()).unwrap_or(""));
            if u.is_empty() || !seen.insert(u.clone()) {
                continue;
            }
            let fmt = if u.to_lowercase().contains(".m3u8") { "HLS" } else { "MP4" };
            let mut headers = HashMap::new();
            headers.insert("User-Agent".to_string(), UA.to_string());
            headers.insert("Referer".to_string(), iframe_url.clone());
            streams.push(StreamOption {
                id: format!("mfbd_hls_{}", idx),
                label: "Auto HD • MyFlixBD".to_string(),
                quality: "1080p".to_string(),
                url: u,
                format: fmt.to_string(),
                headers,
            });
        }
    }

    // 3. Also unwrap HubCloud / HubDrive / GreenMotors mirrors via hdhub4u resolver when HLS isn't present
    if streams.is_empty() {
        let mirror_re = Regex::new(r#"(?i)href="(https?://[^"]*(?:hubcloud\.|hubdrive\.|hblinks\.|greenmotors\.)[^"]+)""#).unwrap();
        let mut mirrors: Vec<String> = mirror_re
            .captures_iter(&html)
            .filter_map(|c| c.get(1).map(|m| unescape_html(m.as_str())))
            .collect();
        mirrors.sort();
        mirrors.dedup();
        mirrors.truncate(3);

        let futs = mirrors
            .iter()
            .map(|m| hdhub4u::resolve_direct_video_urls(client, m));
        for list in join_all(futs).await {
            for (idx, u) in list.into_iter().take(3).enumerate() {
                if !seen.insert(u.clone()) {
                    continue;
                }
                let fmt = if u.to_lowercase().contains(".mkv") { "MKV" } else { "MP4" };
                let mut headers = HashMap::new();
                headers.insert("User-Agent".to_string(), UA.to_string());
                streams.push(StreamOption {
                    id: format!("mfbd_hc_{}", idx),
                    label: "1080p • MyFlixBD Mirror".to_string(),
                    quality: "1080p".to_string(),
                    url: u,
                    format: fmt.to_string(),
                    headers,
                });
            }
        }
    }

    StreamsResult {
        streams,
        captions: Vec::new(),
    }
}
