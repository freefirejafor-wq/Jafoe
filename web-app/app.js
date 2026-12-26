(() => {
  "use strict";

  const state = {
    activeTab: "home",
    activeCategory: "trending",
    activeOtt: "Netflix",
    activeOttMonth: "",
    watchlist: JSON.parse(localStorage.getItem("cn_watchlist") || "[]"),
    history: JSON.parse(localStorage.getItem("cn_history") || "[]"),
    currentItem: null,
    currentDetail: null,
    currentSeason: 1,
    currentEpisode: 1,
    streams: [],
    selectedStream: null,
    captions: [],
    isPlayingTrailer: false,
    hlsInstance: null,
  };

  const $ = (id) => document.getElementById(id);

  // Register Service Worker for iOS/Web PWA
  if ("serviceWorker" in navigator) {
    window.addEventListener("load", () => {
      navigator.serviceWorker.register("/sw.js").catch(() => {});
    });
  }

  // Show iOS Safari Add-to-Home-Screen hint when not already standalone
  const isIos = /iphone|ipad|ipod/i.test(navigator.userAgent);
  const isStandalone = window.matchMedia("(display-mode: standalone)").matches || window.navigator.standalone;
  if (isIos && !isStandalone && !localStorage.getItem("cn_ios_banner_dismissed")) {
    $("iosInstallBanner").classList.remove("hidden");
  }
  $("dismissIosBanner").addEventListener("click", () => {
    $("iosInstallBanner").classList.add("hidden");
    localStorage.setItem("cn_ios_banner_dismissed", "1");
  });

  async function apiGet(path, params = {}) {
    const qs = new URLSearchParams(params).toString();
    const res = await fetch(`/api${path}${qs ? "?" + qs : ""}`);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return res.json();
  }

  async function apiPost(path, body = {}) {
    const res = await fetch(`/api${path}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return res.json();
  }

  function proxyStreamUrl(url, mode = "video", dlName = "") {
    if (!url) return "";
    const qs = new URLSearchParams({
      url,
      mode,
      ref: "https://movieboxhd.net/",
    });
    if (dlName) qs.set("dl", dlName);
    return `/stream?${qs.toString()}`;
  }

  function parseSubject(obj) {
    if (!obj || typeof obj !== "object") return null;
    const id = String(obj.subjectId || obj.id || "").trim();
    const title = String(obj.title || obj.name || "").trim();
    if (!id || !title) return null;
    const cover = obj.cover && typeof obj.cover === "object" ? obj.cover : {};
    const poster = cover.url || obj.posterUrl || obj.image || "";
    const year = String(obj.releaseDate || obj.year || "").slice(0, 4);
    const rating = obj.imdbRatingValue ? String(obj.imdbRatingValue) : "";
    const subjectType = Number(obj.subjectType || 1);
    const genres = String(obj.genre || "")
      .split(",")
      .map((g) => g.trim())
      .filter(Boolean);
    const uInfo = obj.updateInfo || {};
    let epBadge = "";
    if (uInfo.maxEp > 0) {
      epBadge = uInfo.endStatus === 1 ? `Full ${uInfo.maxEp} EP` : `EP ${uInfo.maxEp}`;
    } else if (obj.corner) {
      epBadge = String(obj.corner);
    }
    return {
      id,
      title,
      poster,
      year,
      rating,
      subjectType,
      isSeries: subjectType !== 1,
      genres,
      country: obj.countryName || "",
      detailPath: obj.detailPath || "movie",
      description: obj.description || "",
      epBadge,
      ambientHex: cover.avgHueDark || "",
    };
  }

  function extractItems(json) {
    const data = json && json.data ? json.data : {};
    const raw = data.items || data.subjectList || data.subjects || data.list || [];
    const out = [];
    const seen = new Set();
    for (const r of raw) {
      const item = parseSubject(r.subject || r);
      if (item && !seen.has(item.id)) {
        seen.add(item.id);
        out.push(item);
      }
    }
    return out;
  }

  function createPosterCard(item) {
    const card = document.createElement("div");
    card.className = "poster-card";
    if (item.ambientHex && /^#?[0-9a-f]{6}$/i.test(item.ambientHex)) {
      const hex = item.ambientHex.startsWith("#") ? item.ambientHex : `#${item.ambientHex}`;
      card.style.borderColor = `${hex}66`;
    }
    card.innerHTML = `
      <div class="poster-img-wrap">
        <img src="${item.poster || "/icon-512.png"}" alt="${item.title.replace(/"/g, "&quot;")}" loading="lazy" />
        ${item.rating ? `<span class="poster-badge">★ ${item.rating}</span>` : ""}
        ${item.epBadge ? `<span class="poster-ep">${item.epBadge}</span>` : ""}
      </div>
      <div class="poster-info">
        <div class="poster-title"></div>
        <div class="poster-sub">${item.year || (item.isSeries ? "Series" : "Movie")}</div>
      </div>
    `;
    card.querySelector(".poster-title").textContent = item.title;
    card.addEventListener("click", () => openDetail(item));
    return card;
  }

  function renderHero(item) {
    const box = $("heroContainer");
    if (!item) {
      box.innerHTML = "";
      return;
    }
    const saved = state.watchlist.some((w) => w.id === item.id);
    box.innerHTML = `
      <div class="hero-card">
        <img src="${item.poster}" alt="" />
        <div class="hero-grad"></div>
        <div class="hero-content">
          <span class="hero-badge">• FEATURED</span>
          <h2 class="hero-title"></h2>
          <div class="hero-meta">${[item.rating ? `★ ${item.rating}` : "", item.year, item.genres.slice(0, 2).join(" • ")].filter(Boolean).join("  •  ")}</div>
          <div class="hero-actions">
            <button class="hero-play-btn">▶ Watch Now</button>
            <button class="hero-save-btn">${saved ? "★" : "☆"}</button>
          </div>
        </div>
      </div>
    `;
    box.querySelector(".hero-title").textContent = item.title;
    box.querySelector(".hero-play-btn").addEventListener("click", (e) => {
      e.stopPropagation();
      openDetail(item);
    });
    box.querySelector(".hero-save-btn").addEventListener("click", (e) => {
      e.stopPropagation();
      toggleWatchlist(item);
      e.currentTarget.textContent = state.watchlist.some((w) => w.id === item.id) ? "★" : "☆";
    });
    box.querySelector(".hero-card").addEventListener("click", () => openDetail(item));
  }

  function renderShelves(shelves) {
    const wrap = $("homeShelves");
    wrap.innerHTML = "";
    if (!shelves.length) {
      wrap.innerHTML = `<div class="empty-note">Loading CineNova catalog…</div>`;
      return;
    }
    for (const sh of shelves) {
      if (!sh.items || !sh.items.length) continue;
      const head = document.createElement("div");
      head.className = "section-head";
      head.innerHTML = `<h3><span class="section-bar"></span>${sh.title}</h3>`;
      const row = document.createElement("div");
      row.className = "poster-row";
      sh.items.forEach((it) => row.appendChild(createPosterCard(it)));
      wrap.appendChild(head);
      wrap.appendChild(row);
    }
  }

  async function loadHomeCategory(cat) {
    state.activeCategory = cat;
    document.querySelectorAll("#categoryStrip .cat-chip").forEach((b) => {
      b.classList.toggle("active", b.dataset.cat === cat);
    });
    $("homeShelves").innerHTML = `<div class="empty-note">Loading ${cat}…</div>`;

    try {
      if (cat === "trending") {
        const [tr, rank, up] = await Promise.allSettled([
          apiGet("/wefeed-h5api-bff/subject/trending", { page: 1, perPage: 24 }),
          apiGet("/wefeed-h5api-bff/ranking-list/content", { id: "872031290915189720", page: 1, perPage: 20 }),
          apiGet("/wefeed-h5api-bff/upcoming-subject-list", { page: 1, perPage: 16 }),
        ]);
        const trending = tr.status === "fulfilled" ? extractItems(tr.value) : [];
        const top = rank.status === "fulfilled" ? extractItems(rank.value) : [];
        const upcoming = up.status === "fulfilled" ? extractItems(up.value) : [];
        renderHero(trending[0] || top[0]);
        renderShelves([
          { title: "Trending Now", items: trending },
          { title: "Top Movies & Series", items: top },
          { title: "Coming Soon", items: upcoming },
        ]);
        return;
      }

      if (cat === "bangla") {
        const [b1, b2, h1] = await Promise.allSettled([
          apiPost("/wefeed-h5api-bff/subject/search", { keyword: "Bangla", page: 1, perPage: 24, subjectType: 0 }),
          apiPost("/wefeed-h5api-bff/subject/search", { keyword: "Bengali", page: 1, perPage: 24, subjectType: 0 }),
          apiGet("/wefeed-h5api-bff/platform/play-list", { platform: "Hoichoi", page: 1, perPage: 6 }),
        ]);
        const bangla = b1.status === "fulfilled" ? extractItems(b1.value) : [];
        const bengali = b2.status === "fulfilled" ? extractItems(b2.value) : [];
        const hoichoi = h1.status === "fulfilled" ? extractItems(h1.value) : [];
        renderHero(bangla[0] || hoichoi[0] || bengali[0]);
        renderShelves([
          { title: "Bangla Movies & Series", items: bangla },
          { title: "Hoichoi Originals", items: hoichoi },
          { title: "More Bengali Picks", items: bengali },
        ]);
        return;
      }

      const queryMap = {
        movies: { keyword: "2026", subjectType: 1 },
        series: { keyword: "Hindi", subjectType: 2 },
        anime: { keyword: "Anime", subjectType: 0 },
        dramas: { keyword: "Korean Drama", subjectType: 2 },
        natok: { keyword: "Bangla Natok", subjectType: 0 },
      };
      const cfg = queryMap[cat] || { keyword: cat, subjectType: 0 };
      const res = await apiPost("/wefeed-h5api-bff/subject/search", {
        keyword: cfg.keyword,
        page: 1,
        perPage: 28,
        subjectType: cfg.subjectType,
      });
      const items = extractItems(res);
      renderHero(items[0]);
      renderShelves([{ title: cat.charAt(0).toUpperCase() + cat.slice(1), items }]);
    } catch (e) {
      $("homeShelves").innerHTML = `<div class="empty-note">Could not load right now. Tap category to retry.</div>`;
    }
  }

  async function runSearch(keyword) {
    const q = keyword.trim();
    if (!q) return;
    switchTab("explore");
    const grid = $("exploreGrid");
    grid.innerHTML = `<div class="empty-note">Searching "${q}"…</div>`;
    try {
      const res = await apiPost("/wefeed-h5api-bff/subject/search", {
        keyword: q,
        page: 1,
        perPage: 28,
        subjectType: 0,
      });
      const items = extractItems(res);
      grid.innerHTML = "";
      if (!items.length) {
        grid.innerHTML = `<div class="empty-note">No matches found for "${q}".</div>`;
        return;
      }
      items.forEach((it) => grid.appendChild(createPosterCard(it)));
    } catch {
      grid.innerHTML = `<div class="empty-note">Search failed. Please retry.</div>`;
    }
  }

  async function loadOttMonthly(platform, month = "") {
    state.activeOtt = platform;
    document.querySelectorAll("#ottPlatformStrip .cat-chip").forEach((b) => {
      b.classList.toggle("active", b.dataset.ott === platform);
    });
    const grid = $("exploreGrid");
    grid.innerHTML = `<div class="empty-note">Loading ${platform} releases…</div>`;
    const now = new Date();
    const ym = month || `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, "0")}`;
    try {
      const res = await apiGet("/wefeed-h5api-bff/platform/play-list-month", {
        platform,
        month: ym,
        page: 1,
        perPage: 6,
      });
      const data = res.data || {};
      const months = Array.isArray(data.allMonth) ? data.allMonth : [];
      const sel = $("ottMonthSelect");
      if (months.length) {
        const activeM = data.month || ym;
        state.activeOttMonth = activeM;
        sel.innerHTML = months
          .map((m) => `<option value="${m}" ${m === activeM ? "selected" : ""}>${m.slice(0, 4)}-${m.slice(4)}</option>`)
          .join("");
      }
      const items = extractItems(res);
      grid.innerHTML = "";
      if (!items.length) {
        grid.innerHTML = `<div class="empty-note">No titles for this month. Try another month.</div>`;
        return;
      }
      items.forEach((it) => grid.appendChild(createPosterCard(it)));
    } catch {
      grid.innerHTML = `<div class="empty-note">Could not load OTT calendar.</div>`;
    }
  }

  async function loadHotSearches() {
    try {
      const res = await apiGet("/wefeed-h5api-bff/subject/everyone-search");
      const list = ((res.data && res.data.everyoneSearch) || []).slice(0, 10);
      const wrap = $("hotSearches");
      wrap.innerHTML = "";
      for (const entry of list) {
        const kw = entry.title || entry;
        if (!kw) continue;
        const btn = document.createElement("button");
        btn.className = "cat-chip";
        btn.textContent = kw;
        btn.addEventListener("click", () => {
          $("topSearchInput").value = kw;
          runSearch(kw);
        });
        wrap.appendChild(btn);
      }
    } catch {}
  }

  function saveHistory(item) {
    state.history = [item, ...state.history.filter((h) => h.id !== item.id)].slice(0, 20);
    localStorage.setItem("cn_history", JSON.stringify(state.history));
  }

  function toggleWatchlist(item) {
    const exists = state.watchlist.some((w) => w.id === item.id);
    if (exists) {
      state.watchlist = state.watchlist.filter((w) => w.id !== item.id);
    } else {
      state.watchlist = [item, ...state.watchlist].slice(0, 50);
    }
    localStorage.setItem("cn_watchlist", JSON.stringify(state.watchlist));
    renderLibrary();
  }

  function renderLibrary() {
    const cSec = $("continueSection");
    const cRow = $("continueRow");
    if (state.history.length) {
      cSec.classList.remove("hidden");
      cRow.innerHTML = "";
      state.history.forEach((it) => cRow.appendChild(createPosterCard(it)));
    } else {
      cSec.classList.add("hidden");
    }
    const wGrid = $("watchlistGrid");
    wGrid.innerHTML = "";
    if (!state.watchlist.length) {
      wGrid.innerHTML = `<div class="empty-note">No saved titles yet. Tap ☆ Wishlist on any movie or series.</div>`;
      return;
    }
    state.watchlist.forEach((it) => wGrid.appendChild(createPosterCard(it)));
  }

  async function openDetail(item) {
    state.currentItem = item;
    state.currentSeason = 1;
    state.currentEpisode = 1;
    state.isPlayingTrailer = false;
    saveHistory(item);

    $("viewDetail").classList.remove("hidden");
    $("detailTitle").textContent = item.title;
    $("detailMeta").textContent = [item.rating ? `★ ${item.rating}` : "", item.year, item.country, item.genres.join(", ")].filter(Boolean).join(" | ");
    $("detailSynopsis").textContent = item.description || "";
    $("trailerBtn").classList.add("hidden");
    $("seasonSelect").classList.add("hidden");
    $("episodeStrip").classList.add("hidden");
    $("stillsSection").classList.add("hidden");
    $("relatedSection").classList.add("hidden");
    updateWatchlistBtn();
    setPlayerStatus("Loading details & stream…");

    try {
      const [detRes, relRes] = await Promise.allSettled([
        apiGet("/wefeed-h5api-bff/detail", { subjectId: item.id, detailPath: item.detailPath || "movie" }),
        apiGet("/wefeed-h5api-bff/subject/detail-rec", { subjectId: item.id, page: 1, perPage: 12 }),
      ]);

      const data = detRes.status === "fulfilled" ? (detRes.value.data || {}) : {};
      const sub = data.subject || {};
      const resource = data.resource || {};
      const fullItem = parseSubject(sub) || item;
      state.currentItem = fullItem;
      $("detailTitle").textContent = fullItem.title;
      $("detailSynopsis").textContent = sub.description || fullItem.description || "";

      // Official Trailer
      const tAddr = (sub.trailer && (sub.trailer.videoAddress || sub.trailer.VideoAddress)) || null;
      const trailerUrl = tAddr && tAddr.url ? tAddr.url : "";
      state.currentDetail = { trailerUrl, seasons: [], dubs: [] };
      if (trailerUrl) {
        const tBtn = $("trailerBtn");
        tBtn.classList.remove("hidden");
        tBtn.classList.remove("active");
        tBtn.textContent = "▶ Trailer";
      }

      // Dubs
      const dubs = Array.isArray(sub.dubs) && sub.dubs.length
        ? sub.dubs
        : [{ subjectId: fullItem.id, lanName: "Original Audio", detailPath: fullItem.detailPath }];
      state.currentDetail.dubs = dubs;
      $("dubSelect").innerHTML = dubs
        .map((d) => `<option value="${d.subjectId}" data-dp="${d.detailPath || "movie"}" ${String(d.subjectId) === fullItem.id ? "selected" : ""}>${d.lanName || "Audio"}</option>`)
        .join("");

      // Seasons & Episodes
      const rawSeasons = Array.isArray(resource.seasons) ? resource.seasons : [];
      const seasons = rawSeasons
        .filter((s) => Number(s.se || 0) > 0 || Number(s.maxEp || 0) > 0)
        .map((s) => ({
          se: Math.max(1, Number(s.se || 1)),
          maxEp: Math.max(1, Number(s.maxEp || 1)),
        }));
      state.currentDetail.seasons = seasons;

      if (seasons.length) {
        const sSel = $("seasonSelect");
        sSel.classList.remove("hidden");
        sSel.innerHTML = seasons.map((s) => `<option value="${s.se}">Season ${String(s.se).padStart(2, "0")} (${s.maxEp} EP)</option>`).join("");
        state.currentSeason = seasons[0].se;
        renderEpisodes(seasons[0]);
        loadPlayStreams(fullItem, seasons[0].se, 1);
      } else {
        loadPlayStreams(fullItem, 0, 0);
      }

      // Stills
      const stills = (Array.isArray(sub.stills) ? sub.stills : [])
        .map((x) => (typeof x === "string" ? x : x && (x.url || x.src || x.image)))
        .filter(Boolean)
        .slice(0, 10);
      if (stills.length) {
        $("stillsSection").classList.remove("hidden");
        $("stillsRow").innerHTML = stills.map((u) => `<img src="${u}" alt="Scene" loading="lazy" />`).join("");
      }

      // Related
      const rel = relRes.status === "fulfilled" ? extractItems(relRes.value) : [];
      if (rel.length) {
        $("relatedSection").classList.remove("hidden");
        const rRow = $("relatedRow");
        rRow.innerHTML = "";
        rel.forEach((it) => rRow.appendChild(createPosterCard(it)));
      }
    } catch {
      loadPlayStreams(item, item.isSeries ? 1 : 0, item.isSeries ? 1 : 0);
    }
  }

  function renderEpisodes(seasonObj) {
    const strip = $("episodeStrip");
    strip.classList.remove("hidden");
    strip.innerHTML = "";
    for (let ep = 1; ep <= seasonObj.maxEp; ep++) {
      const btn = document.createElement("button");
      btn.className = "ep-btn" + (ep === state.currentEpisode ? " active" : "");
      btn.textContent = `E${ep}`;
      btn.addEventListener("click", () => {
        state.currentEpisode = ep;
        strip.querySelectorAll(".ep-btn").forEach((b, idx) => b.classList.toggle("active", idx + 1 === ep));
        loadPlayStreams(state.currentItem, state.currentSeason, ep);
      });
      strip.appendChild(btn);
    }
  }

  async function loadPlayStreams(item, se, ep) {
    setPlayerStatus("Finding best HD stream…");
    state.isPlayingTrailer = false;
    $("trailerBtn").classList.remove("active");
    $("trailerBtn").textContent = "▶ Trailer";
    const params = {
      subjectId: item.id,
      se: String(se),
      ep: String(ep),
      detailPath: item.detailPath || "movie",
    };

    try {
      const [playRes, dlRes] = await Promise.allSettled([
        apiGet("/wefeed-h5api-bff/subject/play", params),
        apiGet("/wefeed-h5api-bff/subject/download", params),
      ]);

      const streams = [];
      const seen = new Set();
      const collect = (arr) => {
        if (!Array.isArray(arr)) return;
        for (const s of arr) {
          const url = String(s.url || "").trim();
          if (!url.startsWith("http") || url.includes("/preview/") || seen.has(url)) continue;
          seen.add(url);
          const resNum = Number(s.resolutions || s.resolution || 0);
          const quality = resNum >= 2160 ? "4K" : resNum > 0 ? `${resNum}p` : (s.format || "HD");
          streams.push({
            id: String(s.id || streams.length),
            url,
            quality,
            resNum,
            format: (s.format || (url.includes(".m3u8") ? "HLS" : "MP4")).toUpperCase(),
          });
        }
      };

      if (dlRes.status === "fulfilled") collect(dlRes.value.data && dlRes.value.data.downloads);
      if (playRes.status === "fulfilled") collect(playRes.value.data && playRes.value.data.streams);
      streams.sort((a, b) => b.resNum - a.resNum);
      state.streams = streams;

      // Captions
      const caps = [];
      const rawCaps = (dlRes.status === "fulfilled" && dlRes.value.data && dlRes.value.data.captions) || [];
      for (const c of rawCaps) {
        if (c && c.url) {
          caps.push({
            label: c.lanName || c.lan || "Subtitle",
            lang: String(c.lan || "en").toLowerCase(),
            url: c.url,
          });
        }
      }
      caps.sort((a, b) => (a.lang.startsWith("bn") ? -1 : b.lang.startsWith("bn") ? 1 : 0));
      state.captions = caps;

      const qSel = $("qualitySelect");
      qSel.innerHTML = streams.length
        ? streams.map((s, i) => `<option value="${i}">${s.quality} • ${s.format}</option>`).join("")
        : `<option value="">No streams</option>`;

      const subSel = $("subtitleSelect");
      subSel.innerHTML = `<option value="-1">CC: Off</option>` +
        caps.map((c, i) => `<option value="${i}">CC: ${c.label}</option>`).join("");

      if (streams.length) {
        playStream(streams[0]);
        const bnIdx = caps.findIndex((c) => c.lang.startsWith("bn"));
        if (bnIdx >= 0) {
          subSel.value = String(bnIdx);
          applySubtitleTrack(caps[bnIdx]);
        }
      } else {
        setPlayerStatus("Stream unavailable — try switching audio or Trailer.");
      }
    } catch {
      setPlayerStatus("Failed to load stream. Tap an episode or audio to retry.");
    }
  }

  function setPlayerStatus(msg) {
    const el = $("playerStatus");
    if (!msg) {
      el.classList.add("hidden");
    } else {
      el.textContent = msg;
      el.classList.remove("hidden");
    }
  }

  function playStream(streamObj) {
    state.selectedStream = streamObj;
    const video = $("videoPlayer");
    if (state.hlsInstance) {
      state.hlsInstance.destroy();
      state.hlsInstance = null;
    }

    const isHls = streamObj.format === "HLS" || streamObj.url.toLowerCase().includes(".m3u8");
    const proxied = proxyStreamUrl(streamObj.url, isHls ? "hls" : "video");
    const dlName = `${(state.currentItem && state.currentItem.title) || "CineNova"}-${streamObj.quality}.mp4`;
    $("detailDownloadBtn").href = proxyStreamUrl(streamObj.url, "video", dlName);

    // Backup VLC deep link for rare MKV files on iPhone
    const vlcBtn = $("detailVlcBtn");
    if (streamObj.url.toLowerCase().includes(".mkv")) {
      vlcBtn.classList.remove("hidden");
      vlcBtn.href = `vlc-x-callback://x-callback-url/stream?url=${encodeURIComponent(window.location.origin + proxied)}`;
    } else {
      vlcBtn.classList.add("hidden");
    }

    if (isHls && !video.canPlayType("application/vnd.apple.mpegurl") && window.Hls && window.Hls.isSupported()) {
      const hls = new window.Hls();
      hls.loadSource(proxied);
      hls.attachMedia(video);
      state.hlsInstance = hls;
    } else {
      video.src = proxied;
    }

    video.oncanplay = () => setPlayerStatus("");
    video.onerror = () => setPlayerStatus("Playback issue — try another quality or VLC.");
    video.play().catch(() => setPlayerStatus("Tap ▶ to play"));
  }

  function applySubtitleTrack(cap) {
    const video = $("videoPlayer");
    video.querySelectorAll("track").forEach((t) => t.remove());
    if (!cap) return;
    const track = document.createElement("track");
    track.kind = "subtitles";
    track.label = cap.label;
    track.srclang = cap.lang || "en";
    track.src = cap.blobUrl || proxyStreamUrl(cap.url, "sub");
    track.default = true;
    video.appendChild(track);
    setTimeout(() => {
      if (video.textTracks && video.textTracks.length) {
        video.textTracks[0].mode = "showing";
      }
    }, 150);
  }

  function updateWatchlistBtn() {
    if (!state.currentItem) return;
    const saved = state.watchlist.some((w) => w.id === state.currentItem.id);
    const btn = $("detailWatchlistBtn");
    btn.textContent = saved ? "★ Saved" : "☆ Wishlist";
    btn.classList.toggle("active", saved);
  }

  function switchTab(tab) {
    state.activeTab = tab;
    $("viewHome").classList.toggle("hidden", tab !== "home");
    $("viewExplore").classList.toggle("hidden", tab !== "explore");
    $("viewLibrary").classList.toggle("hidden", tab !== "library");
    $("categoryStrip").classList.toggle("hidden", tab !== "home");
    document.querySelectorAll("#bottomNav .nav-item").forEach((b) => {
      b.classList.toggle("active", b.dataset.tab === tab);
    });
    if (tab === "library") renderLibrary();
    if (tab === "explore" && !$("exploreGrid").children.length) {
      loadOttMonthly(state.activeOtt);
    }
  }

  // Wire UI Events
  $("brandBtn").addEventListener("click", () => {
    switchTab("home");
    loadHomeCategory("trending");
  });
  $("topSearchForm").addEventListener("submit", (e) => {
    e.preventDefault();
    runSearch($("topSearchInput").value);
  });
  document.querySelectorAll("#categoryStrip .cat-chip").forEach((btn) => {
    btn.addEventListener("click", () => loadHomeCategory(btn.dataset.cat));
  });
  document.querySelectorAll("#ottPlatformStrip .cat-chip").forEach((btn) => {
    btn.addEventListener("click", () => loadOttMonthly(btn.dataset.ott, state.activeOttMonth));
  });
  $("ottMonthSelect").addEventListener("change", (e) => {
    loadOttMonthly(state.activeOtt, e.target.value);
  });
  document.querySelectorAll("#bottomNav .nav-item").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  $("detailBackBtn").addEventListener("click", () => {
    const v = $("videoPlayer");
    v.pause();
    v.removeAttribute("src");
    v.load();
    $("viewDetail").classList.add("hidden");
  });
  $("detailWatchlistBtn").addEventListener("click", () => {
    if (!state.currentItem) return;
    toggleWatchlist(state.currentItem);
    updateWatchlistBtn();
  });
  $("detailPipBtn").addEventListener("click", async () => {
    const v = $("videoPlayer");
    try {
      if (v.webkitSupportsPresentationMode && typeof v.webkitSetPresentationMode === "function") {
        v.webkitSetPresentationMode(v.webkitPresentationMode === "picture-in-picture" ? "inline" : "picture-in-picture");
      } else if (document.pictureInPictureEnabled) {
        if (document.pictureInPictureElement) await document.exitPictureInPicture();
        else await v.requestPictureInPicture();
      }
    } catch {}
  });
  $("trailerBtn").addEventListener("click", () => {
    if (!state.currentDetail || !state.currentDetail.trailerUrl) return;
    state.isPlayingTrailer = !state.isPlayingTrailer;
    const btn = $("trailerBtn");
    btn.classList.toggle("active", state.isPlayingTrailer);
    btn.textContent = state.isPlayingTrailer ? "← Full" : "▶ Trailer";
    if (state.isPlayingTrailer) {
      playStream({ url: state.currentDetail.trailerUrl, quality: "Trailer", format: "MP4" });
    } else if (state.streams.length) {
      playStream(state.streams[0]);
    }
  });
  $("dubSelect").addEventListener("change", (e) => {
    const opt = e.target.selectedOptions[0];
    if (!opt || !state.currentItem) return;
    const newId = opt.value;
    const newDp = opt.dataset.dp || "movie";
    if (newId && newId !== state.currentItem.id) {
      openDetail({ ...state.currentItem, id: newId, detailPath: newDp });
    }
  });
  $("seasonSelect").addEventListener("change", (e) => {
    const seNum = Number(e.target.value);
    const sObj = (state.currentDetail && state.currentDetail.seasons || []).find((s) => s.se === seNum);
    if (!sObj) return;
    state.currentSeason = seNum;
    state.currentEpisode = 1;
    renderEpisodes(sObj);
    loadPlayStreams(state.currentItem, seNum, 1);
  });
  $("qualitySelect").addEventListener("change", (e) => {
    const idx = Number(e.target.value);
    if (state.streams[idx]) playStream(state.streams[idx]);
  });
  $("subtitleSelect").addEventListener("change", (e) => {
    const idx = Number(e.target.value);
    applySubtitleTrack(idx >= 0 ? state.captions[idx] : null);
  });
  $("localSrtInput").addEventListener("change", async (e) => {
    const file = e.target.files && e.target.files[0];
    if (!file) return;
    const text = await file.text();
    const clean = text.replace(/^\uFEFF/, "").replace(/\r\n?/g, "\n");
    const vtt = clean.trimStart().startsWith("WEBVTT")
      ? clean
      : "WEBVTT\n\n" + clean.replace(/(\d{2}:\d{2}:\d{2}),(\d{3})\s*-->\s*(\d{2}:\d{2}:\d{2}),(\d{3})/g, "$1.$2 --> $3.$4");
    const blobUrl = URL.createObjectURL(new Blob([vtt], { type: "text/vtt" }));
    applySubtitleTrack({ label: file.name, lang: "bn", blobUrl });
    e.target.value = "";
  });

  // Boot
  loadHomeCategory("trending");
  loadHotSearches();
})();
