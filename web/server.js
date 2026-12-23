/**
 * CineNova Web PWA — Zero-dependency Node.js Server (Static PWA + MovieBox API + Range Video Proxy)
 *
 * Works on non-Cloudflare free hosts (Render.com, Koyeb, Railway, VPS, or local PC)
 * where MovieBox API and EdgeNext video CDN are not rate-limited by Cloudflare ASN blocks.
 *
 * Start: node server.js (from web/ directory, or node web/server.js from repo root)
 */

const http = require("node:http");
const fs = require("node:fs");
const path = require("node:path");
const crypto = require("node:crypto");
const { Readable } = require("node:stream");

const PORT = Number(process.env.PORT || 3000);
const WEB_DIR = __dirname;
const ALLOWED_ORIGIN = process.env.ALLOWED_ORIGIN || "*";

const HOSTS = [
  "https://movieboxhd.net",
  "https://moviebox01.com",
  "https://themoviebox.xyz",
  "https://h5-api.aoneroom.com",
  "https://movie-box.co",
];

const STREAM_REFERERS = [
  "https://movieboxhd.net/",
  "https://moviebox01.com/",
  "https://themoviebox.xyz/",
  "https://123movienow.cc/",
];

const UA =
  "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

const MIME_TYPES = {
  ".html": "text/html; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".ico": "image/x-icon",
  ".webmanifest": "application/manifest+json",
};

function cleanSectionTitle(raw) {
  return String(raw || "")
    .replace(/^[\u{1F000}-\u{1FAFF}\u2600-\u27BF\uFE0F\u200D\s]+/gu, "")
    .trim();
}

function isPromoBannerItem(raw) {
  const subj = raw?.subject || {};
  const title = pickStr(raw, ["title", "name"]) || pickStr(subj, ["title", "name"]);
  const tLow = title.toLowerCase();
  if (!subj?.subjectId && !subj?.id && !pickStr(raw, ["subjectId"])) {
    if (
      tLow.includes("install") ||
      tLow.includes("ইনস্টল") ||
      tLow.includes("join") ||
      tLow.includes("community") ||
      tLow.includes("communities") ||
      tLow.includes("vip") ||
      tLow.includes("telegram") ||
      tLow.includes("whatsapp")
    ) {
      return true;
    }
  }
  return (
    tLow.includes("join moviebox") ||
    tLow.includes("আপনার টিভিতে ইনস্টল") ||
    tLow.includes("get the vip") ||
    tLow.includes("install on tv")
  );
}

function corsHeaders(extra = {}) {
  return {
    "Access-Control-Allow-Origin": ALLOWED_ORIGIN,
    "Access-Control-Allow-Methods": "GET, HEAD, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Range, Authorization",
    "Access-Control-Expose-Headers": "Content-Length, Content-Range, Accept-Ranges, Content-Type",
    ...extra,
  };
}

function sendJson(res, data, status = 200, cacheSec = 0) {
  const body = JSON.stringify(data);
  res.writeHead(
    status,
    corsHeaders({
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": cacheSec > 0 ? `public, max-age=${cacheSec}` : "no-store",
      "Content-Length": Buffer.byteLength(body),
    })
  );
  res.end(body);
}

function clientToken() {
  const ts = Math.floor(Date.now() / 1000).toString();
  const rev = ts.split("").reverse().join("");
  const hex = crypto.createHash("md5").update(rev).digest("hex");
  return `${ts},${hex}`;
}

