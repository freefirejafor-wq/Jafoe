mod hdhub4u;
mod models;
mod moviebox;
mod movielinkbd;
mod myflixbd;
mod proxy;
mod youtube;

use models::{HomeFeed, HomeSection, HotPatchStatus, MediaDetail, MediaItem, PlatformMonthlyResult, StreamsResult};
use reqwest::Client;
use std::collections::HashSet;
use std::sync::OnceLock;
use std::time::Duration;
use tokio::io::AsyncWriteExt;
use tokio::sync::Mutex;

pub struct AppState {
    pub client: Client,
    pub stream_client: Client,
    pub proxy_port: OnceLock<u16>,
    pub proxy_init: Mutex<()>,
}

impl AppState {
    pub fn new() -> Self {
        let client = Client::builder()
            .connect_timeout(Duration::from_secs(10))
            .timeout(Duration::from_secs(25))
            .redirect(reqwest::redirect::Policy::limited(6))
            .build()
            .unwrap_or_else(|_| Client::new());

        // Dedicated streaming/download client with NO total request timeout so long movies & downloads never cut off at 25s
        let stream_client = Client::builder()
            .connect_timeout(Duration::from_secs(15))
            .redirect(reqwest::redirect::Policy::limited(8))
            .build()
            .unwrap_or_else(|_| Client::new());

        Self {
            client,
            stream_client,
            proxy_port: OnceLock::new(),
            proxy_init: Mutex::new(()),
        }
    }

    pub async fn ensure_proxy(&self) -> u16 {
        if let Some(&p) = self.proxy_port.get() {
            return p;
        }
        let _guard = self.proxy_init.lock().await;
        if let Some(&p) = self.proxy_port.get() {
            return p;
        }
        let port = proxy::start_proxy_server(self.stream_client.clone()).await;
        let _ = self.proxy_port.set(port);
        port
    }
}

#[tauri::command]
async fn get_proxy_port(state: tauri::State<'_, AppState>) -> Result<u16, String> {
    Ok(state.ensure_proxy().await)
}

#[tauri::command]
async fn get_home(
    source: Option<String>,
    state: tauri::State<'_, AppState>,
) -> Result<HomeFeed, String> {
    let _ = state.ensure_proxy().await;
    let src = source.unwrap_or_else(|| "all".to_string());
    let client = &state.client;

    if src == "movielinkbd" {
        return Ok(movielinkbd::fetch_home(client).await);
    }
    if src == "moviebox" {
        return Ok(moviebox::fetch_home(client).await);
    }
    if src == "hdhub4u" {
        return Ok(hdhub4u::fetch_home(client).await);
    }
    if src == "myflixbd" {
        return Ok(myflixbd::fetch_home(client).await);
    }

    let (mb_feed, ml_feed, hd_feed, mf_feed, (yt_natok, yt_music)) = tokio::join!(
        moviebox::fetch_home(client),
        movielinkbd::fetch_home(client),
        hdhub4u::fetch_home(client),
        myflixbd::fetch_home(client),
        youtube::fetch_natok_and_music(client)
    );

    let mut banners = Vec::new();
    banners.extend(mb_feed.banners);
    banners.extend(ml_feed.banners.into_iter().take(4));
    banners.extend(hd_feed.banners.into_iter().take(3));

    let mut trending_items = Vec::new();
    trending_items.extend(mb_feed.trending_items);
    trending_items.extend(ml_feed.trending_items);
    trending_items.extend(hd_feed.trending_items);
    trending_items.extend(mf_feed.trending_items);

    let mut sections: Vec<HomeSection> = Vec::new();
    let mut ml_iter = ml_feed.sections.into_iter();
    let mut mb_iter = mb_feed.sections.into_iter();
    let mut hd_iter = hd_feed.sections.into_iter();
    let mut mf_iter = mf_feed.sections.into_iter();

    if let Some(s) = mb_iter.next() {
        sections.push(s);
    }
    if let Some(s) = ml_iter.next() {
        sections.push(s);
    }
    if let Some(s) = hd_iter.next() {
        sections.push(s);
    }
    if let Some(s) = mf_iter.next() {
        sections.push(s);
    }
    if !yt_natok.is_empty() {
        sections.push(HomeSection {
            id: "yt_natok".to_string(),
            title: "Bangla Natok & Drama".to_string(),
            items: yt_natok,
            category_path: "natok".to_string(),
            is_ranked: false,
        });
    }
    if !yt_music.is_empty() {
        sections.push(HomeSection {
            id: "yt_music".to_string(),
            title: "Bangla & Hindi Songs".to_string(),
            items: yt_music,
            category_path: "music".to_string(),
            is_ranked: false,
        });
    }

    for s in mb_iter {
        sections.push(s);
    }
    for s in hd_iter {
        sections.push(s);
    }
    for s in ml_iter {
        sections.push(s);
    }
    for s in mf_iter {
        sections.push(s);
    }

    Ok(HomeFeed {
        banners,
        trending_items,
        sections,
    })
}

