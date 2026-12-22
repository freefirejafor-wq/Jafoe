/**
 * CineNova Web PWA — Cloudflare Worker API & CORS Stream Proxy
 * Free tier: 100,000 requests/day on *.workers.dev
 *
 * Endpoints:
 *   GET /health
 *   GET /api/home
 *   GET /api/trending?page=1
 *   GET /api/filter?category=movies&genre=&page=1
 *   GET /api/search?q=...&page=1
 *   GET /api/detail?id=...&detailPath=...
 *   GET /api/play?id=...&detailPath=...&se=0&ep=0
 *   GET /api/proxy?url=...&ref=...
 */

const HOSTS = [
  "https://themoviebox.xyz",
  "https://movie-box.co",
  "https://moviebox01.com",
  "https://h5-api.aoneroom.com",
  "https://moviebox.ph",
];

const STREAM_REFERERS = [
  "https://movie-box.co/",
  "https://moviebox01.com/",
  "https://123movienow.cc/",
  "https://themoviebox.xyz/",
];

const UA =
  "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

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

function corsHeaders(env, extra = {}) {
  return {
    "Access-Control-Allow-Origin": env?.ALLOWED_ORIGIN || "*",
    "Access-Control-Allow-Methods": "GET, HEAD, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Range, Authorization",
    "Access-Control-Expose-Headers": "Content-Length, Content-Range, Accept-Ranges, Content-Type",
    ...extra,
  };
}

function jsonResp(env, data, status = 200, cacheSec = 0) {
  return new Response(JSON.stringify(data), {
    status,
    headers: corsHeaders(env, {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": cacheSec > 0 ? `public, max-age=${cacheSec}` : "no-store",
    }),
  });
}