function isSafeExternalUrl(raw) {
  try {
    const u = new URL(raw);
    if (u.protocol !== "https:" && u.protocol !== "http:") return false;
    const h = u.hostname.toLowerCase();
    if (
      h === "localhost" ||
      h === "127.0.0.1" ||
      h === "::1" ||
      h.endsWith(".local") ||
      /^10\./.test(h) ||
      /^192\.168\./.test(h) ||
      /^169\.254\./.test(h) ||
      /^172\.(1[6-9]|2\d|3[0-1])\./.test(h)
    ) {
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

function pickStr(obj, keys) {
  if (!obj) return "";
  for (const k of keys) {
    const v = obj[k];
    if (typeof v === "string") {
      const t = v.trim();
      if (t && t.toLowerCase() !== "null") return t;
    } else if (typeof v === "number" && Number.isFinite(v)) {
      return String(v);
    }
  }
  return "";
}

function pickImg(obj, keys) {
  if (!obj) return "";
  for (const k of keys) {
    const v = obj[k];
    if (typeof v === "string" && v.startsWith("http")) return v.trim();
    if (v && typeof v === "object") {
      const nested = pickStr(v, ["url", "src", "image", "cover"]);
      if (nested.startsWith("http")) return nested;
    }
  }
  return "";
}

function parseSubject(raw) {
  const s = raw?.subject || raw;
  if (!s) return null;
  const title = pickStr(s, ["title", "name", "subjectTitle"]);
  const id = pickStr(s, ["subjectId", "id", "slug"]);
  if (!title || !id) return null;

  const stype = Number(s.subjectType || 1);
  const detailPath = pickStr(s, ["detailPath", "url", "slug"]);
  const dpLower = detailPath.toLowerCase();
  let mediaType = "MOVIE";
  if (stype === 2) mediaType = "SERIES";
  else if (stype === 7 || dpLower.includes("anime")) mediaType = "ANIME";
  else if (dpLower.includes("drama")) mediaType = "DRAMA";

  let genres = [];
  const gRaw = s.genre ?? s.genres;
  if (Array.isArray(gRaw)) {
    genres = gRaw.map((x) => String(x || "").trim()).filter(Boolean);
  } else if (typeof gRaw === "string") {
    genres = gRaw.split(",").map((x) => x.trim()).filter(Boolean);
  }

  const poster = pickImg(s, ["cover", "poster", "posterUrl", "image"]) || pickImg(raw, ["image", "cover"]);
  const backdrop = pickImg(s, ["image", "banner", "backdrop", "cover"]) || poster;
  const release = pickStr(s, ["releaseDate", "year"]);
  const year = release.match(/\b(19|20)\d{2}\b/)?.[0] || "";
  const rating = pickStr(s, ["imdbRatingValue", "rating", "score"]);
  const desc = pickStr(s, ["description", "overview", "plot", "synopsis"]);
  const lang = pickStr(s, ["countryName", "lanName", "language"]);

  return {
    id,
    title,
    detailPath,
    mediaType,
    genres,
    poster,
    backdrop,
    year,
    rating,
    desc,
    lang,
    source: "moviebox",
  };
}

function parseList(data) {
  const candidates = [
    data?.items,
    data?.subjectList,
    data?.list,
    data?.results,
    data?.subjects,
  ];
  for (const arr of candidates) {
    if (Array.isArray(arr) && arr.length > 0) {
      return arr.map(parseSubject).filter((x) => x && (x.poster || x.backdrop));
    }
  }
  return [];
}

function dedupeItems(items) {
  const seen = new Set();
  const out = [];
  for (const it of items) {
    if (!it?.id || seen.has(it.id)) continue;
    seen.add(it.id);
    out.push(it);
  }
  return out;
}

function randomBdIp() {
  const subnets = ["103.106.238", "118.179.100", "27.147.140", "202.4.96", "103.230.104"];
  const s = subnets[Math.floor(Math.random() * subnets.length)];
  const d = 2 + Math.floor(Math.random() * 250);
  return `${s}.${d}`;
}

async function mbGet(apiPath, params = {}, referer = "https://movieboxhd.net/") {
  const token = clientToken();
  const qs = new URLSearchParams(params).toString();
  const bdIp = randomBdIp();
  let lastErr = "Upstream unavailable";

  for (const host of HOSTS) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 8000);
    try {
      const hostRef = referer.startsWith("https://")
        ? referer.replace(/^https:\/\/[^/]+/, host)
        : `${host}/`;
      const url = `${host}${apiPath}${qs ? `?${qs}` : ""}`;
      const res = await fetch(url, {
        signal: controller.signal,
        headers: {
          "User-Agent": UA,
          Accept: "application/json",
          Referer: hostRef,
          Origin: host,
          "X-Client-Info": JSON.stringify({ timezone: "Asia/Dhaka" }),
          "X-Vip-Restrict": "0",
          "X-No-High-Risk-Restrict": "1",
          "X-Request-Lang": "en",
          "X-Client-Token": token,
          "X-Forwarded-For": bdIp,
          "X-Real-IP": bdIp,
        },
      });
      if (!res.ok) {
        lastErr = `${host} HTTP ${res.status}`;
        continue;
      }
      const json = await res.json();
      if (json && json.data) return json;
    } catch (e) {
      lastErr = String(e?.message || e);
    } finally {
      clearTimeout(timer);
    }
  }
  throw new Error(lastErr);
}

async function fetchBearer(host) {
  try {
    const token = clientToken();
    const res = await fetch(`${host}/wefeed-h5api-bff/subject/everyone-search`, {
      headers: {
        "User-Agent": UA,
        Accept: "application/json",
        Referer: `${host}/`,
        Origin: host,
        "X-Client-Info": JSON.stringify({ timezone: "Asia/Dhaka" }),
        "X-Client-Token": token,
        "X-Forwarded-For": randomBdIp(),
      },
    });
    const xu = res.headers.get("x-user");
    if (!xu) return "";
    return JSON.parse(xu)?.token || "";
  } catch {
    return "";
  }
}

async function mbPost(apiPath, body) {
  const token = clientToken();
  const bdIp = randomBdIp();
  for (const host of HOSTS) {
    for (const useBearer of [false, true]) {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 8000);
      try {
        const headers = {
          "User-Agent": UA,
          Accept: "application/json",
          "Content-Type": "application/json",
          Referer: `${host}/`,
          Origin: host,
          "X-Client-Info": JSON.stringify({ timezone: "Asia/Dhaka" }),
          "X-Vip-Restrict": "0",
          "X-No-High-Risk-Restrict": "1",
          "X-Forwarded-For": bdIp,
          "X-Real-IP": bdIp,
        };
        if (useBearer) {
          const bearer = await fetchBearer(host);
          if (!bearer) break;
          headers.Authorization = `Bearer ${bearer}`;
        } else {
          headers["X-Client-Token"] = token;
        }
        const res = await fetch(`${host}${apiPath}`, {
          method: "POST",
          signal: controller.signal,
          headers,
          body: JSON.stringify(body),
        });
        if (res.ok) {
          const json = await res.json();
          if (json && json.data) return json;
          break;
        }
        if (res.status !== 400 && res.status !== 401) break;
      } catch {
        break;
      } finally {
        clearTimeout(timer);
      }
    }
  }
  throw new Error("All upstream hosts failed");
}

