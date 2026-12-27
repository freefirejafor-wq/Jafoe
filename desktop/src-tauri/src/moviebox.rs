use crate::models::{
    CaptionTrack, CastMember, CommentItem, EpisodeInfo, HomeFeed, HomeSection, MediaDetail,
    MediaItem, PlatformMonthlyResult, SeasonInfo, StreamOption, StreamsResult,
};
use reqwest::header::{HeaderName, HeaderValue};
use reqwest::Client;
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::sync::{Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};

const DEFAULT_HOSTS: &[&str] = &[
    "https://movieboxhd.net",
    "https://moviebox01.com",
    "https://themoviebox.xyz",
    "https://h5-api.aoneroom.com",
    "https://movie-box.co",
];

const STREAM_REFERER: &str = "https://movieboxhd.net/";

static HOT_PATCH_HOSTS: OnceLock<Mutex<Vec<String>>> = OnceLock::new();
static HOT_PATCH_HEADERS: OnceLock<Mutex<Vec<(String, Vec<u8>)>>> = OnceLock::new();

fn effective_hosts() -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    if let Some(m) = HOT_PATCH_HOSTS.get() {
        if let Ok(guard) = m.lock() {
            for h in guard.iter() {
                if h.starts_with("https://") && !out.contains(h) {
                    out.push(h.clone());
                }
            }
        }
    }
    for &h in DEFAULT_HOSTS {
        let hs = h.to_string();
        if !out.contains(&hs) {
            out.push(hs);
        }
    }
    out
}

fn effective_h5_sec_headers() -> Vec<(String, Vec<u8>)> {
    if let Some(m) = HOT_PATCH_HEADERS.get() {
        if let Ok(guard) = m.lock() {
            if !guard.is_empty() {
                return guard.clone();
            }
        }
    }
    // Raw ISO-8859-1 bytes (0xA0 = NBSP) required by MovieBox /subject/play for full episodes (prevents 15m preview cap)
    vec![
        ("x-fetc-url".to_string(), b"h5sec\xA0".to_vec()),
        ("x-fetch-thief".to_string(), b"everyday\xA0".to_vec()),
    ]
}

fn encode_latin1_header_bytes(val: &str) -> Vec<u8> {
    val.chars()
        .map(|c| {
            let code = c as u32;
            if code <= 0xFF { code as u8 } else { b' ' }
        })
        .collect()
}

pub fn apply_hot_patch(hosts: Vec<String>, h5_sec: &str, thief: &str) {
    if !hosts.is_empty() {
        let m = HOT_PATCH_HOSTS.get_or_init(|| Mutex::new(Vec::new()));
        if let Ok(mut guard) = m.lock() {
            *guard = hosts;
        }
    }
    if !h5_sec.is_empty() || !thief.is_empty() {
        let mut next = effective_h5_sec_headers();
        if !h5_sec.is_empty() {
            next.retain(|(k, _)| !k.eq_ignore_ascii_case("x-fetc-url"));
            next.push(("x-fetc-url".to_string(), encode_latin1_header_bytes(h5_sec)));
        }
        if !thief.is_empty() {
            next.retain(|(k, _)| !k.eq_ignore_ascii_case("x-fetch-thief"));
            next.push(("x-fetch-thief".to_string(), encode_latin1_header_bytes(thief)));
        }
        let m = HOT_PATCH_HEADERS.get_or_init(|| Mutex::new(Vec::new()));
        if let Ok(mut guard) = m.lock() {
            *guard = next;
        }
    }
}

fn is_trap_stream_url(url: &str) -> bool {
    let lower = url.to_lowercase();
    lower.contains("1000010539604545")
        || lower.contains("/forbidden")
        || lower.contains("decoy")
        || lower.contains("fake_video")
}

static PROBED_SEASONS_CACHE: OnceLock<Mutex<HashMap<String, Vec<SeasonInfo>>>> = OnceLock::new();

fn season_cache() -> &'static Mutex<HashMap<String, Vec<SeasonInfo>>> {
    PROBED_SEASONS_CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

const UA: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

fn client_token() -> String {
    let ts = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(1700000000);
    let ts_str = ts.to_string();
    let rev: String = ts_str.chars().rev().collect();
    let digest = format!("{:x}", md5::compute(rev.as_bytes()));
    format!("{ts_str},{digest}")
}