#[tauri::command]
async fn search_media(
    query: String,
    source: Option<String>,
    page: Option<i32>,
    state: tauri::State<'_, AppState>,
) -> Result<Vec<MediaItem>, String> {
    let q = query.trim().to_string();
    if q.is_empty() {
        return Ok(Vec::new());
    }
    let p = page.unwrap_or(1).max(1);
    let src = source.unwrap_or_else(|| "all".to_string());
    let client = &state.client;

    let mut items = if src == "movielinkbd" {
        movielinkbd::search(client, &q, p).await
    } else if src == "moviebox" {
        moviebox::search(client, &q, p).await
    } else if src == "hdhub4u" {
        hdhub4u::search(client, &q, p).await
    } else if src == "myflixbd" {
        myflixbd::search(client, &q, p).await
    } else {
        let (mb, ml, hd, mf) = tokio::join!(
            moviebox::search(client, &q, p),
            movielinkbd::search(client, &q, p),
            hdhub4u::search(client, &q, p),
            myflixbd::search(client, &q, p)
        );
        let mut combined = Vec::new();
        combined.extend(mb);
        combined.extend(ml);
        combined.extend(hd);
        combined.extend(mf);
        combined
    };

    let mut seen = HashSet::new();
    items.retain(|it| seen.insert(format!("{}:{}", it.source, it.id)));
    Ok(items)
}

#[tauri::command]
async fn get_catalog(
    category: String,
    genre: Option<String>,
    year: Option<String>,
    page: Option<i32>,
    state: tauri::State<'_, AppState>,
) -> Result<Vec<MediaItem>, String> {
    let p = page.unwrap_or(1).max(1);
    let g = genre.unwrap_or_default();
    let y = year.unwrap_or_default();
    if category.eq_ignore_ascii_case("anime") && g.is_empty() {
        let (mb, ml, hd) = tokio::join!(
            moviebox::filter_catalog(&state.client, &category, &g, &y, p),
            movielinkbd::fetch_anime_catalog(&state.client, p),
            hdhub4u::fetch_catalog(&state.client, "anime", p)
        );
        let mut merged = Vec::new();
        let max_len = mb.len().max(ml.len()).max(hd.len());
        for i in 0..max_len {
            if let Some(a) = ml.get(i) {
                merged.push(a.clone());
            }
            if let Some(b) = mb.get(i) {
                merged.push(b.clone());
            }
            if let Some(c) = hd.get(i) {
                merged.push(c.clone());
            }
        }
        return Ok(merged);
    }
    if category.eq_ignore_ascii_case("4k") || category.eq_ignore_ascii_case("movies") || category.eq_ignore_ascii_case("series") || category.eq_ignore_ascii_case("kdrama") {
        let (mb, hd) = tokio::join!(
            moviebox::filter_catalog(&state.client, &category, &g, &y, p),
            hdhub4u::fetch_catalog(&state.client, &category, p)
        );
        let mut merged = Vec::new();
        let max_len = mb.len().max(hd.len());
        for i in 0..max_len {
            if let Some(b) = mb.get(i) {
                merged.push(b.clone());
            }
            if let Some(c) = hd.get(i) {
                merged.push(c.clone());
            }
        }
        return Ok(merged);
    }
    Ok(moviebox::filter_catalog(&state.client, &category, &g, &y, p).await)
}