function getOrigin(req) {
  const proto = String(req.headers["x-forwarded-proto"] || "http").split(",")[0].trim();
  const host = String(req.headers["x-forwarded-host"] || req.headers.host || `localhost:${PORT}`).split(",")[0].trim();
  return `${proto}://${host}`;
}

function rewriteM3u8(body, baseUrl, serverOrigin, referer) {
  const mk = (raw) => {
    let resolved = raw;
    try {
      resolved = new URL(raw, baseUrl).toString();
    } catch {
      resolved = raw;
    }
    const qs = new URLSearchParams({ url: resolved });
    if (referer) qs.set("ref", referer);
    return `${serverOrigin}/api/proxy?${qs.toString()}`;
  };
  return body
    .split(/\r?\n/)
    .map((line) => {
      const t = line.trim();
      if (!t) return "";
      if (t.startsWith("#")) {
        return line.replace(/URI="([^"]+)"/g, (_, u) => `URI="${mk(u)}"`);
      }
      return mk(t);
    })
    .join("\n");
}

async function fetchProxyUpstream(target, initialReferer, req) {
  const refererCandidates = [];
  if (initialReferer && isSafeExternalUrl(initialReferer)) refererCandidates.push(initialReferer);
  for (const r of STREAM_REFERERS) {
    if (!refererCandidates.includes(r)) refererCandidates.push(r);
  }
  const method = req.method === "HEAD" ? "HEAD" : "GET";
  const range = req.headers.range;
  let lastRes = null;

  for (const ref of refererCandidates) {
    const outHeaders = {
      "User-Agent": UA,
      Accept: "*/*",
      "Accept-Language": "en-US,en;q=0.9",
      "Accept-Encoding": "identity;q=1, *;q=0",
      "Sec-Fetch-Dest": "video",
      "Sec-Fetch-Mode": "no-cors",
      "Sec-Fetch-Site": "cross-site",
      Referer: ref,
    };
    if (range) outHeaders.Range = range;

    const upRes = await fetch(target, { method, headers: outHeaders, redirect: "follow" });
    lastRes = upRes;
    if (upRes.ok || upRes.status === 206 || upRes.status === 304) {
      return { upRes, usedReferer: ref };
    }
    if (![403, 426, 427, 429].includes(upRes.status)) {
      return { upRes, usedReferer: ref };
    }
  }
  return { upRes: lastRes, usedReferer: initialReferer };
}

