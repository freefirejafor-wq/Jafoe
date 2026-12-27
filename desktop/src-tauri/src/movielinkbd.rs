use crate::models::{
    CaptionTrack, EpisodeInfo, HomeFeed, HomeSection, MediaDetail, MediaItem, SeasonInfo,
    StreamOption, StreamsResult,
};
use regex::Regex;
use reqwest::Client;
use serde_json::Value;
use std::collections::{BTreeMap, HashMap, HashSet};

const HOSTS: &[&str] = &["https://movielinkbd.tv", "https://wth3zq.movielinkbd.at"];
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

async fn fetch_html(client: &Client, path_or_url: &str, referer: Option<&str>) -> Result<(String, String), String> {
    if path_or_url.starts_with("http") {
        let mut req = client.get(path_or_url).header("User-Agent", UA);
        if let Some(r) = referer {
            req = req.header("Referer", r);
        }
        let resp = req.send().await.map_err(|e| e.to_string())?;
        let final_url = resp.url().clone();
        let base = format!("{}://{}", final_url.scheme(), final_url.host_str().unwrap_or("movielinkbd.tv"));
        let body = resp.text().await.map_err(|e| e.to_string())?;
        return Ok((body, base));
    }
    let clean_path = if path_or_url.starts_with('/') {
        path_or_url.to_string()
    } else {
        format!("/{path_or_url}")
    };
    for host in HOSTS {
        if let Ok(resp) = client
            .get(format!("{host}{clean_path}"))
            .header("User-Agent", UA)
            .header("Referer", format!("{host}/"))
            .send()
            .await
        {
            if resp.status().is_success() {
                let final_url = resp.url().clone();
                let base = format!("{}://{}", final_url.scheme(), final_url.host_str().unwrap_or("movielinkbd.tv"));
                if let Ok(body) = resp.text().await {
                    if !body.is_empty() {
                        return Ok((body, base));
                    }
                }
            }
        }
    }
    Err("MovieLinkBD hosts unreachable".into())
}

