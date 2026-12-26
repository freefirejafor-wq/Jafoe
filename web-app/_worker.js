// CineNova Cloudflare Pages Advanced Worker (_worker.js)
// Serves:
//  - /api/wefeed-h5api-bff/* -> MovieBox H5 API proxy (6-mirror failover, rotating BD IP, Mobile BFF fallback)
//  - /stream?url=...         -> Video/HLS/Subtitle proxy (full HTTP Range 206 for iOS Safari, HLS rewrite, SRT->VTT)
//  - /*                      -> Static CineNova PWA assets via env.ASSETS

const HOSTS = [
  "https://h5-api.aoneroom.com",
  "https://movieboxhd.net",
  "https://moviebox01.com",
  "https://themoviebox.xyz",
  "https://movie-box.co",
  "https://h5.aoneroom.com",
];

const UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

const BD_PREFIXES = ["103.108.140", "103.120.202", "103.106.238", "27.147.131", "103.137.168"];

function randomBdIp() {
  const p = BD_PREFIXES[Math.floor(Math.random() * BD_PREFIXES.length)];
  return `${p}.${2 + Math.floor(Math.random() * 250)}`;
}

let cachedBearer = "";
let cachedBearerAt = 0;

function md5bytes(bytes) {
  const len = bytes.length;
  const words = new Int32Array((((len + 8) >>> 6) + 1) * 16);
  for (let i = 0; i < len; i++) words[i >>> 2] |= bytes[i] << ((i % 4) * 8);
  words[len >>> 2] |= 0x80 << ((len % 4) * 8);
  words[words.length - 2] = len * 8;
  const s = [7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21];
  const k = new Int32Array(64);
  for (let i = 0; i < 64; i++) k[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 0x100000000) | 0;
  let a0 = 0x67452301 | 0, b0 = 0xefcdab89 | 0, c0 = 0x98badcfe | 0, d0 = 0x10325476 | 0;
  for (let i = 0; i < words.length; i += 16) {
    let a = a0, b = b0, c = c0, d = d0;
    for (let j = 0; j < 64; j++) {
      let f, g;
      if (j < 16) { f = (b & c) | (~b & d); g = j; }
      else if (j < 32) { f = (d & b) | (~d & c); g = (5 * j + 1) % 16; }
      else if (j < 48) { f = b ^ c ^ d; g = (3 * j + 5) % 16; }
      else { f = c ^ (b | ~d); g = (7 * j) % 16; }
      const shift = s[((j >>> 4) << 2) + (j & 3)];
      const sum = (a + f + k[j] + words[i + g]) | 0;
      a = d; d = c; c = b;
      b = (b + ((sum << shift) | (sum >>> (32 - shift)))) | 0;
    }
    a0 = (a0 + a) | 0; b0 = (b0 + b) | 0; c0 = (c0 + c) | 0; d0 = (d0 + d) | 0;
  }
  const out = new Uint8Array(16);
  [a0, b0, c0, d0].forEach((n, idx) => {
    for (let b = 0; b < 4; b++) out[idx * 4 + b] = (n >>> (b * 8)) & 0xff;
  });
  return out;
}