async function handleProxy(req, res, reqUrl) {
  const target = (reqUrl.searchParams.get("url") || "").trim();
  const referer = (reqUrl.searchParams.get("ref") || "https://movieboxhd.net/").trim();
  if (!isSafeExternalUrl(target)) {
    return sendJson(res, { error: "Invalid or blocked URL" }, 400);
  }
  const { upRes, usedReferer } = await fetchProxyUpstream(target, referer, req);
  if (!upRes) {
    return sendJson(res, { error: "Upstream stream unavailable" }, 502);
  }
  const finalUrl = upRes.url || target;
  const ct = (upRes.headers.get("content-type") || "application/octet-stream").toLowerCase();
  const isM3u8 = finalUrl.split("?")[0].toLowerCase().endsWith(".m3u8") || ct.includes("mpegurl");

  if (isM3u8 && req.method !== "HEAD") {
    const text = await upRes.text();
    const rewritten = rewriteM3u8(text, finalUrl, getOrigin(req), usedReferer);
    res.writeHead(
      upRes.status,
      corsHeaders({
        "Content-Type": "application/vnd.apple.mpegurl",
        "Cache-Control": "no-store",
        "Content-Length": Buffer.byteLength(rewritten),
      })
    );
    return res.end(rewritten);
  }

  const outHeaders = corsHeaders({
    "Content-Type": upRes.headers.get("content-type") || "application/octet-stream",
    "Accept-Ranges": upRes.headers.get("accept-ranges") || "bytes",
  });
  for (const h of ["content-length", "content-range", "etag", "last-modified"]) {
    const val = upRes.headers.get(h);
    if (val) outHeaders[h] = val;
  }

  res.writeHead(upRes.status, outHeaders);
  if (req.method === "HEAD" || !upRes.body) return res.end();

  const nodeStream = Readable.fromWeb(upRes.body);
  req.on("close", () => nodeStream.destroy());
  nodeStream.on("error", () => res.destroy());
  nodeStream.pipe(res);
}