async function clientToken() {
  const ts = Math.floor(Date.now() / 1000).toString();
  const rev = ts.split("").reverse().join("");
  const bytes = new TextEncoder().encode(rev);
  // Cloudflare Workers supports MD5 natively via Web Crypto
  const hashBuf = await crypto.subtle.digest("MD5", bytes);
  const hex = Array.from(new Uint8Array(hashBuf))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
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

async function mbGet(path, params = {}, referer = "https://movie-box.co/") {
  const token = await clientToken();
  const qs = new URLSearchParams(params).toString();
  let lastErr = "Upstream unavailable";
  const bdIp = randomBdIp();

  for (const host of HOSTS) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 7500);
    try {
      const url = `${host}${path}${qs ? `?${qs}` : ""}`;
      const res = await fetch(url, {
        signal: controller.signal,
        headers: {
          "User-Agent": UA,
          Accept: "application/json",
          Referer: referer,
          Origin: "https://movie-box.co",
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
        if (res.status === 404) break;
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
    const token = await clientToken();
    const res = await fetch(`${host}/wefeed-h5api-bff/subject/everyone-search`, {
      headers: {
        "User-Agent": UA,
        Accept: "application/json",
        Referer: "https://movie-box.co/",
        "X-Client-Info": JSON.stringify({ timezone: "Asia/Dhaka" }),
        "X-Client-Token": token,
        "X-Forwarded-For": "103.106.238.10",
      },
    });
    const xu = res.headers.get("x-user");
    if (!xu) return "";
    const parsed = JSON.parse(xu);
    return parsed?.token || "";
  } catch {
    return "";
  }
}

async function mbPost(path, body) {
  const token = await clientToken();
  for (const host of HOSTS) {
    for (const useBearer of [false, true]) {
      try {
        const headers = {
          "User-Agent": UA,
          Accept: "application/json",
          "Content-Type": "application/json",
          Referer: "https://movie-box.co/",
          Origin: "https://movie-box.co",
          "X-Client-Info": JSON.stringify({ timezone: "Asia/Dhaka" }),
          "X-Vip-Restrict": "0",
          "X-No-High-Risk-Restrict": "1",
          "X-Forwarded-For": "103.106.238.10",
        };
        if (useBearer) {
          const bearer = await fetchBearer(host);
          if (!bearer) break;
          headers.Authorization = `Bearer ${bearer}`;
        } else {
          headers["X-Client-Token"] = token;
        }
        const res = await fetch(`${host}${path}`, {
          method: "POST",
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
      }
    }
  }
  throw new Error("All upstream hosts failed");
}

function rewriteM3u8(body, baseUrl, workerOrigin, referer) {
  const mk = (raw) => {
    let resolved = raw;
    try {
      resolved = new URL(raw, baseUrl).toString();
    } catch {
      resolved = raw;
    }
    const qs = new URLSearchParams({ url: resolved });
    if (referer) qs.set("ref", referer);
    return `${workerOrigin}/api/proxy?${qs.toString()}`;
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

async function fetchProxyUpstream(target, initialReferer, request) {
  const refererCandidates = [];
  if (initialReferer && isSafeExternalUrl(initialReferer)) refererCandidates.push(initialReferer);
  for (const r of STREAM_REFERERS) {
    if (!refererCandidates.includes(r)) refererCandidates.push(r);
  }
  const method = request.method === "HEAD" ? "HEAD" : "GET";
  const range = request.headers.get("Range");
  let lastRes = null;

  for (const ref of refererCandidates) {
    const outHeaders = new Headers({
      "User-Agent": UA,
      Accept: "*/*",
      "Accept-Language": "en-US,en;q=0.9",
      "Accept-Encoding": "identity;q=1, *;q=0",
      "Sec-Fetch-Dest": "video",
      "Sec-Fetch-Mode": "no-cors",
      "Sec-Fetch-Site": "cross-site",
      Referer: ref,
    });
    if (range) outHeaders.set("Range", range);

    const upRes = await fetch(target, {
      method,
      headers: outHeaders,
      redirect: "follow",
    });
    lastRes = upRes;
    if (upRes.ok || upRes.status === 206 || upRes.status === 304) {
      return { upRes, usedReferer: ref };
    }
    if (![403, 426, 429].includes(upRes.status)) {
      return { upRes, usedReferer: ref };
    }
  }
  return { upRes: lastRes, usedReferer: initialReferer };
}

async function handleProxy(request, env, reqUrl) {
  const target = (reqUrl.searchParams.get("url") || "").trim();
  const referer = (reqUrl.searchParams.get("ref") || "https://movie-box.co/").trim();
  if (!isSafeExternalUrl(target)) {
    return jsonResp(env, { error: "Invalid or blocked URL" }, 400);
  }
  const { upRes, usedReferer } = await fetchProxyUpstream(target, referer, request);
  if (!upRes) {
    return jsonResp(env, { error: "Upstream stream unavailable" }, 502);
  }
  const finalUrl = upRes.url || target;
  const ct = (upRes.headers.get("content-type") || "application/octet-stream").toLowerCase();
  const isM3u8 = finalUrl.split("?")[0].toLowerCase().endsWith(".m3u8") || ct.includes("mpegurl");

  if (isM3u8 && request.method !== "HEAD") {
    const text = await upRes.text();
    const rewritten = rewriteM3u8(text, finalUrl, reqUrl.origin, usedReferer);
    return new Response(rewritten, {
      status: upRes.status,
      headers: corsHeaders(env, {
        "Content-Type": "application/vnd.apple.mpegurl",
        "Cache-Control": "no-store",
      }),
    });
  }

  const respHeaders = new Headers(
    corsHeaders(env, {
      "Content-Type": upRes.headers.get("content-type") || "application/octet-stream",
      "Accept-Ranges": upRes.headers.get("accept-ranges") || "bytes",
    })
  );
  for (const h of ["content-length", "content-range", "etag", "last-modified"]) {
    const val = upRes.headers.get(h);
    if (val) respHeaders.set(h, val);
  }
  return new Response(request.method === "HEAD" ? null : upRes.body, {
    status: upRes.status,
    headers: respHeaders,
  });
}

async function handleHome(env) {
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
    } else if (type !== "SPORT_LIVE" && type !== "LIVE" && type !== "FILTER" && Array.isArray(block?.subjects) && block.subjects.length > 0) {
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

  return jsonResp(env, { banners: banners.slice(0, 10), trending, sections }, 200, 120);
}

async function handleFilter(env, reqUrl) {
  const category = (reqUrl.searchParams.get("category") || "movies").toLowerCase();
  const genre = (reqUrl.searchParams.get("genre") || "").trim();
  const page = Math.max(1, Number(reqUrl.searchParams.get("page") || 1));

  if (category === "adult" || category === "18+") {
    const [mRes, sRes] = await Promise.all([
      mbPost("/wefeed-h5api-bff/subject/filter", {
        channelId: 1,
        page,
        perPage: 24,
        sort: "Latest",
        genre: "Erotic",
      }).catch(() => null),
      mbPost("/wefeed-h5api-bff/subject/filter", {
        channelId: 2,
        page,
        perPage: 24,
        sort: "Latest",
        genre: "Erotic",
      }).catch(() => null),
    ]);
    const items = dedupeItems([...parseList(mRes?.data), ...parseList(sRes?.data)]);
    return jsonResp(env, { items }, 200, 120);
  }

  if (category === "top") {
    const res = await mbGet("/wefeed-h5api-bff/subject/trending", { page: String(page), perPage: "24" });
    return jsonResp(env, { items: dedupeItems(parseList(res?.data)) }, 200, 120);
  }

  const channelId =
    category === "series" || category === "tv" || category === "drama"
      ? 2
      : category === "anime"
      ? 7
      : 1;

  const body = { channelId, page, perPage: 24, sort: "Hottest" };
  if (genre && genre.toLowerCase() !== "all") body.genre = genre;
  const res = await mbPost("/wefeed-h5api-bff/subject/filter", body);
  return jsonResp(env, { items: dedupeItems(parseList(res?.data)) }, 200, 120);
}

async function handleSearch(env, reqUrl) {
  const q = (reqUrl.searchParams.get("q") || "").trim();
  const page = Math.max(1, Number(reqUrl.searchParams.get("page") || 1));
  if (!q) return jsonResp(env, { items: [] });
  const res = await mbPost("/wefeed-h5api-bff/subject/search", {
    keyword: q,
    page,
    perPage: 24,
    subjectType: 0,
  });
  return jsonResp(env, { items: dedupeItems(parseList(res?.data)) }, 200, 60);
}

async function handleDetail(env, reqUrl) {
  const id = (reqUrl.searchParams.get("id") || "").trim();
  const dp = (reqUrl.searchParams.get("detailPath") || "movie").replace(/^\/+/, "");
  if (!id) return jsonResp(env, { error: "Missing id" }, 400);

  const [det, rec] = await Promise.all([
    mbGet("/wefeed-h5api-bff/detail", { detailPath: dp, subjectId: id }, `https://movie-box.co/movies/${dp}?id=${id}`),
    mbGet("/wefeed-h5api-bff/subject/detail-rec", { subjectId: id, page: "1", perPage: "18" }).catch(() => null),
  ]);

  const d = det?.data || {};
  const subj = d.subject || d;
  const item = parseSubject(subj) || { id, detailPath: dp, title: "" };
  const resource = d.resource || {};
  const rawSeasons = Array.isArray(resource.seasons) ? resource.seasons : [];
  const seasons = rawSeasons.map((sn, idx) => {
    const seNum = Number(sn.se ?? sn.season ?? idx + 1);
    const maxEp = Number(sn.maxEp ?? sn.episodeCount ?? 0);
    const episodes = [];
    for (let ep = 1; ep <= Math.min(maxEp, 200); ep++) {
      episodes.push({ number: ep, title: `Episode ${ep}` });
    }
    return { number: seNum, maxEp, episodes };
  });

  const castRaw = Array.isArray(d.stars) ? d.stars : Array.isArray(d.cast) ? d.cast : [];
  const cast = castRaw.slice(0, 12).map((c) => ({
    name: pickStr(c, ["name", "actorName"]),
    role: pickStr(c, ["character", "role"]),
    avatar: pickImg(c, ["avatarUrl", "avatar", "image"]),
  })).filter((c) => c.name);

  return jsonResp(
    env,
    {
      item,
      seasons,
      cast,
      related: dedupeItems(parseList(rec?.data)),
    },
    200,
    180
  );
}

async function handlePlay(env, reqUrl) {
  const id = (reqUrl.searchParams.get("id") || "").trim();
  const dp = (reqUrl.searchParams.get("detailPath") || "movie").replace(/^\/+/, "");
  const se = String(reqUrl.searchParams.get("se") || "0");
  const ep = String(reqUrl.searchParams.get("ep") || "0");
  if (!id) return jsonResp(env, { error: "Missing id" }, 400);

  const qp = { subjectId: id, se, ep, detailPath: dp, streamSignType: "1" };
  const referer = `https://movie-box.co/movies/${dp}?id=${id}`;
  const [playRes, dlRes] = await Promise.all([
    mbGet("/wefeed-h5api-bff/subject/play", qp, referer).catch(() => null),
    mbGet("/wefeed-h5api-bff/subject/download", qp, referer).catch(() => null),
  ]);

  const seenStreams = new Set();
  const seenCaps = new Set();
  const streams = [];
  const captions = [];

  for (const res of [playRes, dlRes]) {
    if (!res?.data) continue;
    for (const key of ["streams", "downloads"]) {
      const arr = res.data[key];
      if (!Array.isArray(arr)) continue;
      for (const s of arr) {
        const rawUrl = pickStr(s, ["url", "streamUrl", "playUrl", "mp4", "hls"]);
        if (!rawUrl.startsWith("http") || seenStreams.has(rawUrl)) continue;
        seenStreams.add(rawUrl);
        const q = pickStr(s, ["resolutions", "resolution", "quality"]) || "HD";
        const quality = q.endsWith("p") || q.toUpperCase() === "HD" ? q : `${q}p`;
        const lowerUrl = rawUrl.split("?")[0].toLowerCase();
        const format = lowerUrl.endsWith(".m3u8") ? "HLS" : lowerUrl.endsWith(".mkv") ? "MKV" : "MP4";
        const qs = new URLSearchParams({ url: rawUrl, ref: "https://movie-box.co/" });
        streams.push({
          id: `mb_${streams.length}`,
          quality,
          format,
          safariFriendly: format === "HLS" || format === "MP4",
          directUrl: rawUrl,
          url: `${reqUrl.origin}/api/proxy?${qs.toString()}`,
        });
      }
    }
    const cArr = res.data.captions;
    if (Array.isArray(cArr)) {
      for (const c of cArr) {
        const rawUrl = pickStr(c, ["url", "src"]);
        if (!rawUrl.startsWith("http") || seenCaps.has(rawUrl)) continue;
        seenCaps.add(rawUrl);
        const lang = pickStr(c, ["lan", "lang"]) || "en";
        const label = pickStr(c, ["lanName", "label"]) || lang.toUpperCase();
        const qs = new URLSearchParams({ url: rawUrl, ref: "https://movie-box.co/" });
        captions.push({
          id: `cap_${captions.length}`,
          lang,
          label,
          url: `${reqUrl.origin}/api/proxy?${qs.toString()}`,
        });
      }
    }
  }

  streams.sort((a, b) => {
    const score = (x) =>
      (x.format === "HLS" ? 3000 : x.format === "MP4" ? 2000 : 0) + (parseInt(x.quality, 10) || 480);
    return score(b) - score(a);
  });

  return jsonResp(env, { streams, captions }, 200, 30);
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders(env) });
    }
    const reqUrl = new URL(request.url);
    const path = reqUrl.pathname;

    try {
      if (path === "/health") return jsonResp(env, { ok: true, service: "cinenova-web-proxy" });
      if (path === "/api/home") return await handleHome(env);
      if (path === "/api/trending") {
        const page = Math.max(1, Number(reqUrl.searchParams.get("page") || 1));
        const res = await mbGet("/wefeed-h5api-bff/subject/trending", { page: String(page), perPage: "24" });
        return jsonResp(env, { items: dedupeItems(parseList(res?.data)) }, 200, 120);
      }
      if (path === "/api/filter") return await handleFilter(env, reqUrl);
      if (path === "/api/search") return await handleSearch(env, reqUrl);
      if (path === "/api/detail") return await handleDetail(env, reqUrl);
      if (path === "/api/play") return await handlePlay(env, reqUrl);
      if (path === "/api/proxy") return await handleProxy(request, env, reqUrl);
      return jsonResp(env, { error: "Not found" }, 404);
    } catch (err) {
      return jsonResp(env, { error: String(err?.message || err) }, 502);
    }
  },
};
