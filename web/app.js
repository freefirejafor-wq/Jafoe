const LS_KEYS = {
  apiBase: "cn_web_api_base",
  watchlist: "cn_web_watchlist",
  history: "cn_web_history",
  safeMode: "cn_web_safe_mode",
  pinHash: "cn_web_adult_pin_hash",
  subScale: "cn_web_sub_scale",
};

const CINEMA_SUBTABS = ["Cinema", "TOP Movies", "New Bengali", "Bollywood", "Hollywood", "South Indian"];
const GENRES = ["All", "Action", "Comedy", "Drama", "Horror", "Thriller", "Romance", "Sci-Fi", "Animation"];

const el = (id) => document.getElementById(id);

const state = {
  apiBase: normalizeApiBase(localStorage.getItem(LS_KEYS.apiBase) || window.CINENOVA_CONFIG?.apiBase || ""),
  activeTab: "all",
  cinemaSubTab: "Cinema",
  catalogCategory: "movies",
  catalogGenre: "All",
  catalogPage: 1,
  homeData: null,
  heroIndex: 0,
  heroTimer: null,
  watchlist: loadJson(LS_KEYS.watchlist, []),
  history: loadJson(LS_KEYS.history, []),
  safeMode: localStorage.getItem(LS_KEYS.safeMode) === "1",
  adultUnlocked: false,
  pinMode: "unlock",
  detailItem: null,
  detailData: null,
  playerItem: null,
  playerSeason: 0,
  playerEpisode: 0,
  hls: null,
  subCues: [],
  subScale: Math.min(300, Math.max(50, Number(localStorage.getItem(LS_KEYS.subScale) || 100))),
  subOffsetMs: 0,
};

function normalizeApiBase(url) {
  return String(url || "").trim().replace(/\/+$/, "");
}

function loadJson(key, fallback) {
  try {
    const v = JSON.parse(localStorage.getItem(key) || "null");
    return v ?? fallback;
  } catch {
    return fallback;
  }
}

function saveJson(key, val) {
  try {
    localStorage.setItem(key, JSON.stringify(val));
  } catch {
    // ignore quota errors
  }
}

function esc(str) {
  return String(str || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function toast(msg, ms = 2800) {
  const node = el("toast");
  node.textContent = msg;
  node.classList.remove("hidden");
  clearTimeout(toast._t);
  toast._t = setTimeout(() => node.classList.add("hidden"), ms);
}

async function sha256Hex(text) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("cn_pin:" + text));
  return Array.from(new Uint8Array(buf)).map((b) => b.toString(16).padStart(2, "0")).join("");
}

function isSeries(item) {
  const t = String(item?.mediaType || "").toUpperCase();
  return t === "SERIES" || t === "TV_SERIES" || t === "ANIME" || t === "DRAMA";
}

function apiUrl(path) {
  return `${state.apiBase}${path}`;
}

async function apiGet(path) {
  if (!state.apiBase) throw new Error("Worker URL not configured");
  const res = await fetch(apiUrl(path));
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  return res.json();
}

/* ---- Universal Subtitle Decoder & Parser (UTF-8, UTF-16LE/BE, Windows-1252, SRT/VTT/ASS) ---- */
function decodeSubtitleBytes(buf) {
  const bytes = new Uint8Array(buf);
  if (bytes.length >= 3 && bytes[0] === 0xef && bytes[1] === 0xbb && bytes[2] === 0xbf) {
    return new TextDecoder("utf-8").decode(bytes.subarray(3));
  }
  if (bytes.length >= 2 && bytes[0] === 0xff && bytes[1] === 0xfe) {
    return new TextDecoder("utf-16le").decode(bytes.subarray(2));
  }
  if (bytes.length >= 2 && bytes[0] === 0xfe && bytes[1] === 0xff) {
    return new TextDecoder("utf-16be").decode(bytes.subarray(2));
  }
  // BOM-less UTF-16 heuristic
  let evenZ = 0;
  let oddZ = 0;
  const n = Math.min(bytes.length, 512);
  for (let i = 0; i + 1 < n; i += 2) {
    if (bytes[i] === 0) evenZ++;
    if (bytes[i + 1] === 0) oddZ++;
  }
  const pairs = Math.max(1, Math.floor(n / 2));
  if (oddZ / pairs > 0.3 && evenZ / pairs < 0.08) return new TextDecoder("utf-16le").decode(bytes);
  if (evenZ / pairs > 0.3 && oddZ / pairs < 0.08) return new TextDecoder("utf-16be").decode(bytes);

  try {
    return new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  } catch {
    // Preserve Bengali UTF-8 sequences if only a stray legacy byte exists
    let bn = 0;
    for (let i = 0; i + 2 < Math.min(bytes.length, 16000); i++) {
      if (bytes[i] === 0xe0 && (bytes[i + 1] === 0xa6 || bytes[i + 1] === 0xa7) && bytes[i + 2] >= 0x80) {
        bn++;
        i += 2;
      }
    }
    return new TextDecoder(bn >= 8 ? "utf-8" : "windows-1252").decode(bytes);
  }
}