function md5hex(str) {
  return Array.from(md5bytes(new TextEncoder().encode(str)))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function hmacMd5B64(keyBytes, msgStr) {
  const blockSize = 64;
  let k = keyBytes.length > blockSize ? md5bytes(keyBytes) : keyBytes;
  const oPad = new Uint8Array(blockSize).fill(0x5c);
  const iPad = new Uint8Array(blockSize).fill(0x36);
  for (let i = 0; i < k.length; i++) {
    oPad[i] ^= k[i];
    iPad[i] ^= k[i];
  }
  const msgBytes = new TextEncoder().encode(msgStr);
  const inner = new Uint8Array(blockSize + msgBytes.length);
  inner.set(iPad, 0);
  inner.set(msgBytes, blockSize);
  const innerHash = md5bytes(inner);
  const outer = new Uint8Array(blockSize + 16);
  outer.set(oPad, 0);
  outer.set(innerHash, blockSize);
  const digest = md5bytes(outer);
  let bin = "";
  for (const b of digest) bin += String.fromCharCode(b);
  return btoa(bin);
}

// Signed Mobile BFF client (immune to Cloudflare H5 egress 429s)
const MOBILE_HOSTS = ["https://api6.aoneroom.com", "https://api5.aoneroom.com", "https://api4.aoneroom.com"];
const MOBILE_KEY_BYTES = Uint8Array.from(atob("76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O"), (c) => c.charCodeAt(0));
const MOBILE_CERT = "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410";
let mobileToken = "";
let mobileTokenAt = 0;

async function mobileFetch(path, params = {}, method = "GET", bodyObj = null, retryAuth = true) {
  if (!mobileToken || Date.now() - mobileTokenAt > 20 * 60 * 1000) {
    if (path !== "/wefeed-mobile-bff/user-api/visitor-login") {
      try {
        const login = await mobileFetch("/wefeed-mobile-bff/user-api/visitor-login", {}, "POST", {}, false);
        if (login && login.data && login.data.token) {
          mobileToken = login.data.token;
          mobileTokenAt = Date.now();
        }
      } catch {}
    }
  }
  const qPairs = Object.entries(params)
    .filter(([, v]) => v !== undefined && v !== null && String(v) !== "")
    .sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0));
  const qs = qPairs.map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`).join("&");
  const canon = path + (qPairs.length ? "?" + qPairs.map(([k, v]) => `${k}=${v}`).join("&") : "");
  const bodyStr = method === "POST" ? JSON.stringify(bodyObj || {}) : null;
  const bodyLen = bodyStr !== null ? String(new TextEncoder().encode(bodyStr).length) : "";
  const bodyHash = bodyStr !== null ? md5hex(bodyStr.slice(0, 102400)) : "";

  for (const host of MOBILE_HOSTS) {
    try {
      const ts = Date.now();
      const ct = `${ts},${md5hex(String(ts).split("").reverse().join(""))}`;
      const stamp = `${Math.floor(ts / 1000)}${String(ts % 1000).padStart(3, "0")}000${Math.floor(Math.random() * 999)}`;
      const buildTag = `${stamp}.${md5hex(MOBILE_CERT + "oneroom" + stamp)}`;
      const canonical = `${method}\napplication/json\napplication/json\n${bodyLen}\n${ts}\n${bodyHash}\n${canon}`;
      const sig = `${ts}|2|${hmacMd5B64(MOBILE_KEY_BYTES, canonical)}`;
      const info = JSON.stringify({
        package_name: "com.community.oneroom",
        version_name: "4.0.02",
        version_code: 50020126,
        os: "android",
        os_version: "12",
        install_ch: "ps",
        device_id: "cinenova9876543210",
        install_store: "ps",
        gaid: "12345678-1234-1234-1234-123456789012",
        brand: "Redmi",
        model: "2201117TG",
        system_language: "en",
        net: "NETWORK_WIFI",
        region: "US",
        timezone: "Asia/Dhaka",
        sp_code: "40401",
        "X-Play-Mode": "2",
        "X-Client-Build": buildTag,
      });
      const headers = {
        "User-Agent": "com.community.oneroom/50020126 (Linux; U; Android 12; en_US; 2201117TG; Build/S1B.220414.015; Cronet/135.0.7012.3)",
        Accept: "application/json",
        "Content-Type": "application/json",
        "x-client-token": ct,
        "x-tr-signature": sig,
        "x-client-build": buildTag,
        "x-client-info": info,
        "X-M-Version": "4.0.02",
        "x-client-status": "0",
        "x-forwarded-for": randomBdIp(),
      };
      if (mobileToken && path !== "/wefeed-mobile-bff/user-api/visitor-login") {
        headers["Authorization"] = `Bearer ${mobileToken}`;
      }
      const res = await fetch(`${host}${path}${qs ? "?" + qs : ""}`, {
        method,
        headers,
        body: bodyStr,
      });
      if ((res.status === 401 || res.status === 441) && retryAuth) {
        mobileToken = "";
        return mobileFetch(path, params, method, bodyObj, false);
      }
      if (res.ok) {
        const j = await res.json();
        if (j && (j.code === 0 || j.data)) return j;
      }
    } catch {}
  }
  return null;
}

async function mobileFallback(upstreamPath, reqUrl, bodyText) {
  try {
    if (upstreamPath === "/wefeed-h5api-bff/detail") {
      const sid = reqUrl.searchParams.get("subjectId") || "";
      if (!sid) return null;
      const [det, sea] = await Promise.all([
        mobileFetch("/wefeed-mobile-bff/subject-api/get", { subjectId: sid }),
        mobileFetch("/wefeed-mobile-bff/subject-api/season-info/v2", { subjectId: sid, isVip: "true" }),
      ]);
      if (!det || !det.data) return null;
      return {
        code: 0,
        message: "ok",
        data: {
          subject: det.data,
          resource: { seasons: (sea && sea.data && sea.data.seasons) || [] },
        },
      };
    }
    if (upstreamPath === "/wefeed-h5api-bff/subject/play" || upstreamPath === "/wefeed-h5api-bff/subject/download") {
      const sid = reqUrl.searchParams.get("subjectId") || "";
      const se = reqUrl.searchParams.get("se") || "0";
      const ep = reqUrl.searchParams.get("ep") || "0";
      if (!sid) return null;
      const [playInfo, resInfo] = await Promise.all([
        mobileFetch("/wefeed-mobile-bff/subject-api/play-info/v2", { subjectId: sid, se, ep, isVip: "true" }),
        mobileFetch("/wefeed-mobile-bff/subject-api/resource/v2", { subjectId: sid, se, ep, resolution: "1080" }),
      ]);
      const streams = (playInfo && playInfo.data && playInfo.data.streams) || [];
      const downloads = (resInfo && resInfo.data && (resInfo.data.downloads || resInfo.data.list)) || [];
      const captions = (playInfo && playInfo.data && playInfo.data.captions) ||
        (resInfo && resInfo.data && resInfo.data.captions) || [];
      if (streams.length || downloads.length) {
        return { code: 0, message: "ok", data: { streams, downloads, captions } };
      }
    }
    if (upstreamPath === "/wefeed-h5api-bff/subject/trending") {
      const page = reqUrl.searchParams.get("page") || "1";
      const j = await mobileFetch("/wefeed-mobile-bff/subject-api/trending", { page, perPage: "24" });
      if (j && j.data) return j;
    }
    if (upstreamPath === "/wefeed-h5api-bff/subject/search" && bodyText) {
      const b = JSON.parse(bodyText);
      const j = await mobileFetch("/wefeed-mobile-bff/subject-api/search/v2", {}, "POST", {
        keyword: b.keyword || "",
        page: Number(b.page || 1),
        perPage: Number(b.perPage || 24),
        subjectType: Number(b.subjectType || 0),
      });
      if (j && j.data) {
        const items = [];
        for (const r of j.data.results || []) {
          for (const sub of r.subjects || []) items.push(sub);
        }
        return { code: 0, message: "ok", data: { items: items.length ? items : (j.data.items || []) } };
      }
    }
  } catch {}
  return null;
}

function makeClientToken() {
  const ts = String(Date.now());
  return `${ts},${md5hex(ts.split("").reverse().join(""))}`;
}

async function ensureBearer(host) {
  if (cachedBearer && Date.now() - cachedBearerAt < 10 * 60 * 1000) return cachedBearer;
  try {
    const ip = randomBdIp();
    const res = await fetch(`${host}/wefeed-h5api-bff/subject/everyone-search`, {
      headers: {
        "User-Agent": UA,
        Accept: "application/json",
        Origin: host,
        Referer: `${host}/`,
        "X-Client-Info": '{"timezone":"Asia/Dhaka"}',
        "X-Vip-Restrict": "0",
        "X-Client-Token": makeClientToken(),
        "X-Forwarded-For": ip,
        "X-Real-IP": ip,
      },
    });
    const xUser = res.headers.get("x-user");
    if (xUser) {
      const parsed = JSON.parse(xUser);
      if (parsed && parsed.token) {
        cachedBearer = parsed.token;
        cachedBearerAt = Date.now();
        return cachedBearer;
      }
    }
    const sc = res.headers.get("set-cookie") || "";
    const m = sc.match(/(?:^|;\s*)token=([^;]+)/);
    if (m && m[1]) {
      cachedBearer = m[1];
      cachedBearerAt = Date.now();
      return cachedBearer;
    }
  } catch {}
  return "";
}

function jsonHeaders(extra = {}) {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type",
    "Content-Type": "application/json; charset=utf-8",
    ...extra,
  };
}

async function handleApi(request, reqUrl) {
  if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: jsonHeaders() });
  const upstreamPath = reqUrl.pathname.replace(/^\/api/, "");
  if (!upstreamPath.startsWith("/wefeed-h5api-bff/")) {
    return new Response(JSON.stringify({ code: 403, message: "Path not allowed" }), {
      status: 403,
      headers: jsonHeaders(),
    });
  }
  const queryStr = reqUrl.search || "";
  const bodyText = request.method === "POST" ? await request.text() : null;
  const needsBearer =
    request.method === "POST" ||
    upstreamPath.includes("/subject/play") ||
    upstreamPath.includes("/subject/download");

  let lastStatus = 502;
  let lastBody = JSON.stringify({ code: 502, message: "Upstream unavailable" });

  for (const host of HOSTS) {
    try {
      const ip = randomBdIp();
      const headers = {
        "User-Agent": UA,
        Accept: "application/json",
        Origin: host,
        Referer: `${host}/`,
        "X-Client-Info": '{"timezone":"Asia/Dhaka"}',
        "X-Vip-Restrict": "0",
        "X-Request-Lang": "en",
        "X-Forwarded-For": ip,
        "X-Real-IP": ip,
      };
      if (request.method === "POST") headers["Content-Type"] = "application/json";
      if (upstreamPath.includes("/subject/play") || upstreamPath.includes("/subject/download")) {
        const sid = reqUrl.searchParams.get("subjectId") || "";
        const dp = reqUrl.searchParams.get("detailPath") || "movie";
        headers["Referer"] = `${host}/movies/${dp}?id=${sid}`;
        headers["x-fetc-url"] = "h5sec";
        headers["x-fetch-thief"] = "everyday";
      }
      if (needsBearer) {
        const tok = await ensureBearer(host);
        if (tok) headers["Authorization"] = `Bearer ${tok}`;
        else headers["X-Client-Token"] = makeClientToken();
      } else {
        headers["X-Client-Token"] = makeClientToken();
      }

      const res = await fetch(`${host}${upstreamPath}${queryStr}`, {
        method: request.method,
        headers,
        body: bodyText,
      });
      const text = await res.text();
      if (res.ok && text && text.includes('"data"')) {
        return new Response(text, {
          status: 200,
          headers: jsonHeaders({
            "X-CN-Engine": "h5",
            "Cache-Control":
              request.method === "GET" && !upstreamPath.includes("/play") && !upstreamPath.includes("/download")
                ? "public, max-age=180"
                : "no-store",
          }),
        });
      }
      lastStatus = res.status;
      lastBody = text || lastBody;
      if (res.status === 401 || res.status === 400) cachedBearer = "";
    } catch {}
  }

  // Fallback to signed Mobile BFF (never rate-limited on Cloudflare Workers!)
  const mob = await mobileFallback(upstreamPath, reqUrl, bodyText);
  if (mob) {
    return new Response(JSON.stringify(mob), {
      status: 200,
      headers: jsonHeaders({ "X-CN-Engine": "mobile-bff" }),
    });
  }

  return new Response(lastBody, { status: lastStatus, headers: jsonHeaders() });
}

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
    ) return false;
    return true;
  } catch {
    return false;
  }
}

function srtToVtt(text) {
  const clean = text.replace(/^\uFEFF/, "").replace(/\r\n?/g, "\n");
  if (clean.trimStart().startsWith("WEBVTT")) return clean;
  return (
    "WEBVTT\n\n" +
    clean.replace(
      /(\d{2}:\d{2}:\d{2}),(\d{3})\s*-->\s*(\d{2}:\d{2}:\d{2}),(\d{3})/g,
      "$1.$2 --> $3.$4"
    )
  );
}

function rewriteHlsPlaylist(playlistText, baseUrl, proxyOrigin, referer) {
  const base = new URL(baseUrl);
  return playlistText
    .split(/\r?\n/)
    .map((line) => {
      const trimmed = line.trim();
      if (!trimmed) return line;
      if (trimmed.startsWith("#")) {
        return line.replace(/URI="([^"]+)"/g, (_, uri) => {
          try {
            const abs = new URL(uri, base).toString();
            return `URI="${proxyOrigin}/stream?url=${encodeURIComponent(abs)}&ref=${encodeURIComponent(referer)}"`;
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

async function handleStream(request, reqUrl) {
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
  const target = reqUrl.searchParams.get("url") || "";
  const mode = (reqUrl.searchParams.get("mode") || "").toLowerCase();
  const ref = reqUrl.searchParams.get("ref") || "https://movieboxhd.net/";
  const dlName = reqUrl.searchParams.get("dl") || "";
  if (!isSafeRemoteUrl(target)) return new Response("Invalid stream URL", { status: 400 });

  const MOBILE_UA =
    "com.community.oneroom/50020126 (Linux; U; Android 12; en_US; 2201117TG; Build/S1B.220414.015; Cronet/135.0.7012.3)";
  const range = request.headers.get("Range");

  // Try optimal CDN header profiles without unsolicited Origin (which triggers CDN 429/403).
  const profiles = mode === "mobile"
    ? [
        { "User-Agent": MOBILE_UA, Accept: "*/*" },
        { "User-Agent": UA, Accept: "*/*", Referer: ref },
        { "User-Agent": UA, Accept: "*/*" },
      ]
    : [
        { "User-Agent": UA, Accept: "*/*", Referer: ref },
        { "User-Agent": MOBILE_UA, Accept: "*/*" },
        { "User-Agent": UA, Accept: "*/*" },
      ];

  let upstream = null;
  for (const prof of profiles) {
    const upstreamHeaders = new Headers(prof);
    if (range && mode !== "sub" && mode !== "hls") upstreamHeaders.set("Range", range);
    const res = await fetch(target, {
      method: request.method === "HEAD" ? "HEAD" : "GET",
      headers: upstreamHeaders,
      redirect: "follow",
    });
    upstream = res;
    if (res.ok || res.status === 206) break;
  }

  if (!upstream || (!upstream.ok && upstream.status !== 206)) {
    return new Response(`Upstream HTTP ${upstream ? upstream.status : 502}`, {
      status: upstream ? upstream.status : 502,
    });
  }

  const lowerTarget = target.toLowerCase().split("?")[0];
  const ct = upstream.headers.get("content-type") || "";
  if (mode === "sub" || lowerTarget.endsWith(".srt") || lowerTarget.endsWith(".vtt")) {
    const vtt = srtToVtt(await upstream.text());
    return new Response(vtt, {
      status: 200,
      headers: {
        "Content-Type": "text/vtt; charset=utf-8",
        "Access-Control-Allow-Origin": "*",
        "Cache-Control": "public, max-age=3600",
      },
    });
  }
  if (mode === "hls" || lowerTarget.endsWith(".m3u8") || ct.includes("mpegurl")) {
    const rewritten = rewriteHlsPlaylist(await upstream.text(), upstream.url || target, reqUrl.origin, ref);
    return new Response(rewritten, {
      status: 200,
      headers: {
        "Content-Type": "application/vnd.apple.mpegurl",
        "Access-Control-Allow-Origin": "*",
        "Cache-Control": "no-store",
      },
    });
  }

  const outHeaders = new Headers({
    "Access-Control-Allow-Origin": "*",
    "Accept-Ranges": "bytes",
    "Content-Type": ct || "video/mp4",
  });
  const cl = upstream.headers.get("content-length");
  if (cl) outHeaders.set("Content-Length", cl);
  const cr = upstream.headers.get("content-range");
  if (cr) outHeaders.set("Content-Range", cr);
  if (dlName) {
    const safeName = dlName.replace(/[^a-zA-Z0-9._ -]/g, "").trim() || "CineNova-Video.mp4";
    outHeaders.set("Content-Disposition", `attachment; filename="${safeName}"`);
  }
  return new Response(upstream.body, { status: upstream.status, headers: outHeaders });
}

export default {
  async fetch(request, env) {
    const reqUrl = new URL(request.url);
    if (reqUrl.pathname.startsWith("/api/")) {
      return handleApi(request, reqUrl);
    }
    if (reqUrl.pathname === "/stream") {
      return handleStream(request, reqUrl);
    }
    return env.ASSETS.fetch(request);
  },
};
