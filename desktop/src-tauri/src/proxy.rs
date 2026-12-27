use axum::{
    body::Body,
    extract::{Query, State},
    http::{HeaderMap, StatusCode},
    response::Response,
    routing::get,
    Router,
};
use regex::Regex;
use reqwest::Client;
use serde::Deserialize;
use std::sync::Arc;
use tokio::net::TcpListener;
use url::Url;

const DEFAULT_UA: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

#[derive(Clone)]
struct ProxyState {
    client: Client,
    port: u16,
}

#[derive(Deserialize)]
pub struct ProxyQuery {
    pub url: String,
    #[serde(rename = "ref")]
    pub referer: Option<String>,
    pub ua: Option<String>,
}

fn rewrite_m3u8(body: &str, base_url: &str, referer: &str, ua: &str, port: u16) -> String {
    let base = Url::parse(base_url).ok();
    let uri_re = Regex::new(r#"URI="([^"]+)""#).unwrap();
    let mk_proxy = |raw: &str| -> String {
        let resolved = if raw.starts_with("http://") || raw.starts_with("https://") {
            raw.to_string()
        } else if let Some(ref b) = base {
            b.join(raw).map(|u| u.to_string()).unwrap_or_else(|_| raw.to_string())
        } else {
            raw.to_string()
        };
        let mut out = format!(
            "http://127.0.0.1:{}/proxy?url={}",
            port,
            urlencoding::encode(&resolved)
        );
        if !referer.is_empty() {
            out.push_str(&format!("&ref={}", urlencoding::encode(referer)));
        }
        if !ua.is_empty() && ua != DEFAULT_UA {
            out.push_str(&format!("&ua={}", urlencoding::encode(ua)));
        }
        out
    };

    body.lines()
        .map(|line| {
            let trimmed = line.trim();
            if trimmed.is_empty() {
                return String::new();
            }
            if trimmed.starts_with('#') {
                uri_re
                    .replace_all(line, |caps: &regex::Captures| {
                        format!(r#"URI="{}""#, mk_proxy(&caps[1]))
                    })
                    .to_string()
            } else {
                mk_proxy(trimmed)
            }
        })
        .collect::<Vec<_>>()
        .join("\n")
}

async fn handle_proxy(
    State(state): State<Arc<ProxyState>>,
    Query(q): Query<ProxyQuery>,
    headers: HeaderMap,
) -> Response {
    let target = q.url.trim();
    let parsed = match Url::parse(target) {
        Ok(u) if u.scheme() == "http" || u.scheme() == "https" => u,
        _ => {
            return Response::builder()
                .status(StatusCode::BAD_REQUEST)
                .body(Body::from("Invalid URL"))
                .unwrap();
        }
    };
    let host_lower = parsed.host_str().unwrap_or("").to_ascii_lowercase();
    if host_lower == "localhost"
        || host_lower.starts_with("127.")
        || host_lower.starts_with("10.")
        || host_lower.starts_with("192.168.")
        || host_lower.starts_with("169.254.")
        || host_lower == "::1"
        || host_lower == "0.0.0.0"
    {
        return Response::builder()
            .status(StatusCode::FORBIDDEN)
            .body(Body::from("Private host blocked"))
            .unwrap();
    }
    let ua = q.ua.as_deref().filter(|s| !s.is_empty()).unwrap_or(DEFAULT_UA);
    let referer = q.referer.as_deref().unwrap_or("");
    let is_hakuna = host_lower.contains("hakunaymatata.com") || host_lower.contains("aoneroom.com");

    let mut req = state
        .client
        .get(target)
        .header("User-Agent", ua)
        .header("Accept", "*/*")
        .header("Sec-Fetch-Dest", "video")
        .header("Sec-Fetch-Mode", "no-cors")
        .header("Sec-Fetch-Site", "cross-site");
    if !referer.is_empty() {
        req = req.header("Referer", referer);
        // Never send unsolicited Origin on MovieBox/Hakuna video GETs (triggers CDN 429/403)
        if !is_hakuna {
            if let Ok(u) = Url::parse(referer) {
                if let Some(host) = u.host_str() {
                    req = req.header("Origin", format!("{}://{}", u.scheme(), host));
                }
            }
        }
    }
    if let Some(range) = headers.get("range").and_then(|v| v.to_str().ok()) {
        req = req.header("Range", range);
    }

    let resp = match req.send().await {
        Ok(r) => r,
        Err(e) => {
            return Response::builder()
                .status(StatusCode::BAD_GATEWAY)
                .header("Access-Control-Allow-Origin", "*")
                .body(Body::from(format!("Upstream error: {e}")))
                .unwrap();
        }
    };

    let status = StatusCode::from_u16(resp.status().as_u16()).unwrap_or(StatusCode::OK);
    let final_url = resp.url().to_string();
    let content_type = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("application/octet-stream")
        .to_string();
    let is_m3u8 = final_url.split('?').next().unwrap_or("").ends_with(".m3u8")
        || content_type.to_lowercase().contains("mpegurl");

    if is_m3u8 {
        if !status.is_success() {
            return Response::builder()
                .status(status)
                .header("Access-Control-Allow-Origin", "*")
                .body(Body::from("Upstream playlist error"))
                .unwrap();
        }
        let text = resp.text().await.unwrap_or_default();
        let rewritten = rewrite_m3u8(&text, &final_url, referer, ua, state.port);
        return Response::builder()
            .status(StatusCode::OK)
            .header("Content-Type", "application/vnd.apple.mpegurl")
            .header("Access-Control-Allow-Origin", "*")
            .header("Cache-Control", "no-cache")
            .body(Body::from(rewritten))
            .unwrap();
    }

    let mut builder = Response::builder()
        .status(status)
        .header("Content-Type", content_type)
        .header("Access-Control-Allow-Origin", "*")
        .header("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges")
        .header("Accept-Ranges", "bytes");

    if let Some(cr) = resp.headers().get("content-range").and_then(|v| v.to_str().ok()) {
        builder = builder.header("Content-Range", cr);
    }
    if let Some(cl) = resp.headers().get("content-length").and_then(|v| v.to_str().ok()) {
        builder = builder.header("Content-Length", cl);
    }

    builder
        .body(Body::from_stream(resp.bytes_stream()))
        .unwrap_or_else(|_| {
            Response::builder()
                .status(StatusCode::BAD_GATEWAY)
                .header("Access-Control-Allow-Origin", "*")
                .body(Body::from("Stream proxy error"))
                .unwrap()
        })
}

async fn handle_subtitle(
    State(state): State<Arc<ProxyState>>,
    Query(q): Query<ProxyQuery>,
) -> Response {
    let target = q.url.trim();
    if !target.starts_with("http://") && !target.starts_with("https://") {
        return Response::builder()
            .status(StatusCode::BAD_REQUEST)
            .header("Access-Control-Allow-Origin", "*")
            .body(Body::from("WEBVTT\n\n"))
            .unwrap();
    }
    let mut req = state.client.get(target).header("User-Agent", DEFAULT_UA);
    if let Some(ref r) = q.referer {
        if !r.is_empty() {
            req = req.header("Referer", r);
        }
    }
    let text = match req.send().await {
        Ok(r) => r.text().await.unwrap_or_default(),
        Err(_) => String::new(),
    };
    let trimmed = text.trim_start_matches('\u{FEFF}').trim_start();
    let vtt = if trimmed.starts_with("WEBVTT") {
        trimmed.to_string()
    } else {
        let normalized = trimmed.replace("\r\n", "\n");
        static TS_RE: std::sync::OnceLock<Regex> = std::sync::OnceLock::new();
        let ts_re = TS_RE.get_or_init(|| Regex::new(r"(\d{1,2}:\d{2}:\d{2}),(\d{3})").unwrap());
        let converted = ts_re.replace_all(&normalized, "$1.$2");
        format!("WEBVTT\n\n{converted}")
    };
    Response::builder()
        .status(StatusCode::OK)
        .header("Content-Type", "text/vtt; charset=utf-8")
        .header("Access-Control-Allow-Origin", "*")
        .body(Body::from(vtt))
        .unwrap()
}

pub async fn start_proxy_server(client: Client) -> u16 {
    let listener = TcpListener::bind("127.0.0.1:0")
        .await
        .expect("Failed to bind local proxy");
    let port = listener.local_addr().unwrap().port();
    let state = Arc::new(ProxyState { client, port });
    let app = Router::new()
        .route("/proxy", get(handle_proxy))
        .route("/subtitle", get(handle_subtitle))
        .with_state(state);

    tokio::spawn(async move {
        let _ = axum::serve(listener, app).await;
    });
    port
}