function parseTsMs(raw) {
  let clean = String(raw || "").trim().replace(",", ".");
  if ((clean.match(/:/g) || []).length === 3) {
    const idx = clean.lastIndexOf(":");
    clean = clean.slice(0, idx) + "." + clean.slice(idx + 1);
  }
  const [hms, msRaw = "0"] = clean.split(".");
  const ms = Number(msRaw.replace(/\D/g, "").padEnd(3, "0").slice(0, 3)) || 0;
  const parts = hms.split(":").map((x) => Number(x) || 0);
  if (parts.length === 3) return (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000 + ms;
  if (parts.length === 2) return (parts[0] * 60 + parts[1]) * 1000 + ms;
  return null;
}

function cleanSubText(s) {
  return String(s || "")
    .replace(/<[^>]+>/g, "")
    .replace(/\{[^}]*\}/g, "")
    .replace(/&nbsp;/g, " ")
    .replace(/&amp;/g, "&")
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'")
    .trim();
}

function parseSubtitleText(raw) {
  const norm = String(raw || "").replace(/\u0000|\uFEFF/g, "").replace(/\r\n|\r/g, "\n");
  if (/^Dialogue:/im.test(norm) || /^\[Script Info]/i.test(norm.trimStart())) {
    const out = [];
    for (const line of norm.split("\n")) {
      if (!/^Dialogue:/i.test(line.trim())) continue;
      const parts = line.trim().slice(9).trimStart().split(",");
      if (parts.length < 10) continue;
      const startMs = parseTsMs(parts[1]);
      const endMs = parseTsMs(parts[2]);
      const text = cleanSubText(parts.slice(9).join(",").replace(/\\N|\\n/g, "\n").replace(/\\h/g, " "));
      if (startMs != null && text) out.push({ startMs, endMs: Math.max(endMs || startMs + 1200, startMs + 800), text });
    }
    if (out.length) return out.sort((a, b) => a.startMs - b.startMs);
  }

  const timeRe = /^((?:\d{1,2}:)?\d{1,2}:\d{2}(?:[.,:]\d{1,3})?)\s*(?:-->|—>|->)\s*((?:\d{1,2}:)?\d{1,2}:\d{2}(?:[.,:]\d{1,3})?)/;
  const seqRe = /^\d{1,7}$/;
  const stripNoise = (l) => l.replace(/[\u200B\u200E\u200F\u2060]/g, "").replace(/\u00A0/g, " ").trim();
  const lines = norm.split("\n");
  const cues = [];
  let i = 0;
  while (i < lines.length) {
    const probe = stripNoise(lines[i]);
    const m = timeRe.exec(probe);
    if (!m) {
      i++;
      continue;
    }
    const startMs = parseTsMs(m[1]);
    const endRaw = parseTsMs(m[2]);
    i++;
    const body = [];
    while (i < lines.length) {
      const p = stripNoise(lines[i]);
      if (!p) break;
      if (timeRe.test(p)) break;
      if (seqRe.test(p) && i + 1 < lines.length && timeRe.test(stripNoise(lines[i + 1]))) break;
      const t = cleanSubText(lines[i]);
      if (t) body.push(t);
      i++;
    }
    if (startMs != null && body.length) {
      cues.push({ startMs, endMs: Math.max(endRaw || startMs + 1200, startMs + 800), text: body.join("\n") });
    }
  }
  return cues.sort((a, b) => a.startMs - b.startMs);
}

/* ---- Rendering Helpers ---- */
function makeCard(item, opts = {}) {
  const btn = document.createElement("button");
  btn.className = "card";
  btn.type = "button";
  const imgSrc = opts.wide ? item.backdrop || item.poster : item.poster || item.backdrop;
  const badge = opts.progressPct != null ? `${Math.round(opts.progressPct)}%` : item.year || "";
  btn.innerHTML = `
    <div class="card-poster">
      <img src="${esc(imgSrc)}" alt="${esc(item.title)}" loading="lazy" />
      ${badge ? `<span class="card-badge">${esc(badge)}</span>` : ""}
      ${opts.rank ? `<span class="card-rank">${opts.rank}</span>` : ""}
      ${opts.progressPct != null ? `<div class="cw-bar"><div style="width:${Math.min(100, Math.max(4, opts.progressPct))}%"></div></div>` : ""}
    </div>
    <div class="card-body">
      <div class="card-title">${esc(item.title)}</div>
      <div class="card-meta">${esc(opts.sub || [item.rating ? `★ ${item.rating}` : "", item.mediaType === "MOVIE" ? "Movie" : item.mediaType].filter(Boolean).join(" • "))}</div>
    </div>`;
  btn.addEventListener("click", () => {
    if (opts.onClick) opts.onClick();
    else openDetail(item);
  });
  return btn;
}

function renderView(name) {
  document.querySelectorAll(".view").forEach((v) => v.classList.remove("active"));
  el(`${name}View`).classList.add("active");
  document.querySelectorAll(".bnav-btn").forEach((b) => {
    const k = b.dataset.nav;
    b.classList.toggle("active", (name === "home" && k === "home") || (name === "catalog" && k === "explore") || (name === "list" && k === "list"));
  });
}

function renderCategoryRail() {
  const tabs = [
    { key: "all", label: "Trending" },
    { key: "movies", label: "Movies" },
    { key: "series", label: "Series" },
    { key: "anime", label: "Anime" },
    ...(!state.safeMode ? [{ key: "adult", label: "18+", adult: true }] : []),
    { key: "drama", label: "Drama" },
  ];
  const rail = el("categoryRail");
  rail.innerHTML = "";
  for (const t of tabs) {
    const b = document.createElement("button");
    b.type = "button";
    b.className = `cat-pill${state.activeTab === t.key ? " active" : ""}`;
    b.innerHTML = `${t.adult ? '<span class="adult-dot"></span>' : ""}${esc(t.label)}`;
    b.addEventListener("click", () => selectCategoryTab(t.key, t.label));
    rail.appendChild(b);
  }
}