#[tauri::command]
async fn get_detail(
    item: MediaItem,
    state: tauri::State<'_, AppState>,
) -> Result<MediaDetail, String> {
    if item.source == "youtube" {
        let synopsis = item.description.clone();
        return Ok(MediaDetail {
            item,
            synopsis,
            seasons: Vec::new(),
            related: Vec::new(),
            comments: Vec::new(),
            total_comments_count: 0,
            cast: Vec::new(),
            trailer_url: String::new(),
            stills: Vec::new(),
        });
    }
    if item.source == "movielinkbd" || item.source == "hdhub4u" || item.source == "myflixbd" {
        let mut detail = if item.source == "hdhub4u" {
            hdhub4u::get_detail(&state.client, &item).await
        } else if item.source == "myflixbd" {
            myflixbd::get_detail(&state.client, &item).await
        } else {
            movielinkbd::get_detail(&state.client, &item).await
        };
        if detail.cast.is_empty() && !detail.item.title.trim().is_empty() {
            let clean = clean_cross_source_title(&detail.item.title);
            if clean.len() >= 2 {
                if let Ok(found) = tokio::time::timeout(
                    std::time::Duration::from_millis(2400),
                    moviebox::search(&state.client, &clean, 1),
                )
                .await
                {
                    if let Some(m) = found
                        .into_iter()
                        .find(|cand| is_strict_cross_source_match(&detail.item, cand))
                    {
                        if let Ok(mb_det) = tokio::time::timeout(
                            std::time::Duration::from_millis(2400),
                            moviebox::get_detail(&state.client, &m),
                        )
                        .await
                        {
                            if detail.synopsis.trim().is_empty() {
                                detail.synopsis = mb_det.synopsis;
                            }
                            if detail.item.rating.trim().is_empty() {
                                detail.item.rating = mb_det.item.rating;
                            }
                            if detail.item.country.trim().is_empty() {
                                detail.item.country = mb_det.item.country;
                            }
                            if detail.item.genres.is_empty() {
                                detail.item.genres = mb_det.item.genres;
                            }
                            detail.cast = mb_det.cast;
                            if detail.trailer_url.is_empty() {
                                detail.trailer_url = mb_det.trailer_url;
                            }
                            if detail.stills.is_empty() {
                                detail.stills = mb_det.stills;
                            }
                        }
                    }
                }
            }
        }
        return Ok(detail);
    }
    Ok(moviebox::get_detail(&state.client, &item).await)
}

fn clean_cross_source_title(raw: &str) -> String {
    let base = raw
        .split('(')
        .next()
        .unwrap_or(raw)
        .split('[')
        .next()
        .unwrap_or(raw)
        .trim();
    let mut out = Vec::new();
    for tok in base.split_whitespace() {
        let lower = tok.to_ascii_lowercase();
        let trimmed = lower.trim_matches(|c: char| !c.is_ascii_alphanumeric());
        if trimmed.is_empty() {
            continue;
        }
        if matches!(
            trimmed,
            "hindi" | "bengali" | "bangla" | "english" | "tamil" | "telugu" | "korean" | "japanese"
                | "dual" | "audio" | "dub" | "dubbed" | "sub" | "subbed" | "4k" | "2160p" | "1080p"
                | "720p" | "480p" | "webdl" | "webrip" | "bluray" | "hd" | "uhd" | "fhd" | "season"
                | "series" | "full" | "movie" | "hq"
        ) {
            continue;
        }
        if trimmed.len() == 4 && (trimmed.starts_with("19") || trimmed.starts_with("20")) && trimmed.chars().all(|c| c.is_ascii_digit()) {
            continue;
        }
        out.push(trimmed.to_string());
    }
    if out.is_empty() {
        base.trim().to_string()
    } else {
        out.join(" ")
    }
}

