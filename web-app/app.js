(() => {
  "use strict";

  const API_ORIGIN = "https://cinenova-stream.vercel.app";

  function escHtml(v) {
    return String(v == null ? "" : v)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function safeReadStorage(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      return raw ? JSON.parse(raw) : fallback;
    } catch {
      return fallback;
    }
  }

  function safeWriteStorage(key, val) {
    try { localStorage.setItem(key, JSON.stringify(val)); } catch {}
  }

  const state = {
    activeTab: "home",
    activeCategory: "trending",
    activeMovieSub: "Cinema",
    activeSeriesSub: "Top Series",
    activeRankTab: "Movie",
    activeOtt: "Netflix",
    activeOttMonth: "",
    vaultFilter: "all",
    watchlist: safeReadStorage("cn_watchlist", []),
    history: safeReadStorage("cn_history", []),
    recentSearches: safeReadStorage("cn_recent_searches", []),
    allPool: [],
    rankings: {},
    hotKeywords: [],
    heroItems: [],
    heroIndex: 0,
    heroTimer: null,
    currentItem: null,
    currentDetail: null,
    currentSeason: 1,
    currentEpisode: 1,
    streams: [],
    embeds: [],
    streamIdx: 0,
    embedIdx: -1,
    selectedStream: null,
    captions: [],
    isPlayingTrailer: false,
    hlsInstance: null,
  };

  const $ = (id) => document.getElementById(id);

  if ("serviceWorker" in navigator) {
    window.addEventListener("load", () => {
      navigator.serviceWorker.register("/sw.js").catch(() => {});
    });
  }

  const isIos = /iphone|ipad|ipod/i.test(navigator.userAgent);
  const isStandalone = window.matchMedia("(display-mode: standalone)").matches || window.navigator.standalone;
  if (isIos && !isStandalone && !localStorage.getItem("cn_ios_banner_dismissed")) {
    $("iosInstallBanner").classList.remove("hidden");
  }
  $("dismissIosBanner").addEventListener("click", () => {
    $("iosInstallBanner").classList.add("hidden");
    localStorage.setItem("cn_ios_banner_dismissed", "1");
  });

  function showToast(msg) {
    const el = $("toast");
    el.textContent = msg;
    el.classList.remove("hidden");
    clearTimeout(window.__cnWebToast);
    window.__cnWebToast = setTimeout(() => el.classList.add("hidden"), 2200);
  }

  async function backendGet(path, params = {}) {
    const qs = new URLSearchParams();
    for (const [k, v] of Object.entries(params)) {
      if (v !== undefined && v !== null && String(v) !== "") qs.set(k, String(v));
    }
    const url = `${API_ORIGIN}${path}${qs.toString() ? "?" + qs.toString() : ""}`;
    const res = await fetch(url);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return res.json();
  }

  function proxyStreamUrl(url, mode = "video", dlName = "") {
    if (!url) return "";
    const qs = new URLSearchParams({ url, mode, ref: "https://movieboxhd.net/" });
    if (dlName) qs.set("dl", dlName);
    const origin = /^https?:\/\//i.test(window.location.origin) ? window.location.origin : API_ORIGIN;
    return `${origin}/api/stream?${qs.toString()}`;
  }

  function inferLangCode(obj, title) {
    const hay = `${obj.corner || ""} ${title || ""} ${obj.countryName || ""}`.toLowerCase();
    if (hay.includes("bengali") || hay.includes("bangla")) return "BN";
    if (hay.includes("hindi") || hay.includes("[hi]")) return "HI";
    if (hay.includes("telugu")) return "TE";
    if (hay.includes("tamil")) return "TA";
    if (hay.includes("korean")) return "KO";
    if (hay.includes("japanese")) return "JA";
    return "EN";
  }

  function parseSubject(obj) {
    if (!obj || typeof obj !== "object") return null;
    const id = String(obj.subjectId || obj.id || "").trim();
    const title = String(obj.title || obj.name || "").trim();
    if (!id || !title || !/^\d+$/.test(id)) return null;
    const cover = obj.cover && typeof obj.cover === "object" ? obj.cover : {};
    const poster = cover.url || obj.posterUrl || obj.image || "";
    const year = String(obj.releaseDate || obj.year || "").slice(0, 4);
    const releaseDate = String(obj.releaseDate || "").trim();
    const rating = obj.imdbRatingValue ? String(obj.imdbRatingValue) : "";
    const subjectType = Number(obj.subjectType || 1);
    const genres = String(obj.genre || "").split(",").map((g) => g.trim()).filter(Boolean);
    const uInfo = obj.updateInfo || {};
    const maxEp = Number(uInfo.maxEp || 0);
    const maxSe = Number(uInfo.maxSe || obj.seNum || 0);
    let epBadge = "";
    if (maxEp > 0) epBadge = `EP ${maxEp}`;
    const tObj = obj.trailer || {};
    const tAddr = tObj.videoAddress || tObj.VideoAddress || null;
    const is4k = /\b(4k|2160p|uhd)\b/i.test(`${title} ${obj.quality || ""}`);
    return {
      id,
      title,
      poster,
      year,
      releaseDate,
      rating,
      subjectType,
      isSeries: subjectType !== 1 || maxSe > 0 || maxEp > 1,
      genres,
      country: obj.countryName || "",
      detailPath: obj.detailPath || "movie",
      description: obj.description || "",
      epBadge,
      is4k,
      langCode: inferLangCode(obj, title),
      maxSe,
      maxEp,
      trailerUrl: (tAddr && tAddr.url) || "",
      stills: Array.isArray(obj.stills) ? obj.stills : [],
      ambientHex: cover.avgHueDark || "",
    };
  }

  function extractList(arr) {
    if (!Array.isArray(arr)) return [];
    const out = [];
    const seen = new Set();
    for (const r of arr) {
      const item = parseSubject(r && (r.subject || r));
      if (item && item.poster && !seen.has(item.id)) {
        seen.add(item.id);
        out.push(item);
      }
    }
    return out;
  }

  function extractItems(json) {
    const data = json && json.data ? json.data : {};
    return extractList(data.items || data.subjectList || data.subjects || data.list || []);
  }

  function parseOperatingShelves(json) {
    const ops = (json && json.data && json.data.operatingList) || [];
    const shelves = [];
    let bannerItems = [];
    for (const op of ops) {
      if (!op || typeof op !== "object") continue;
      const title = String(op.title || "").trim();
      const lower = title.toLowerCase();
      if (
        lower.includes("join us") ||
        lower.includes("telegram") ||
        lower.includes("whatsapp") ||
        lower.includes("vip") ||
        lower.includes("football live") ||
        lower === "live" ||
        lower === "categories" ||
        lower.includes("early learning") ||
        lower.includes("preschool") ||
        lower.includes("numbers")
      ) {
        continue;
      }
      const list = extractList([].concat(op.subjects || [], (op.banner && op.banner.items) || [], op.subjectList || []));
      if (!list.length) continue;
      if (lower.includes("banner")) {
        bannerItems = bannerItems.concat(list);
        continue;
      }
      shelves.push({ title: title.replace(/^🔥\s*/, "") || "Featured", items: list });
    }
    return { bannerItems, shelves };
  }

  function createPosterCard(item, opts = {}) {
    const card = document.createElement("div");
    card.className = "poster-card";
    const showNew = !!opts.showNew;
    const rankNum = opts.rank || 0;
    const langCls = item.langCode === "HI" ? "lang-tag hi" : "lang-tag";
    card.innerHTML = `
      <div class="poster-img-wrap">
        <img src="${item.poster || "/icon-512.png"}" alt="" loading="lazy" />
        ${showNew ? `<span class="badge-new">NEW</span>` : ""}
        ${item.is4k ? `<span class="badge-4k">4K</span>` : ""}
        ${item.epBadge ? `<span class="poster-ep">${item.epBadge}</span>` : ""}
        ${rankNum > 0 && rankNum <= 10 ? `<span class="poster-rank">${rankNum}</span>` : ""}
      </div>
      <div class="poster-info">
        <div class="poster-title"></div>
        <div class="poster-sub-row">
          <span>${item.year || (item.isSeries ? "Series" : "Movie")}</span>
          <span class="${langCls}">${item.langCode || "EN"}</span>
        </div>
      </div>
    `;
    card.querySelector(".poster-title").textContent = item.title;
    card.addEventListener("click", () => openDetail(item));
    return card;
  }

  function renderHeroCarousel(items) {
    state.heroItems = (items || []).filter((x) => x && x.poster).slice(0, 6);
    state.heroIndex = 0;
    clearInterval(state.heroTimer);
    drawHeroSlide();
    if (state.heroItems.length > 1) {
      state.heroTimer = setInterval(() => {
        if (state.activeTab === "home" && $("viewDetail").classList.contains("hidden")) {
          state.heroIndex = (state.heroIndex + 1) % state.heroItems.length;
          drawHeroSlide();
        }
      }, 6500);
    }
  }

  function drawHeroSlide() {
    const box = $("heroContainer");
    const item = state.heroItems[state.heroIndex];
    if (!item) {
      box.innerHTML = "";
      return;
    }
    const saved = state.watchlist.some((w) => w.id === item.id);
    box.innerHTML = `
      <div class="hero-card">
        <img src="${item.poster}" alt="" />
        <div class="hero-grad"></div>
        <span class="hero-top-badge">• FEATURED</span>
        <div class="hero-content">
          <h2 class="hero-title"></h2>
          <div class="hero-meta-row">
            ${item.rating ? `<span class="hero-rating-pill">★ ${item.rating}</span>` : ""}
            <span>${[item.year, item.genres.slice(0, 2).join(" • ")].filter(Boolean).join(" • ")}</span>
          </div>
          <div class="hero-actions">
            <button class="hero-play-btn" type="button">▶ Watch Now</button>
            <button class="hero-save-btn" type="button">${saved ? "★" : "🔖"}</button>
          </div>
        </div>
      </div>
      <div class="hero-dots">
        ${state.heroItems.map((_, idx) => `<button class="hero-dot ${idx === state.heroIndex ? "active" : ""}" data-idx="${idx}" type="button"></button>`).join("")}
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
      e.currentTarget.textContent = state.watchlist.some((w) => w.id === item.id) ? "★" : "🔖";
    });
    box.querySelector(".hero-card").addEventListener("click", () => openDetail(item));
    box.querySelectorAll(".hero-dot").forEach((d) => {
      d.addEventListener("click", () => {
        state.heroIndex = Number(d.dataset.idx);
        drawHeroSlide();
      });
    });
  }

  function openSeeAll(title, items) {
    $("seeAllTitle").textContent = title;
    const grid = $("seeAllGrid");
    grid.innerHTML = "";
    items.forEach((it) => grid.appendChild(createPosterCard(it)));
    $("viewSeeAll").classList.remove("hidden");
  }

  function buildShelfEl(title, items, opts = {}) {
    const frag = document.createDocumentFragment();
    const head = document.createElement("div");
    head.className = "section-head";
    head.innerHTML = `<h3><span class="section-bar"></span>${title}</h3><button class="all-pill" type="button">All ›</button>`;
    head.querySelector(".all-pill").addEventListener("click", () => openSeeAll(title, items));
    frag.appendChild(head);
    if (opts.subtitle) {
      const sub = document.createElement("div");
      sub.className = "section-sub-line";
      sub.textContent = opts.subtitle;
      frag.appendChild(sub);
    }
    if (opts.subChips) {
      const strip = document.createElement("div");
      strip.className = "sub-chip-strip";
      opts.subChips.forEach((lbl) => {
        const b = document.createElement("button");
        b.className = "sub-chip" + (lbl === opts.activeSub ? " active" : "");
        b.type = "button";
        b.textContent = lbl;
        b.addEventListener("click", () => opts.onSubClick(lbl, row, strip));
        strip.appendChild(b);
      });
      frag.appendChild(strip);
    }
    const row = document.createElement("div");
    row.className = "poster-row";
    items.slice(0, 20).forEach((it, idx) =>
      row.appendChild(createPosterCard(it, { showNew: opts.showNew, rank: opts.ranked ? idx + 1 : 0 }))
    );
    frag.appendChild(row);
    return frag;
  }

  function buildContinueWatchingEl() {
    if (!state.history.length) return null;
    const first = state.history[0];
    const box = document.createElement("div");
    box.className = "cw-box";
    box.innerHTML = `
      <div class="cw-head">
        <h3><span class="section-bar"></span>Continue Watching</h3>
        <button class="cw-all-link" type="button">All (${state.history.length}) ›</button>
      </div>
      <div class="cw-item">
        <img class="cw-thumb" src="${first.poster || "/icon-512.png"}" alt="" />
        <div class="cw-meta">
          <div class="cw-title"></div>
          <div class="cw-sub">${first.isSeries ? `S${first.lastSe || 1} E${first.lastEp || 1}` : (first.year || "Movie")} • Resume</div>
          <div class="cw-bar"><div class="cw-bar-fill"></div></div>
        </div>
        <button class="cw-play-circle" type="button">▶</button>
      </div>
    `;
    box.querySelector(".cw-title").textContent = first.title;
    box.querySelector(".cw-all-link").addEventListener("click", () => openSeeAll("Continue Watching", state.history));
    box.querySelector(".cw-item").addEventListener("click", () => openDetail(first));
    return box;
  }

  function filterBySubChip(pool, chip) {
    const c = chip.toLowerCase();
    if (c === "cinema" || c === "top series") return pool;
    if (c === "top movies") return [...pool].sort((a, b) => Number(b.rating || 0) - Number(a.rating || 0));
    if (c === "new bengali") return pool.filter((i) => /bengali|bangla|bangladesh|kolkata/i.test(`${i.title} ${i.country} ${i.langCode}`));
    if (c === "bollywood") return pool.filter((i) => /hindi|india|bollywood/i.test(`${i.title} ${i.country} ${i.langCode}`));
    if (c === "hollywood") return pool.filter((i) => /united states|usa|uk|english/i.test(`${i.country} ${i.langCode}`));
    if (c === "south indian") return pool.filter((i) => /tamil|telugu|malayalam|kannada|south/i.test(`${i.title} ${i.langCode} ${i.genres.join(" ")}`));
    if (c === "anime") return pool.filter((i) => /anime|japan/i.test(`${i.title} ${i.country} ${i.genres.join(" ")}`));
    if (c === "asian drama") return pool.filter((i) => /korea|china|thailand|japan/i.test(`${i.country} ${i.genres.join(" ")}`));
    if (c === "indian drama") return pool.filter((i) => /india|hindi/i.test(`${i.country} ${i.title}`));
    return pool;
  }

  async function loadHomeCategory(cat) {
    state.activeCategory = cat;
    document.querySelectorAll("#categoryStrip .cat-chip").forEach((b) => b.classList.toggle("active", b.dataset.cat === cat));
    $("homeShelves").innerHTML = `<div class="empty-note">Loading CineNova ${cat}…</div>`;

    try {
      if (cat === "trending") {
        const bundle = await backendGet("/api/home");
        const homeParsed = parseOperatingShelves(bundle.home);
        const tabParsed = parseOperatingShelves(bundle.tab2);
        const trending = extractItems(bundle.trending);
        const fresh2026 = extractItems(bundle.fresh2026);

        // Populate Explore rankings + hot keywords from everyone-search!
        const evData = (bundle.everyone && bundle.everyone.data) || {};
        state.hotKeywords = (evData.everyoneSearch || []).map((x) => x.title || x).filter(Boolean).slice(0, 8);
        const hotBlocks = Array.isArray(evData.hot) ? evData.hot : [];
        hotBlocks.forEach((b) => {
          const k = String(b.name || b.category || "").trim();
          if (k) state.rankings[k] = extractList(b.items);
        });

        const allPool = [];
        const seen = new Set();
        const addPool = (arr) => {
          for (const it of arr) {
            if (it && it.poster && !seen.has(it.id)) {
              seen.add(it.id);
              allPool.push(it);
            }
          }
        };
        tabParsed.shelves.forEach((s) => addPool(s.items));
        homeParsed.shelves.forEach((s) => addPool(s.items));
        addPool(trending);
        addPool(fresh2026);
        Object.values(state.rankings).forEach(addPool);
        state.allPool = allPool;

        const nowMs = Date.now();
        const relMs = (d) => (d && d.length >= 10 ? Date.parse(d.slice(0, 10)) || 0 : 0);
        let latest7d = allPool
          .filter((it) => {
            const ms = relMs(it.releaseDate);
            if (!ms) return false;
            const days = (nowMs - ms) / 86400000;
            return days >= -3 && days <= 14;
          })
          .sort((a, b) => relMs(b.releaseDate) - relMs(a.releaseDate));
        if (latest7d.length < 6) {
          latest7d = allPool.filter((it) => it.year === "2026").slice(0, 18);
        }

        const heroPool = []
          .concat(homeParsed.bannerItems, latest7d.filter((x) => Number(x.rating || 0) >= 6.5), trending)
          .filter((v, i, a) => v && v.poster && a.findIndex((x) => x.id === v.id) === i);
        renderHeroCarousel(heroPool);

        const wrap = $("homeShelves");
        wrap.innerHTML = "";

        if (latest7d.length) {
          wrap.appendChild(buildShelfEl("Latest Releases", latest7d, { subtitle: "Released in the last 7 days", showNew: true }));
        }

        const cwEl = buildContinueWatchingEl();
        if (cwEl) wrap.appendChild(cwEl);

        const moviesPool = allPool.filter((i) => !i.isSeries);
        const seriesPool = allPool.filter((i) => i.isSeries);

        if (moviesPool.length) {
          wrap.appendChild(
            buildShelfEl("Trending Movies", moviesPool, {
              ranked: true,
              subChips: ["Cinema", "TOP Movies", "New Bengali", "Bollywood", "Hollywood", "South Indian"],
              activeSub: state.activeMovieSub,
              onSubClick: async (chip, row, strip) => {
                state.activeMovieSub = chip;
                strip.querySelectorAll(".sub-chip").forEach((b) => b.classList.toggle("active", b.textContent === chip));
                let list = filterBySubChip(moviesPool, chip);
                if (list.length < 5) {
                  try {
                    const sr = await backendGet("/api/search", { q: chip === "New Bengali" ? "Bangla" : chip, subjectType: 1 });
                    list = extractItems(sr);
                  } catch {}
                }
                row.innerHTML = "";
                (list.length ? list : moviesPool).slice(0, 20).forEach((it, idx) => row.appendChild(createPosterCard(it, { rank: idx + 1 })));
              },
            })
          );
        }

        if (seriesPool.length) {
          wrap.appendChild(
            buildShelfEl("Trending Series", seriesPool, {
              ranked: true,
              subChips: ["Top Series", "Anime", "Asian Drama", "Indian Drama"],
              activeSub: state.activeSeriesSub,
              onSubClick: async (chip, row, strip) => {
                state.activeSeriesSub = chip;
                strip.querySelectorAll(".sub-chip").forEach((b) => b.classList.toggle("active", b.textContent === chip));
                let list = filterBySubChip(seriesPool, chip);
                if (list.length < 5) {
                  try {
                    const sr = await backendGet("/api/search", { q: chip, subjectType: 2 });
                    list = extractItems(sr);
                  } catch {}
                }
                row.innerHTML = "";
                (list.length ? list : seriesPool).slice(0, 20).forEach((it, idx) => row.appendChild(createPosterCard(it, { rank: idx + 1 })));
              },
            })
          );
        }

        const shown = new Set(["latestreleases", "trendingmovies", "trendingseries"]);
        const appendUniqueShelf = (sh, opts = {}) => {
          const k = sh.title.toLowerCase().replace(/[^a-z0-9]/g, "");
          if (!sh.items.length || shown.has(k)) return;
          shown.add(k);
          wrap.appendChild(buildShelfEl(sh.title, sh.items, opts));
        };

        homeParsed.shelves.forEach((s) => appendUniqueShelf(s, { ranked: /trending/i.test(s.title) }));
        tabParsed.shelves.forEach((s) => appendUniqueShelf(s, { showNew: /cinema|bollywood|south|hollywood/i.test(s.title) }));

        if (state.rankings.Anime && state.rankings.Anime.length) {
          appendUniqueShelf({ title: "Top Anime Series", items: state.rankings.Anime }, { ranked: true });
        }

        renderExploreDefaults();
        return;
      }

      if (cat === "bangla") {
        const res = await backendGet("/api/home", { mode: "bangla" });
        const shelves = [];
        const tabSh = parseOperatingShelves(res.tab).shelves.find((s) => /bengali|bangla/i.test(s.title));
        if (tabSh) shelves.push(tabSh);
        const b1 = extractItems(res.bangla);
        const h1 = extractItems(res.hoichoi);
        const b2 = extractItems(res.bengali);
        if (b1.length) shelves.push({ title: "Bangla Movies & Web Series", items: b1 });
        if (h1.length) shelves.push({ title: "Hoichoi Originals", items: h1 });
        if (b2.length) shelves.push({ title: "More Bengali & Kolkata Hits", items: b2 });
        renderHeroCarousel((shelves[0] && shelves[0].items) || b1);
        const wrap = $("homeShelves");
        wrap.innerHTML = "";
        shelves.forEach((s) => wrap.appendChild(buildShelfEl(s.title, s.items, { showNew: true })));
        return;
      }

      const queryMap = {
        movies: [
          { title: "Bollywood & Hindi Cinema", q: "Hindi", t: 1 },
          { title: "South Indian Hindi Dubbed", q: "South Hindi", t: 1 },
          { title: "Hollywood Blockbusters", q: "2026 Action", t: 1 },
        ],
        series: [
          { title: "Popular Hindi Web Series", q: "Hindi", t: 2 },
          { title: "Top English Series", q: "Season", t: 2 },
        ],
        anime: [
          { title: "Top Anime (Hindi Dub)", q: "Anime Hindi", t: 2 },
          { title: "Popular Anime Series", q: "Anime", t: 2 },
        ],
        dramas: [
          { title: "Korean Dramas", q: "Korean", t: 2 },
          { title: "Chinese & Asian Dramas", q: "Chinese", t: 2 },
        ],
        natok: [
          { title: "Bangla Natok & Telefilm", q: "Bangla Natok", t: 0 },
          { title: "Bangladesh Drama", q: "Bangladesh", t: 0 },
        ],
      };
      const queries = queryMap[cat] || [{ title: cat, q: cat, t: 0 }];
      const results = await Promise.allSettled(queries.map((x) => backendGet("/api/search", { q: x.q, subjectType: x.t })));
      const shelves = [];
      results.forEach((r, idx) => {
        if (r.status === "fulfilled") {
          const items = extractItems(r.value);
          if (items.length) shelves.push({ title: queries[idx].title, items });
        }
      });
      renderHeroCarousel(shelves[0] ? shelves[0].items : []);
      const wrap = $("homeShelves");
      wrap.innerHTML = "";
      shelves.forEach((s) => wrap.appendChild(buildShelfEl(s.title, s.items)));
    } catch {
      $("homeShelves").innerHTML = `<div class="empty-note">Could not load right now. Tap category to retry.</div>`;
    }
  }

  function renderExploreDefaults() {
    // Recent searches
    const rSec = $("recentSearchesSection");
    const rWrap = $("recentSearchesWrap");
    if (state.recentSearches.length) {
      rSec.classList.remove("hidden");
      rWrap.innerHTML = "";
      state.recentSearches.forEach((kw) => {
        const b = document.createElement("button");
        b.className = "cat-chip";
        b.type = "button";
        b.textContent = kw;
        b.addEventListener("click", () => {
          $("topSearchInput").value = kw;
          runSearch(kw);
        });
        rWrap.appendChild(b);
      });
    } else {
      rSec.classList.add("hidden");
    }

    // Recommended row
    const recRow = $("exploreRecRow");
    recRow.innerHTML = "";
    state.allPool.slice(0, 14).forEach((it) => recRow.appendChild(createPosterCard(it)));

    // Trending Searches 2-column numbered pills
    const tsGrid = $("trendingSearchGrid");
    tsGrid.innerHTML = "";
    const kws = state.hotKeywords.length ? state.hotKeywords : ["One Piece", "Avengers", "Dark", "Money Heist", "Bangla", "Solo Leveling", "Naruto", "Stranger Things"];
    kws.slice(0, 8).forEach((kw, idx) => {
      const b = document.createElement("button");
      b.className = "ts-pill";
      b.type = "button";
      b.innerHTML = `<span class="ts-num">${idx + 1}</span><span></span>`;
      b.querySelector("span:last-child").textContent = kw;
      b.addEventListener("click", () => {
        $("topSearchInput").value = kw;
        runSearch(kw);
      });
      tsGrid.appendChild(b);
    });

    renderRankingsGrid(state.activeRankTab);
  }

  function renderRankingsGrid(tabName) {
    state.activeRankTab = tabName;
    document.querySelectorAll(".rank-tab").forEach((b) => b.classList.toggle("active", b.dataset.rank === tabName));
    const grid = $("rankingsGrid");
    grid.innerHTML = "";
    const list = state.rankings[tabName] || state.allPool.slice(0, 12);
    list.slice(0, 12).forEach((it, idx) => grid.appendChild(createPosterCard(it, { rank: idx + 1 })));
  }

  async function runSearch(keyword) {
    const q = keyword.trim();
    if (!q) return;
    state.recentSearches = [q, ...state.recentSearches.filter((x) => x.toLowerCase() !== q.toLowerCase())].slice(0, 10);
    safeWriteStorage("cn_recent_searches", state.recentSearches);
    switchTab("explore");
    $("exploreDefaultBox").classList.add("hidden");
    $("searchResultsBox").classList.remove("hidden");
    $("searchResultsTitle").innerHTML = `<span class="section-bar"></span>Results for "${escHtml(q)}"`;
    const grid = $("searchResultsGrid");
    grid.innerHTML = `<div class="empty-note">Searching "${escHtml(q)}"…</div>`;
    try {
      const res = await backendGet("/api/search", { q, perPage: 30 });
      const items = extractItems(res);
      grid.innerHTML = "";
      if (!items.length) {
        grid.innerHTML = `<div class="empty-note">No titles found for "${escHtml(q)}". Try shorter spelling.</div>`;
        return;
      }
      items.forEach((it) => grid.appendChild(createPosterCard(it)));
    } catch {
      grid.innerHTML = `<div class="empty-note">Search failed — tap Search again to retry.</div>`;
    }
  }

  async function loadOttMonthly(platform, month = "") {
    state.activeOtt = platform;
    document.querySelectorAll("#ottPlatformStrip .cat-chip").forEach((b) => b.classList.toggle("active", b.dataset.ott === platform));
    const grid = $("ottGrid");
    grid.innerHTML = `<div class="empty-note">Loading ${platform}…</div>`;
    const now = new Date();
    const ym = month || `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, "0")}`;
    try {
      const res = await backendGet("/api/ott", { platform, month: ym, perPage: 12 });
      const data = res.data || {};
      const months = Array.isArray(data.allMonth) ? data.allMonth : [];
      if (months.length) {
        const activeM = data.month || ym;
        state.activeOttMonth = activeM;
        $("ottMonthSelect").innerHTML = months
          .map((m) => `<option value="${m}" ${m === activeM ? "selected" : ""}>${m.slice(0, 4)}-${m.slice(4)}</option>`)
          .join("");
      }
      const items = extractItems(res);
      grid.innerHTML = "";
      if (!items.length) {
        grid.innerHTML = `<div class="empty-note">No releases listed for this month.</div>`;
        return;
      }
      items.forEach((it) => grid.appendChild(createPosterCard(it)));
    } catch {
      grid.innerHTML = `<div class="empty-note">Could not load OTT calendar.</div>`;
    }
  }

  function saveHistory(item, se = 1, ep = 1) {
    const entry = { ...item, lastSe: se, lastEp: ep };
    state.history = [entry, ...state.history.filter((h) => h.id !== item.id)].slice(0, 24);
    localStorage.setItem("cn_history", JSON.stringify(state.history));
  }

  function toggleWatchlist(item) {
    const exists = state.watchlist.some((w) => w.id === item.id);
    if (exists) {
      state.watchlist = state.watchlist.filter((w) => w.id !== item.id);
      showToast("Removed from Wishlist");
    } else {
      state.watchlist = [item, ...state.watchlist].slice(0, 60);
      showToast("Saved to Wishlist");
    }
    localStorage.setItem("cn_watchlist", JSON.stringify(state.watchlist));
    renderVault();
    renderMe();
  }

  function renderVault() {
    const combined = [...state.watchlist, ...state.history.filter((h) => !state.watchlist.some((w) => w.id === h.id))];
    $("vfAllCnt").textContent = String(combined.length);
    $("vfSavedCnt").textContent = String(state.watchlist.length);
    $("vfHistCnt").textContent = String(state.history.length);
    const list = state.vaultFilter === "saved" ? state.watchlist : state.vaultFilter === "history" ? state.history : combined;
    const grid = $("vaultItemsGrid");
    grid.innerHTML = "";
    if (!list.length) {
      $("vaultEmptyCard").classList.remove("hidden");
    } else {
      $("vaultEmptyCard").classList.add("hidden");
      list.forEach((it) => grid.appendChild(createPosterCard(it)));
    }
    const recGrid = $("vaultRecGrid");
    recGrid.innerHTML = "";
    state.allPool.slice(0, 9).forEach((it) => recGrid.appendChild(createPosterCard(it)));
  }

  function renderMe() {
    $("meStatList").textContent = String(state.watchlist.length);
    $("meStatWatched").textContent = String(state.history.length);
    $("meStatRecent").textContent = String(state.recentSearches.length);
    $("meListBadge").textContent = String(state.watchlist.length);
    const hRow = $("meHistoryRow");
    hRow.innerHTML = "";
    if (!state.history.length) {
      hRow.innerHTML = `<span style="font-size:12px;color:var(--muted);">No watch history yet.</span>`;
      return;
    }
    state.history.slice(0, 12).forEach((it) => {
      const card = document.createElement("div");
      card.className = "me-hist-card";
      card.innerHTML = `<img src="${it.poster || "/icon-512.png"}" alt="" loading="lazy" /><span></span>`;
      card.querySelector("span").textContent = it.title;
      card.addEventListener("click", () => openDetail(it));
      hRow.appendChild(card);
    });
  }

  async function openDetail(item) {
    state.currentItem = item;
    state.currentSeason = item.lastSe || 1;
    state.currentEpisode = item.lastEp || 1;
    state.isPlayingTrailer = false;
    saveHistory(item, state.currentSeason, state.currentEpisode);

    $("viewDetail").classList.remove("hidden");
    $("viewDetail").scrollTop = 0;
    $("detailTitle").textContent = item.title;
    $("detailMeta").innerHTML = `${item.rating ? `<span class="meta-star">★ ${item.rating}</span>` : ""}${[item.year, item.country, item.genres.join(", ")].filter(Boolean).join(" | ")}`;
    $("detailSynopsis").textContent = item.description || "";
    $("detailSynopsis").classList.add("hidden");
    $("detailUploader").textContent = "";
    $("trailerBtn").classList.add("hidden");
    $("seasonSelect").classList.add("hidden");
    $("episodeStrip").classList.add("hidden");
    $("allEpisodesList").classList.add("hidden");
    $("toggleAllEpBtn").classList.add("hidden");
    $("stillsSection").classList.add("hidden");
    $("relatedGrid").innerHTML = "";
    $("commentsList").innerHTML = "";
    $("commentsCount").textContent = "0";
    updateWatchlistBtn();
    setPlayerStatus("Loading HD stream…");

    const initialSe = item.isSeries ? state.currentSeason : 0;
    const initialEp = item.isSeries ? state.currentEpisode : 0;
    const streamPromise = loadPlayStreams(item, initialSe, initialEp);

    try {
      const det = await backendGet("/api/detail", { subjectId: item.id, detailPath: item.detailPath || "movie" });
      const sub = det.subject || {};
      const parsed = parseSubject(sub);
      const fullItem = parsed ? { ...item, ...parsed, poster: parsed.poster || item.poster } : item;
      state.currentItem = fullItem;
      $("detailTitle").textContent = fullItem.title;
      const rawSeasons = Array.isArray(det.seasons) ? det.seasons : [];
      const seasons = rawSeasons
        .filter((s) => Number(s.se || 0) > 0 || Number(s.maxEp || 0) > 0)
        .map((s) => ({ se: Math.max(1, Number(s.se || 1)), maxEp: Math.max(1, Number(s.maxEp || 1)) }));
      $("detailMeta").innerHTML =
        `${fullItem.rating ? `<span class="meta-star">★ ${fullItem.rating}</span>` : ""}` +
        [fullItem.year, fullItem.country, fullItem.genres.join(", "), seasons.length ? `${seasons.length} Season${seasons.length > 1 ? "s" : ""}` : ""].filter(Boolean).join(" | ");
      if (sub.description || fullItem.description) $("detailSynopsis").textContent = sub.description || fullItem.description;
      if (det.uploadBy) $("detailUploader").textContent = `by ${det.uploadBy}`;

      const trailerUrl = fullItem.trailerUrl || "";
      state.currentDetail = { trailerUrl, seasons, dubs: [] };
      if (trailerUrl) {
        const tBtn = $("trailerBtn");
        tBtn.classList.remove("hidden", "active");
        tBtn.textContent = "▶ Trailer";
      }

      // Dubs
      const rawDubs = Array.isArray(sub.dubs) && sub.dubs.length ? sub.dubs : [{ subjectId: fullItem.id, lanName: "Original audio", detailPath: fullItem.detailPath }];
      const seenDub = new Set();
      const dedupDubs = [];
      for (const d of rawDubs) {
        const sid = String(d.subjectId || "");
        if (sid && !seenDub.has(sid)) {
          seenDub.add(sid);
          dedupDubs.push(d);
        }
      }
      if (!seenDub.has(fullItem.id)) dedupDubs.unshift({ subjectId: fullItem.id, lanName: "Original audio", detailPath: fullItem.detailPath });
      state.currentDetail.dubs = dedupDubs;
      $("dubSelect").innerHTML = dedupDubs
        .map((d) => `<option value="${d.subjectId}" data-dp="${d.detailPath || "movie"}" ${String(d.subjectId) === fullItem.id ? "selected" : ""}>${d.lanName || "Audio"}</option>`)
        .join("");

      // Seasons & Episodes
      if (seasons.length) {
        const sSel = $("seasonSelect");
        sSel.classList.remove("hidden");
        sSel.innerHTML = seasons.map((s) => `<option value="${s.se}">Season ${String(s.se).padStart(2, "0")}</option>`).join("");
        const activeS = seasons.find((s) => s.se === state.currentSeason) || seasons[0];
        state.currentSeason = activeS.se;
        sSel.value = String(activeS.se);
        renderEpisodes(activeS);
        if (initialSe === 0) loadPlayStreams(fullItem, activeS.se, 1);
      }

      // Stills
      const stills = (Array.isArray(sub.stills) ? sub.stills : fullItem.stills || [])
        .map((x) => (typeof x === "string" ? x : x && (x.url || x.src || x.image)))
        .filter(Boolean)
        .slice(0, 10);
      if (stills.length) {
        $("stillsSection").classList.remove("hidden");
        $("stillsRow").innerHTML = stills.map((u) => `<img src="${u}" alt="Scene" loading="lazy" />`).join("");
      }

      // Related
      const rel = extractList(det.related);
      const rGrid = $("relatedGrid");
      rGrid.innerHTML = "";
      rel.slice(0, 12).forEach((it) => rGrid.appendChild(createPosterCard(it)));

      // Real Comments
      const cmts = Array.isArray(det.comments) ? det.comments : [];
      const totalC = Number(det.totalComments || cmts.length);
      $("commentsCount").textContent = totalC > 99 ? "99+" : String(totalC);
      const cList = $("commentsList");
      cList.innerHTML = cmts.length
        ? ""
        : `<div class="empty-note">No comments yet.</div>`;
      cmts.forEach((raw) => {
        const o = raw.post || raw;
        const txt = String(o.content || o.text || o.title || "").trim();
        if (!txt) return;
        const u = o.user || o.userInfo || {};
        const name = u.nickname || u.name || o.nickname || "Viewer";
        const card = document.createElement("div");
        card.className = "comment-card";
        card.innerHTML = `<div class="comment-head"><span></span><span class="comment-time"></span></div><div class="comment-text"></div>`;
        card.querySelector(".comment-head span:first-child").textContent = name;
        card.querySelector(".comment-text").textContent = txt;
        cList.appendChild(card);
      });
    } catch {}

    await streamPromise;
  }

  function renderEpisodes(seasonObj) {
    const strip = $("episodeStrip");
    const allList = $("allEpisodesList");
    const toggleBtn = $("toggleAllEpBtn");
    strip.classList.remove("hidden");
    toggleBtn.classList.remove("hidden");
    toggleBtn.textContent = `All (${seasonObj.maxEp}) ›`;
    strip.innerHTML = "";
    allList.innerHTML = "";

    const pickEp = (ep) => {
      state.currentEpisode = ep;
      saveHistory(state.currentItem, state.currentSeason, ep);
      strip.querySelectorAll(".ep-btn").forEach((b, i) => b.classList.toggle("active", i + 1 === ep));
      allList.querySelectorAll(".all-ep-row").forEach((b, i) => b.classList.toggle("active", i + 1 === ep));
      loadPlayStreams(state.currentItem, state.currentSeason, ep);
    };

    for (let ep = 1; ep <= seasonObj.maxEp; ep++) {
      const label = String(ep).padStart(2, "0");
      const btn = document.createElement("button");
      btn.className = "ep-btn" + (ep === state.currentEpisode ? " active" : "");
      btn.type = "button";
      btn.textContent = label;
      btn.addEventListener("click", () => pickEp(ep));
      strip.appendChild(btn);

      const row = document.createElement("button");
      row.className = "all-ep-row" + (ep === state.currentEpisode ? " active" : "");
      row.type = "button";
      row.innerHTML = `<span>Episode ${ep}</span><span>▶</span>`;
      row.addEventListener("click", () => pickEp(ep));
      allList.appendChild(row);
    }
  }

  async function loadPlayStreams(item, se, ep) {
    setPlayerStatus("Loading HD stream…");
    state.isPlayingTrailer = false;
    state.embedIdx = -1;
    $("trailerBtn").classList.remove("active");
    $("trailerBtn").textContent = "▶ Trailer";
    stopEmbedPlayer();
    try {
      const res = await backendGet("/api/play", {
        subjectId: item.id,
        title: item.title || "",
        year: item.year || "",
        type: item.isSeries ? "series" : "movie",
        se: String(se),
        ep: String(ep),
        detailPath: item.detailPath || "movie",
      });
      const streams = Array.isArray(res.streams) ? res.streams : [];
      const embeds = Array.isArray(res.embeds) ? res.embeds : [];
      const caps = Array.isArray(res.captions) ? res.captions : [];
      state.streams = streams;
      state.embeds = embeds;
      state.streamIdx = 0;
      state.captions = caps;

      $("qualitySelect").innerHTML = streams.length
        ? streams.map((s, i) => `<option value="${i}">${s.quality} • ${s.source || s.codec}</option>`).join("")
        : embeds.length
          ? embeds.map((e, i) => `<option value="embed:${i}">${e.name}</option>`).join("")
          : `<option value="">No stream</option>`;
      $("subtitleSelect").innerHTML = `<option value="-1">CC: Off</option>` + caps.map((c, i) => `<option value="${i}">CC: ${c.label}</option>`).join("");

      renderServerBar();

      if (streams.length) {
        playStream(streams[0], 0);
        const bnIdx = caps.findIndex((c) => c.lang.startsWith("bn"));
        if (bnIdx >= 0) {
          $("subtitleSelect").value = String(bnIdx);
          applySubtitleTrack(caps[bnIdx]);
        }
      } else if (embeds.length) {
        playEmbed(0);
      } else if (state.currentDetail && state.currentDetail.trailerUrl) {
        setPlayerStatus("Playing official trailer — full stream coming soon.");
        playStream({ url: state.currentDetail.trailerUrl, quality: "Trailer", format: "MP4", direct: true }, 0);
      } else {
        setPlayerStatus("No stream available yet — tap Server to retry.");
      }
    } catch {
      setPlayerStatus("Could not load stream — tap Server to retry.");
    }
  }

  function stopEmbedPlayer() {
    const ifr = $("embedPlayer");
    if (!ifr) return;
    ifr.src = "about:blank";
    ifr.classList.add("hidden");
    $("videoPlayer").classList.remove("hidden");
  }

  function renderServerBar() {
    const bar = $("serverBar");
    if (!bar) return;
    bar.innerHTML = "";
    const pills = [];
    state.streams.forEach((s, i) => {
      pills.push({
        label: `⚡ ${s.source || s.quality}`,
        active: state.embedIdx < 0 && state.streamIdx === i,
        onClick: () => {
          $("qualitySelect").value = String(i);
          playStream(s, i);
        },
      });
    });
    state.embeds.forEach((e, i) => {
      pills.push({
        label: e.name,
        active: state.embedIdx === i,
        onClick: () => playEmbed(i),
      });
    });
    if (pills.length <= 1) {
      bar.classList.add("hidden");
      return;
    }
    bar.classList.remove("hidden");
    pills.forEach((p) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "server-pill" + (p.active ? " active" : "");
      btn.textContent = p.label;
      btn.addEventListener("click", p.onClick);
      bar.appendChild(btn);
    });
  }

  function playEmbed(idx = 0) {
    const srv = state.embeds[idx];
    if (!srv) return;
    state.embedIdx = idx;
    const video = $("videoPlayer");
    if (state.hlsInstance) {
      state.hlsInstance.destroy();
      state.hlsInstance = null;
    }
    video.pause();
    video.removeAttribute("src");
    video.load();
    video.classList.add("hidden");

    const ifr = $("embedPlayer");
    ifr.classList.remove("hidden");
    ifr.src = srv.url;
    setPlayerStatus("");
    renderServerBar();
  }

  function setPlayerStatus(msg) {
    const el = $("playerStatus");
    if (!msg) el.classList.add("hidden");
    else {
      el.textContent = msg;
      el.classList.remove("hidden");
    }
  }

  function playStream(streamObj, idx = 0) {
    stopEmbedPlayer();
    state.embedIdx = -1;
    state.selectedStream = streamObj;
    state.streamIdx = idx;
    renderServerBar();
    const video = $("videoPlayer");
    if (state.hlsInstance) {
      state.hlsInstance.destroy();
      state.hlsInstance = null;
    }

    const isHls = streamObj.format === "HLS" || streamObj.url.toLowerCase().includes(".m3u8");
    const playUrl = streamObj.direct ? streamObj.url : proxyStreamUrl(streamObj.url, isHls ? "hls" : (streamObj.proxyMode || "mobile"));
    const dlName = `${(state.currentItem && state.currentItem.title) || "CineNova"}-${streamObj.quality}.mp4`;
    $("detailDownloadBtn").href = streamObj.direct ? streamObj.url : proxyStreamUrl(streamObj.url, streamObj.proxyMode || "mobile", dlName);

    const vlcBtn = $("detailVlcBtn");
    const isHevc = String(streamObj.codec || "").toUpperCase() === "HEVC" || streamObj.url.includes("/h265/");
    if (streamObj.url.toLowerCase().includes(".mkv") || isHevc) {
      vlcBtn.classList.remove("hidden");
      vlcBtn.href = `vlc-x-callback://x-callback-url/stream?url=${encodeURIComponent(playUrl)}`;
    } else {
      vlcBtn.classList.add("hidden");
    }

    const fallbackNext = () => {
      if (idx + 1 < state.streams.length) {
        const nextIdx = idx + 1;
        $("qualitySelect").value = String(nextIdx);
        playStream(state.streams[nextIdx], nextIdx);
      } else if (state.embeds.length) {
        playEmbed(0);
      } else {
        setPlayerStatus("Tap ▶ or tap Server to switch.");
      }
    };

    if (isHls && !video.canPlayType("application/vnd.apple.mpegurl") && window.Hls && window.Hls.isSupported()) {
      const hls = new window.Hls();
      hls.loadSource(playUrl);
      hls.attachMedia(video);
      hls.on(window.Hls.Events.ERROR, (_, data) => {
        if (data && data.fatal) fallbackNext();
      });
      state.hlsInstance = hls;
    } else {
      video.src = playUrl;
    }

    video.onloadedmetadata = () => setPlayerStatus("");
    video.onloadeddata = () => setPlayerStatus("");
    video.oncanplay = () => setPlayerStatus("");
    video.onplaying = () => setPlayerStatus("");
    video.onerror = fallbackNext;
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
      if (video.textTracks && video.textTracks.length) video.textTracks[0].mode = "showing";
    }, 180);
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
    $("viewVault").classList.toggle("hidden", tab !== "vault");
    $("viewMe").classList.toggle("hidden", tab !== "me");
    $("categoryStrip").classList.toggle("hidden", tab !== "home");
    $("topBar").classList.toggle("hidden", tab === "vault" || tab === "me");
    document.querySelectorAll("#bottomNav .nav-item").forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));
    if (tab === "explore") {
      renderExploreDefaults();
      if (!$("ottGrid").children.length) loadOttMonthly(state.activeOtt);
    }
    if (tab === "vault") renderVault();
    if (tab === "me") renderMe();
  }

  // Wire UI Events
  $("brandBtn").addEventListener("click", () => { switchTab("home"); loadHomeCategory("trending"); });
  $("topSearchForm").addEventListener("submit", (e) => { e.preventDefault(); runSearch($("topSearchInput").value); });
  document.querySelectorAll("#categoryStrip .cat-chip").forEach((b) => b.addEventListener("click", () => loadHomeCategory(b.dataset.cat)));
  document.querySelectorAll("#bottomNav .nav-item").forEach((b) => b.addEventListener("click", () => switchTab(b.dataset.tab)));
  document.querySelectorAll(".rank-tab").forEach((b) => b.addEventListener("click", () => renderRankingsGrid(b.dataset.rank)));
  document.querySelectorAll("#ottPlatformStrip .cat-chip").forEach((b) => b.addEventListener("click", () => loadOttMonthly(b.dataset.ott, state.activeOttMonth)));
  $("ottMonthSelect").addEventListener("change", (e) => loadOttMonthly(state.activeOtt, e.target.value));
  $("clearSearchViewBtn").addEventListener("click", () => {
    $("searchResultsBox").classList.add("hidden");
    $("exploreDefaultBox").classList.remove("hidden");
    renderExploreDefaults();
  });
  $("clearRecentBtn").addEventListener("click", () => {
    state.recentSearches = [];
    localStorage.setItem("cn_recent_searches", "[]");
    renderExploreDefaults();
  });
  document.querySelectorAll("#vaultFilterStrip .cat-chip").forEach((b) => {
    b.addEventListener("click", () => {
      state.vaultFilter = b.dataset.vf;
      document.querySelectorAll("#vaultFilterStrip .cat-chip").forEach((x) => x.classList.toggle("active", x === b));
      renderVault();
    });
  });
  $("vaultDiscoverBtn").addEventListener("click", () => switchTab("home"));
  $("meOpenListRow").addEventListener("click", () => switchTab("vault"));
  $("meOpenExploreRow").addEventListener("click", () => switchTab("explore"));
  $("meClearHistoryBtn").addEventListener("click", () => {
    state.history = [];
    localStorage.setItem("cn_history", "[]");
    renderMe();
    showToast("Watch history cleared");
  });
  $("seeAllBackBtn").addEventListener("click", () => $("viewSeeAll").classList.add("hidden"));

  // Detail events
  $("detailBackBtn").addEventListener("click", () => {
    stopEmbedPlayer();
    if (state.hlsInstance) {
      try { state.hlsInstance.destroy(); } catch {}
      state.hlsInstance = null;
    }
    const v = $("videoPlayer");
    v.onerror = null;
    v.pause();
    v.removeAttribute("src");
    v.load();
    $("viewDetail").classList.add("hidden");
  });
  $("detailInfoToggle").addEventListener("click", () => $("detailSynopsis").classList.toggle("hidden"));
  $("detailWatchlistBtn").addEventListener("click", () => {
    if (!state.currentItem) return;
    toggleWatchlist(state.currentItem);
    updateWatchlistBtn();
  });
  $("detailShareBtn").addEventListener("click", async () => {
    const title = (state.currentItem && state.currentItem.title) || "CineNova";
    const text = `Watch ${title} free in HD on CineNova! https://cinenova-play.pages.dev`;
    if (navigator.share) {
      try { await navigator.share({ title, text, url: "https://cinenova-play.pages.dev" }); return; } catch {}
    }
    try { await navigator.clipboard.writeText(text); showToast("Share link copied!"); } catch {}
  });
  $("detailServerBtn").addEventListener("click", () => {
    if (!state.currentItem) return;
    const total = state.streams.length + state.embeds.length;
    if (!total) {
      loadPlayStreams(state.currentItem, state.currentItem.isSeries ? state.currentSeason : 0, state.currentItem.isSeries ? state.currentEpisode : 0);
      return;
    }
    const cur = state.embedIdx >= 0 ? state.streams.length + state.embedIdx : state.streamIdx;
    const next = (cur + 1) % total;
    if (next < state.streams.length) {
      $("qualitySelect").value = String(next);
      playStream(state.streams[next], next);
      showToast(`Switched to ${state.streams[next].source || state.streams[next].quality}`);
    } else {
      const eIdx = next - state.streams.length;
      playEmbed(eIdx);
      showToast(`Switched to ${state.embeds[eIdx].name}`);
    }
  });
  $("toggleAllEpBtn").addEventListener("click", () => {
    const list = $("allEpisodesList");
    const open = list.classList.toggle("hidden");
    $("toggleAllEpBtn").textContent = open ? `All (${(state.currentDetail && state.currentDetail.seasons.find((s) => s.se === state.currentSeason)?.maxEp) || ""}) ›` : "Hide ›";
  });
  $("tabMoreLike").addEventListener("click", () => {
    $("tabMoreLike").classList.add("active");
    $("tabComments").classList.remove("active");
    $("relatedGrid").classList.remove("hidden");
    $("commentsList").classList.add("hidden");
  });
  $("tabComments").addEventListener("click", () => {
    $("tabComments").classList.add("active");
    $("tabMoreLike").classList.remove("active");
    $("commentsList").classList.remove("hidden");
    $("relatedGrid").classList.add("hidden");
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
      playStream({ url: state.currentDetail.trailerUrl, quality: "Trailer", format: "MP4", proxyMode: "video" }, 0);
    } else if (state.streams.length) {
      playStream(state.streams[0], 0);
    }
  });
  $("dubSelect").addEventListener("change", (e) => {
    const opt = e.target.selectedOptions[0];
    if (!opt || !state.currentItem) return;
    if (opt.value && opt.value !== state.currentItem.id) {
      openDetail({ ...state.currentItem, id: opt.value, detailPath: opt.dataset.dp || "movie" });
    }
  });
  $("seasonSelect").addEventListener("change", (e) => {
    const seNum = Number(e.target.value);
    const sObj = ((state.currentDetail && state.currentDetail.seasons) || []).find((s) => s.se === seNum);
    if (!sObj) return;
    state.currentSeason = seNum;
    state.currentEpisode = 1;
    renderEpisodes(sObj);
    loadPlayStreams(state.currentItem, seNum, 1);
  });
  $("qualitySelect").addEventListener("change", (e) => {
    const val = String(e.target.value || "");
    if (val.startsWith("embed:")) {
      playEmbed(Number(val.slice(6)) || 0);
      return;
    }
    const idx = Number(val);
    if (state.streams[idx]) playStream(state.streams[idx], idx);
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
    showToast(`Loaded subtitle: ${file.name}`);
    e.target.value = "";
  });

  // Boot!
  loadHomeCategory("trending");
})();
