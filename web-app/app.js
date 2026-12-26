(() => {
  "use strict";

  const MB_HOSTS = [
    "https://movieboxhd.net",
    "https://moviebox01.com",
    "https://themoviebox.xyz",
    "https://h5-api.aoneroom.com",
    "https://movie-box.co",
  ];

  const MOBILE_HOSTS = [
    "https://api6.aoneroom.com",
    "https://api5.aoneroom.com",
    "https://api4.aoneroom.com",
    "https://api4sg.aoneroom.com",
  ];
  const MOBILE_KEY_BYTES = Uint8Array.from(
    atob("76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O"),
    (c) => c.charCodeAt(0)
  );
  const MOBILE_CERT = "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410";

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
    preferredHostIdx: 0,
    bearerToken: "",
    bearerFetchedAt: 0,
    mobileToken: "",
    mobileTokenAt: 0,
    mobileDeviceId: localStorage.getItem("cn_dev_id") || (() => {
      const id = "cn" + Math.random().toString(16).slice(2) + Date.now().toString(16).slice(-6);
      localStorage.setItem("cn_dev_id", id);
      return id;
    })(),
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

  // Compact MD5 & HMAC-MD5 for Signed Mobile BFF (runs directly in user browser with CORS!)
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
    const k = keyBytes.length > blockSize ? md5bytes(keyBytes) : keyBytes;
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

  async function mobileRequest(path, params = {}, method = "GET", bodyObj = null, retryAuth = true) {
    if ((!state.mobileToken || Date.now() - state.mobileTokenAt > 20 * 60 * 1000) &&
        path !== "/wefeed-mobile-bff/user-api/visitor-login") {
      const login = await mobileRequest("/wefeed-mobile-bff/user-api/visitor-login", {}, "POST", {}, false);
      if (login && login.data && login.data.token) {
        state.mobileToken = login.data.token;
        state.mobileTokenAt = Date.now();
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
          device_id: state.mobileDeviceId,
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
          Accept: "application/json",
          "Content-Type": "application/json",
          "x-client-token": ct,
          "x-tr-signature": sig,
          "x-client-build": buildTag,
          "x-client-info": info,
          "x-m-version": "4.0.02",
          "x-client-status": "0",
        };
        if (state.mobileToken && path !== "/wefeed-mobile-bff/user-api/visitor-login") {
          headers["Authorization"] = `Bearer ${state.mobileToken}`;
        }
        const res = await fetch(`${host}${path}${qs ? "?" + qs : ""}`, {
          method,
          mode: "cors",
          referrerPolicy: "no-referrer",
          headers,
          body: bodyStr,
        });
        if ((res.status === 401 || res.status === 441) && retryAuth) {
          state.mobileToken = "";
          return mobileRequest(path, params, method, bodyObj, false);
        }
        if (res.ok) {
          const j = await res.json();
          if (j && (j.code === 0 || j.data)) {
            if (path === "/wefeed-mobile-bff/user-api/visitor-login" && j.data && j.data.token) {
              state.mobileToken = j.data.token;
              state.mobileTokenAt = Date.now();
            }
            return j;
          }
        }
      } catch {}
    }
    return null;
  }

  function orderedHosts() {
    const out = [];
    for (let i = 0; i < MB_HOSTS.length; i++) {
      out.push(MB_HOSTS[(state.preferredHostIdx + i) % MB_HOSTS.length]);
    }
    return out;
  }

  async function ensureBearerToken() {
    if (state.bearerToken && Date.now() - state.bearerFetchedAt < 12 * 60 * 1000) {
      return state.bearerToken;
    }
    for (const host of orderedHosts()) {
      try {
        const res = await fetch(`${host}/wefeed-h5api-bff/subject/everyone-search`, {
          mode: "cors",
          referrerPolicy: "no-referrer",
        });
        const xUser = res.headers.get("x-user");
        if (xUser) {
          const parsed = JSON.parse(xUser);
          if (parsed && parsed.token) {
            state.bearerToken = parsed.token;
            state.bearerFetchedAt = Date.now();
            state.preferredHostIdx = MB_HOSTS.indexOf(host);
            return state.bearerToken;
          }
        }
      } catch {}
    }
    return "";
  }

  async function apiGet(path, params = {}, needAuth = false) {
    const qs = new URLSearchParams(params).toString();
    const suffix = `${path}${qs ? "?" + qs : ""}`;
    const tok = needAuth ? await ensureBearerToken() : state.bearerToken;
    for (const host of orderedHosts()) {
      try {
        const headers = { "X-Client-Info": '{"timezone":"Asia/Dhaka"}' };
        if (tok) headers["Authorization"] = `Bearer ${tok}`;
        const res = await fetch(`${host}${suffix}`, {
          method: "GET",
          mode: "cors",
          referrerPolicy: "no-referrer",
          headers,
        });
        if (res.ok) {
          const j = await res.json();
          if (j && (j.code === 0 || j.data)) {
            state.preferredHostIdx = MB_HOSTS.indexOf(host);
            return j;
          }
        }
      } catch {}
    }
    const fb = await fetch(`/api${suffix}`);
    if (!fb.ok) throw new Error(`HTTP ${fb.status}`);
    return fb.json();
  }

  async function apiPost(path, body = {}) {
    let tok = await ensureBearerToken();
    for (let attempt = 0; attempt < 2; attempt++) {
      for (const host of orderedHosts()) {
        try {
          const headers = {
            "Content-Type": "application/json",
            "X-Client-Info": '{"timezone":"Asia/Dhaka"}',
          };
          if (tok) headers["Authorization"] = `Bearer ${tok}`;
          const res = await fetch(`${host}${path}`, {
            method: "POST",
            mode: "cors",
            referrerPolicy: "no-referrer",
            headers,
            body: JSON.stringify(body),
          });
          if (res.ok) {
            const j = await res.json();
            if (j && (j.code === 0 || j.data)) {
              state.preferredHostIdx = MB_HOSTS.indexOf(host);
              return j;
            }
          }
          if (res.status === 400 || res.status === 401) state.bearerToken = "";
        } catch {}
      }
      if (attempt === 0) tok = await ensureBearerToken();
    }
    const fb = await fetch(`/api${path}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    if (!fb.ok) throw new Error(`HTTP ${fb.status}`);
    return fb.json();
  }

  const STREAM_PROXY_ORIGIN = "https://cinenova-stream.vercel.app";

  function proxyStreamUrl(url, mode = "mobile", dlName = "") {
    if (!url) return "";
    const qs = new URLSearchParams({
      url,
      mode,
      ref: "https://movieboxhd.net/",
    });
    if (dlName) qs.set("dl", dlName);
    return `${STREAM_PROXY_ORIGIN}/api/stream?${qs.toString()}`;
  }

  function isTrapStreamUrl(url, sizeBytes = 0, durationSec = 0) {
    const u = String(url || "").toLowerCase();
    if (!u.startsWith("http")) return true;
    if (u.includes("/preview/") || u.includes("/other/2026/") || u.includes("discontinued") || u.includes("80da52722ee")) {
      return true;
    }
    if (sizeBytes > 0 && sizeBytes < 2_500_000) return true;
    if (durationSec > 0 && durationSec < 90) return true;
    return false;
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
    const genres = String(obj.genre || "")
      .split(",")
      .map((g) => g.trim())
      .filter(Boolean);
    const uInfo = obj.updateInfo || {};
    const maxEp = Number(uInfo.maxEp || 0);
    const maxSe = Number(uInfo.maxSe || obj.seNum || 0);
    let epBadge = "";
    if (maxEp > 0) {
      epBadge = uInfo.endStatus === 1 ? `Full ${maxEp} EP` : `EP ${maxEp}`;
    } else if (obj.corner) {
      epBadge = String(obj.corner);
    }
    const tObj = obj.trailer || {};
    const tAddr = tObj.videoAddress || tObj.VideoAddress || null;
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
      maxSe,
      maxEp,
      trailerUrl: (tAddr && tAddr.url) || "",
      stills: Array.isArray(obj.stills) ? obj.stills : [],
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

  function parseOperatingShelves(json) {
    const ops = (json && json.data && json.data.operatingList) || [];
    const shelves = [];
    let heroItem = null;
    for (const op of ops) {
      if (!op || typeof op !== "object") continue;
      const title = String(op.title || "").trim();
      const lower = title.toLowerCase();
      if (
        lower.includes("join us") ||
        lower.includes("telegram") ||
        lower.includes("whatsapp") ||
        lower.includes("short tv") ||
        lower.includes("short drama") ||
        lower.includes("reelshort") ||
        lower.includes("football live") ||
        lower === "live" ||
        lower === "categories"
      ) {
        continue;
      }
      const list = [];
      const seen = new Set();
      const addFrom = (arr) => {
        if (!Array.isArray(arr)) return;
        for (const el of arr) {
          const parsed = parseSubject(el.subject || el);
          if (parsed && parsed.poster && !seen.has(parsed.id)) {
            seen.add(parsed.id);
            list.push(parsed);
          }
        }
      };
      addFrom(op.subjects);
      addFrom(op.banner && op.banner.items);
      addFrom(op.subjectList);
      if (!list.length) continue;
      if (lower.includes("banner")) {
        if (!heroItem) heroItem = list[0];
        continue;
      }
      if (!heroItem && list.length) heroItem = list[0];
      shelves.push({ title: title || "Featured", items: list });
    }
    return { heroItem, shelves };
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
        // Match Android CineNova Home layout: Featured Hero -> Latest Releases (7d) -> Continue Watching -> Trending Movies -> Trending Series -> Bangla & more
        const [homeRes, tabRes, trRes, bnRes] = await Promise.allSettled([
          apiGet("/wefeed-h5api-bff/home", { host: "movieboxhd.net" }),
          apiGet("/wefeed-h5api-bff/tab-operating", { tabId: 2, page: 1 }),
          apiGet("/wefeed-h5api-bff/subject/trending", { page: 1, perPage: 28 }),
          apiPost("/wefeed-h5api-bff/subject/search", { keyword: "2026", page: 1, perPage: 24, subjectType: 0 }),
        ]);
        const homeParsed = homeRes.status === "fulfilled" ? parseOperatingShelves(homeRes.value) : { heroItem: null, shelves: [] };
        const tabParsed = tabRes.status === "fulfilled" ? parseOperatingShelves(tabRes.value) : { heroItem: null, shelves: [] };
        const trending = trRes.status === "fulfilled" ? extractItems(trRes.value) : [];
        const freshSearch = bnRes.status === "fulfilled" ? extractItems(bnRes.value) : [];

        // Build "Latest Releases" (released within last 7–14 days, strictly newest 2026)
        const allPool = [];
        const poolSeen = new Set();
        const addToPool = (arr) => {
          for (const it of arr) {
            if (it && it.poster && !poolSeen.has(it.id)) {
              poolSeen.add(it.id);
              allPool.push(it);
            }
          }
        };
        tabParsed.shelves.forEach((s) => addToPool(s.items));
        homeParsed.shelves.forEach((s) => addToPool(s.items));
        addToPool(trending);
        addToPool(freshSearch);

        const nowMs = Date.now();
        const parseRelMs = (d) => {
          if (!d || d.length < 10) return 0;
          const t = Date.parse(d.slice(0, 10));
          return Number.isFinite(t) ? t : 0;
        };
        let latest7d = allPool
          .filter((it) => {
            const ms = parseRelMs(it.releaseDate);
            if (!ms) return false;
            const ageDays = (nowMs - ms) / 86400000;
            return ageDays >= -2 && ageDays <= 14;
          })
          .sort((a, b) => parseRelMs(b.releaseDate) - parseRelMs(a.releaseDate));
        if (latest7d.length < 6) {
          latest7d = allPool
            .filter((it) => it.year === "2026")
            .sort((a, b) => parseRelMs(b.releaseDate) - parseRelMs(a.releaseDate))
            .slice(0, 18);
        }

        const seenTitles = new Set();
        const combined = [];
        const addShelf = (sh) => {
          const key = sh.title.toLowerCase().replace(/[^a-z0-9]/g, "");
          if (sh.items && sh.items.length && !seenTitles.has(key)) {
            seenTitles.add(key);
            combined.push(sh);
          }
        };

        if (latest7d.length) addShelf({ title: "Latest Releases", items: latest7d.slice(0, 18) });
        if (state.history.length) addShelf({ title: "Continue Watching", items: state.history.slice(0, 12) });

        // Trending Movies first, then Trending Series, then New Bengali & rest
        const cinemaShelf = tabParsed.shelves.find((s) => /cinema|top movies/i.test(s.title));
        const movieList = (cinemaShelf && cinemaShelf.items.length ? cinemaShelf.items : allPool.filter((i) => !i.isSeries)).slice(0, 20);
        if (movieList.length) addShelf({ title: "Trending Movies", items: movieList });

        const seriesList = allPool.filter((i) => i.isSeries).slice(0, 20);
        if (seriesList.length) addShelf({ title: "Trending Series", items: seriesList });

        tabParsed.shelves.forEach((s) => {
          if (/bengali|bangla|bollywood|hollywood|action|south/i.test(s.title)) addShelf(s);
        });
        homeParsed.shelves.forEach(addShelf);

        // Pick top high-rated Featured Movie for Hero (matches Android CineNova!)
        const heroPick =
          movieList.find((m) => Number(m.rating || 0) >= 6.5) ||
          latest7d.find((m) => Number(m.rating || 0) >= 6.0) ||
          homeParsed.heroItem ||
          movieList[0] ||
          trending[0];
        renderHero(heroPick);
        renderShelves(combined.slice(0, 12));
        return;
      }

      if (cat === "movies") {
        const [tabRes, sRes] = await Promise.allSettled([
          apiGet("/wefeed-h5api-bff/tab-operating", { tabId: 2, page: 1 }),
          apiPost("/wefeed-h5api-bff/subject/search", { keyword: "Hindi", page: 1, perPage: 24, subjectType: 1 }),
        ]);
        const parsed = tabRes.status === "fulfilled" ? parseOperatingShelves(tabRes.value) : { heroItem: null, shelves: [] };
        const hindi = sRes.status === "fulfilled" ? extractItems(sRes.value) : [];
        const shelves = [...parsed.shelves];
        if (hindi.length) shelves.push({ title: "Bollywood & Hindi Dubbed", items: hindi });
        renderHero(parsed.heroItem || hindi[0]);
        renderShelves(shelves.slice(0, 12));
        return;
      }

      if (cat === "bangla") {
        const [b1, b2, h1, tabRes] = await Promise.allSettled([
          apiPost("/wefeed-h5api-bff/subject/search", { keyword: "Bangla", page: 1, perPage: 24, subjectType: 0 }),
          apiPost("/wefeed-h5api-bff/subject/search", { keyword: "Bengali", page: 1, perPage: 24, subjectType: 0 }),
          apiGet("/wefeed-h5api-bff/platform/play-list", { platform: "Hoichoi", page: 1, perPage: 6 }),
          apiGet("/wefeed-h5api-bff/tab-operating", { tabId: 2, page: 1 }),
        ]);
        const bangla = b1.status === "fulfilled" ? extractItems(b1.value) : [];
        const bengali = b2.status === "fulfilled" ? extractItems(b2.value) : [];
        const hoichoi = h1.status === "fulfilled" ? extractItems(h1.value) : [];
        const bengaliShelf = tabRes.status === "fulfilled"
          ? parseOperatingShelves(tabRes.value).shelves.find((s) => /bengali|bangla/i.test(s.title))
          : null;
        const shelves = [];
        if (bengaliShelf) shelves.push(bengaliShelf);
        if (bangla.length) shelves.push({ title: "Bangla Movies & Series", items: bangla });
        if (hoichoi.length) shelves.push({ title: "Hoichoi Originals", items: hoichoi });
        if (bengali.length) shelves.push({ title: "More Bengali Picks", items: bengali });
        renderHero((bengaliShelf && bengaliShelf.items[0]) || bangla[0] || hoichoi[0]);
        renderShelves(shelves);
        return;
      }

      const queryMap = {
        series: [
          { title: "Popular Hindi Series", keyword: "Hindi", subjectType: 2 },
          { title: "Top English Series", keyword: "Season", subjectType: 2 },
        ],
        anime: [
          { title: "Popular Anime (Hindi Dub)", keyword: "Anime Hindi", subjectType: 2 },
          { title: "Top Anime Series", keyword: "Anime", subjectType: 2 },
        ],
        dramas: [
          { title: "Korean Dramas", keyword: "Korean", subjectType: 2 },
          { title: "Chinese & Asian Dramas", keyword: "Chinese", subjectType: 2 },
        ],
        natok: [
          { title: "Bangla Natok & Telefilm", keyword: "Bangla Natok", subjectType: 0 },
          { title: "Bangladeshi Drama", keyword: "Bangladesh", subjectType: 0 },
        ],
      };
      const queries = queryMap[cat] || [{ title: cat, keyword: cat, subjectType: 0 }];
      const results = await Promise.allSettled(
        queries.map((q) =>
          apiPost("/wefeed-h5api-bff/subject/search", {
            keyword: q.keyword,
            page: 1,
            perPage: 24,
            subjectType: q.subjectType,
          })
        )
      );
      const shelves = [];
      results.forEach((r, idx) => {
        if (r.status === "fulfilled") {
          const items = extractItems(r.value);
          if (items.length) shelves.push({ title: queries[idx].title, items });
        }
      });
      renderHero(shelves[0] && shelves[0].items[0]);
      renderShelves(shelves);
    } catch {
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
    if (exists) state.watchlist = state.watchlist.filter((w) => w.id !== item.id);
    else state.watchlist = [item, ...state.watchlist].slice(0, 50);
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
    setPlayerStatus("Loading details & HD stream…");

    const initialSe = item.isSeries ? 1 : 0;
    const initialEp = item.isSeries ? 1 : 0;
    const streamPromise = loadPlayStreams(item, initialSe, initialEp);

    // Fetch full real details + ALL seasons directly from Signed Mobile BFF (zero 404, zero trap!)
    const [mobDet, mobSea, relRes] = await Promise.allSettled([
      mobileRequest("/wefeed-mobile-bff/subject-api/get", { subjectId: item.id }),
      mobileRequest("/wefeed-mobile-bff/subject-api/season-info/v2", { subjectId: item.id, isVip: "true" }),
      apiGet("/wefeed-h5api-bff/subject/detail-rec", { subjectId: item.id, page: 1, perPage: 12 }),
    ]);

    const sub = (mobDet.status === "fulfilled" && mobDet.value && mobDet.value.data) || {};
    const parsedSub = parseSubject(sub);
    const fullItem = parsedSub ? { ...item, ...parsedSub, poster: parsedSub.poster || item.poster } : item;
    state.currentItem = fullItem;
    $("detailTitle").textContent = fullItem.title;
    $("detailMeta").textContent = [fullItem.rating ? `★ ${fullItem.rating}` : "", fullItem.year, fullItem.country, fullItem.genres.join(", ")].filter(Boolean).join(" | ");
    if (sub.description || fullItem.description) {
      $("detailSynopsis").textContent = sub.description || fullItem.description;
    }

    // Official Trailer
    const trailerUrl = fullItem.trailerUrl || "";
    state.currentDetail = { trailerUrl, seasons: [], dubs: [] };
    if (trailerUrl) {
      const tBtn = $("trailerBtn");
      tBtn.classList.remove("hidden");
      tBtn.classList.remove("active");
      tBtn.textContent = "▶ Trailer";
    }

    // Dubs
    const rawDubs = Array.isArray(sub.dubs) && sub.dubs.length
      ? sub.dubs
      : [{ subjectId: fullItem.id, lanName: "Original Audio", detailPath: fullItem.detailPath }];
    const dedupDubs = [];
    const seenDubIds = new Set();
    for (const d of rawDubs) {
      const sid = String(d.subjectId || "");
      if (sid && !seenDubIds.has(sid)) {
        seenDubIds.add(sid);
        dedupDubs.push(d);
      }
    }
    if (!seenDubIds.has(fullItem.id)) {
      dedupDubs.unshift({ subjectId: fullItem.id, lanName: "Current Audio", detailPath: fullItem.detailPath });
    }
    state.currentDetail.dubs = dedupDubs;
    $("dubSelect").innerHTML = dedupDubs
      .map((d) => `<option value="${d.subjectId}" data-dp="${d.detailPath || "movie"}" ${String(d.subjectId) === fullItem.id ? "selected" : ""}>${d.lanName || "Audio"}</option>`)
      .join("");

    // Real Seasons & Episodes from Mobile BFF /season-info/v2
    const rawSeasons = (mobSea.status === "fulfilled" && mobSea.value && mobSea.value.data && mobSea.value.data.seasons) || [];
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
      if (initialSe === 0) {
        loadPlayStreams(fullItem, seasons[0].se, 1);
      }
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
    const rel = relRes.status === "fulfilled" ? extractItems(relRes.value) : [];
    if (rel.length) {
      $("relatedSection").classList.remove("hidden");
      const rRow = $("relatedRow");
      rRow.innerHTML = "";
      rel.forEach((it) => rRow.appendChild(createPosterCard(it)));
    }
    await streamPromise;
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
    setPlayerStatus("Loading full HD stream…");
    state.isPlayingTrailer = false;
    $("trailerBtn").classList.remove("active");
    $("trailerBtn").textContent = "▶ Trailer";

    try {
      // 1. Primary: Vercel Raw-TLS H5 /api/play -> returns FULL 1080p/720p/480p H.264 MP4 streams (plays on 100% of browsers!) + captions
      // 2. Secondary: Signed Mobile BFF resource/v2 + captions fallback
      const playQs = new URLSearchParams({
        subjectId: item.id,
        se: String(se),
        ep: String(ep),
        detailPath: item.detailPath || "movie",
      }).toString();

      const [h5PlayRes, r480, r720, r1080, playV2] = await Promise.allSettled([
        fetch(`${STREAM_PROXY_ORIGIN}/api/play?${playQs}`).then((r) => (r.ok ? r.json() : null)),
        mobileRequest("/wefeed-mobile-bff/subject-api/resource/v2", { subjectId: item.id, se: String(se), ep: String(ep), resolution: "480" }),
        mobileRequest("/wefeed-mobile-bff/subject-api/resource/v2", { subjectId: item.id, se: String(se), ep: String(ep), resolution: "720" }),
        mobileRequest("/wefeed-mobile-bff/subject-api/resource/v2", { subjectId: item.id, se: String(se), ep: String(ep), resolution: "1080" }),
        mobileRequest("/wefeed-mobile-bff/subject-api/play-info/v2", { subjectId: item.id, se: String(se), ep: String(ep), isVip: "true" }),
      ]);

      const streams = [];
      const seen = new Set();
      const caps = [];
      const seenCaps = new Set();

      const addCap = (c) => {
        if (!c || !c.url || seenCaps.has(c.url)) return;
        seenCaps.add(c.url);
        caps.push({
          label: c.lanName || c.label || c.lan || "Subtitle",
          lang: String(c.lan || c.lang || "en").toLowerCase(),
          url: c.url,
        });
      };

      // Collect Mobile resource/v2 streams FIRST (bcdn.hakunaymatata.com is verified HTTP 206 on Vercel!).
      // Keep /api/play streams as backup so bcdnxw/bcdnw (which block AWS with 426) never preempt working 206 streams.
      const collectResource = (resPromise) => {
        if (resPromise.status !== "fulfilled" || !resPromise.value || !resPromise.value.data) return;
        const list = resPromise.value.data.list || resPromise.value.data.downloads || [];
        for (const el of list) {
          const url = String(el.resourceLink || el.url || "").trim();
          const sz = Number(el.size || 0);
          const dur = Number(el.duration || 0);
          if (Array.isArray(el.extCaptions)) el.extCaptions.forEach(addCap);
          if (!url || seen.has(url) || isTrapStreamUrl(url, sz, dur)) continue;
          seen.add(url);
          const resNum = Number(el.resolution || el.resolutions || 480);
          const codec = String(el.codecName || (url.includes("/h265/") ? "HEVC" : "H264")).toUpperCase();
          const isH264 = codec === "H264" || !url.includes("/h265/");
          const isVerifiedCdn = url.includes("bcdn.hakunaymatata.com") || url.includes("macdn.aoneroom.com");
          const quality = resNum >= 2160 ? "4K" : `${resNum}p`;
          const score = (isVerifiedCdn ? 500000 : 0) + (isH264 ? 50000 : 0) + resNum * 10;
          streams.push({
            id: String(el.resourceId || streams.length),
            url,
            quality,
            resNum,
            score,
            codec: isH264 ? "MP4" : codec,
            format: url.toLowerCase().includes(".m3u8") ? "HLS" : "MP4",
            proxyMode: "mobile",
          });
        }
      };

      collectResource(r1080);
      collectResource(r720);
      collectResource(r480);

      if (h5PlayRes.status === "fulfilled" && h5PlayRes.value) {
        (h5PlayRes.value.captions || []).forEach(addCap);
        for (const s of (h5PlayRes.value.streams || [])) {
          if (!s.url || seen.has(s.url) || isTrapStreamUrl(s.url, Number(s.size || 0), Number(s.duration || 0))) continue;
          seen.add(s.url);
          const isH264 = String(s.codec || "H264").toUpperCase() === "H264";
          const resNum = Number(s.resNum || 720);
          const isBlockedOnAws = s.url.includes("bcdnxw.") || s.url.includes("bcdnw.");
          streams.push({
            id: String(s.id || streams.length),
            url: s.url,
            quality: s.quality || `${resNum}p`,
            resNum,
            score: (isBlockedOnAws ? 100 : 400000) + (isH264 ? 50000 : 0) + resNum * 10,
            codec: isH264 ? "MP4" : String(s.codec || "HEVC"),
            format: s.format || "MP4",
            proxyMode: "video",
          });
        }
      }

      // Grab HLS streams & streamId for captions from play-info/v2 (skip .mpd DASH since iPhone Safari only plays MP4/HLS)
      let captionStreamId = "";
      if (playV2.status === "fulfilled" && playV2.value && playV2.value.data) {
        const pd = playV2.value.data;
        if (Array.isArray(pd.captions)) pd.captions.forEach(addCap);
        for (const s of (pd.streams || [])) {
          if (!captionStreamId && s.id) captionStreamId = String(s.id);
          const url = String(s.url || "").trim();
          const fmt = String(s.format || "").toUpperCase();
          if (fmt === "DASH" || url.toLowerCase().includes(".mpd")) continue;
          const sz = Number(s.size || 0);
          const dur = Number(s.duration || 0);
          if (!url || seen.has(url) || isTrapStreamUrl(url, sz, dur)) continue;
          seen.add(url);
          const resNum = Number(String(s.resolutions || "720").split(",")[0]) || 720;
          streams.push({
            id: String(s.id || streams.length),
            url,
            quality: resNum >= 2160 ? "4K" : `${resNum}p`,
            resNum,
            score: resNum * 10 + 2,
            codec: fmt || "MP4",
            format: url.toLowerCase().includes(".m3u8") ? "HLS" : "MP4",
            proxyMode: "mobile",
          });
        }
      }

      // Fetch real captions via Mobile BFF get-stream-captions if we have a streamId
      if (captionStreamId) {
        const capRes = await mobileRequest("/wefeed-mobile-bff/subject-api/get-stream-captions", {
          subjectId: item.id,
          id: captionStreamId,
        });
        const cd = (capRes && capRes.data) || {};
        (cd.extCaptions || cd.captions || []).forEach(addCap);
      }

      streams.sort((a, b) => b.score - a.score);
      state.streams = streams;
      caps.sort((a, b) => (a.lang.startsWith("bn") ? -1 : b.lang.startsWith("bn") ? 1 : 0));
      state.captions = caps;

      const qSel = $("qualitySelect");
      qSel.innerHTML = streams.length
        ? streams.map((s, i) => `<option value="${i}">${s.quality} • ${s.codec}</option>`).join("")
        : `<option value="">No stream</option>`;

      const subSel = $("subtitleSelect");
      subSel.innerHTML = `<option value="-1">CC: Off</option>` +
        caps.map((c, i) => `<option value="${i}">CC: ${c.label}</option>`).join("");

      if (streams.length) {
        playStream(streams[0], 0);
        const bnIdx = caps.findIndex((c) => c.lang.startsWith("bn"));
        if (bnIdx >= 0) {
          subSel.value = String(bnIdx);
          applySubtitleTrack(caps[bnIdx]);
        }
      } else {
        setPlayerStatus("No playable MP4 found for this audio — try switching Audio Dub or Trailer.");
      }
    } catch {
      setPlayerStatus("Failed to load stream. Tap an episode or audio to retry.");
    }
  }

  function setPlayerStatus(msg) {
    const el = $("playerStatus");
    if (!msg) el.classList.add("hidden");
    else {
      el.textContent = msg;
      el.classList.remove("hidden");
    }
  }

  function playStream(streamObj, streamIdx = -1) {
    state.selectedStream = streamObj;
    const video = $("videoPlayer");
    if (state.hlsInstance) {
      state.hlsInstance.destroy();
      state.hlsInstance = null;
    }

    const isHls = streamObj.format === "HLS" || streamObj.url.toLowerCase().includes(".m3u8");
    const proxied = proxyStreamUrl(streamObj.url, isHls ? "hls" : (streamObj.proxyMode || "mobile"));
    const dlName = `${(state.currentItem && state.currentItem.title) || "CineNova"}-${streamObj.quality}.mp4`;
    $("detailDownloadBtn").href = proxyStreamUrl(streamObj.url, streamObj.proxyMode || "mobile", dlName);

    const vlcBtn = $("detailVlcBtn");
    const isHevc = String(streamObj.codec || "").toUpperCase() === "HEVC" || streamObj.url.includes("/h265/");
    if (streamObj.url.toLowerCase().includes(".mkv") || isHevc) {
      vlcBtn.classList.remove("hidden");
      const absStream = proxied.startsWith("http") ? proxied : (window.location.origin + proxied);
      vlcBtn.href = `vlc-x-callback://x-callback-url/stream?url=${encodeURIComponent(absStream)}`;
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

    video.onloadedmetadata = () => setPlayerStatus("");
    video.onloadeddata = () => setPlayerStatus("");
    video.oncanplay = () => setPlayerStatus("");
    video.onplaying = () => setPlayerStatus("");
    video.onerror = () => {
      if (streamIdx >= 0 && streamIdx + 1 < state.streams.length) {
        const nextIdx = streamIdx + 1;
        $("qualitySelect").value = String(nextIdx);
        playStream(state.streams[nextIdx], nextIdx);
      } else if (isHevc) {
        setPlayerStatus("HEVC stream — plays natively in iPhone/Mac Safari & Chrome, or tap Save / VLC.");
      } else {
        setPlayerStatus("Tap ▶ or switch quality.");
      }
    };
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
      playStream({ url: state.currentDetail.trailerUrl, quality: "Trailer", format: "MP4", proxyMode: "video" });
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
    const sObj = ((state.currentDetail && state.currentDetail.seasons) || []).find((s) => s.se === seNum);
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

  // Boot: warm H5 bearer + Mobile BFF token in parallel, then load full Home shelves!
  Promise.allSettled([
    ensureBearerToken(),
    mobileRequest("/wefeed-mobile-bff/user-api/visitor-login", {}, "POST", {}, false),
  ]).finally(() => {
    loadHomeCategory("trending");
    loadHotSearches();
  });
})();