fn is_movie_like(item: &MediaItem) -> bool {
    let mt = item.media_type.to_ascii_lowercase();
    if mt == "series" || mt == "tv" || mt == "anime" || mt == "drama" {
        return false;
    }
    let tl = item.title.to_ascii_lowercase();
    if tl.contains("season ") || tl.contains(" s0") || tl.contains(" s1") || tl.contains("web series") || tl.contains("episode") {
        return false;
    }
    true
}

fn is_strict_cross_source_match(target: &MediaItem, cand: &MediaItem) -> bool {
    if is_movie_like(target) != is_movie_like(cand) {
        return false;
    }
    let a = clean_cross_source_title(&target.title);
    let b = clean_cross_source_title(&cand.title);
    if a.is_empty() || b.is_empty() {
        return false;
    }
    if a != b {
        let a_tokens: Vec<&str> = a.split_whitespace().collect();
        let b_tokens: Vec<&str> = b.split_whitespace().collect();
        if a_tokens.len() <= 1 || b_tokens.len() <= 1 {
            return false;
        }
        let shared = a_tokens.iter().filter(|t| b_tokens.contains(t)).count();
        let max_len = a_tokens.len().max(b_tokens.len());
        if shared * 100 < max_len * 80 {
            return false;
        }
    }
    let ty: Option<i32> = target.year.chars().take(4).collect::<String>().parse().ok();
    let cy: Option<i32> = cand.year.chars().take(4).collect::<String>().parse().ok();
    if let (Some(y1), Some(y2)) = (ty, cy) {
        if (y1 - y2).abs() > 1 {
            return false;
        }
    }
    true
}

#[tauri::command]
async fn get_streams(
    item: MediaItem,
    se: Option<i32>,
    ep: Option<i32>,
    state: tauri::State<'_, AppState>,
) -> Result<StreamsResult, String> {
    let _ = state.ensure_proxy().await;
    let s = se.unwrap_or(0);
    let e = ep.unwrap_or(0);
    let client = &state.client;

    let mut res = if item.source == "movielinkbd" {
        movielinkbd::get_streams(client, &item, s, e).await
    } else if item.source == "hdhub4u" {
        hdhub4u::get_streams(client, &item, s, e).await
    } else if item.source == "myflixbd" {
        myflixbd::get_streams(client, &item, s, e).await
    } else {
        moviebox::get_streams(client, &item, s, e).await
    };

    // Strict cross-source fallback if primary source has no playable stream
    if res.streams.is_empty() {
        let clean = clean_cross_source_title(&item.title);
        if clean.len() >= 2 {
            let (mb_hits, hd_hits, ml_hits, mf_hits) = tokio::join!(
                async {
                    if item.source == "moviebox" { Vec::new() } else { moviebox::search(client, &clean, 1).await }
                },
                async {
                    if item.source == "hdhub4u" { Vec::new() } else { hdhub4u::search(client, &clean, 1).await }
                },
                async {
                    if item.source == "movielinkbd" { Vec::new() } else { movielinkbd::search(client, &clean, 1).await }
                },
                async {
                    if item.source == "myflixbd" { Vec::new() } else { myflixbd::search(client, &clean, 1).await }
                }
            );
            if let Some(m) = mb_hits.into_iter().find(|c| is_strict_cross_source_match(&item, c)) {
                let fb = moviebox::get_streams(client, &m, s, e).await;
                if !fb.streams.is_empty() {
                    res = fb;
                }
            }
            if res.streams.is_empty() {
                if let Some(m) = hd_hits.into_iter().find(|c| is_strict_cross_source_match(&item, c)) {
                    let fb = hdhub4u::get_streams(client, &m, s, e).await;
                    if !fb.streams.is_empty() {
                        res = fb;
                    }
                }
            }
            if res.streams.is_empty() {
                if let Some(m) = ml_hits.into_iter().find(|c| is_strict_cross_source_match(&item, c)) {
                    let fb = movielinkbd::get_streams(client, &m, s, e).await;
                    if !fb.streams.is_empty() {
                        res = fb;
                    }
                }
            }
            if res.streams.is_empty() {
                if let Some(m) = mf_hits.into_iter().find(|c| is_strict_cross_source_match(&item, c)) {
                    let fb = myflixbd::get_streams(client, &m, s, e).await;
                    if !fb.streams.is_empty() {
                        res = fb;
                    }
                }
            }
        }
    }

    Ok(res)
}