async function handleHome(res) {
  const [homeJson, trendJson] = await Promise.all([
    mbGet("/wefeed-h5api-bff/home", { host: "movie-box.co" }),
    mbGet("/wefeed-h5api-bff/subject/trending", { page: "1", perPage: "24" }).catch(() => null),
  ]);
  const opList = Array.isArray(homeJson?.data?.operatingList) ? homeJson.data.operatingList : [];
  let banners = [];
  const sections = [];

  for (const block of opList) {
    const type = String(block?.type || "").toUpperCase();
    const title = cleanSectionTitle(pickStr(block, ["title", "name"]));
    if (type === "BANNER" && Array.isArray(block?.banner?.items)) {
      const list = block.banner.items
        .filter((bi) => !isPromoBannerItem(bi))
        .map((bi) => {
          const parsed = parseSubject(bi);
          if (!parsed) return null;
          const img = pickImg(bi, ["image", "banner", "cover"]);
          if (img) parsed.backdrop = img;
          return parsed;
        })
        .filter(Boolean);
      banners.push(...list);
    } else if (
      type !== "SPORT_LIVE" &&
      type !== "LIVE" &&
      type !== "FILTER" &&
      Array.isArray(block?.subjects) &&
      block.subjects.length > 0
    ) {
      const low = title.toLowerCase();
      if (
        low.includes("join us") ||
        low.includes("get the vip") ||
        low.includes("hot tv channel") ||
        low.includes("early learning") ||
        low.includes("preschool") ||
        low.includes("viral shorts") ||
        low.includes("music videos")
      ) {
        continue;
      }
      const items = dedupeItems(block.subjects.map(parseSubject).filter((x) => x && (x.poster || x.backdrop)));
      if (items.length > 0 && title) {
        sections.push({ id: pickStr(block, ["opId", "id"]) || title, title, items });
      }
    }
  }

  const trending = dedupeItems(parseList(trendJson?.data));
  banners = dedupeItems(banners);
  if (banners.length === 0) banners = trending.slice(0, 8);
  sendJson(res, { banners: banners.slice(0, 10), trending, sections }, 200, 120);
}

async function handleFilter(res, reqUrl) {
  const category = (reqUrl.searchParams.get("category") || "movies").toLowerCase();
  const genre = (reqUrl.searchParams.get("genre") || "").trim();
  const page = Math.max(1, Number(reqUrl.searchParams.get("page") || 1));

  if (category === "adult" || category === "18+") {
    const [mRes, sRes] = await Promise.all([
      mbPost("/wefeed-h5api-bff/subject/filter", { channelId: 1, page, perPage: 24, sort: "Latest", genre: "Erotic" }).catch(() => null),
      mbPost("/wefeed-h5api-bff/subject/filter", { channelId: 2, page, perPage: 24, sort: "Latest", genre: "Erotic" }).catch(() => null),
    ]);
    return sendJson(res, { items: dedupeItems([...parseList(mRes?.data), ...parseList(sRes?.data)]) }, 200, 120);
  }
  if (category === "top") {
    const data = await mbGet("/wefeed-h5api-bff/subject/trending", { page: String(page), perPage: "24" });
    return sendJson(res, { items: dedupeItems(parseList(data?.data)) }, 200, 120);
  }
  const channelId =
    category === "series" || category === "tv" || category === "drama" ? 2 : category === "anime" ? 7 : 1;
  const body = { channelId, page, perPage: 24, sort: "Hottest" };
  if (genre && genre.toLowerCase() !== "all") body.genre = genre;
  const data = await mbPost("/wefeed-h5api-bff/subject/filter", body);
  sendJson(res, { items: dedupeItems(parseList(data?.data)) }, 200, 120);
}

async function handleSearch(res, reqUrl) {
  const q = (reqUrl.searchParams.get("q") || "").trim();
  const page = Math.max(1, Number(reqUrl.searchParams.get("page") || 1));
  if (!q) return sendJson(res, { items: [] });
  const data = await mbPost("/wefeed-h5api-bff/subject/search", { keyword: q, page, perPage: 24, subjectType: 0 });
  sendJson(res, { items: dedupeItems(parseList(data?.data)) }, 200, 60);
}