fn parse_cards(html: &str, base_host: &str, max_items: usize) -> Vec<MediaItem> {
    let card_re = Regex::new(r#"(?i)<div\s+class="movie-card"[^>]*>"#).unwrap();
    let href_re = Regex::new(r#"(?i)href=["']([^"']+)["']"#).unwrap();
    let dsrc_re = Regex::new(r#"(?i)data-src=["']([^"']+)["']"#).unwrap();
    let src_re = Regex::new(r#"(?i)<img[^>]*\bsrc=["'](https?://[^"']+)["']"#).unwrap();
    let title_re = Regex::new(r#"(?i)<img[^>]*\b(?:title|alt)=["']([^"']+)["']"#).unwrap();
    let qual_re = Regex::new(r#"(?is)<span\s+class="quality"[^>]*>(.*?)</span>"#).unwrap();
    let year_re = Regex::new(r"\((\d{4})\)").unwrap();
    let tag_re = Regex::new(r"<[^>]+>").unwrap();

    let matches: Vec<_> = card_re.find_iter(html).collect();
    let mut items = Vec::new();
    let mut seen = HashSet::new();

    for (i, m) in matches.iter().enumerate() {
        if items.len() >= max_items {
            break;
        }
        let start = m.start();
        let next_start = matches.get(i + 1).map(|n| n.start()).unwrap_or(html.len());
        let mut end = next_start.min(start + 2400).min(html.len());
        while end < html.len() && !html.is_char_boundary(end) {
            end += 1;
        }
        let chunk = &html[start..end];
        if m.as_str().contains(r#"data-18="1""#) {
            continue;
        }
        let href = match href_re.captures(chunk).and_then(|c| c.get(1)) {
            Some(h) => h.as_str().trim().to_string(),
            None => continue,
        };
        if !href.contains("/movie/") && !href.contains("/series/") && !href.contains("/anime/") && !href.contains("/drama/") {
            continue;
        }
        let title = match title_re.captures(chunk).and_then(|c| c.get(1)) {
            Some(t) => unescape_html(t.as_str()),
            None => continue,
        };
        if title.is_empty() {
            continue;
        }
        let slug = href.split('/').last().unwrap_or(&title).split('?').next().unwrap_or(&title).to_string();
        if !seen.insert(slug.to_lowercase()) {
            continue;
        }
        let raw_poster = dsrc_re
            .captures(chunk)
            .and_then(|c| c.get(1))
            .or_else(|| src_re.captures(chunk).and_then(|c| c.get(1)))
            .map(|x| x.as_str().trim())
            .unwrap_or("");
        let poster_url = if raw_poster.starts_with("http") {
            raw_poster.to_string()
        } else if raw_poster.starts_with('/') {
            format!("{base_host}{raw_poster}")
        } else {
            String::new()
        };
        let quality = qual_re
            .captures(chunk)
            .and_then(|c| c.get(1))
            .map(|x| unescape_html(&tag_re.replace_all(x.as_str(), " ")))
            .unwrap_or_default();
        let year = year_re.captures(&title).and_then(|c| c.get(1)).map(|x| x.as_str().to_string()).unwrap_or_default();
        let media_type = if href.contains("/anime/") {
            "ANIME"
        } else if href.contains("/drama/") {
            "DRAMA"
        } else if href.contains("/series/") {
            "SERIES"
        } else {
            "MOVIE"
        }
        .to_string();

        items.push(MediaItem {
            id: slug,
            title,
            poster_url: poster_url.clone(),
            backdrop_url: poster_url,
            media_type,
            rating: String::new(),
            year,
            country: String::new(),
            genres: Vec::new(),
            description: String::new(),
            source: "movielinkbd".to_string(),
            detail_path: href,
            quality_badge: quality,
            language_badge: String::new(),
            view_count_text: String::new(),
            duration_text: String::new(),
            rank: None,
            update_badge: String::new(),
            accent_color_hex: String::new(),
        });
    }
    items
}

pub async fn fetch_home(client: &Client) -> HomeFeed {
    let (html, base) = match fetch_html(client, "/", None).await {
        Ok(res) => res,
        Err(_) => return HomeFeed::default(),
    };
    let rail_re = Regex::new(r#"(?is)<h[23]\s+class="mlbd-rail-title"[^>]*>(.*?)</h[23]>"#).unwrap();
    let tag_re = Regex::new(r"<[^>]+>").unwrap();
    let non_alnum_prefix = Regex::new(r"^[^\p{L}\p{N}]+").unwrap();

    let headings: Vec<_> = rail_re.captures_iter(&html).collect();
    let mut sections = Vec::new();
    let mut trending = Vec::new();

    for (i, cap) in headings.iter().enumerate() {
        let full = cap.get(0).unwrap();
        let raw_title = cap.get(1).map(|m| m.as_str()).unwrap_or("");
        let stripped = unescape_html(&tag_re.replace_all(raw_title, " "));
        let clean_title = non_alnum_prefix.replace(&stripped, "").trim().to_string();
        let lower = clean_title.to_lowercase();
        if clean_title.is_empty() || lower.contains("faq") || lower.contains("genre") || lower.contains("language") || lower.contains("collection") {
            continue;
        }
        let start = full.end();
        let end = headings.get(i + 1).map(|c| c.get(0).unwrap().start()).unwrap_or(html.len());
        let cards = parse_cards(&html[start..end], &base, 24);
        if cards.is_empty() {
            continue;
        }
        if lower.contains("top 10") || lower.contains("new") || lower.contains("movies") {
            trending.extend(cards.iter().cloned());
        }
        sections.push(HomeSection {
            id: format!("mlbd_{i}"),
            title: clean_title,
            items: cards,
            category_path: String::new(),
            is_ranked: lower.contains("top 10"),
        });
    }

    HomeFeed {
        banners: trending.iter().take(6).cloned().collect(),
        trending_items: trending,
        sections,
    }
}

pub async fn search(client: &Client, query: &str, page: i32) -> Vec<MediaItem> {
    let encoded = urlencoding::encode(query);
    let suffix = if page > 1 { format!("&page={page}") } else { String::new() };
    match fetch_html(client, &format!("/search?q={encoded}{suffix}"), None).await {
        Ok((html, base)) => parse_cards(&html, &base, 36),
        Err(_) => Vec::new(),
    }
}

fn extract_balanced_json(html: &str, marker: &str) -> Option<String> {
    let idx = html.find(marker)?;
    let start = html[idx + marker.len()..].find('{')? + idx + marker.len();
    let mut depth = 0i32;
    let mut in_str = false;
    let mut esc = false;
    for (offset, ch) in html[start..].char_indices() {
        if in_str {
            if esc {
                esc = false;
            } else if ch == '\\' {
                esc = true;
            } else if ch == '"' {
                in_str = false;
            }
        } else if ch == '"' {
            in_str = true;
        } else if ch == '{' {
            depth += 1;
        } else if ch == '}' {
            depth -= 1;
            if depth == 0 {
                return Some(html[start..=start + offset].to_string());
            }
        }
    }
    None
}

pub async fn fetch_anime_catalog(client: &Client, page: i32) -> Vec<MediaItem> {
    let path = if page > 1 {
        format!("/anime?page={page}")
    } else {
        "/anime".to_string()
    };
    match fetch_html(client, &path, None).await {
        Ok((html, base)) => parse_cards(&html, &base, 40),
        Err(_) => Vec::new(),
    }
}

async fn fetch_pd2_payload(client: &Client, item: &MediaItem) -> Option<(Value, String)> {
    let path = if item.detail_path.is_empty() {
        let prefix = match item.media_type.as_str() {
            "MOVIE" => "/movie/",
            "ANIME" => "/anime/",
            _ => "/series/",
        };
        format!("{prefix}{}", item.id)
    } else {
        item.detail_path.clone()
    };
    let (detail_html, base) = match fetch_html(client, &path, None).await {
        Ok(res) => res,
        Err(_) => {
            let slug = path.rsplit('/').next().unwrap_or(&item.id);
            let mut found = None;
            for alt in [format!("/anime/{slug}"), format!("/series/{slug}"), format!("/movie/{slug}")] {
                if alt != path {
                    if let Ok(res) = fetch_html(client, &alt, None).await {
                        found = Some(res);
                        break;
                    }
                }
            }
            found?
        }
    };
    let iframe_re = Regex::new(r#"(?i)<iframe[^>]*\bsrc=["']([^"']+)["']"#).unwrap();
    let iframe_raw = iframe_re.captures(&detail_html)?.get(1)?.as_str();
    let iframe_url = if iframe_raw.starts_with("http") {
        iframe_raw.to_string()
    } else if iframe_raw.starts_with('/') {
        format!("{base}{iframe_raw}")
    } else {
        format!("{base}/{iframe_raw}")
    };
    let (player_html, player_base) = fetch_html(client, &iframe_url, Some(&format!("{base}/"))).await.ok()?;
    let raw_json = extract_balanced_json(&player_html, "window.__PD2")?;
    let val = serde_json::from_str::<Value>(&raw_json).ok()?;
    Some((val, player_base))
}

pub async fn get_detail(client: &Client, item: &MediaItem) -> MediaDetail {
    let mut seasons_map: BTreeMap<i32, Vec<EpisodeInfo>> = BTreeMap::new();
    if let Some((pd2, _)) = fetch_pd2_payload(client, item).await {
        if let Some(ep_arr) = pd2.get("episodes").and_then(|x| x.as_array()) {
            for (idx, ep) in ep_arr.iter().enumerate() {
                let raw_se = ep.get("season").and_then(|x| x.as_i64()).unwrap_or(1) as i32;
                let raw_num = ep.get("number").and_then(|x| x.as_i64()).unwrap_or((idx + 1) as i64) as i32;
                if raw_se <= 0 && raw_num <= 0 {
                    continue;
                }
                let se = raw_se.max(1);
                let num = raw_num.max(1);
                let lbl = ep.get("label").and_then(|x| x.as_str()).unwrap_or("").to_string();
                seasons_map.entry(se).or_default().push(EpisodeInfo {
                    season: se,
                    episode: num,
                    title: if lbl.is_empty() { format!("Episode {num}") } else { lbl },
                });
            }
        }
    }
    let seasons = seasons_map
        .into_iter()
        .map(|(sn, mut eps)| {
            eps.sort_by_key(|e| e.episode);
            eps.dedup_by_key(|e| e.episode);
            SeasonInfo {
                season_number: sn,
                title: format!("Season {sn:02}"),
                episodes: eps,
            }
        })
        .collect();

    MediaDetail {
        item: item.clone(),
        synopsis: item.description.clone(),
        seasons,
        related: Vec::new(),
        comments: Vec::new(),
        total_comments_count: 0,
        cast: Vec::new(),
        trailer_url: String::new(),
        stills: Vec::new(),
    }
}

fn push_stream(
    streams: &mut Vec<StreamOption>,
    ref_header: &str,
    raw: &str,
    label: &str,
    q: &str,
) {
    let u = raw.trim();
    if !u.starts_with("http") {
        return;
    }
    let mut headers = HashMap::new();
    headers.insert("Referer".to_string(), ref_header.to_string());
    headers.insert("User-Agent".to_string(), UA.to_string());
    streams.push(StreamOption {
        id: format!("mlbd_{}", streams.len()),
        label: label.to_string(),
        quality: q.to_string(),
        url: u.to_string(),
        format: if u.contains(".m3u8") || u.contains("/m/") || label.contains("HLS") { "HLS" } else { "MP4" }.to_string(),
        headers,
    });
}

pub async fn get_streams(client: &Client, item: &MediaItem, se: i32, ep: i32) -> StreamsResult {
    let (pd2, player_base) = match fetch_pd2_payload(client, item).await {
        Some(v) => v,
        None => return StreamsResult::default(),
    };
    let mut streams = Vec::new();
    let mut captions = Vec::new();
    let ref_header = format!("{player_base}/");

    if let Some(ep_arr) = pd2.get("episodes").and_then(|x| x.as_array()) {
        let picked = ep_arr
            .iter()
            .find(|e| {
                e.get("season").and_then(|x| x.as_i64()).unwrap_or(1) as i32 == se
                    && e.get("number").and_then(|x| x.as_i64()).unwrap_or(1) as i32 == ep
            })
            .or_else(|| ep_arr.first());
        if let Some(ep_obj) = picked {
            if let Some(master) = ep_obj.get("master").and_then(|x| x.as_str()) {
                push_stream(&mut streams, &ref_header, master, "Server 2 • HLS Auto", "HD");
            }
            if let Some(mp4) = ep_obj.get("mp4").and_then(|x| x.as_str()) {
                push_stream(&mut streams, &ref_header, mp4, "Server 2 • MP4 Direct", "HD");
            }
            if let Some(subs) = ep_obj.get("subs").or_else(|| ep_obj.get("subtitles")).and_then(|x| x.as_array()) {
                for (idx, sub) in subs.iter().enumerate() {
                    if let Some(su) = sub.get("url").or_else(|| sub.get("src")).and_then(|x| x.as_str()) {
                        let full = if su.starts_with("http") {
                            su.to_string()
                        } else if su.starts_with("//") {
                            format!("https:{su}")
                        } else {
                            format!("{player_base}{su}")
                        };
                        let label = sub.get("label").and_then(|x| x.as_str()).unwrap_or("Subtitle").to_string();
                        let lang = sub.get("srclang").or_else(|| sub.get("lang")).and_then(|x| x.as_str()).unwrap_or("en").to_string();
                        captions.push(CaptionTrack { id: format!("mlbd_sub_{idx}"), language: lang, label, url: full });
                    }
                }
            }
        }
    }

    if streams.is_empty() {
        if let Some(master) = pd2.get("master").and_then(|x| x.as_str()) {
            push_stream(&mut streams, &ref_header, master, "Server 2 • HLS Auto", "HD");
        }
        if let Some(mp4) = pd2.get("mp4").and_then(|x| x.as_str()) {
            push_stream(&mut streams, &ref_header, mp4, "Server 2 • MP4 Direct", "HD");
        }
    }
    if captions.is_empty() {
        if let Some(subs) = pd2.get("subs").or_else(|| pd2.get("subtitles")).and_then(|x| x.as_array()) {
            for (idx, sub) in subs.iter().enumerate() {
                if let Some(su) = sub.get("url").or_else(|| sub.get("src")).and_then(|x| x.as_str()) {
                    let full = if su.starts_with("http") {
                        su.to_string()
                    } else if su.starts_with("//") {
                        format!("https:{su}")
                    } else {
                        format!("{player_base}{su}")
                    };
                    let label = sub.get("label").and_then(|x| x.as_str()).unwrap_or("Subtitle").to_string();
                    let lang = sub.get("srclang").or_else(|| sub.get("lang")).and_then(|x| x.as_str()).unwrap_or("en").to_string();
                    captions.push(CaptionTrack { id: format!("mlbd_msub_{idx}"), language: lang, label, url: full });
                }
            }
        }
    }

    StreamsResult { streams, captions }
}
