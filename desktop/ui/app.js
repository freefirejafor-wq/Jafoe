const invoke = (cmd, args = {}) => window.__TAURI__.core.invoke(cmd, args);

function safeLoadStorage(key) {
  try {
    const parsed = JSON.parse(localStorage.getItem(key) || "[]");
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function safeSaveStorage(key, value) {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch (e) {
    console.warn("Storage write failed:", e);
  }
}

function safeDownloadFilename(title, quality) {
  const cleaned = String(title || "")
    .replace(/[<>:"/\\|?*\x00-\x1f]/g, "")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 80);
  const base = cleaned || "CineNova_Video";
  return `${base}_${quality || "HD"}.mp4`;
}

function isEpisodicItem(item) {
  const t = String(item?.mediaType || "").toUpperCase();
  return t === "TV_SERIES" || t === "SERIES" || t === "ANIME" || t === "DRAMA";
}

const state = {
  proxyPort: 0,
  source: "all",
  activeTab: "home",
  heroItems: [],
  heroIndex: 0,
  heroTimer: null,
  homeCache: {},
  catalogCategory: "movie",
  catalogGenre: "",
  catalogPage: 1,
  catalogItems: [],
  detailItem: null,
  detailData: null,
  detailReqId: 0,
  playerItem: null,
  playerSeason: 0,
  playerEpisode: 0,
  playerReqId: 0,
  currentStreamIdx: 0,
  streamsResult: null,
  hlsInstance: null,
  audioCtx: null,
  gainNode: null,
  eqLow: null,
  eqWarm: null,
  eqMid: null,
  eqPresence: null,
  eqHigh: null,
  compNode: null,
  limiterNode: null,
  dolbyEnabled: true,
  chromeTimer: null,
  subtitleTrackEl: null,
  watchlist: safeLoadStorage("cn_watchlist"),
  history: safeLoadStorage("cn_history"),
};

const GENRES = ["All", "Action", "Comedy", "Drama", "Horror", "Thriller", "Romance", "Sci-Fi", "Animation"];

const el = (id) => document.getElementById(id);

function showToast(msg, ms = 3200) {
  const t = el("toast");
  t.textContent = msg;
  t.classList.remove("hidden");
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => t.classList.add("hidden"), ms);
}

function genresText(item) {
  if (!item) return "";
  return Array.isArray(item.genres) ? item.genres.filter(Boolean).join(", ") : String(item.genres || "");
}

function escapeHtml(str) {
  return String(str || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function proxyMediaUrl(url, referer = "", ua = "") {
  if (!url) return "";
  if (!state.proxyPort) return url;
  const p = new URLSearchParams({ url });
  if (referer) p.set("ref", referer);
  if (ua) p.set("ua", ua);
  return `http://127.0.0.1:${state.proxyPort}/proxy?${p.toString()}`;
}

function proxySubtitleUrl(url, referer = "") {
  if (!url || !state.proxyPort) return url;
  const p = new URLSearchParams({ url });
  if (referer) p.set("ref", referer);
  return `http://127.0.0.1:${state.proxyPort}/subtitle?${p.toString()}`;
}

function formatTime(secs) {
  if (!isFinite(secs) || secs < 0) return "00:00";
  const s = Math.floor(secs);
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const r = s % 60;
  if (h > 0) return `${h}:${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}`;
  return `${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}`;
}

async function init() {
  try {
    state.proxyPort = await invoke("get_proxy_port");
  } catch (e) {
    console.warn("Proxy init failed:", e);
  }

  bindEvents();
  await loadHome();

  setTimeout(() => {
    const sp = el("splash");
    sp.classList.add("fade-out");
    setTimeout(() => sp.remove(), 450);
  }, 850);
}

function bindEvents() {
  window.addEventListener("scroll", () => {
    el("topbar").classList.toggle("scrolled", window.scrollY > 24);
  });

  el("brandBtn").addEventListener("click", () => switchTab("home"));

  document.querySelectorAll(".nav-tab").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  document.querySelectorAll(".server-pill").forEach((btn) => {
    btn.addEventListener("click", async () => {
      document.querySelectorAll(".server-pill").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      state.source = btn.dataset.source;
      if (state.activeTab === "home") {
        await loadHome(true);
      } else if (state.activeTab === "search") {
        await performSearch(el("searchInput").value);
      }
    });
  });

  let searchDebounce = null;
  el("searchInput").addEventListener("input", (e) => {
    const val = e.target.value;
    el("clearSearchBtn").classList.toggle("hidden", !val);
    clearTimeout(searchDebounce);
    if (!val.trim()) {
      switchTab("home");
      return;
    }
    searchDebounce = setTimeout(() => performSearch(val), 420);
  });

  el("clearSearchBtn").addEventListener("click", () => {
    el("searchInput").value = "";
    el("clearSearchBtn").classList.add("hidden");
    switchTab("home");
  });

  el("loadMoreBtn").addEventListener("click", () => {
    state.catalogPage += 1;
    loadCatalog(true);
  });

  el("detailBackdrop").addEventListener("click", closeDetail);
  el("closeDetailBtn").addEventListener("click", closeDetail);

  el("detailPlayBtn").addEventListener("click", () => {
    if (!state.detailItem) return;
    const item = state.detailItem;
    const seasons = state.detailData?.seasons || [];
    const episodic = seasons.length > 0 || isEpisodicItem(item);
    const firstSe = seasons[0]?.seasonNumber || (episodic ? 1 : 0);
    const firstEp = seasons[0]?.episodes?.[0]?.episode || (episodic ? 1 : 0);
    closeDetail();
    openPlayer(item, firstSe, firstEp);
  });

  el("detailListBtn").addEventListener("click", () => {
    if (!state.detailItem) return;
    toggleWatchlist(state.detailItem);
    updateDetailListBtn();
  });

  el("detailDownloadBtn").addEventListener("click", async () => {
    if (!state.detailItem) return;
    const item = state.detailItem;
    if (item.source === "youtube") {
      return showToast("YouTube streams cannot be downloaded directly.");
    }
    const seasons = state.detailData?.seasons || [];
    const episodic = seasons.length > 0 || isEpisodicItem(item);
    const dlSe = seasons[0]?.seasonNumber || (episodic ? 1 : 0);
    const dlEp = seasons[0]?.episodes?.[0]?.episode || (episodic ? 1 : 0);
    showToast("Preparing download stream...");
    try {
      const res = await invoke("get_streams", { item, se: dlSe, ep: dlEp });
      const streams = res.streams || [];
      const best =
        streams.find((s) => String(s.format || "").toUpperCase() !== "HLS" && !String(s.url || "").includes(".m3u8")) ||
        streams[0];
      if (!best) return showToast("No downloadable stream found.");
      if (String(best.format || "").toUpperCase() === "HLS" || String(best.url || "").includes(".m3u8")) {
        return showToast("This server only offers live HLS playlists; try MovieBox server for MP4 download.");
      }
      const safeName = safeDownloadFilename(item.title, best.quality);
      showToast(`Downloading to Downloads/CineNova/${safeName}...`, 4000);
      const savedPath = await invoke("download_media", {
        url: best.url,
        filename: safeName,
        referer: best.headers?.Referer || null,
        userAgent: best.headers?.["User-Agent"] || null,
      });
      showToast(`Saved: ${savedPath}`, 5000);
    } catch (err) {
      showToast(`Download failed: ${err}`);
    }
  });

  bindPlayerEvents();

  window.addEventListener("keydown", (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
      e.preventDefault();
      el("searchInput").focus();
      return;
    }
    if (!el("playerOverlay").classList.contains("hidden")) {
      handlePlayerKey(e);
    } else if (e.key === "Escape" && !el("detailModal").classList.contains("hidden")) {
      closeDetail();
    }
  });
}

async function switchTab(tab) {
  state.activeTab = tab;
  document.querySelectorAll(".nav-tab").forEach((b) => {
    b.classList.toggle("active", b.dataset.tab === tab);
  });
  document.querySelectorAll(".view").forEach((v) => v.classList.remove("active"));

  if (tab === "home") {
    el("homeView").classList.add("active");
    await loadHome();
  } else if (tab === "movie" || tab === "series" || tab === "anime") {
    el("catalogView").classList.add("active");
    state.catalogCategory = tab;
    state.catalogGenre = "";
    state.catalogPage = 1;
    el("catalogTitle").textContent = tab === "movie" ? "Movies" : tab === "series" ? "TV Series" : "Anime";
    renderGenreBar();
    await loadCatalog(false);
  } else if (tab === "natok") {
    el("natokView").classList.add("active");
    await loadNatokMusic();
  } else if (tab === "mylist") {
    el("mylistView").classList.add("active");
    renderMyList();
  } else if (tab === "search") {
    el("searchView").classList.add("active");
  }
}

async function loadHome(force = false) {
  const key = state.source;
  if (!force && state.homeCache[key]) {
    renderHome(state.homeCache[key]);
    return;
  }
  el("heroContainer").innerHTML = `<div class="hero-skeleton skeleton"></div>`;
  el("homeShelves").innerHTML = "";
  try {
    const feed = await invoke("get_home", { source: state.source });
    state.homeCache[key] = feed;
    renderHome(feed);
  } catch (err) {
    el("homeShelves").innerHTML = `<p style="padding:24px;color:#A1A1AA;">Failed loading catalog: ${escapeHtml(err)}</p>`;
  }
}

function renderHome(feed) {
  const heroPool = (feed.banners && feed.banners.length ? feed.banners : feed.trendingItems) || [];
  state.heroItems = heroPool.slice(0, 6);
  state.heroIndex = 0;
  renderHero();
  clearInterval(state.heroTimer);
  if (state.heroItems.length > 1) {
    state.heroTimer = setInterval(() => {
      state.heroIndex = (state.heroIndex + 1) % state.heroItems.length;
      renderHero();
    }, 6500);
  }

  const shelvesEl = el("homeShelves");
  shelvesEl.innerHTML = "";
  (feed.sections || []).forEach((sec) => {
    if (!sec.items || !sec.items.length) return;
    shelvesEl.appendChild(createShelfNode(sec.title, sec.items));
  });
}

function renderHero() {
  const heroEl = el("heroContainer");
  const item = state.heroItems[state.heroIndex];
  if (!item) {
    heroEl.innerHTML = "";
    return;
  }
  const bg = item.backdropUrl || item.posterUrl;
  heroEl.innerHTML = `
    <img class="hero-bg" src="${escapeHtml(bg)}" alt="${escapeHtml(item.title)}" />
    <div class="hero-scrim"></div>
    <div class="hero-content">
      <div class="hero-badges">
        <span class="badge badge-red">${escapeHtml(item.qualityBadge || "HD")}</span>
        ${item.rating ? `<span class="badge">&#9733; ${escapeHtml(item.rating)}</span>` : ""}
        ${item.year ? `<span class="badge">${escapeHtml(item.year)}</span>` : ""}
      </div>
      <h1 class="hero-title">${escapeHtml(item.title)}</h1>
      <p class="hero-desc">${escapeHtml(item.description || genresText(item) || "Watch free HD streams on CineNova Desktop.")}</p>
      <div class="hero-actions">
        <button class="btn-primary" id="heroPlayBtn">
          <svg viewBox="0 0 24 24" fill="currentColor" width="18" height="18"><path d="M8 5v14l11-7z"/></svg>
          Play
        </button>
        <button class="btn-glass" id="heroInfoBtn">More Info</button>
      </div>
    </div>
    <div class="hero-dots">
      ${state.heroItems
        .map((_, idx) => `<button class="hero-dot ${idx === state.heroIndex ? "active" : ""}" data-idx="${idx}"></button>`)
        .join("")}
    </div>
  `;

  el("heroPlayBtn").addEventListener("click", () => {
    const episodic = isEpisodicItem(item);
    openPlayer(item, episodic ? 1 : 0, episodic ? 1 : 0);
  });
  el("heroInfoBtn").addEventListener("click", () => openDetail(item));
  heroEl.querySelectorAll(".hero-dot").forEach((dot) => {
    dot.addEventListener("click", () => {
      state.heroIndex = Number(dot.dataset.idx);
      renderHero();
    });
  });
}

function createShelfNode(title, items) {
  const wrap = document.createElement("div");
  const isYt = items[0]?.source === "youtube";
  wrap.innerHTML = `
    <div class="shelf-header">
      <h2 class="shelf-title">${escapeHtml(title)}</h2>
      <div class="shelf-controls">
        <button class="shelf-arrow prev" title="Scroll Left">&lsaquo;</button>
        <button class="shelf-arrow next" title="Scroll Right">&rsaquo;</button>
      </div>
    </div>
    <div class="shelf-row"></div>
  `;
  const row = wrap.querySelector(".shelf-row");
  items.forEach((it) => row.appendChild(createPosterCard(it, isYt)));
  wrap.querySelector(".prev").addEventListener("click", () => {
    row.scrollBy({ left: -560, behavior: "smooth" });
  });
  wrap.querySelector(".next").addEventListener("click", () => {
    row.scrollBy({ left: 560, behavior: "smooth" });
  });
  return wrap;
}

function createPosterCard(item, landscape = false) {
  const card = document.createElement("div");
  card.className = `poster-card${landscape || item.source === "youtube" ? " landscape" : ""}`;
  card.innerHTML = `
    <div class="poster-img-wrap">
      <img class="poster-img" loading="lazy" src="${escapeHtml(item.posterUrl)}" alt="${escapeHtml(item.title)}" />
      <div class="poster-hover-overlay">
        <span class="poster-rating">${item.rating ? `&#9733; ${escapeHtml(item.rating)}` : ""}</span>
        <span class="badge">${escapeHtml(item.qualityBadge || "HD")}</span>
      </div>
    </div>
    <div class="poster-title" title="${escapeHtml(item.title)}">${escapeHtml(item.title)}</div>
    <div class="poster-sub">${escapeHtml([item.year, genresText(item)].filter(Boolean).join(" • ") || item.source)}</div>
  `;
  card.addEventListener("click", () => {
    if (item.source === "youtube") {
      openPlayer(item, 0, 0);
    } else {
      openDetail(item);
    }
  });
  return card;
}

function renderGenreBar() {
  const bar = el("genreBar");
  bar.innerHTML = GENRES.map(
    (g) => `<button class="genre-chip ${(g === "All" && !state.catalogGenre) || g === state.catalogGenre ? "active" : ""}" data-g="${g === "All" ? "" : g}">${g}</button>`
  ).join("");
  bar.querySelectorAll(".genre-chip").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.catalogGenre = btn.dataset.g;
      state.catalogPage = 1;
      renderGenreBar();
      loadCatalog(false);
    });
  });
}

async function loadCatalog(append = false) {
  if (!append) el("catalogGrid").innerHTML = "";
  try {
    const items = await invoke("get_catalog", {
      category: state.catalogCategory,
      genre: state.catalogGenre || null,
      year: null,
      page: state.catalogPage,
    });
    const grid = el("catalogGrid");
    items.forEach((it) => grid.appendChild(createPosterCard(it)));
    el("loadMoreBtn").classList.toggle("hidden", items.length < 10);
  } catch (err) {
    showToast(`Catalog error: ${err}`);
  }
}

async function loadNatokMusic() {
  const container = el("natokShelves");
  container.innerHTML = `<p style="padding:12px 0;color:#A1A1AA;">Loading Bangla Natok &amp; Songs...</p>`;
  try {
    const feed = state.homeCache["all"] || (await invoke("get_home", { source: "all" }));
    state.homeCache["all"] = feed;
    container.innerHTML = "";
    const matched = (feed.sections || []).filter((s) => /natok|song|drama|music/i.test(s.title) && s.items?.length);
    if (!matched.length) {
      container.innerHTML = `<p style="padding:12px 0;color:#A1A1AA;">No Natok or Music items available right now. Try refreshing.</p>`;
      return;
    }
    matched.forEach((s) => container.appendChild(createShelfNode(s.title, s.items)));
  } catch (err) {
    container.innerHTML = `<p style="padding:12px 0;color:#EF4444;">Failed loading Natok &amp; Music: ${escapeHtml(err)}</p>`;
  }
}

async function performSearch(query) {
  switchTab("search");
  el("searchTitle").textContent = `Results for "${query.trim()}"`;
  const grid = el("searchGrid");
  grid.innerHTML = `<p style="color:#A1A1AA;">Searching servers...</p>`;
  try {
    const items = await invoke("search_media", { query: query.trim(), source: state.source, page: 1 });
    grid.innerHTML = "";
    if (!items.length) {
      grid.innerHTML = `<p style="color:#A1A1AA;">No matches found. Try another keyword or switch server.</p>`;
      return;
    }
    items.forEach((it) => grid.appendChild(createPosterCard(it)));
  } catch (err) {
    grid.innerHTML = `<p style="color:#EF4444;">Search error: ${escapeHtml(err)}</p>`;
  }
}

function toggleWatchlist(item) {
  const idx = state.watchlist.findIndex((w) => w.id === item.id && w.source === item.source);
  if (idx >= 0) {
    state.watchlist.splice(idx, 1);
    showToast("Removed from My List");
  } else {
    state.watchlist.unshift(item);
    showToast("Added to My List");
  }
  safeSaveStorage("cn_watchlist", state.watchlist.slice(0, 60));
}

function addToHistory(item) {
  state.history = state.history.filter((h) => !(h.id === item.id && h.source === item.source));
  state.history.unshift(item);
  safeSaveStorage("cn_history", state.history.slice(0, 40));
}

function renderMyList() {
  const wl = el("watchlistGrid");
  const hg = el("historyGrid");
  wl.innerHTML = state.watchlist.length ? "" : `<p style="color:#A1A1AA;">Your watchlist is empty.</p>`;
  state.watchlist.forEach((it) => wl.appendChild(createPosterCard(it)));
  hg.innerHTML = state.history.length ? "" : `<p style="color:#A1A1AA;">No watch history yet.</p>`;
  state.history.forEach((it) => hg.appendChild(createPosterCard(it)));
}

async function openDetail(item) {
  const reqId = ++state.detailReqId;
  state.detailItem = item;
  state.detailData = null;
  el("detailModal").classList.remove("hidden");
  el("detailTitle").textContent = item.title;
  el("detailBackdropImg").src = item.backdropUrl || item.posterUrl;
  const renderMetaHtml = (it) => {
    const ratingHtml = it.rating ? `<span class="detail-rating-gold">&#9733; ${escapeHtml(it.rating)}</span>` : "";
    const parts = [it.year, it.country, genresText(it)].filter(Boolean).map((p) => escapeHtml(p)).join(" &nbsp;|&nbsp; ");
    return `${ratingHtml}${parts}`;
  };
  el("detailMeta").innerHTML = renderMetaHtml(item);
  el("detailDesc").textContent = item.description || "Fetching details...";
  el("detailBadges").innerHTML = `<span class="badge badge-red">${escapeHtml(item.qualityBadge || "HD")}</span><span class="badge">${escapeHtml(item.source)}</span>`;
  el("castSection").classList.add("hidden");
  el("episodeSection").classList.add("hidden");
  el("commentsSection").classList.add("hidden");
  updateDetailListBtn();

  try {
    const detail = await invoke("get_detail", { item });
    if (reqId !== state.detailReqId || el("detailModal").classList.contains("hidden")) return;
    state.detailData = detail;
    if (detail.item) {
      state.detailItem = detail.item;
      el("detailDesc").textContent = detail.synopsis || detail.item.description || item.description || "Ready to stream in HD.";
      el("detailMeta").innerHTML = renderMetaHtml(detail.item);
    } else {
      el("detailDesc").textContent = detail.synopsis || item.description || "Ready to stream in HD.";
    }
    if (detail.cast && detail.cast.length) {
      el("castSection").classList.remove("hidden");
      el("castHeading").textContent = `Starring (${detail.cast.length})`;
      el("castGrid").innerHTML = detail.cast
        .map((m) => {
          const initials = escapeHtml((m.name || "?").slice(0, 2).toUpperCase());
          const photo = m.avatarUrl
            ? `<img class="cast-photo" src="${escapeHtml(m.avatarUrl)}" alt="${escapeHtml(m.name)}" loading="lazy" onerror="this.remove()" />`
            : initials;
          const role = escapeHtml(m.role || "Cast");
          return `<div class="cast-card"><div class="cast-photo-wrap">${photo}</div><div class="cast-name">${escapeHtml(m.name)}</div><div class="cast-role">${role}</div></div>`;
        })
        .join("");
    }
    if (detail.seasons && detail.seasons.length) {
      renderSeasons(detail.seasons);
    }
    if (detail.comments && detail.comments.length) {
      el("commentsSection").classList.remove("hidden");
      el("commentsList").innerHTML = detail.comments
        .slice(0, 6)
        .map(
          (c) => `<div class="comment-card"><div class="comment-author">${escapeHtml(c.author)}</div><div class="comment-text">${escapeHtml(c.text)}</div></div>`
        )
        .join("");
    }
  } catch (err) {
    console.warn("Detail fetch failed:", err);
    if (reqId === state.detailReqId) {
      el("detailDesc").textContent = item.description || "Ready to stream in HD.";
    }
  }
}

function updateDetailListBtn() {
  if (!state.detailItem) return;
  const saved = state.watchlist.some((w) => w.id === state.detailItem.id && w.source === state.detailItem.source);
  const btn = el("detailListBtn");
  btn.textContent = saved ? "✓ Saved" : "Wishlist";
  btn.classList.toggle("active", saved);
}

function renderSeasons(seasons) {
  el("episodeSection").classList.remove("hidden");
  const select = el("seasonSelect");
  select.innerHTML = seasons.map((s, idx) => `<option value="${idx}">${escapeHtml(s.title || `Season ${s.seasonNumber}`)}</option>`).join("");
  const showEp = (idx) => {
    const s = seasons[idx];
    const grid = el("episodeGrid");
    grid.innerHTML = "";
    (s.episodes || []).forEach((ep, epIdx) => {
      const b = document.createElement("button");
      b.className = epIdx === 0 ? "ep-btn active" : "ep-btn";
      b.textContent = String(ep.episode).padStart(2, "0");
      b.title = ep.title || `Episode ${ep.episode}`;
      b.addEventListener("click", () => {
        const item = state.detailItem;
        closeDetail();
        openPlayer(item, s.seasonNumber, ep.episode);
      });
      grid.appendChild(b);
    });
  };
  select.onchange = () => showEp(Number(select.value));
  showEp(0);
}

function closeDetail() {
  el("detailModal").classList.add("hidden");
}

/* ---------- Custom Video Player + Dolby EQ + Audio Boost ---------- */
function bindPlayerEvents() {
  const v = el("videoEl");
  el("playerBackBtn").addEventListener("click", closePlayer);
  el("playPauseBtn").addEventListener("click", togglePlayPause);
  el("rewBtn").addEventListener("click", () => seekBy(-10));
  el("fwdBtn").addEventListener("click", () => seekBy(10));
  el("muteBtn").addEventListener("click", () => {
    v.muted = !v.muted;
    el("muteBtn").textContent = v.muted ? "Muted" : "Vol";
  });
  el("volumeSlider").addEventListener("input", (e) => {
    const val = Number(e.target.value);
    v.volume = Math.min(1, Math.max(0, val));
    v.muted = val === 0;
    const lbl = el("volumeLabel");
    if (lbl) lbl.textContent = `${Math.round(val * 100)}%`;
    applyAudioProfile();
  });
  el("seekSlider").addEventListener("input", (e) => {
    if (isFinite(v.duration)) {
      v.currentTime = (Number(e.target.value) / 100) * v.duration;
    }
  });
  el("fullscreenBtn").addEventListener("click", toggleFullscreen);

  el("dolbyToggleBtn").addEventListener("click", () => {
    state.dolbyEnabled = !state.dolbyEnabled;
    el("dolbyToggleBtn").textContent = state.dolbyEnabled ? "Dolby: ON" : "Dolby: OFF";
    el("dolbyModeWrap").classList.toggle("hidden", !state.dolbyEnabled);
    applyAudioProfile();
  });
  el("dolbySelect").addEventListener("change", applyAudioProfile);

  el("qualitySelect").addEventListener("change", (e) => {
    const idx = Number(e.target.value);
    const chosen = state.streamsResult?.streams?.[idx];
    if (chosen) {
      const t = v.currentTime || 0;
      startVideoStream(chosen, t, idx);
    }
  });

  el("subtitleSelect").addEventListener("change", (e) => {
    applySubtitleIndex(Number(e.target.value));
  });

  el("skipIntroBtn").addEventListener("click", () => {
    v.currentTime = Math.min(v.duration || 99999, (v.currentTime || 0) + 85);
    el("skipIntroBtn").classList.add("hidden");
  });

  el("playerNextEpBtn").addEventListener("click", () => {
    if (!state.playerItem) return;
    openPlayer(state.playerItem, state.playerSeason || 1, (state.playerEpisode || 1) + 1);
  });

  el("playerDownloadBtn").addEventListener("click", async () => {
    const idx = Number(el("qualitySelect").value || 0);
    const streams = state.streamsResult?.streams || [];
    const chosen =
      streams[idx] ||
      streams.find((s) => String(s.format || "").toUpperCase() !== "HLS" && !String(s.url || "").includes(".m3u8"));
    if (!chosen || !state.playerItem) return showToast("Stream not ready yet.");
    if (String(chosen.format || "").toUpperCase() === "HLS" || String(chosen.url || "").includes(".m3u8")) {
      const mp4Alt = streams.find((s) => String(s.format || "").toUpperCase() !== "HLS" && !String(s.url || "").includes(".m3u8"));
      if (!mp4Alt) return showToast("Current server only provides HLS playlist; direct MP4 download unavailable.");
      const safeName = safeDownloadFilename(state.playerItem.title, mp4Alt.quality);
      showToast(`Downloading ${safeName} to Downloads/CineNova...`);
      try {
        const saved = await invoke("download_media", {
          url: mp4Alt.url,
          filename: safeName,
          referer: mp4Alt.headers?.Referer || null,
          userAgent: mp4Alt.headers?.["User-Agent"] || null,
        });
        showToast(`Saved: ${saved}`, 5000);
      } catch (err) {
        showToast(`Download error: ${err}`);
      }
      return;
    }
    const safeName = safeDownloadFilename(state.playerItem.title, chosen.quality);
    showToast(`Downloading ${safeName} to Downloads/CineNova...`);
    try {
      const saved = await invoke("download_media", {
        url: chosen.url,
        filename: safeName,
        referer: chosen.headers?.Referer || null,
        userAgent: chosen.headers?.["User-Agent"] || null,
      });
      showToast(`Saved: ${saved}`, 5000);
    } catch (err) {
      showToast(`Download error: ${err}`);
    }
  });

  v.addEventListener("timeupdate", () => {
    if (isFinite(v.duration) && v.duration > 0) {
      el("seekSlider").value = (v.currentTime / v.duration) * 100;
      el("timeCurrent").textContent = formatTime(v.currentTime);
      el("timeTotal").textContent = formatTime(v.duration);
    }
    const isSeries = state.playerSeason > 0 || state.playerEpisode > 0;
    const showSkip = isSeries && v.currentTime >= 0.5 && v.currentTime <= 5.5;
    el("skipIntroBtn").classList.toggle("hidden", !showSkip);

    if (state.playerItem?.source === "movielinkbd") {
      if (v.currentTime < 6.8) {
        if (!v.dataset.introMuted) {
          v.muted = true;
          v.dataset.introMuted = "1";
          el("introMutePill").classList.remove("hidden");
        }
      } else if (v.dataset.introMuted === "1") {
        v.muted = false;
        v.dataset.introMuted = "done";
        el("introMutePill").classList.add("hidden");
      }
    }
  });

  v.addEventListener("play", () => {
    el("playIcon").classList.add("hidden");
    el("pauseIcon").classList.remove("hidden");
    el("playerSpinner").classList.add("hidden");
    ensureAudioGraph();
  });
  v.addEventListener("pause", () => {
    el("playIcon").classList.remove("hidden");
    el("pauseIcon").classList.add("hidden");
  });
  v.addEventListener("waiting", () => {
    el("playerStatusText").textContent = "Buffering...";
    el("playerSpinner").classList.remove("hidden");
  });
  v.addEventListener("canplay", () => el("playerSpinner").classList.add("hidden"));

  const stage = el("playerStage");
  const wakeChrome = () => {
    el("playerChrome").classList.remove("idle");
    clearTimeout(state.chromeTimer);
    state.chromeTimer = setTimeout(() => {
      if (!v.paused) el("playerChrome").classList.add("idle");
    }, 3200);
  };
  stage.addEventListener("mousemove", wakeChrome);
  stage.addEventListener("click", (e) => {
    if (e.target === v) togglePlayPause();
    wakeChrome();
  });
}

function handlePlayerKey(e) {
  const tag = (document.activeElement?.tagName || "").toUpperCase();
  if (e.key === "Escape") return closePlayer();
  if (tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT") return;
  if (e.key === " ") {
    e.preventDefault();
    return togglePlayPause();
  }
  if (e.key === "ArrowLeft") return seekBy(-10);
  if (e.key === "ArrowRight") return seekBy(10);
  if (e.key.toLowerCase() === "f") return toggleFullscreen();
  if (e.key.toLowerCase() === "m") {
    const v = el("videoEl");
    v.muted = !v.muted;
    el("muteBtn").textContent = v.muted ? "Muted" : "Vol";
  }
}

function togglePlayPause() {
  const v = el("videoEl");
  if (v.paused) v.play().catch(() => {});
  else v.pause();
}

function seekBy(delta) {
  const v = el("videoEl");
  if (isFinite(v.duration)) v.currentTime = Math.max(0, Math.min(v.duration, v.currentTime + delta));
}

async function toggleFullscreen() {
  try {
    const win = window.__TAURI__.window.getCurrentWindow();
    const isFs = await win.isFullscreen();
    await win.setFullscreen(!isFs);
  } catch {
    if (!document.fullscreenElement) el("playerOverlay").requestFullscreen?.();
    else document.exitFullscreen?.();
  }
}

function ensureAudioGraph() {
  if (state.audioCtx) {
    if (state.audioCtx.state === "suspended") state.audioCtx.resume().catch(() => {});
    return;
  }
  try {
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    const ctx = new AudioCtx();
    const src = ctx.createMediaElementSource(el("videoEl"));

    const low = ctx.createBiquadFilter();
    low.type = "lowshelf";
    low.frequency.value = 65;

    const warm = ctx.createBiquadFilter();
    warm.type = "peaking";
    warm.frequency.value = 220;
    warm.Q.value = 0.9;

    const mid = ctx.createBiquadFilter();
    mid.type = "peaking";
    mid.frequency.value = 1800;
    mid.Q.value = 1.0;

    const presence = ctx.createBiquadFilter();
    presence.type = "peaking";
    presence.frequency.value = 4800;
    presence.Q.value = 1.1;

    const high = ctx.createBiquadFilter();
    high.type = "highshelf";
    high.frequency.value = 11500;

    // Studio cinema dynamic compressor for crisp whispers + punchy explosions
    const comp = ctx.createDynamicsCompressor();
    comp.threshold.value = -20;
    comp.knee.value = 18;
    comp.ratio.value = 2.8;
    comp.attack.value = 0.008;
    comp.release.value = 0.16;

    const gain = ctx.createGain();

    // Soft brickwall limiter prevents speaker clipping even at +150% boost
    const limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = -1.2;
    limiter.knee.value = 2;
    limiter.ratio.value = 14;
    limiter.attack.value = 0.002;
    limiter.release.value = 0.08;

    src
      .connect(low)
      .connect(warm)
      .connect(mid)
      .connect(presence)
      .connect(high)
      .connect(comp)
      .connect(gain)
      .connect(limiter)
      .connect(ctx.destination);

    state.audioCtx = ctx;
    state.eqLow = low;
    state.eqWarm = warm;
    state.eqMid = mid;
    state.eqPresence = presence;
    state.eqHigh = high;
    state.compNode = comp;
    state.gainNode = gain;
    state.limiterNode = limiter;
    applyAudioProfile();
  } catch (err) {
    console.warn("WebAudio EQ fallback:", err);
  }
}

function applyAudioProfile() {
  if (!state.gainNode) return;
  const profile = state.dolbyEnabled ? (el("dolbySelect")?.value || "cinema") : "standard";
  const volVal = Number(el("volumeSlider")?.value || 1);
  const boost = volVal > 1 ? volVal : 1;
  state.gainNode.gain.value = profile === "standard" ? boost : boost * 1.15;

  if (profile === "cinema") {
    state.eqLow.gain.value = 6.2;
    state.eqWarm.gain.value = 1.2;
    state.eqMid.gain.value = 2.6;
    state.eqPresence.gain.value = 4.8;
    state.eqHigh.gain.value = 5.6;
    state.compNode.ratio.value = 3.0;
    state.compNode.threshold.value = -22;
  } else if (profile === "atmos") {
    state.eqLow.gain.value = 6.8;
    state.eqWarm.gain.value = -0.5;
    state.eqMid.gain.value = 3.0;
    state.eqPresence.gain.value = 6.2;
    state.eqHigh.gain.value = 7.4;
    state.compNode.ratio.value = 3.4;
    state.compNode.threshold.value = -24;
  } else if (profile === "voice") {
    state.eqLow.gain.value = -3.0;
    state.eqWarm.gain.value = -1.5;
    state.eqMid.gain.value = 6.8;
    state.eqPresence.gain.value = 5.5;
    state.eqHigh.gain.value = 2.5;
    state.compNode.ratio.value = 3.2;
    state.compNode.threshold.value = -24;
  } else if (profile === "bass") {
    state.eqLow.gain.value = 9.5;
    state.eqWarm.gain.value = 3.5;
    state.eqMid.gain.value = 0.5;
    state.eqPresence.gain.value = 2.5;
    state.eqHigh.gain.value = 3.2;
    state.compNode.ratio.value = 2.8;
    state.compNode.threshold.value = -19;
  } else {
    state.eqLow.gain.value = 0;
    state.eqWarm.gain.value = 0;
    state.eqMid.gain.value = 0;
    state.eqPresence.gain.value = 0;
    state.eqHigh.gain.value = 0;
    state.compNode.ratio.value = 1.0;
    state.compNode.threshold.value = 0;
  }
}

async function openPlayer(item, se = 0, ep = 0) {
  const reqId = ++state.playerReqId;
  addToHistory(item);
  state.playerItem = item;
  state.playerSeason = se;
  state.playerEpisode = ep;
  state.currentStreamIdx = 0;

  el("playerOverlay").classList.remove("hidden");
  el("playerTitle").textContent = item.title;
  el("playerSubTitle").textContent = ep > 0 ? `Season ${Math.max(1, se)} • Episode ${ep}` : genresText(item) || "HD Stream";
  el("playerNextEpBtn").classList.toggle("hidden", ep <= 0);
  el("skipIntroBtn").classList.add("hidden");
  el("introMutePill").classList.add("hidden");
  el("subtitleDisplay").textContent = "";

  const v = el("videoEl");
  const yt = el("ytContainer");
  delete v.dataset.introMuted;
  v.muted = false;
  el("muteBtn").textContent = "Vol";

  if (item.source === "youtube") {
    v.pause();
    v.removeAttribute("src");
    v.classList.add("hidden");
    yt.classList.remove("hidden");
    el("playerSpinner").classList.add("hidden");
    el("qualityWrap").classList.add("hidden");
    el("subtitleWrap").classList.add("hidden");
    el("playerDownloadBtn").classList.add("hidden");
    const vid = item.id.replace(/^yt_/, "");
    yt.innerHTML = `<iframe src="https://www.youtube.com/embed/${encodeURIComponent(vid)}?autoplay=1&rel=0" allow="autoplay; fullscreen" allowfullscreen></iframe>`;
    return;
  }

  yt.innerHTML = "";
  yt.classList.add("hidden");
  v.classList.remove("hidden");
  el("qualityWrap").classList.remove("hidden");
  el("subtitleWrap").classList.remove("hidden");
  el("playerDownloadBtn").classList.remove("hidden");
  el("playerStatusText").textContent = "Resolving fastest stream...";
  el("playerSpinner").classList.remove("hidden");

  try {
    const res = await invoke("get_streams", { item, se, ep });
    if (reqId !== state.playerReqId || el("playerOverlay").classList.contains("hidden")) return;
    state.streamsResult = res;
    if (!res.streams || !res.streams.length) {
      el("playerStatusText").textContent = res.errorMessage || "No playable streams found.";
      return;
    }

    el("qualitySelect").innerHTML = res.streams
      .map((s, idx) => `<option value="${idx}">${escapeHtml(s.label || s.quality || `Server ${idx + 1}`)}</option>`)
      .join("");

    // Subtitles default OFF as requested
    el("subtitleSelect").innerHTML = `<option value="-1" selected>Off</option>${(res.captions || [])
      .map((c, idx) => `<option value="${idx}">${escapeHtml(c.label || c.language || `Sub ${idx + 1}`)}</option>`)
      .join("")}`;

    startVideoStream(res.streams[0], 0, 0);
  } catch (err) {
    if (reqId === state.playerReqId) {
      el("playerStatusText").textContent = `Error: ${err}`;
    }
  }
}

function tryNextFallbackStream(failedIdx, resumeTime = 0) {
  const streams = state.streamsResult?.streams || [];
  const nextIdx = failedIdx + 1;
  if (nextIdx < streams.length && !el("playerOverlay").classList.contains("hidden")) {
    el("qualitySelect").value = String(nextIdx);
    showToast(`Switching to ${streams[nextIdx].label || streams[nextIdx].quality || "backup stream"}...`, 2200);
    startVideoStream(streams[nextIdx], resumeTime, nextIdx);
  } else {
    el("playerStatusText").textContent = "Stream unavailable. Try another quality or server.";
    el("playerSpinner").classList.remove("hidden");
  }
}

function startVideoStream(stream, resumeTime = 0, streamIdx = 0) {
  const v = el("videoEl");
  const reqId = state.playerReqId;
  state.currentStreamIdx = streamIdx;
  v.onloadedmetadata = null;
  v.onerror = null;
  if (state.hlsInstance) {
    state.hlsInstance.destroy();
    state.hlsInstance = null;
  }

  const proxiedUrl = proxyMediaUrl(stream.url, stream.headers?.Referer || "", stream.headers?.["User-Agent"] || "");
  el("playerStatusText").textContent = `Buffering ${stream.quality || "HD"}...`;
  el("playerSpinner").classList.remove("hidden");

  const isHls =
    String(stream.format || "").toUpperCase() === "HLS" ||
    String(stream.url || "").toLowerCase().includes(".m3u8");

  if (isHls && window.Hls && window.Hls.isSupported()) {
    const hls = new window.Hls({ maxBufferLength: 30, enableWorker: true });
    state.hlsInstance = hls;
    hls.loadSource(proxiedUrl);
    hls.attachMedia(v);
    hls.on(window.Hls.Events.MANIFEST_PARSED, () => {
      if (reqId !== state.playerReqId) return;
      if (resumeTime > 0) v.currentTime = resumeTime;
      v.play().catch(() => {});
    });
    hls.on(window.Hls.Events.ERROR, (_, data) => {
      if (reqId !== state.playerReqId || !data?.fatal) return;
      if (data.type === window.Hls.ErrorTypes.MEDIA_ERROR) {
        hls.recoverMediaError();
      } else {
        hls.destroy();
        state.hlsInstance = null;
        tryNextFallbackStream(streamIdx, resumeTime);
      }
    });
  } else {
    v.src = proxiedUrl;
    v.onloadedmetadata = () => {
      if (reqId !== state.playerReqId) return;
      if (resumeTime > 0) v.currentTime = resumeTime;
      v.play().catch(() => {});
    };
    v.onerror = () => {
      if (reqId !== state.playerReqId) return;
      tryNextFallbackStream(streamIdx, resumeTime);
    };
  }
}

function applySubtitleIndex(idx) {
  const v = el("videoEl");
  Array.from(v.querySelectorAll("track")).forEach((t) => t.remove());
  el("subtitleDisplay").textContent = "";
  if (idx < 0) return;

  const cap = state.streamsResult?.captions?.[idx];
  if (!cap) return;

  const activeStream = state.streamsResult?.streams?.[state.currentStreamIdx];
  const ref = activeStream?.headers?.Referer || "";
  const track = document.createElement("track");
  track.kind = "subtitles";
  track.label = cap.label || cap.language;
  track.srclang = cap.language || "en";
  track.src = proxySubtitleUrl(cap.url, ref);
  track.default = true;
  v.appendChild(track);
  track.track.mode = "hidden";
  track.track.oncuechange = () => {
    const active = track.track.activeCues?.[0];
    el("subtitleDisplay").textContent = active ? active.text.replace(/<[^>]+>/g, "") : "";
  };
}

function closePlayer() {
  state.playerReqId += 1;
  const v = el("videoEl");
  v.onloadedmetadata = null;
  v.onerror = null;
  v.pause();
  v.removeAttribute("src");
  v.load();
  if (state.hlsInstance) {
    state.hlsInstance.destroy();
    state.hlsInstance = null;
  }
  el("ytContainer").innerHTML = "";
  el("playerOverlay").classList.add("hidden");
  window.__TAURI__?.window?.getCurrentWindow()?.setFullscreen(false).catch(() => {});
}

window.addEventListener("DOMContentLoaded", init);