async function selectCategoryTab(key, label) {
  if (key === "adult" && localStorage.getItem(LS_KEYS.pinHash) && !state.adultUnlocked) {
    openPinModal("unlock", () => {
      state.adultUnlocked = true;
      selectCategoryTab("adult", "18+");
    });
    return;
  }
  state.activeTab = key;
  renderCategoryRail();
  if (key === "all") {
    renderView("home");
    return;
  }
  state.catalogCategory = key;
  state.catalogGenre = "All";
  state.catalogPage = 1;
  el("catalogTitle").textContent = key === "adult" ? "18+ Mature & Uncut" : label;
  renderGenreChips();
  renderView("catalog");
  await loadCatalog(true);
}

function renderGenreChips() {
  const wrap = el("genreChips");
  wrap.innerHTML = "";
  if (state.catalogCategory === "adult") return;
  for (const g of GENRES) {
    const b = document.createElement("button");
    b.type = "button";
    b.className = `subtab-pill${state.catalogGenre === g ? " active" : ""}`;
    b.textContent = g;
    b.addEventListener("click", () => {
      state.catalogGenre = g;
      state.catalogPage = 1;
      renderGenreChips();
      loadCatalog(true);
    });
    wrap.appendChild(b);
  }
}

function renderHero(items) {
  const container = el("hero");
  clearInterval(state.heroTimer);
  if (!items || !items.length) {
    container.innerHTML = '<div class="empty-box" style="height:100%;display:flex;align-items:center;justify-content:center;">No banners loaded yet.</div>';
    return;
  }
  const draw = () => {
    const item = items[state.heroIndex % items.length];
    container.innerHTML = `
      <img src="${esc(item.backdrop || item.poster)}" alt="${esc(item.title)}" />
      <div class="hero-scrim"></div>
      <div class="hero-content">
        <span class="hero-badge">FEATURED</span>
        <h1 class="hero-title">${esc(item.title)}</h1>
        <p class="hero-meta">${esc([item.year, item.rating ? `★ ${item.rating}` : "", (item.genres || []).slice(0, 2).join(" • ")].filter(Boolean).join("  •  "))}</p>
        <div class="hero-actions">
          <button id="heroWatchBtn" class="btn-primary" type="button">Watch Now</button>
          <button id="heroSaveBtn" class="btn-glass" type="button">+ Watchlist</button>
        </div>
      </div>
      <div class="hero-dots">
        ${items.slice(0, 8).map((_, idx) => `<button class="hero-dot${idx === state.heroIndex ? " active" : ""}" data-idx="${idx}" type="button" aria-label="Slide ${idx + 1}"></button>`).join("")}
      </div>`;
    el("heroWatchBtn").addEventListener("click", () => openDetail(item));
    el("heroSaveBtn").addEventListener("click", () => toggleWatchlist(item));
    container.querySelectorAll(".hero-dot").forEach((d) =>
      d.addEventListener("click", () => {
        state.heroIndex = Number(d.dataset.idx);
        draw();
      })
    );
  };
  draw();
  state.heroTimer = setInterval(() => {
    state.heroIndex = (state.heroIndex + 1) % Math.min(items.length, 8);
    draw();
  }, 6000);
}

function renderContinueWatching() {
  const sec = el("cwSection");
  const row = el("cwRow");
  if (!state.history.length) {
    sec.classList.add("hidden");
    return;
  }
  sec.classList.remove("hidden");
  row.innerHTML = "";
  for (const h of state.history.slice(0, 14)) {
    const pct = h.duration > 0 ? (h.position / h.duration) * 100 : 8;
    const sub = isSeries(h.item) ? `S${h.se || 1} E${h.ep || 1}` : "Resume";
    row.appendChild(
      makeCard(h.item, {
        wide: true,
        progressPct: pct,
        sub,
        onClick: () => startPlayback(h.item, h.se || 0, h.ep || 0, h.position || 0),
      })
    );
  }
}

function renderCinemaSubTabs() {
  const wrap = el("cinemaSubTabs");
  wrap.innerHTML = "";
  for (const t of CINEMA_SUBTABS) {
    const b = document.createElement("button");
    b.type = "button";
    b.className = `subtab-pill${state.cinemaSubTab === t ? " active" : ""}`;
    b.textContent = t;
    b.addEventListener("click", () => {
      state.cinemaSubTab = t;
      renderCinemaSubTabs();
      loadCinemaRow();
    });
    wrap.appendChild(b);
  }
}