#[tauri::command]
async fn download_media(
    url: String,
    filename: String,
    referer: Option<String>,
    user_agent: Option<String>,
    state: tauri::State<'_, AppState>,
) -> Result<String, String> {
    let base_dir = dirs::download_dir()
        .or_else(dirs::home_dir)
        .ok_or_else(|| "Could not find Downloads directory".to_string())?;
    let target_dir = base_dir.join("CineNova");
    tokio::fs::create_dir_all(&target_dir)
        .await
        .map_err(|e| format!("Failed creating folder: {}", e))?;

    let base_leaf = std::path::Path::new(&filename)
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("CineNova_Video.mp4");
    let clean_name: String = base_leaf
        .chars()
        .filter(|c| !c.is_control())
        .map(|c| match c {
            '<' | '>' | ':' | '"' | '/' | '\\' | '|' | '?' | '*' => '_',
            _ => c,
        })
        .collect::<String>()
        .trim_matches(|c: char| c == '.' || c.is_whitespace())
        .to_string();
    let clean_name = if clean_name.is_empty() {
        "CineNova_Video.mp4".to_string()
    } else {
        clean_name
    };
    let dest_path = target_dir.join(&clean_name);

    let mut req = state.stream_client.get(&url);
    if let Some(r) = referer.as_deref() {
        if !r.is_empty() {
            req = req.header("Referer", r);
        }
    }
    req = req.header(
        "User-Agent",
        user_agent.as_deref().filter(|s| !s.is_empty()).unwrap_or(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        ),
    );

    let mut resp = req
        .send()
        .await
        .map_err(|e| format!("Download request failed: {}", e))?;
    if !resp.status().is_success() {
        return Err(format!("Server returned status {}", resp.status()));
    }

    let mut file = tokio::fs::File::create(&dest_path)
        .await
        .map_err(|e| format!("Failed creating file: {}", e))?;

    while let Some(chunk) = resp
        .chunk()
        .await
        .map_err(|e| format!("Stream read error: {}", e))?
    {
        file.write_all(&chunk)
            .await
            .map_err(|e| format!("File write error: {}", e))?;
    }
    file.flush()
        .await
        .map_err(|e| format!("File flush error: {}", e))?;

    Ok(dest_path.to_string_lossy().to_string())
}

#[tauri::command]
async fn get_platform_monthly(
    platform: String,
    month: Option<String>,
    page: Option<i32>,
    state: tauri::State<'_, AppState>,
) -> Result<PlatformMonthlyResult, String> {
    let p = page.unwrap_or(1).max(1);
    let m = month.as_deref().unwrap_or("");
    let (mut mb_res, hd_items) = tokio::join!(
        moviebox::get_platform_monthly(&state.client, &platform, m, p),
        hdhub4u::fetch_platform(&state.client, &platform, p)
    );
    let mut seen: HashSet<String> = mb_res
        .items
        .iter()
        .map(|it| it.title.to_ascii_lowercase())
        .collect();
    for it in hd_items {
        if seen.insert(it.title.to_ascii_lowercase()) {
            mb_res.items.push(it);
        }
    }
    if mb_res.items.is_empty() {
        let fallback_q = platform.trim();
        if !fallback_q.is_empty() {
            let (ml_items, mf_items) = tokio::join!(
                movielinkbd::search(&state.client, fallback_q, p),
                myflixbd::search(&state.client, fallback_q, p)
            );
            for it in ml_items.into_iter().chain(mf_items.into_iter()) {
                if seen.insert(it.title.to_ascii_lowercase()) {
                    mb_res.items.push(it);
                }
            }
        }
    }
    Ok(mb_res)
}