fn s(v: &Value, keys: &[&str]) -> String {
    for k in keys {
        if let Some(val) = v.get(*k) {
            if let Some(txt) = val.as_str() {
                let t = txt.trim();
                if !t.is_empty() && !t.eq_ignore_ascii_case("null") {
                    return t.to_string();
                }
            } else if let Some(num) = val.as_i64() {
                return num.to_string();
            } else if let Some(num) = val.as_f64() {
                return format!("{num:.1}");
            }
        }
    }
    String::new()
}

fn img(v: &Value, keys: &[&str]) -> String {
    for k in keys {
        if let Some(val) = v.get(*k) {
            if let Some(u) = val.as_str() {
                let t = u.trim();
                if t.starts_with("http") {
                    return t.to_string();
                }
            } else if val.is_object() {
                let nested = s(val, &["url", "src", "image", "cover"]);
                if nested.starts_with("http") {
                    return nested;
                }
            }
        }
    }
    String::new()
}

fn parse_subject(v: &Value) -> Option<MediaItem> {
    let subj = v.get("subject").unwrap_or(v);
    let title = s(subj, &["title", "name", "subjectTitle"]);
    let id = s(subj, &["subjectId", "id", "slug"]);
    if title.is_empty() || id.is_empty() {
        return None;
    }
    let stype = subj.get("subjectType").and_then(|x| x.as_i64()).unwrap_or(1);
    let detail_path = s(subj, &["detailPath", "url", "slug"]);
    let lower_dp = detail_path.to_lowercase();
    let media_type = if stype == 2 {
        "SERIES"
    } else if stype == 7 || lower_dp.contains("anime") {
        "ANIME"
    } else if lower_dp.contains("drama") {
        "DRAMA"
    } else {
        "MOVIE"
    }
    .to_string();

    let genres = subj
        .get("genre")
        .or_else(|| subj.get("genres"))
        .and_then(|g| {
            if let Some(arr) = g.as_array() {
                Some(
                    arr.iter()
                        .filter_map(|x| x.as_str().map(|t| t.trim().to_string()))
                        .filter(|t| !t.is_empty())
                        .collect(),
                )
            } else {
                g.as_str().map(|raw| {
                    raw.split(',')
                        .map(|t| t.trim().to_string())
                        .filter(|t| !t.is_empty())
                        .collect()
                })
            }
        })
        .unwrap_or_default();

    let poster_url = img(subj, &["cover", "poster", "posterUrl", "image"]).if_empty_or(|| img(v, &["image", "cover"]));
    let backdrop_url = img(v, &["image", "banner", "backdrop", "cover"]).if_empty_or(|| poster_url.clone());

    let release_date = s(subj, &["releaseDate", "date"]);
    let year = s(subj, &["year", "releaseYear"])
        .if_empty_or(|| release_date.chars().take(4).collect());

    let update_info = subj.get("updateInfo");
    let max_ep = update_info
        .and_then(|u| u.get("maxEp"))
        .and_then(|x| x.as_i64())
        .unwrap_or(0);
    let end_status = update_info
        .and_then(|u| u.get("endStatus"))
        .and_then(|x| x.as_i64())
        .unwrap_or(0);
    let raw_corner = s(subj, &["corner", "updateText"]);
    let update_badge = if max_ep > 0 && !media_type.eq_ignore_ascii_case("MOVIE") {
        if end_status == 1 {
            format!("Full {max_ep} EP")
        } else {
            format!("EP {max_ep}")
        }
    } else if raw_corner.to_lowercase().contains("ep")
        || raw_corner.eq_ignore_ascii_case("full")
        || raw_corner.eq_ignore_ascii_case("ongoing")
    {
        raw_corner
    } else {
        String::new()
    };

    let raw_hue = subj
        .get("cover")
        .or_else(|| subj.get("image"))
        .map(|c| s(c, &["avgHueDark", "avgHueLight"]))
        .unwrap_or_default();
    let accent_color_hex = if raw_hue.starts_with('#') && raw_hue.len() == 7 {
        raw_hue
    } else {
        String::new()
    };

    Some(MediaItem {
        id,
        title,
        poster_url,
        backdrop_url,
        media_type,
        rating: s(subj, &["imdbRatingValue", "rating", "score"]),
        year,
        country: s(subj, &["countryName", "country"]),
        genres,
        description: s(subj, &["description", "overview", "synopsis"]),
        source: "moviebox".to_string(),
        detail_path,
        quality_badge: s(subj, &["quality", "resolution"]),
        language_badge: s(subj, &["dubs", "language", "lang"]),
        view_count_text: String::new(),
        duration_text: s(subj, &["duration"]),
        rank: None,
        update_badge,
        accent_color_hex,
    })
}