async function loadCinemaRow() {
  const row = el("cinemaRow");
  const tab = state.cinemaSubTab;
  if (tab === "Cinema" && state.homeData) {
    const matchSec = state.homeData.sections?.find((s) => /trending movies|cinema/i.test(s.title));
    const list = matchSec?.items || state.homeData.trending || [];
    row.innerHTML = "";
    list.slice(0, 18).forEach((it, idx) => row.appendChild(makeCard(it, { rank: idx < 10 ? idx + 1 : 0 })));
    return;
  }
  row.innerHTML = '<div class="empty-box" style="width:100%;">Loading…</div>';
  try {
    let data;
    if (tab === "TOP Movies") data = await apiGet("/api/filter?category=top&page=1");
    else if (tab === "New Bengali") data = await apiGet("/api/search?q=Bengali&page=1");
    else if (tab === "Bollywood") data = await apiGet("/api/search?q=Hindi&page=1");
    else if (tab === "Hollywood") data = await apiGet("/api/filter?category=movies&genre=Action&page=1");
    else data = await apiGet("/api/search?q=South%20Hindi%20Dubbed&page=1");
    row.innerHTML = "";
    const items = data.items || [];
    if (!items.length) row.innerHTML = '<div class="empty-box" style="width:100%;">No items found.</div>';
    else items.slice(0, 18).forEach((it, idx) => row.appendChild(makeCard(it, { rank: idx < 10 ? idx + 1 : 0 })));
  } catch {
    row.innerHTML = '<div class="empty-box" style="width:100%;">Could not load shelf.</div>';
  }
}

async function loadHome() {
  el("setupBanner").classList.toggle("hidden", Boolean(state.apiBase));
  renderContinueWatching();
  renderCinemaSubTabs();
  if (!state.apiBase) {
    el("hero").innerHTML = '<div class="empty-box" style="height:100%;display:flex;align-items:center;justify-content:center;">Set your Cloudflare Worker URL in Settings to load live MovieBox content.</div>';
    el("cinemaRow").innerHTML = '<div class="empty-box" style="width:100%;">Waiting for Worker URL…</div>';
    return;
  }
  try {
    const data = await apiGet("/api/home");
    state.homeData = data;
    renderHero(data.banners || data.trending || []);
    await loadCinemaRow();
    const shelves = el("homeShelves");
    shelves.innerHTML = "";
    for (const sec of (data.sections || []).slice(0, 12)) {
      if (/trending movies|cinema/i.test(sec.title)) continue;
      if (!sec.items?.length) continue;
      const box = document.createElement("section");
      box.className = "shelf";
      box.innerHTML = `<div class="shelf-head"><h2>${esc(sec.title)}</h2></div>`;
      const row = document.createElement("div");
      row.className = "poster-row";
      sec.items.slice(0, 18).forEach((it) => row.appendChild(makeCard(it)));
      box.appendChild(row);
      shelves.appendChild(box);
    }
  } catch (err) {
    toast(`Home load failed: ${err.message}`);
    el("hero").innerHTML = `<div class="empty-box" style="height:100%;display:flex;align-items:center;justify-content:center;">Could not reach Worker (${esc(err.message)}). Check Settings → Worker URL.</div>`;
  }
}

async function loadCatalog(reset = false) {
  const grid = el("catalogGrid");
  if (reset) grid.innerHTML = '<div class="empty-box">Loading…</div>';
  try {
    const qs = new URLSearchParams({
      category: state.catalogCategory,
      genre: state.catalogGenre === "All" ? "" : state.catalogGenre,
      page: String(state.catalogPage),
    });
    const data = await apiGet(`/api/filter?${qs.toString()}`);
    if (reset) grid.innerHTML = "";
    const items = data.items || [];
    if (reset && !items.length) {
      grid.innerHTML = '<div class="empty-box">No titles found.</div>';
    } else {
      items.forEach((it) => grid.appendChild(makeCard(it)));
    }
    el("loadMoreBtn").classList.toggle("hidden", items.length < 12);
  } catch (err) {
    grid.innerHTML = `<div class="empty-box">Error: ${esc(err.message)}</div>`;
  }
}

async function runSearch(q) {
  const clean = q.trim();
  if (!clean) {
    renderView("home");
    return;
  }
  el("searchTitle").textContent = `Results for "${clean}"`;
  renderView("search");
  const grid = el("searchGrid");
  grid.innerHTML = '<div class="empty-box">Searching…</div>';
  try {
    const data = await apiGet(`/api/search?q=${encodeURIComponent(clean)}&page=1`);
    grid.innerHTML = "";
    const items = data.items || [];
    if (!items.length) grid.innerHTML = '<div class="empty-box">No results found.</div>';
    else items.forEach((it) => grid.appendChild(makeCard(it)));
  } catch (err) {
    grid.innerHTML = `<div class="empty-box">Search failed: ${esc(err.message)}</div>`;
  }
}

function toggleWatchlist(item) {
  const idx = state.watchlist.findIndex((x) => x.id === item.id);
  if (idx >= 0) {
    state.watchlist.splice(idx, 1);
    toast("Removed from Watchlist");
  } else {
    state.watchlist.unshift(item);
    toast("Saved to Watchlist");
  }
  saveJson(LS_KEYS.watchlist, state.watchlist.slice(0, 120));
  if (state.detailItem?.id === item.id) updateSaveBtn(item);
}

function updateSaveBtn(item) {
  const saved = state.watchlist.some((x) => x.id === item.id);
  el("detailSaveBtn").textContent = saved ? "✓ Saved" : "+ Watchlist";
}

function renderMyList() {
  const wg = el("watchlistGrid");
  wg.innerHTML = "";
  if (!state.watchlist.length) wg.innerHTML = '<div class="empty-box">No saved titles yet.</div>';
  else state.watchlist.forEach((it) => wg.appendChild(makeCard(it)));

  const hg = el("historyGrid");
  hg.innerHTML = "";
  if (!state.history.length) hg.innerHTML = '<div class="empty-box">Nothing watched yet.</div>';
  else {
    state.history.forEach((h) =>
      hg.appendChild(
        makeCard(h.item, {
          progressPct: h.duration > 0 ? (h.position / h.duration) * 100 : 10,
          onClick: () => startPlayback(h.item, h.se || 0, h.ep || 0, h.position || 0),
        })
      )
    );
  }
}

