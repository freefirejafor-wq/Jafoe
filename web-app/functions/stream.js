// Cloudflare Pages Function: Video, HLS & Subtitle streaming proxy for iPhone Safari / Web.
// Supports HTTP Range (206 Partial Content), HLS manifest rewriting, and SRT->WebVTT conversion.

const UA =
  "Mozilla/5.0 (iPhone; CPU iPhone OS 17_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Mobile/15E148 Safari/604.1";

function isSafeRemoteUrl(raw) {
  try {
    const u = new URL(raw);
    if (u.protocol !== "https:" && u.protocol !== "http:") return false;
    const h = u.hostname.toLowerCase();
    if (
      h === "localhost" ||
      h.endsWith(".local") ||
      /^127\./.test(h) ||
      /^10\./.test(h) ||
      /^192\.168\./.test(h) ||
      /^172\.(1[6-9]|2\d|3[01])\./.test(h)
    ) {
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

function srtToVtt(text) {
  const clean = text.replace(/^\uFEFF/, "").replace(/\r\n?/g, "\n");
  if (clean.trimStart().startsWith("WEBVTT")) return clean;
  const converted = clean.replace(
    /(\d{2}:\d{2}:\d{2}),(\d{3})\s*-->\s*(\d{2}:\d{2}:\d{2}),(\d{3})/g,
    "$1.$2 --> $3.$4"
  );
  return "WEBVTT\n\n" + converted;
}

function rewriteHlsPlaylist(playlistText, baseUrl, proxyOrigin, referer) {
  const base = new URL(baseUrl);
  const lines = playlistText.split(/\r?\n/);
  return lines
    .map((line) => {
      const trimmed = line.trim();
      if (!trimmed) return line;
      if (trimmed.startsWith("#")) {
        return line.replace(/URI="([^"]+)"/g, (_, uri) => {
          try {
            const abs = new URL(uri, base).toString();
            const proxied = `${proxyOrigin}/stream?url=${encodeURIComponent(abs)}&ref=${encodeURIComponent(referer)}`;
            return `URI="${proxied}"`;
          } catch {
            return `URI="${uri}"`;
          }
        });
      }
      try {
        const abs = new URL(trimmed, base).toString();
        const isM3u8 = abs.toLowerCase().includes(".m3u8");
        return `${proxyOrigin}/stream?url=${encodeURIComponent(abs)}&ref=${encodeURIComponent(referer)}${isM3u8 ? "&mode=hls" : ""}`;
      } catch {
        return line;
      }
    })
    .join("\n");
}

export async function onRequest(context) {
  const { request } = context;
  if (request.method === "OPTIONS") {
    return new Response(null, {
      status: 204,
      headers: {
        "Access-Control-Allow-Origin": "*",
        "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
        "Access-Control-Allow-Headers": "Range",
      },
    });
  }

  const reqUrl = new URL(request.url);
  const target = reqUrl.searchParams.get("url") || "";
  const mode = (reqUrl.searchParams.get("mode") || "").toLowerCase();
  const ref = reqUrl.searchParams.get("ref") || "https://movieboxhd.net/";
  const dlName = reqUrl.searchParams.get("dl") || "";

  if (!isSafeRemoteUrl(target)) {
    return new Response("Invalid stream URL", { status: 400 });
  }

  const upstreamHeaders = new Headers({
    "User-Agent": UA,
    Accept: "*/*",
    Referer: ref,
    Origin: new URL(ref).origin,
  });

  const range = request.headers.get("Range");
  if (range && mode !== "sub" && mode !== "hls") {
    upstreamHeaders.set("Range", range);
  }

  const upstream = await fetch(target, {
    method: request.method === "HEAD" ? "HEAD" : "GET",
    headers: upstreamHeaders,
    redirect: "follow",
  });

  if (!upstream.ok && upstream.status !== 206) {
    return new Response(`Upstream HTTP ${upstream.status}`, { status: upstream.status });
  }

  const lowerTarget = target.toLowerCase().split("?")[0];
  const ct = upstream.headers.get("content-type") || "";

  // Subtitle mode: convert SRT to WebVTT for native iOS Safari <track>
  if (mode === "sub" || lowerTarget.endsWith(".srt") || lowerTarget.endsWith(".vtt")) {
    const rawText = await upstream.text();
    const vtt = srtToVtt(rawText);
    return new Response(vtt, {
      status: 200,
      headers: {
        "Content-Type": "text/vtt; charset=utf-8",
        "Access-Control-Allow-Origin": "*",
        "Cache-Control": "public, max-age=3600",
      },
    });
  }

  // HLS playlist mode: rewrite segments & sub-manifests through /stream
  if (
    mode === "hls" ||
    lowerTarget.endsWith(".m3u8") ||
    ct.includes("mpegurl")
  ) {
    const text = await upstream.text();
    const rewritten = rewriteHlsPlaylist(text, upstream.url || target, reqUrl.origin, ref);
    return new Response(rewritten, {
      status: 200,
      headers: {
        "Content-Type": "application/vnd.apple.mpegurl",
        "Access-Control-Allow-Origin": "*",
        "Cache-Control": "no-store",
      },
    });
  }

  // Direct MP4 / TS / Video binary pass-through with full Range (206) support for iOS Safari
  const outHeaders = new Headers({
    "Access-Control-Allow-Origin": "*",
    "Accept-Ranges": "bytes",
    "Content-Type": ct || "video/mp4",
  });
  const contentLength = upstream.headers.get("content-length");
  if (contentLength) outHeaders.set("Content-Length", contentLength);
  const contentRange = upstream.headers.get("content-range");
  if (contentRange) outHeaders.set("Content-Range", contentRange);
  if (dlName) {
    const safeName = dlName.replace(/[^a-zA-Z0-9._ -]/g, "").trim() || "CineNova-Video.mp4";
    outHeaders.set("Content-Disposition", `attachment; filename="${safeName}"`);
  }

  return new Response(upstream.body, {
    status: upstream.status,
    headers: outHeaders,
  });
}