trait StrExt {
    fn if_empty_or<F: FnOnce() -> String>(self, f: F) -> String;
}
impl StrExt for String {
    fn if_empty_or<F: FnOnce() -> String>(self, f: F) -> String {
        if self.is_empty() { f() } else { self }
    }
}

fn random_bd_ip() -> String {
    use std::sync::atomic::{AtomicU64, Ordering};
    use std::time::{SystemTime, UNIX_EPOCH};
    static COUNTER: AtomicU64 = AtomicU64::new(1);
    const PREFIXES: &[&str] = &["103.106", "103.108", "103.134", "103.145", "118.179", "202.134", "27.147", "43.224"];
    let seed = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos() as u64)
        .unwrap_or(99)
        .wrapping_add(COUNTER.fetch_add(1, Ordering::Relaxed).wrapping_mul(2654435761));
    let p = PREFIXES[(seed as usize) % PREFIXES.len()];
    let c = ((seed >> 8) % 253) + 1;
    let d = ((seed >> 16) % 253) + 1;
    format!("{}.{}.{}", p, c, d)
}

async fn mb_get(client: &Client, path: &str, query: &[(&str, &str)], referer: &str) -> Result<Value, String> {
    let tok = client_token();
    let sec_headers = effective_h5_sec_headers();
    let hosts = effective_hosts();
    let mut last_err = String::from("Request failed");
    for host in &hosts {
        let mut req = client
            .get(format!("{host}{path}"))
            .timeout(std::time::Duration::from_secs(5))
            .query(query)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .header("Referer", referer)
            .header("Origin", host.as_str())
            .header("X-Client-Info", r#"{"timezone":"Asia/Dhaka"}"#)
            .header("X-Vip-Restrict", "0")
            .header("X-Request-Lang", "en")
            .header("X-Client-Token", &tok)
            let bd_ip = random_bd_ip();
            req = req
                .header("X-Forwarded-For", &bd_ip)
                .header("X-Real-IP", &bd_ip);
        for (hk, hv_bytes) in &sec_headers {
            if let (Ok(name), Ok(val)) = (
                HeaderName::from_bytes(hk.as_bytes()),
                HeaderValue::from_bytes(hv_bytes),
            ) {
                req = req.header(name, val);
            }
        }
        if let Ok(resp) = req.send().await {
            let status = resp.status();
            if status.is_success() {
                if let Ok(val) = resp.json::<Value>().await {
                    if val.get("data").is_some() {
                        return Ok(val);
                    }
                }
            } else {
                last_err = format!("{host} HTTP {status}");
                if status.as_u16() == 404 {
                    break;
                }
            }
        }
    }
    Err(last_err)
}

async fn fetch_bearer_token(client: &Client, host: &str) -> String {
    let tok = client_token();
    let Ok(resp) = client
        .get(format!("{host}/wefeed-h5api-bff/subject/everyone-search"))
        .timeout(std::time::Duration::from_secs(4))
        .header("User-Agent", UA)
        .header("Accept", "application/json")
        .header("Referer", "https://movie-box.co/")
        .header("X-Client-Info", r#"{"timezone":"Asia/Dhaka"}"#)
        .header("X-Vip-Restrict", "0")
        .header("X-Client-Token", &tok)
        .header("X-Forwarded-For", random_bd_ip())
        .send()
        .await
    else {
        return String::new();
    };
    if let Some(xu) = resp.headers().get("x-user").and_then(|v| v.to_str().ok()) {
        if let Ok(v) = serde_json::from_str::<Value>(xu) {
            if let Some(t) = v.get("token").and_then(|x| x.as_str()) {
                if !t.is_empty() {
                    return t.to_string();
                }
            }
        }
    }
    String::new()
}

async fn mb_post(client: &Client, path: &str, body: Value) -> Result<Value, String> {
    let tok = client_token();
    let hosts = effective_hosts();
    for host in &hosts {
        for use_bearer in [false, true] {
            let mut builder = client
                .post(format!("{host}{path}"))
                .timeout(std::time::Duration::from_secs(4))
                .json(&body)
                .header("User-Agent", UA)
                .header("Accept", "application/json")
                .header("Referer", STREAM_REFERER)
                .header("Origin", host.as_str())
                .header("X-Client-Info", r#"{"timezone":"Asia/Dhaka"}"#)
                .header("X-Vip-Restrict", "0")
                .header("X-Forwarded-For", "103.106.238.10");
            if use_bearer {
                let bearer = fetch_bearer_token(client, host.as_str()).await;
                if bearer.is_empty() {
                    break;
                }
                builder = builder.header("Authorization", format!("Bearer {bearer}"));
            } else {
                builder = builder.header("X-Client-Token", &tok);
            }
            if let Ok(resp) = builder.send().await {
                let status = resp.status();
                if status.is_success() {
                    if let Ok(val) = resp.json::<Value>().await {
                        if val.get("data").is_some() {
                            return Ok(val);
                        }
                    }
                    break;
                }
                if !(status.as_u16() == 400 || status.as_u16() == 401) {
                    break;
                }
            } else {
                break;
            }
        }
    }
    Err("All MovieBox hosts failed".into())
}

pub async fn fetch_home(client: &Client) -> HomeFeed {
    let val = match mb_get(client, "/wefeed-h5api-bff/home", &[("host", "movie-box.co")], "https://movie-box.co/").await {
        Ok(v) => v,
        Err(_) => return HomeFeed::default(),
    };
    let mut banners = Vec::new();
    let mut sections = Vec::new();
    let mut trending = Vec::new();

    if let Some(ops) = val.pointer("/data/operatingList").and_then(|x| x.as_array()) {
        for (idx, op) in ops.iter().enumerate() {
            let typ = s(op, &["type"]).to_uppercase();
            let title = s(op, &["title", "name"]);
            if typ == "BANNER" {
                if let Some(items) = op.pointer("/banner/items").and_then(|x| x.as_array()) {
                    for b in items {
                        if let Some(m) = parse_subject(b) {
                            banners.push(m);
                        }
                    }
                }
            } else if let Some(subjects) = op.get("subjects").and_then(|x| x.as_array()) {
                let items: Vec<MediaItem> = subjects.iter().filter_map(parse_subject).collect();
                if items.len() >= 3 && !title.is_empty() {
                    if idx <= 2 {
                        trending.extend(items.iter().cloned());
                    }
                    sections.push(HomeSection {
                        id: format!("mb_sec_{idx}"),
                        title,
                        items,
                        category_path: String::new(),
                        is_ranked: typ.contains("RANK") || idx == 1,
                    });
                }
            }
        }
    }
    HomeFeed {
        banners: banners.into_iter().take(10).collect(),
        trending_items: trending,
        sections,
    }
}

pub async fn search(client: &Client, query: &str, page: i32) -> Vec<MediaItem> {
    let body = serde_json::json!({
        "keyword": query,
        "page": page,
        "perPage": 24,
        "subjectType": 0
    });
    match mb_post(client, "/wefeed-h5api-bff/subject/search", body).await {
        Ok(val) => val
            .pointer("/data/items")
            .and_then(|x| x.as_array())
            .map(|arr| arr.iter().filter_map(parse_subject).collect())
            .unwrap_or_default(),
        Err(_) => Vec::new(),
    }
}

pub async fn filter_catalog(client: &Client, category: &str, genre: &str, year: &str, page: i32) -> Vec<MediaItem> {
    let channel_id = match category.to_lowercase().as_str() {
        "tv" | "series" => "2",
        "anime" => "1006",
        "kdrama" | "drama" => "11",
        "music" => "1007",
        _ => "1",
    };
    let mut body = serde_json::json!({
        "channelId": channel_id,
        "page": page,
        "perPage": 24,
        "sort": "Hottest"
    });
    if !genre.is_empty() && !genre.eq_ignore_ascii_case("All") {
        body["genre"] = Value::String(genre.to_string());
    }
    if !year.is_empty() && !year.eq_ignore_ascii_case("All") {
        body["year"] = Value::String(year.to_string());
    }
    match mb_post(client, "/wefeed-h5api-bff/subject/filter", body).await {
        Ok(val) => val
            .pointer("/data/items")
            .and_then(|x| x.as_array())
            .map(|arr| arr.iter().filter_map(parse_subject).collect())
            .unwrap_or_default(),
        Err(_) => Vec::new(),
    }
}

pub async fn get_detail(client: &Client, item: &MediaItem) -> MediaDetail {
    let dp = item.detail_path.trim_start_matches('/');
    let dp_arg = if dp.is_empty() { "movie" } else { dp };
    let referer = format!("https://movie-box.co/movies/{dp_arg}?id={}", item.id);

    let q1 = [("detailPath", dp_arg), ("subjectId", item.id.as_str())];
    let q2 = [("subjectId", item.id.as_str()), ("page", "1"), ("perPage", "12")];
    let (det_res, rel_res) = tokio::join!(
        mb_get(client, "/wefeed-h5api-bff/detail", &q1, &referer),
        mb_get(client, "/wefeed-h5api-bff/subject/detail-rec", &q2, "https://movie-box.co/")
    );

    let mut out_item = item.clone();
    let mut synopsis = item.description.clone();
    let mut seasons = Vec::new();
    let mut cast: Vec<CastMember> = Vec::new();

    if let Ok(ref val) = det_res {
        if let Some(subj) = val.pointer("/data/subject") {
            if let Some(parsed) = parse_subject(subj) {
                out_item = parsed;
            }
            let desc = s(subj, &["description", "overview"]);
            if !desc.is_empty() {
                synopsis = desc;
            }
        }
        if let Some(stars_arr) = val
            .pointer("/data/stars")
            .or_else(|| val.pointer("/data/subject/stars"))
            .and_then(|x| x.as_array())
        {
            let mut seen = std::collections::HashSet::new();
            for (idx, c_obj) in stars_arr.iter().enumerate() {
                let name = s(c_obj, &["name", "title"]);
                if name.is_empty() {
                    continue;
                }
                let raw_id = s(c_obj, &["staffId", "id"]);
                let id = if raw_id.is_empty() || raw_id == "0" {
                    format!("cast_{idx}")
                } else {
                    raw_id
                };
                let dedupe = format!("{}|{}", id, name.to_lowercase());
                if !seen.insert(dedupe) {
                    continue;
                }
                let role = s(c_obj, &["character", "role", "job"]);
                let avatar_url = s(c_obj, &["avatarUrl", "avatar", "photo", "image"]);
                cast.push(CastMember {
                    id,
                    name,
                    role,
                    avatar_url,
                });
            }
        }
        if let Some(s_arr) = val.pointer("/data/resource/seasons").and_then(|x| x.as_array()) {
            let mut merged: std::collections::BTreeMap<i32, Vec<EpisodeInfo>> = std::collections::BTreeMap::new();
            for s_obj in s_arr {
                let raw_se = s_obj.get("se").and_then(|x| x.as_i64()).unwrap_or(1) as i32;
                let max_ep = s_obj.get("maxEp").and_then(|x| x.as_i64()).unwrap_or(0) as i32;
                let all_ep = s_obj.get("allEp").and_then(|x| x.as_str()).unwrap_or("").trim();
                if raw_se == 0 && max_ep <= 0 && all_ep.is_empty() {
                    continue;
                }
                let s_num = if raw_se == 0 && s_arr.len() > 1 { 0 } else { raw_se.max(1) };
                let entry = merged.entry(s_num).or_default();
                if !all_ep.is_empty() {
                    for tok in all_ep.split(|c| c == ',' || c == ';' || c == ' ') {
                        let t = tok.trim();
                        if let Some((a, b)) = t.split_once('-') {
                            if let (Ok(st), Ok(en)) = (a.trim().parse::<i32>(), b.trim().parse::<i32>()) {
                                for e in st..=en.min(st + 1500) {
                                    if e > 0 {
                                        entry.push(EpisodeInfo { season: s_num, episode: e, title: format!("Episode {e}") });
                                    }
                                }
                            }
                        } else if let Ok(e) = t.parse::<i32>() {
                            if e > 0 {
                                entry.push(EpisodeInfo { season: s_num, episode: e, title: format!("Episode {e}") });
                            }
                        }
                    }
                } else if max_ep > 0 {
                    for e in 1..=max_ep.clamp(1, 1500) {
                        entry.push(EpisodeInfo { season: s_num, episode: e, title: format!("Episode {e}") });
                    }
                }
            }
            let mut ordered: Vec<(i32, Vec<EpisodeInfo>)> = merged.into_iter().collect();
            ordered.sort_by_key(|(sn, _)| if *sn == 0 { i32::MAX } else { *sn });
            for (s_num, mut eps) in ordered {
                eps.sort_by_key(|e| e.episode);
                eps.dedup_by_key(|e| e.episode);
                if !eps.is_empty() {
                    seasons.push(SeasonInfo {
                        season_number: s_num,
                        title: if s_num == 0 { "Specials / OVA".to_string() } else { format!("Season {s_num:02}") },
                        episodes: eps,
                    });
                }
            }
        }
    }

    if seasons.is_empty() && !out_item.media_type.eq_ignore_ascii_case("MOVIE") && !out_item.id.is_empty() {
        seasons = probe_play_seasons(client, &out_item.id, dp_arg).await;
    }

    let mut trailer_url = String::new();
    let mut stills: Vec<String> = Vec::new();
    if let Ok(ref val) = det_res {
        if let Some(t_url) = val
            .pointer("/data/subject/trailer/videoAddress/url")
            .or_else(|| val.pointer("/data/subject/trailer/VideoAddress/url"))
            .or_else(|| val.pointer("/data/trailer/videoAddress/url"))
            .or_else(|| val.pointer("/data/trailer/VideoAddress/url"))
            .and_then(|x| x.as_str())
        {
            let clean = t_url.trim();
            if clean.starts_with("http") && !is_trap_stream_url(clean) {
                trailer_url = clean.to_string();
            }
        }
        if let Some(arr) = val
            .pointer("/data/subject/stills")
            .or_else(|| val.pointer("/data/stills"))
            .and_then(|x| x.as_array())
        {
            for el in arr {
                let u = el
                    .as_str()
                    .map(|t| t.trim().to_string())
                    .unwrap_or_else(|| s(el, &["url", "src", "image", "thumbnail"]));
                if u.starts_with("http") && !stills.contains(&u) {
                    stills.push(u);
                }
            }
        }
        if let Some(tc) = val
            .pointer("/data/subject/trailer/cover/url")
            .and_then(|x| x.as_str())
        {
            let clean = tc.trim().to_string();
            if clean.starts_with("http") && !stills.contains(&clean) {
                stills.push(clean);
            }
        }
        stills.truncate(12);
    }

    let related = rel_res
        .ok()
        .and_then(|v| v.pointer("/data/items").and_then(|x| x.as_array()).cloned())
        .map(|arr| arr.iter().filter_map(parse_subject).collect())
        .unwrap_or_default();

    MediaDetail {
        item: out_item,
        synopsis,
        seasons,
        related,
        comments: Vec::new(),
        total_comments_count: 0,
        cast,
        trailer_url,
        stills,
    }
}

pub async fn get_platform_monthly(
    client: &Client,
    platform: &str,
    month: &str,
    page: i32,
) -> PlatformMonthlyResult {
    let lower_platform = platform.trim().to_lowercase();
    let display = match lower_platform.as_str() {
        "netflix" => "Netflix",
        "prime" | "primevideo" | "amazon" => "PrimeVideo",
        "disney" | "disney+" | "disneyplus" => "Disney",
        "apple" | "appletv" | "appletv+" => "AppleTV",
        "viu" => "Viu",
        "hulu" => "Hulu",
        "zee5" => "Zee5",
        "vivamax" => "Vivamax",
        "hoichoi" => "Hoichoi",
        "showmax" => "Showmax",
        _ => platform.trim(),
    };
    let page_str = page.max(1).to_string();
    let qp_month = if month.trim().is_empty() { "" } else { month.trim() };
    let mut qp = vec![
        ("page", page_str.as_str()),
        ("perPage", "18"),
        ("platform", display),
    ];
    if !qp_month.is_empty() {
        qp.push(("month", qp_month));
    }
    let val_res = mb_get(
        client,
        "/wefeed-h5api-bff/platform/play-list-month",
        &qp,
        STREAM_REFERER,
    )
    .await;
    let (available_months, mut active_month, mut items) = if let Ok(val) = val_res {
        let months: Vec<String> = val
            .pointer("/data/allMonth")
            .and_then(|x| x.as_array())
            .map(|arr| {
                arr.iter()
                    .filter_map(|x| x.as_str().map(|t| t.trim().to_string()))
                    .filter(|m| m.len() == 6 && m.chars().all(|c| c.is_ascii_digit()))
                    .take(12)
                    .collect()
            })
            .unwrap_or_default();
        let active = val
            .pointer("/data/month")
            .and_then(|x| x.as_str())
            .unwrap_or(qp_month)
            .to_string();
        let list: Vec<MediaItem> = val
            .pointer("/data/subjects")
            .and_then(|x| x.as_array())
            .map(|arr| arr.iter().filter_map(parse_subject).collect())
            .unwrap_or_default();
        (months, active, list)
    } else {
        (Vec::new(), qp_month.to_string(), Vec::new())
    };

    if items.is_empty() && month.trim().is_empty() {
        if let Some(first_m) = available_months.first().cloned() {
            if first_m != active_month {
                active_month = first_m.clone();
                let qp2 = [
                    ("page", page_str.as_str()),
                    ("perPage", "18"),
                    ("platform", display),
                    ("month", first_m.as_str()),
                ];
                if let Ok(val2) = mb_get(
                    client,
                    "/wefeed-h5api-bff/platform/play-list-month",
                    &qp2,
                    STREAM_REFERER,
                )
                .await
                {
                    items = val2
                        .pointer("/data/subjects")
                        .and_then(|x| x.as_array())
                        .map(|arr| arr.iter().filter_map(parse_subject).collect())
                        .unwrap_or_default();
                }
            }
        }
    }

    if items.is_empty() {
        items = search(client, display, page).await;
    }

    PlatformMonthlyResult {
        items,
        active_month,
        available_months,
    }
}

async fn probe_episode_exists(client: &Client, subject_id: &str, dp: &str, se: i32, ep: i32) -> bool {
    let referer = format!("https://movie-box.co/movies/{dp}?id={subject_id}");
    let se_str = se.to_string();
    let ep_str = ep.to_string();
    let qp = [
        ("subjectId", subject_id),
        ("se", se_str.as_str()),
        ("ep", ep_str.as_str()),
        ("detailPath", dp),
        ("streamSignType", "1"),
    ];
    let host0 = effective_hosts().into_iter().next().unwrap_or_else(|| "https://movieboxhd.net".to_string());
    let url = format!("{host0}/wefeed-h5api-bff/subject/play");
    let mut req = client
        .get(&url)
        .query(&qp)
        .header("User-Agent", UA)
        .header("Accept", "application/json")
        .header("Referer", &referer)
        .header("Origin", host0.as_str())
        .header("X-Client-Info", r#"{"timezone":"Asia/Dhaka"}"#)
        .header("X-Vip-Restrict", "0")
        .header("X-Request-Lang", "en")
        .header("X-Client-Token", client_token())
        .header("X-Forwarded-For", "103.106.238.10")
        .header("X-Real-IP", "103.106.238.10");
    for (hk, hv_bytes) in effective_h5_sec_headers() {
        if let (Ok(name), Ok(val)) = (
            HeaderName::from_bytes(hk.as_bytes()),
            HeaderValue::from_bytes(&hv_bytes),
        ) {
            req = req.header(name, val);
        }
    }
    let Ok(res) = req.send().await else {
        return false;
    };
    let Ok(v) = res.json::<Value>().await else {
        return false;
    };
    let has_res = v.pointer("/data/hasResource").and_then(|x| x.as_bool()).unwrap_or(false);
    let streams_len = v.pointer("/data/streams").and_then(|x| x.as_array()).map(|a| a.len()).unwrap_or(0);
    has_res || streams_len > 0
}

async fn probe_play_seasons(client: &Client, subject_id: &str, dp: &str) -> Vec<SeasonInfo> {
    let key = format!("{subject_id}|{dp}");
    if let Ok(guard) = season_cache().lock() {
        if let Some(cached) = guard.get(&key) {
            return cached.clone();
        }
    }

    let s_futs: Vec<_> = (1..=5).map(|se| probe_episode_exists(client, subject_id, dp, se, 1)).collect();
    let s_hits = futures_util::future::join_all(s_futs).await;
    let mut active: Vec<i32> = (1..=5).zip(s_hits).filter(|&(_, ok)| ok).map(|(se, _)| se).collect();
    if active.contains(&5) {
        let more_futs: Vec<_> = (6..=15).map(|se| probe_episode_exists(client, subject_id, dp, se, 1)).collect();
        let more_hits = futures_util::future::join_all(more_futs).await;
        for (se, ok) in (6..=15).zip(more_hits) {
            if ok {
                active.push(se);
            }
        }
    }
    if active.contains(&15) {
        let extra_futs: Vec<_> = (16..=25).map(|se| probe_episode_exists(client, subject_id, dp, se, 1)).collect();
        let extra_hits = futures_util::future::join_all(extra_futs).await;
        for (se, ok) in (16..=25).zip(extra_hits) {
            if ok {
                active.push(se);
            }
        }
    }
    if active.is_empty() {
        return Vec::new();
    }

    let anchors = [12, 24, 50, 100, 220, 400, 700, 1000, 1200, 1500];
    let mut out = Vec::new();
    let season_futs: Vec<_> = active.into_iter().map(|se| async move {
        let a_futs: Vec<_> = anchors.iter().map(|&ep| probe_episode_exists(client, subject_id, dp, se, ep)).collect();
        let a_hits = futures_util::future::join_all(a_futs).await;
        let mut lo = 1;
        let mut hi = 1500;
        for (&ep, ok) in anchors.iter().zip(a_hits) {
            if ok {
                lo = ep;
            } else {
                hi = ep - 1;
                break;
            }
        }
        while lo < hi {
            let span = hi - lo;
            if span <= 4 {
                let p_futs: Vec<_> = ((lo + 1)..=hi).map(|ep| probe_episode_exists(client, subject_id, dp, se, ep)).collect();
                let p_hits = futures_util::future::join_all(p_futs).await;
                for (ep, ok) in ((lo + 1)..=hi).zip(p_hits) {
                    if ok {
                        lo = ep;
                    }
                }
                break;
            } else {
                let mut mids = vec![lo + span / 4, lo + (span * 2) / 4, lo + (span * 3) / 4];
                mids.dedup();
                let m_futs: Vec<_> = mids.iter().map(|&ep| probe_episode_exists(client, subject_id, dp, se, ep)).collect();
                let m_hits = futures_util::future::join_all(m_futs).await;
                for (ep, ok) in mids.into_iter().zip(m_hits) {
                    if ok {
                        lo = ep;
                    } else {
                        hi = ep - 1;
                        break;
                    }
                }
            }
        }
        SeasonInfo {
            season_number: se,
            title: format!("Season {se:02}"),
            episodes: (1..=lo).map(|ep| EpisodeInfo { season: se, episode: ep, title: format!("Episode {ep}") }).collect(),
        }
    }).collect();
    out.extend(futures_util::future::join_all(season_futs).await);
    out.sort_by_key(|s| s.season_number);
    if !out.is_empty() {
        if let Ok(mut guard) = season_cache().lock() {
            guard.insert(key, out.clone());
        }
    }
    out
}

pub async fn get_streams(client: &Client, item: &MediaItem, se: i32, ep: i32) -> StreamsResult {
    let dp = item.detail_path.trim_start_matches('/');
    let dp_arg = if dp.is_empty() { "movie" } else { dp };
    let referer = format!("https://movieboxhd.net/movies/{dp_arg}?id={}", item.id);
    let se_str = se.to_string();
    let ep_str = ep.to_string();
    let qp = [
        ("subjectId", item.id.as_str()),
        ("se", se_str.as_str()),
        ("ep", ep_str.as_str()),
        ("detailPath", dp_arg),
        ("streamSignType", "1"),
    ];

    let (play_res, dl_res) = tokio::join!(
        mb_get(client, "/wefeed-h5api-bff/subject/play", &qp, &referer),
        mb_get(client, "/wefeed-h5api-bff/subject/download", &qp, &referer)
    );

    let mut streams = Vec::new();
    let mut captions = Vec::new();
    let mut seen_urls = HashSet::new();
    let mut seen_caps = HashSet::new();

    for res in [play_res, dl_res].into_iter().flatten() {
        for key in ["streams", "downloads"] {
            if let Some(arr) = res.pointer(&format!("/data/{key}")).and_then(|x| x.as_array()) {
                for obj in arr {
                    let url = s(obj, &["url", "streamUrl", "playUrl", "mp4", "hls"]);
                    if !url.starts_with("http") || is_trap_stream_url(&url) || !seen_urls.insert(url.clone()) {
                        continue;
                    }
                    let q = s(obj, &["resolutions", "resolution", "quality"]).if_empty_or(|| "HD".into());
                    let fmt = if url.contains(".m3u8") { "HLS" } else { "MP4" }.to_string();
                    let mut headers = HashMap::new();
                    headers.insert("Referer".to_string(), STREAM_REFERER.to_string());
                    headers.insert("User-Agent".to_string(), UA.to_string());
                    let is_preview = url.to_lowercase().contains("/preview/");
                    streams.push(StreamOption {
                        id: format!("mb_{}", streams.len()),
                        label: if is_preview {
                            format!("Server 1 • {q}p (Preview)")
                        } else {
                            format!("Server 1 • {q}p")
                        },
                        quality: if q.ends_with('p') { q } else { format!("{q}p") },
                        url,
                        format: fmt,
                        headers,
                    });
                }
            }
        }
        if let Some(c_arr) = res.pointer("/data/captions").and_then(|x| x.as_array()) {
            for c_obj in c_arr {
                let url = s(c_obj, &["url", "src"]);
                if !url.starts_with("http") || !seen_caps.insert(url.clone()) {
                    continue;
                }
                let lang = s(c_obj, &["lan", "lang"]).if_empty_or(|| "en".into());
                let label = s(c_obj, &["lanName", "label"]).if_empty_or(|| lang.to_uppercase());
                captions.push(CaptionTrack {
                    id: format!("cap_{}", captions.len()),
                    language: lang,
                    label,
                    url,
                });
            }
        }
    }

    // Strip 15-minute /preview/ streams whenever full-length streams are available
    let has_full = streams.iter().any(|st| !st.url.to_lowercase().contains("/preview/"));
    if has_full {
        streams.retain(|st| !st.url.to_lowercase().contains("/preview/"));
    }

    StreamsResult { streams, captions }
}