async function openDetail(item) {
  state.detailItem = item;
  state.detailData = null;
  el("detailModal").classList.remove("hidden");
  el("detailBg").src = item.backdrop || item.poster || "";
  el("detailTitle").textContent = item.title;
  el("detailMeta").textContent = "Loading details…";
  el("detailDesc").textContent = item.desc || "";
  el("detailBadges").innerHTML = "";
  el("seasonWrap").classList.add("hidden");
  el("castWrap").classList.add("hidden");
  el("relatedWrap").classList.add("hidden");
  updateSaveBtn(item);

  try {
    const qs = new URLSearchParams({ id: item.id, detailPath: item.detailPath || "movie" });
    const data = await apiGet(`/api/detail?${qs.toString()}`);
    if (state.detailItem?.id !== item.id) return;
    state.detailData = data;
    const full = { ...item, ...(data.item || {}) };
    state.detailItem = full;
    el("detailBg").src = full.backdrop || full.poster || "";
    el("detailTitle").textContent = full.title || item.title;
    el("detailDesc").textContent = full.desc || "No synopsis available.";
    el("detailMeta").textContent = [full.year, full.rating ? `IMDb ${full.rating}` : "", full.lang].filter(Boolean).join(" • ");
    el("detailBadges").innerHTML = (full.genres || []).slice(0, 4).map((g) => `<span class="badge">${esc(g)}</span>`).join("");

    if (Array.isArray(data.seasons) && data.seasons.length) {
      el("seasonWrap").classList.remove("hidden");
      const sel = el("seasonSelect");
      sel.innerHTML = data.seasons.map((s, idx) => `<option value="${idx}">Season ${s.number}</option>`).join("");
      const drawEps = () => {
        const sn = data.seasons[Number(sel.value) || 0];
        const eg = el("episodeGrid");
        eg.innerHTML = "";
        (sn?.episodes || []).forEach((ep) => {
          const btn = document.createElement("button");
          btn.type = "button";
          btn.className = "ep-btn";
          btn.textContent = `S${sn.number} · Ep ${ep.number}`;
          btn.addEventListener("click", () => startPlayback(full, sn.number, ep.number, 0));
          eg.appendChild(btn);
        });
      };
      sel.onchange = drawEps;
      drawEps();
    }

    if (Array.isArray(data.cast) && data.cast.length) {
      el("castWrap").classList.remove("hidden");
      const cr = el("castRow");
      cr.innerHTML = data.cast
        .map(
          (c) => `<div class="cast-chip"><img src="${esc(c.avatar || "icon.svg")}" alt="${esc(c.name)}" loading="lazy" /><div>${esc(c.name)}</div></div>`
        )
        .join("");
    }

    if (Array.isArray(data.related) && data.related.length) {
      el("relatedWrap").classList.remove("hidden");
      const rr = el("relatedRow");
      rr.innerHTML = "";
      data.related.slice(0, 14).forEach((r) => rr.appendChild(makeCard(r)));
    }
  } catch (err) {
    el("detailMeta").textContent = `Detail load error: ${err.message}`;
  }
}

/* ---- Video Player (Native Safari HLS + hls.js fallback + Custom Subtitles) ---- */
async function ensureHlsJs() {
  if (window.Hls) return window.Hls;
  await new Promise((resolve, reject) => {
    const s = document.createElement("script");
    s.src = "https://cdn.jsdelivr.net/npm/hls.js@1.5.17/dist/hls.min.js";
    s.onload = resolve;
    s.onerror = reject;
    document.head.appendChild(s);
  });
  return window.Hls;
}

let progressSaveTimer = null;
let activeStreams = [];
let activeStreamIndex = 0;

function stopPlayer() {
  const v = el("videoEl");
  clearInterval(progressSaveTimer);
  progressSaveTimer = null;
  if (state.playerItem && v.currentTime > 5 && isFinite(v.duration)) {
    saveProgress(state.playerItem, state.playerSeason, state.playerEpisode, v.currentTime, v.duration);
  }
  if (state.hls) {
    state.hls.destroy();
    state.hls = null;
  }
  v.pause();
  v.removeAttribute("src");
  v.removeAttribute("crossorigin");
  v.load();
  state.subCues = [];
  activeStreams = [];
  activeStreamIndex = 0;
  el("subOverlay").innerHTML = "";
  el("playerOverlay").classList.add("hidden");
  el("subPanel").classList.add("hidden");
  renderContinueWatching();
}

function saveProgress(item, se, ep, position, duration) {
  const filtered = state.history.filter((h) => !(h.item.id === item.id && h.se === se && h.ep === ep));
  filtered.unshift({ item, se, ep, position, duration, updatedAt: Date.now() });
  state.history = filtered.slice(0, 40);
  saveJson(LS_KEYS.history, state.history);
}

function findActiveCue(cues, posMs) {
  let lo = 0;
  let hi = cues.length - 1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    const c = cues[mid];
    if (posMs < c.startMs) hi = mid - 1;
    else if (posMs > c.endMs) lo = mid + 1;
    else return c;
  }
  return null;
}