#[tauri::command]
async fn sync_hot_patch_config(state: tauri::State<'_, AppState>) -> Result<HotPatchStatus, String> {
    let url = "https://raw.githubusercontent.com/adriyanmimu-tech/CineNova-Releases/main/config.json";
    let mut status = HotPatchStatus {
        live: false,
        enable_trailer_button: true,
        enable_scene_gallery: true,
        enable_episode_badges: true,
    };
    if let Ok(resp) = state
        .client
        .get(url)
        .timeout(Duration::from_secs(6))
        .header("Cache-Control", "no-cache")
        .send()
        .await
    {
        if resp.status().is_success() {
            if let Ok(val) = resp.json::<serde_json::Value>().await {
                status.live = true;
                if let Some(hp) = val.get("hotPatch") {
                    let hosts: Vec<String> = hp
                        .get("movieBoxHosts")
                        .and_then(|x| x.as_array())
                        .map(|a| {
                            a.iter()
                                .filter_map(|v| v.as_str().map(|t| t.trim().trim_end_matches('/').to_string()))
                                .filter(|s| s.starts_with("https://"))
                                .collect()
                        })
                        .unwrap_or_default();
                    let h5_sec = hp.get("movieBoxH5SecHeader").and_then(|x| x.as_str()).unwrap_or("");
                    let thief = hp.get("movieBoxThiefHeader").and_then(|x| x.as_str()).unwrap_or("");
                    moviebox::apply_hot_patch(hosts, h5_sec, thief);
                    status.enable_trailer_button = hp
                        .get("enableTrailerButton")
                        .and_then(|x| x.as_bool())
                        .unwrap_or(true);
                    status.enable_scene_gallery = hp
                        .get("enableSceneGallery")
                        .and_then(|x| x.as_bool())
                        .unwrap_or(true);
                    status.enable_episode_badges = hp
                        .get("enableEpisodeBadges")
                        .and_then(|x| x.as_bool())
                        .unwrap_or(true);
                }
            }
        }
    }
    Ok(status)
}

#[tauri::command]
async fn open_external_url(url: String) -> Result<(), String> {
    let trimmed = url.trim();
    if !trimmed.starts_with("https://") && !trimmed.starts_with("http://") {
        return Err("Only http/https URLs are supported".to_string());
    }
    // Reject control chars & Windows cmd metacharacters to prevent command injection
    if trimmed.chars().any(|c| c.is_control() || matches!(c, '"' | '\'' | '|' | '<' | '>' | '^' | '`' | ';')) {
        return Err("URL contains unsupported characters".to_string());
    }
    let parsed = reqwest::Url::parse(trimmed).map_err(|_| "Invalid URL format".to_string())?;
    let safe_url = parsed.as_str();
    #[cfg(target_os = "windows")]
    {
        std::process::Command::new("rundll32")
            .args(["url.dll,FileProtocolHandler", safe_url])
            .spawn()
            .map_err(|e| format!("Failed opening browser: {}", e))?;
    }
    #[cfg(target_os = "macos")]
    {
        std::process::Command::new("open")
            .arg(safe_url)
            .spawn()
            .map_err(|e| format!("Failed opening browser: {}", e))?;
    }
    #[cfg(all(not(target_os = "windows"), not(target_os = "macos")))]
    {
        std::process::Command::new("xdg-open")
            .arg(safe_url)
            .spawn()
            .map_err(|e| format!("Failed opening browser: {}", e))?;
    }
    Ok(())
}

