use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct MediaItem {
    pub id: String,
    pub title: String,
    pub poster_url: String,
    pub backdrop_url: String,
    pub media_type: String,
    pub rating: String,
    pub year: String,
    pub country: String,
    pub genres: Vec<String>,
    pub description: String,
    pub source: String,
    pub detail_path: String,
    pub quality_badge: String,
    pub language_badge: String,
    pub view_count_text: String,
    pub duration_text: String,
    pub rank: Option<i32>,
    #[serde(default)]
    pub update_badge: String,
    #[serde(default)]
    pub accent_color_hex: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct HomeSection {
    pub id: String,
    pub title: String,
    pub items: Vec<MediaItem>,
    pub category_path: String,
    pub is_ranked: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct HomeFeed {
    pub banners: Vec<MediaItem>,
    pub trending_items: Vec<MediaItem>,
    pub sections: Vec<HomeSection>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct StreamOption {
    pub id: String,
    pub label: String,
    pub quality: String,
    pub url: String,
    pub format: String,
    pub headers: HashMap<String, String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct CaptionTrack {
    pub id: String,
    pub language: String,
    pub label: String,
    pub url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct EpisodeInfo {
    pub season: i32,
    pub episode: i32,
    pub title: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct SeasonInfo {
    pub season_number: i32,
    pub title: String,
    pub episodes: Vec<EpisodeInfo>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct CommentItem {
    pub id: String,
    pub author: String,
    pub text: String,
    pub time_text: String,
    pub likes_text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct CastMember {
    pub id: String,
    pub name: String,
    pub role: String,
    pub avatar_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct MediaDetail {
    pub item: MediaItem,
    pub synopsis: String,
    pub seasons: Vec<SeasonInfo>,
    pub related: Vec<MediaItem>,
    pub comments: Vec<CommentItem>,
    pub total_comments_count: i32,
    #[serde(default)]
    pub cast: Vec<CastMember>,
    #[serde(default)]
    pub trailer_url: String,
    #[serde(default)]
    pub stills: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct PlatformMonthlyResult {
    pub items: Vec<MediaItem>,
    pub active_month: String,
    pub available_months: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct HotPatchStatus {
    pub live: bool,
    pub enable_trailer_button: bool,
    pub enable_scene_gallery: bool,
    pub enable_episode_badges: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct StreamsResult {
    pub streams: Vec<StreamOption>,
    pub captions: Vec<CaptionTrack>,
}