async function handleDetail(res, reqUrl) {
  const id = (reqUrl.searchParams.get("id") || "").trim();
  const dp = (reqUrl.searchParams.get("detailPath") || "movie").replace(/^\/+/, "");
  if (!id) return sendJson(res, { error: "Missing id" }, 400);

  const [det, rec] = await Promise.all([
    mbGet("/wefeed-h5api-bff/detail", { detailPath: dp, subjectId: id }, `https://movie-box.co/movies/${dp}?id=${id}`),
    mbGet("/wefeed-h5api-bff/subject/detail-rec", { subjectId: id, page: "1", perPage: "18" }).catch(() => null),
  ]);
  const d = det?.data || {};
  const subj = d.subject || d;
  const item = parseSubject(subj) || { id, detailPath: dp, title: "" };
  const rawSeasons = Array.isArray(d.resource?.seasons) ? d.resource.seasons : [];
  const seasons = rawSeasons.map((sn, idx) => {
    const seNum = Number(sn.se ?? sn.season ?? idx + 1);
    const maxEp = Number(sn.maxEp ?? sn.episodeCount ?? 0);
    const episodes = [];
    for (let ep = 1; ep <= Math.min(maxEp, 200); ep++) episodes.push({ number: ep, title: `Episode ${ep}` });
    return { number: seNum, maxEp, episodes };
  });
  const castRaw = Array.isArray(d.stars) ? d.stars : Array.isArray(d.cast) ? d.cast : [];
  const cast = castRaw
    .slice(0, 12)
    .map((c) => ({
      name: pickStr(c, ["name", "actorName"]),
      role: pickStr(c, ["character", "role"]),
      avatar: pickImg(c, ["avatarUrl", "avatar", "image"]),
    }))
    .filter((c) => c.name);

  sendJson(res, { item, seasons, cast, related: dedupeItems(parseList(rec?.data)) }, 200, 180);
}

async function handlePlay(req, res, reqUrl) {
  const id = (reqUrl.searchParams.get("id") || "").trim();
  const dp = (reqUrl.searchParams.get("detailPath") || "movie").replace(/^\/+/, "");
  const se = String(reqUrl.searchParams.get("se") || "0");
  const ep = String(reqUrl.searchParams.get("ep") || "0");
  if (!id) return sendJson(res, { error: "Missing id" }, 400);

  const qp = { subjectId: id, se, ep, detailPath: dp, streamSignType: "1" };
  const referer = `https://movie-box.co/movies/${dp}?id=${id}`;
  const origin = getOrigin(req);
  const [playRes, dlRes] = await Promise.all([
    mbGet("/wefeed-h5api-bff/subject/play", qp, referer).catch(() => null),
    mbGet("/wefeed-h5api-bff/subject/download", qp, referer).catch(() => null),
  ]);

  const seenStreams = new Set();
  const seenCaps = new Set();
  const streams = [];
  const captions = [];

  for (const r of [playRes, dlRes]) {
    if (!r?.data) continue;
    for (const key of ["streams", "downloads"]) {
      const arr = r.data[key];
      if (!Array.isArray(arr)) continue;
      for (const s of arr) {
        const rawUrl = pickStr(s, ["url", "streamUrl", "playUrl", "mp4", "hls"]);
        if (!rawUrl.startsWith("http") || seenStreams.has(rawUrl)) continue;
        seenStreams.add(rawUrl);
        const q = pickStr(s, ["resolutions", "resolution", "quality"]) || "HD";
        const quality = q.endsWith("p") || q.toUpperCase() === "HD" ? q : `${q}p`;
        const lowerUrl = rawUrl.split("?")[0].toLowerCase();
        const format = lowerUrl.endsWith(".m3u8") ? "HLS" : lowerUrl.endsWith(".mkv") ? "MKV" : "MP4";
        const qs = new URLSearchParams({ url: rawUrl, ref: "https://movieboxhd.net/" });
        streams.push({
          id: `mb_${streams.length}`,
          quality,
          format,
          safariFriendly: format === "HLS" || format === "MP4",
          directUrl: rawUrl,
          url: `${origin}/api/proxy?${qs.toString()}`,
        });
      }
    }
    const cArr = r.data.captions;
    if (Array.isArray(cArr)) {
      for (const c of cArr) {
        const rawUrl = pickStr(c, ["url", "src"]);
        if (!rawUrl.startsWith("http") || seenCaps.has(rawUrl)) continue;
        seenCaps.add(rawUrl);
        const lang = pickStr(c, ["lan", "lang"]) || "en";
        const label = pickStr(c, ["lanName", "label"]) || lang.toUpperCase();
        const qs = new URLSearchParams({ url: rawUrl, ref: "https://movieboxhd.net/" });
        captions.push({
          id: `cap_${captions.length}`,
          lang,
          label,
          url: `${origin}/api/proxy?${qs.toString()}`,
        });
      }
    }
  }

  streams.sort((a, b) => {
    const score = (x) =>
      (x.format === "HLS" ? 3000 : x.format === "MP4" ? 2000 : 0) + (parseInt(x.quality, 10) || 480);
    return score(b) - score(a);
  });
  sendJson(res, { streams, captions }, 200, 30);
}