#[tauri::command]
async fn install_desktop_update(
    url: String,
    state: tauri::State<'_, AppState>,
) -> Result<String, String> {
    let trimmed = url.trim();
    let parsed = reqwest::Url::parse(trimmed).map_err(|_| "Invalid update URL".to_string())?;
    if parsed.scheme() != "https" {
        return Err("Only HTTPS update URLs are allowed".to_string());
    }
    let host = parsed.host_str().unwrap_or("").to_ascii_lowercase();
    let path = parsed.path();
    let allowed = (host == "github.com" && path.starts_with("/adriyanmimu-tech/CineNova-Releases/"))
        || host == "objects.githubusercontent.com"
        || host == "release-assets.githubusercontent.com"
        || (host == "cinenova-app.pages.dev" && path.starts_with("/dl/"));
    if !allowed {
        return Err("Untrusted update host blocked".to_string());
    }
    let base_dir = dirs::download_dir()
        .or_else(dirs::home_dir)
        .ok_or_else(|| "Could not find Downloads directory".to_string())?;
    let target_dir = base_dir.join("CineNova");
    tokio::fs::create_dir_all(&target_dir)
        .await
        .map_err(|e| format!("Failed creating update folder: {}", e))?;

    #[cfg(target_os = "macos")]
    let file_name = "CineNova-macOS-Update.dmg";
    #[cfg(not(target_os = "macos"))]
    let file_name = "CineNova-Windows-Update.msi";

    let tmp_path = target_dir.join(format!("{}.tmp", file_name));
    let dest_path = target_dir.join(file_name);
    let mut resp = state
        .stream_client
        .get(trimmed)
        .header("User-Agent", "CineNova-Desktop-Updater/2.0")
        .send()
        .await
        .map_err(|e| format!("Update download failed: {}", e))?;
    if !resp.status().is_success() {
        return Err(format!("Update server returned HTTP {}", resp.status()));
    }
    let mut file = tokio::fs::File::create(&tmp_path)
        .await
        .map_err(|e| format!("Could not write installer: {}", e))?;
    let mut total_bytes: u64 = 0;
    let mut header_probe = Vec::with_capacity(8);
    while let Some(chunk) = resp
        .chunk()
        .await
        .map_err(|e| format!("Download interrupted: {}", e))?
    {
        if header_probe.len() < 8 {
            let take = (8 - header_probe.len()).min(chunk.len());
            header_probe.extend_from_slice(&chunk[..take]);
        }
        total_bytes += chunk.len() as u64;
        file.write_all(&chunk)
            .await
            .map_err(|e| format!("Write error: {}", e))?;
    }
    file.flush()
        .await
        .map_err(|e| format!("Flush error: {}", e))?;
    drop(file);

    if total_bytes < 2_000_000 {
        let _ = tokio::fs::remove_file(&tmp_path).await;
        return Err("Downloaded installer is too small or corrupted".to_string());
    }
    #[cfg(target_os = "windows")]
    if header_probe.len() < 4 || header_probe[0..4] != [0xD0, 0xCF, 0x11, 0xE0] {
        let _ = tokio::fs::remove_file(&tmp_path).await;
        return Err("Downloaded file is not a valid Windows MSI installer".to_string());
    }
    let _ = tokio::fs::remove_file(&dest_path).await;
    tokio::fs::rename(&tmp_path, &dest_path)
        .await
        .map_err(|e| format!("Failed finalizing installer: {}", e))?;

    let path_str = dest_path.to_string_lossy().to_string();
    #[cfg(target_os = "windows")]
    {
        std::process::Command::new("msiexec")
            .args(["/i", &path_str])
            .spawn()
            .map_err(|e| format!("Downloaded to {}, but failed launching installer: {}", path_str, e))?;
    }
    #[cfg(target_os = "macos")]
    {
        std::process::Command::new("open")
            .arg(&path_str)
            .spawn()
            .map_err(|e| format!("Downloaded to {}, but failed opening DMG: {}", path_str, e))?;
    }
    Ok(path_str)
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .manage(AppState::new())
        .invoke_handler(tauri::generate_handler![
            get_proxy_port,
            get_home,
            search_media,
            get_catalog,
            get_detail,
            get_streams,
            download_media,
            get_platform_monthly,
            sync_hot_patch_config,
            open_external_url,
            install_desktop_update
        ])
        .run(tauri::generate_context!())
        .expect("error while running CineNova desktop application");
}