async function loadStreamIntoVideo(streamObj, resumeSec = 0, useDirect = false) {
  const v = el("videoEl");
  if (state.hls) {
    state.hls.destroy();
    state.hls = null;
  }
  const sourceUrl = useDirect && streamObj.directUrl ? streamObj.directUrl : streamObj.url;
  const labelMode = useDirect ? "direct" : "proxy";
  if (useDirect) v.removeAttribute("crossorigin");
  else v.setAttribute("crossorigin", "anonymous");

  if (streamObj.format === "MKV" && /safari/i.test(navigator.userAgent) && !/chrome|android/i.test(navigator.userAgent)) {
    toast("Note: iPhone/Mac Safari prefers MP4 or HLS over MKV.", 3600);
  }

  el("playerStatus").classList.remove("hidden");
  el("playerStatus").textContent = `Loading ${streamObj.quality} (${labelMode})…`;

  let started = false;
  const onReady = () => {
    if (started) return;
    started = true;
    v.removeEventListener("loadedmetadata", onReady);
    v.removeEventListener("canplay", onReady);
    if (resumeSec > 5 && isFinite(v.duration) && resumeSec < v.duration - 15) {
      try {
        v.currentTime = resumeSec;
      } catch {}
    }
    el("playerStatus").classList.add("hidden");
    v.play().catch(() => {});
  };

  v.onerror = () => {
    if (!useDirect && streamObj.directUrl) {
      el("playerStatus").textContent = `Retrying ${streamObj.quality} directly…`;
      loadStreamIntoVideo(streamObj, resumeSec, true);
      return;
    }
    if (activeStreamIndex + 1 < activeStreams.length) {
      activeStreamIndex += 1;
      const qSel = el("qualitySelect");
      if (qSel) qSel.value = String(activeStreamIndex);
      const next = activeStreams[activeStreamIndex];
      toast(`Switching to ${next.quality} (${next.format})`);
      loadStreamIntoVideo(next, resumeSec, false);
      return;
    }
    el("playerStatus").classList.remove("hidden");
    el("playerStatus").textContent = "Stream error — try another quality or reload.";
  };

  if (streamObj.format === "HLS") {
    if (v.canPlayType("application/vnd.apple.mpegurl")) {
      // Native Safari HLS (best performance, hardware decode & AirPlay on iPhone/Mac!)
      v.src = sourceUrl;
      v.addEventListener("loadedmetadata", onReady, { once: true });
      v.addEventListener("canplay", onReady, { once: true });
      v.load();
    } else {
      try {
        const HlsLib = await ensureHlsJs();
        if (HlsLib.isSupported()) {
          const hls = new HlsLib({
            maxBufferLength: 60,
            maxMaxBufferLength: 90,
            maxBufferSize: 120 * 1024 * 1024,
            startFragPrefetch: true,
          });
          state.hls = hls;
          hls.loadSource(sourceUrl);
          hls.attachMedia(v);
          hls.on(HlsLib.Events.MANIFEST_PARSED, onReady);
          hls.on(HlsLib.Events.ERROR, (_, data) => {
            if (data?.fatal) v.onerror();
          });
        } else {
          v.src = sourceUrl;
          v.addEventListener("loadedmetadata", onReady, { once: true });
          v.addEventListener("canplay", onReady, { once: true });
          v.load();
        }
      } catch {
        v.src = sourceUrl;
        v.addEventListener("loadedmetadata", onReady, { once: true });
        v.addEventListener("canplay", onReady, { once: true });
        v.load();
      }
    }
  } else {
    v.src = sourceUrl;
    v.addEventListener("loadedmetadata", onReady, { once: true });
    v.addEventListener("canplay", onReady, { once: true });
    v.load();
  }
}

async function startPlayback(item, se = 0, ep = 0, resumeSec = 0) {
  state.playerItem = item;
  state.playerSeason = se;
  state.playerEpisode = ep;
  state.subCues = [];
  state.subOffsetMs = 0;
  el("syncMinusBtn").blur();
  el("subSyncVal").textContent = "0.0s";
  el("detailModal").classList.add("hidden");
  el("playerOverlay").classList.remove("hidden");
  el("playerTitle").textContent = se > 0 ? `${item.title} · S${se} E${ep}` : item.title;
  el("playerStatus").classList.remove("hidden");
  el("playerStatus").textContent = "Resolving streams…";
  el("nextEpBtn").classList.toggle("hidden", !(se > 0 && ep > 0));

  clearInterval(progressSaveTimer);
  progressSaveTimer = setInterval(() => {
    const v = el("videoEl");
    if (state.playerItem && !v.paused && v.currentTime > 5 && isFinite(v.duration)) {
      saveProgress(state.playerItem, state.playerSeason, state.playerEpisode, v.currentTime, v.duration);
    }
  }, 10000);

  try {
    const qs = new URLSearchParams({ id: item.id, detailPath: item.detailPath || "movie", se: String(se), ep: String(ep) });
    const data = await apiGet(`/api/play?${qs.toString()}`);
    const streams = data.streams || [];
    if (!streams.length) {
      el("playerStatus").textContent = "No playable stream returned.";
      return;
    }

    activeStreams = streams;
    activeStreamIndex = 0;

    const qSel = el("qualitySelect");
    qSel.innerHTML = streams.map((s, idx) => `<option value="${idx}">${esc(s.quality)} (${esc(s.format)})</option>`).join("");
    qSel.onchange = () => {
      activeStreamIndex = Number(qSel.value) || 0;
      loadStreamIntoVideo(streams[activeStreamIndex], el("videoEl").currentTime || 0, false);
    };

    const cSel = el("captionSelect");
    const caps = data.captions || [];
    cSel.innerHTML = `<option value="-1">Sub: Off</option>` + caps.map((c, idx) => `<option value="${idx}">${esc(c.label)}</option>`).join("");
    cSel.onchange = async () => {
      const idx = Number(cSel.value);
      if (idx < 0) {
        state.subCues = [];
        el("subOverlay").innerHTML = "";
        return;
      }
      try {
        const res = await fetch(caps[idx].url);
        const buf = await res.arrayBuffer();
        state.subCues = parseSubtitleText(decodeSubtitleBytes(buf));
        toast(`Loaded ${state.subCues.length} subtitle lines`);
      } catch {
        toast("Could not load subtitle track");
      }
    };

    await loadStreamIntoVideo(streams[0], resumeSec, false);
  } catch (err) {
    el("playerStatus").textContent = `Playback failed: ${err.message}`;
  }
}

