use crate::models::MediaItem;
use regex::Regex;
use reqwest::Client;

const NATOK_CHANNELS: &[&str] = &[
    "UCIjLRyywnG8olYXAEVYGYgQ", // CMV
    "UCdDFNL70nlMisJUYHjJF-YA", // Cinema Wala
    "UCsjSRfeVFmJcps2Bki1dRCw", // NTV Natok
    "UC3wfNI_ZipV1Nihswf540oA", // Capital Drama
];

const MUSIC_CHANNELS: &[&str] = &[
    "UCEm3_CDVtH0uMtT5lrM5nTQ", // G Series Music
    "UCSPE4hCJb9_V5aiTfdL2bRQ", // Sangeeta Music
    "UC2GXNqco-k7fwg2SMM6SAzQ", // SVF Music
    "UChz5aEi3dfrDVC8-YJsMUDA", // T-Series
];

async fn fetch_channel_rss(client: &Client, channel_id: &str, is_music: bool) -> Vec<MediaItem> {
    let url = format!("https://www.youtube.com/feeds/videos.xml?channel_id={channel_id}");
    let xml = match client.get(&url).header("User-Agent", "Mozilla/5.0").send().await {
        Ok(r) => r.text().await.unwrap_or_default(),
        Err(_) => return Vec::new(),
    };
    let entry_re = Regex::new(r"(?is)<entry>(.*?)</entry>").unwrap();
    let vid_re = Regex::new(r"(?is)<yt:videoId>([^<]+)</yt:videoId>").unwrap();
    let title_re = Regex::new(r"(?is)<title>([^<]+)</title>").unwrap();
    let pub_re = Regex::new(r"(?is)<published>(\d{4})").unwrap();

    let mut items = Vec::new();
    for cap in entry_re.captures_iter(&xml).take(6) {
        let block = &cap[1];
        let vid = match vid_re.captures(block).and_then(|c| c.get(1)) {
            Some(v) => v.as_str().trim().to_string(),
            None => continue,
        };
        let title = match title_re.captures(block).and_then(|c| c.get(1)) {
            Some(t) => t.as_str().replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim().to_string(),
            None => continue,
        };
        if title.to_lowercase().contains("#shorts") {
            continue;
        }
        let year = pub_re.captures(block).and_then(|c| c.get(1)).map(|m| m.as_str().to_string()).unwrap_or_default();
        let thumb = format!("https://i.ytimg.com/vi/{vid}/hqdefault.jpg");
        items.push(MediaItem {
            id: format!("yt_{vid}"),
            title,
            poster_url: thumb.clone(),
            backdrop_url: format!("https://i.ytimg.com/vi/{vid}/sddefault.jpg"),
            media_type: if is_music { "SHORT" } else { "DRAMA" }.to_string(),
            rating: String::new(),
            year,
            country: "Bangladesh".to_string(),
            genres: vec![if is_music { "Music".to_string() } else { "Bangla Natok".to_string() }],
            description: String::new(),
            source: "youtube".to_string(),
            detail_path: format!("https://www.youtube.com/embed/{vid}?playsinline=1&rel=0"),
            quality_badge: "HD".to_string(),
            language_badge: "BN".to_string(),
            view_count_text: String::new(),
            duration_text: String::new(),
            rank: None,
            update_badge: String::new(),
            accent_color_hex: String::new(),
        });
    }
    items
}

pub async fn fetch_natok_and_music(client: &Client) -> (Vec<MediaItem>, Vec<MediaItem>) {
    let natok_futs: Vec<_> = NATOK_CHANNELS
        .iter()
        .map(|ch| fetch_channel_rss(client, ch, false))
        .collect();
    let music_futs: Vec<_> = MUSIC_CHANNELS
        .iter()
        .map(|ch| fetch_channel_rss(client, ch, true))
        .collect();
    let (natok_lists, music_lists) = tokio::join!(
        futures_util::future::join_all(natok_futs),
        futures_util::future::join_all(music_futs)
    );
    let natoks = natok_lists.into_iter().flatten().collect();
    let songs = music_lists.into_iter().flatten().collect();
    (natoks, songs)
}