function serveStatic(res, reqPath) {
  let cleanPath = decodeURIComponent(reqPath.split("?")[0]);
  if (cleanPath === "/" || cleanPath === "") cleanPath = "/index.html";
  // Block server/worker source files from static download
  if (cleanPath.startsWith("/worker/") || cleanPath === "/server.js" || cleanPath === "/package.json") {
    return sendJson(res, { error: "Forbidden" }, 403);
  }
  const safePath = path.normalize(path.join(WEB_DIR, cleanPath));
  if (!safePath.startsWith(WEB_DIR)) {
    return sendJson(res, { error: "Forbidden" }, 403);
  }
  let target = safePath;
  if (!fs.existsSync(target) || fs.statSync(target).isDirectory()) {
    target = path.join(WEB_DIR, "index.html");
  }
  const ext = path.extname(target).toLowerCase();
  res.writeHead(200, {
    "Content-Type": MIME_TYPES[ext] || "application/octet-stream",
    "Cache-Control": ext === ".html" || target.endsWith("sw.js") || target.endsWith("config.js")
      ? "no-store"
      : "public, max-age=86400",
  });
  fs.createReadStream(target).pipe(res);
}

const server = http.createServer(async (req, res) => {
  if (req.method === "OPTIONS") {
    res.writeHead(204, corsHeaders());
    return res.end();
  }
  const reqUrl = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
  const p = reqUrl.pathname;

  try {
    if (p === "/health") return sendJson(res, { ok: true, service: "cinenova-web-server" });
    if (p === "/config.js") {
      const js = `window.CINENOVA_CONFIG = { apiBase: window.location.origin };\n`;
      res.writeHead(200, {
        "Content-Type": "application/javascript; charset=utf-8",
        "Cache-Control": "no-store",
        "Content-Length": Buffer.byteLength(js),
      });
      return res.end(js);
    }
    if (p === "/api/home") return await handleHome(res);
    if (p === "/api/trending") {
      const page = Math.max(1, Number(reqUrl.searchParams.get("page") || 1));
      const data = await mbGet("/wefeed-h5api-bff/subject/trending", { page: String(page), perPage: "24" });
      return sendJson(res, { items: dedupeItems(parseList(data?.data)) }, 200, 120);
    }
    if (p === "/api/filter") return await handleFilter(res, reqUrl);
    if (p === "/api/search") return await handleSearch(res, reqUrl);
    if (p === "/api/detail") return await handleDetail(res, reqUrl);
    if (p === "/api/play") return await handlePlay(req, res, reqUrl);
    if (p === "/api/proxy") return await handleProxy(req, res, reqUrl);
    if (p.startsWith("/api/")) return sendJson(res, { error: "Not found" }, 404);
    return serveStatic(res, p);
  } catch (err) {
    return sendJson(res, { error: String(err?.message || err) }, 502);
  }
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`CineNova Web PWA server listening on port ${PORT}`);
});