/* ---- 18+ PIN Modal ---- */
let pinSuccessCb = null;
function openPinModal(mode, onSuccess = null) {
  state.pinMode = mode;
  pinSuccessCb = onSuccess;
  const hasPin = Boolean(localStorage.getItem(LS_KEYS.pinHash));
  el("pinInput").value = "";
  el("pinError").classList.add("hidden");
  el("pinTitle").textContent = mode === "unlock" ? "Enter 18+ PIN" : hasPin ? "Change 18+ PIN" : "Set 4-Digit PIN";
  el("pinRemoveBtn").classList.toggle("hidden", !(mode === "manage" && hasPin));
  el("pinModal").classList.remove("hidden");
  setTimeout(() => el("pinInput").focus(), 60);
}

/* ---- Init & Event Wiring ---- */
function wireEvents() {
  const hideSplash = () => {
    const sp = el("splash");
    if (!sp.classList.contains("fade-out")) sp.classList.add("fade-out");
  };
  el("splash").addEventListener("click", hideSplash);
  setTimeout(hideSplash, 2250);

  el("brandBtn").addEventListener("click", () => selectCategoryTab("all", "Trending"));
  el("openSetupBtn").addEventListener("click", () => el("settingsModal").classList.remove("hidden"));
  el("settingsBtn").addEventListener("click", () => el("settingsModal").classList.remove("hidden"));
  el("installHelpBtn").addEventListener("click", () => el("settingsModal").classList.remove("hidden"));
  el("settingsCloseBtn").addEventListener("click", () => el("settingsModal").classList.add("hidden"));
  el("settingsBackdrop").addEventListener("click", () => el("settingsModal").classList.add("hidden"));
  el("detailCloseBtn").addEventListener("click", () => el("detailModal").classList.add("hidden"));
  el("detailBackdrop").addEventListener("click", () => el("detailModal").classList.add("hidden"));
  el("detailPlayBtn").addEventListener("click", () => {
    if (!state.detailItem) return;
    const firstSe = state.detailData?.seasons?.[0]?.number || 0;
    startPlayback(state.detailItem, firstSe, firstSe ? 1 : 0, 0);
  });
  el("detailSaveBtn").addEventListener("click", () => state.detailItem && toggleWatchlist(state.detailItem));

  let searchTimer = null;
  el("searchInput").addEventListener("input", (e) => {
    const v = e.target.value;
    el("clearSearchBtn").classList.toggle("hidden", !v);
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => runSearch(v), 350);
  });
  el("clearSearchBtn").addEventListener("click", () => {
    el("searchInput").value = "";
    el("clearSearchBtn").classList.add("hidden");
    renderView("home");
  });

  el("loadMoreBtn").addEventListener("click", () => {
    state.catalogPage++;
    loadCatalog(false);
  });

  document.querySelectorAll(".bnav-btn").forEach((btn) =>
    btn.addEventListener("click", () => {
      const k = btn.dataset.nav;
      if (k === "home") selectCategoryTab("all", "Trending");
      else if (k === "explore") el("searchInput").focus();
      else if (k === "list") {
        renderMyList();
        renderView("list");
      } else if (k === "me") el("settingsModal").classList.remove("hidden");
    })
  );

  // Settings controls
  el("apiBaseInput").value = state.apiBase;
  el("adultToggle").checked = !state.safeMode;
  el("pinStatusText").textContent = localStorage.getItem(LS_KEYS.pinHash) ? "Active" : "Not set";

  el("saveApiBtn").addEventListener("click", async () => {
    const url = normalizeApiBase(el("apiBaseInput").value);
    if (!url || !/^https?:\/\//i.test(url)) {
      el("apiStatusText").textContent = "Enter a valid https:// Worker URL.";
      return;
    }
    el("apiStatusText").textContent = "Testing connection…";
    try {
      const r = await fetch(`${url}/health`);
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      state.apiBase = url;
      localStorage.setItem(LS_KEYS.apiBase, url);
      el("apiStatusText").textContent = "Connected! Loading home…";
      toast("Worker connected!");
      loadHome();
    } catch (e) {
      el("apiStatusText").textContent = `Connection failed: ${e.message}`;
    }
  });

  el("adultToggle").addEventListener("change", (e) => {
    state.safeMode = !e.target.checked;
    localStorage.setItem(LS_KEYS.safeMode, state.safeMode ? "1" : "0");
    if (state.safeMode && state.activeTab === "adult") selectCategoryTab("all", "Trending");
    renderCategoryRail();
  });

  el("managePinBtn").addEventListener("click", () => openPinModal("manage"));
  el("pinCloseBtn").addEventListener("click", () => el("pinModal").classList.add("hidden"));
  el("pinBackdrop").addEventListener("click", () => el("pinModal").classList.add("hidden"));
  el("pinRemoveBtn").addEventListener("click", () => {
    localStorage.removeItem(LS_KEYS.pinHash);
    el("pinStatusText").textContent = "Not set";
    el("pinModal").classList.add("hidden");
    toast("18+ PIN removed");
  });
  el("pinSubmitBtn").addEventListener("click", async () => {
    const val = el("pinInput").value.trim();
    if (!/^\d{4}$/.test(val)) {
      el("pinError").textContent = "Enter 4 digits.";
      el("pinError").classList.remove("hidden");
      return;
    }
    const hashed = await sha256Hex(val);
    if (state.pinMode === "manage") {
      localStorage.setItem(LS_KEYS.pinHash, hashed);
      el("pinStatusText").textContent = "Active";
      el("pinModal").classList.add("hidden");
      toast("18+ PIN saved");
    } else if (hashed === localStorage.getItem(LS_KEYS.pinHash)) {
      el("pinModal").classList.add("hidden");
      pinSuccessCb?.();
    } else {
      el("pinError").textContent = "Incorrect PIN.";
      el("pinError").classList.remove("hidden");
    }
  });

  el("clearHistoryBtn").addEventListener("click", () => {
    state.history = [];
    saveJson(LS_KEYS.history, []);
    renderContinueWatching();
    toast("History cleared");
  });

  // Player controls
  el("playerCloseBtn").addEventListener("click", stopPlayer);
  el("subMenuBtn").addEventListener("click", () => el("subPanel").classList.toggle("hidden"));
  el("nextEpBtn").addEventListener("click", () => {
    if (state.playerItem) startPlayback(state.playerItem, state.playerSeason, state.playerEpisode + 1, 0);
  });

  el("subSizeSlider").value = String(state.subScale);
  el("subSizeVal").textContent = `${state.subScale}%`;
  const applySubFont = () => {
    const px = Math.round(16 * (state.subScale / 100));
    el("subOverlay").style.fontSize = `${px}px`;
  };
  applySubFont();
  el("subSizeSlider").addEventListener("input", (e) => {
    state.subScale = Number(e.target.value);
    el("subSizeVal").textContent = `${state.subScale}%`;
    localStorage.setItem(LS_KEYS.subScale, String(state.subScale));
    applySubFont();
  });

  const updSync = () => {
    el("subSyncVal").textContent = `${(state.subOffsetMs / 1000).toFixed(1)}s`;
  };
  el("syncMinusBtn").addEventListener("click", () => { state.subOffsetMs -= 500; updSync(); });
  el("syncResetBtn").addEventListener("click", () => { state.subOffsetMs = 0; updSync(); });
  el("syncPlusBtn").addEventListener("click", () => { state.subOffsetMs += 500; updSync(); });

  el("subFileInput").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const buf = await file.arrayBuffer();
      const cues = parseSubtitleText(decodeSubtitleBytes(buf));
      if (!cues.length) {
        toast("No subtitle cues found in file");
        return;
      }
      state.subCues = cues;
      toast(`Subtitle loaded: ${file.name} (${cues.length} lines)`);
    } catch {
      toast("Failed to read subtitle file");
    }
    e.target.value = "";
  });

  el("pipBtn").addEventListener("click", async () => {
    const v = el("videoEl");
    try {
      if (document.pictureInPictureElement) {
        await document.exitPictureInPicture();
      } else if (v.requestPictureInPicture) {
        await v.requestPictureInPicture();
      } else if (v.webkitSupportsPresentationMode && v.webkitSetPresentationMode) {
        v.webkitSetPresentationMode(
          v.webkitPresentationMode === "picture-in-picture" ? "inline" : "picture-in-picture"
        );
      } else {
        toast("PiP not supported in this browser");
      }
    } catch {
      toast("Start playback first to use PiP");
    }
  });

  const v = el("videoEl");
  v.addEventListener("waiting", () => {
    if (!el("playerOverlay").classList.contains("hidden")) {
      el("playerStatus").classList.remove("hidden");
      el("playerStatus").textContent = "Buffering…";
    }
  });
  v.addEventListener("playing", () => el("playerStatus").classList.add("hidden"));
  v.addEventListener("timeupdate", () => {
    if (!state.subCues.length) {
      el("subOverlay").innerHTML = "";
      return;
    }
    const posMs = v.currentTime * 1000 + state.subOffsetMs;
    const hit = findActiveCue(state.subCues, posMs);
    el("subOverlay").innerHTML = hit ? `<span>${esc(hit.text)}</span>` : "";
  });

  // Mac keyboard shortcuts inside player
  window.addEventListener("keydown", (e) => {
    if (el("playerOverlay").classList.contains("hidden")) return;
    if (e.key === "Escape") stopPlayer();
    else if (e.key === " ") {
      e.preventDefault();
      if (v.paused) v.play();
      else v.pause();
    } else if (e.key === "ArrowRight") v.currentTime += 10;
    else if (e.key === "ArrowLeft") v.currentTime -= 10;
  });

  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
}

renderCategoryRail();
wireEvents();
loadHome();
