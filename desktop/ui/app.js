const invoke = (cmd, args = {}) => window.__TAURI__.core.invoke(cmd, args);

const CURRENT_VERSION = "1.216.0";
const RELEASES_API = "https://api.github.com/repos/adriyanmimu-tech/CineNova-Releases/releases/latest";
const IS_MACOS_CLIENT = /Mac|Macintosh/i.test(navigator.platform || navigator.userAgent || "");
const DEFAULT_INSTALLER_URL = IS_MACOS_CLIENT
  ? "https://cinenova-app.pages.dev/dl/mac"
  : "https://cinenova-app.pages.dev/dl/win";
let pendingUpdateUrl = DEFAULT_INSTALLER_URL;
const ADULT_PIN_KEY = "cn_adult_pin_hash";
const ADULT_SALT = "cinenova_win_18plus_v1:";
const CLOUD_SYNC_API = "https://cinenova-app.pages.dev/api/sync";
const CLOUD_SYNC_CODE_KEY = "cn_cloud_sync_code";

function normalizeSyncCode(raw) {
  const cleaned = String(raw || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  const body = cleaned.startsWith("CN") && cleaned.length >= 8 ? cleaned.slice(2) : cleaned;
  if (body.length < 6) return String(raw || "").trim().toUpperCase();
  const six = body.slice(0, 6);
  return `CN-${six.slice(0, 4)}-${six.slice(4, 6)}`;
}

function isValidSyncCode(raw) {
  return /^CN-[A-Z0-9]{4}-[A-Z0-9]{2}$/.test(normalizeSyncCode(raw));
}

function getCloudSyncCode() {
  try {
    return localStorage.getItem(CLOUD_SYNC_CODE_KEY) || "";
  } catch {
    return "";
  }
}

function setCloudSyncCode(code) {
  try {
    if (code) localStorage.setItem(CLOUD_SYNC_CODE_KEY, normalizeSyncCode(code));
    else localStorage.removeItem(CLOUD_SYNC_CODE_KEY);
  } catch {}
  updateCloudSyncUI();
}

function updateCloudSyncUI() {
  const code = getCloudSyncCode();
  const pill = el("cloudSyncCodePill");
  const sub = el("cloudSyncStatusSub");
  const setupRow = el("cloudSyncSetupRow");
  const linkedRow = el("cloudSyncLinkedRow");
  if (!sub) return;
  if (code) {
    if (pill) { pill.textContent = code; pill.classList.remove("hidden"); }
    sub.textContent = "Linked · Resume timestamps & My List sync automatically";
    setupRow?.classList.add("hidden");
    linkedRow?.classList.remove("hidden");
  } else {
    pill?.classList.add("hidden");
    sub.textContent = "Not linked · Sync exact resume time (e.g. 50:47) & My List";
    setupRow?.classList.remove("hidden");
    linkedRow?.classList.add("hidden");
  }
}

function sanitizeSyncDocId(rawId, fallbackTitle = "") {
  const base = String(rawId || fallbackTitle || "").trim();
  const cleaned = base.replace(/[^a-zA-Z0-9_-]/g, "_").replace(/_+/g, "_").replace(/^_+|_+$/g, "").slice(0, 96);
  return (cleaned || "item").toLowerCase();
}

function buildCloudSyncPayload(code) {
  const episodes = safeLoadStorage("cn_cloud_episodes", {});
  const history = Object.values(state.progressMap || {})
    .filter((entry) => entry && entry.item)
    .sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0))
    .slice(0, 45)
    .map((entry) => {
      const isMovie = String(entry.item.mediaType || "MOVIE").toUpperCase() === "MOVIE";
      const posMs = Math.max(0, Math.round((entry.positionSec || 0) * 1000));
      const durMs = Math.max(0, Math.round((entry.durationSec || 0) * 1000));
      const ts = Number(entry.updatedAt || Date.now());
      if (durMs > 0) {
        const epKey = `${sanitizeSyncDocId(entry.item.id, entry.item.title)}|s${isMovie ? 0 : Number(entry.season || 1)}|e${isMovie ? 0 : Number(entry.episode || 1)}`;
        const prevEp = episodes[epKey];
        if (!prevEp || ts >= Number(prevEp.updatedAt || 0)) {
          episodes[epKey] = { posMs, durMs, updatedAt: ts };
        }
      }
      return {
        id: String(entry.item.id || ""),
        title: String(entry.item.title || "Untitled"),
        poster: String(entry.item.posterUrl || ""),
        mediaType: String(entry.item.mediaType || "MOVIE"),
        source: String(entry.item.source || "moviebox"),
        season: Number(entry.season || 1),
        episode: Number(entry.episode || 1),
        posMs,
        durMs,
        updatedAt: ts,
      };
    });
  const watchlist = (state.watchlist || []).slice(0, 60).map((w) => ({
    id: String(w.id || ""),
    title: String(w.title || "Untitled"),
    poster: String(w.posterUrl || ""),
    mediaType: String(w.mediaType || "MOVIE"),
    source: String(w.source || "moviebox"),
    year: String(w.year || ""),
    rating: String(w.rating || ""),
    lang: String(w.languageBadge || ""),
    updatedAt: Number(w.updatedAt || Date.now()),
  }));
  safeSaveStorage("cn_cloud_episodes", episodes);
  return { code, history, watchlist, episodes, updatedAt: Date.now() };
}

function mergeRemoteCloudData(data) {
  if (!data || typeof data !== "object") return;
  let changed = false;
  if (data.episodes && typeof data.episodes === "object") {
    const localEps = safeLoadStorage("cn_cloud_episodes", {});
    Object.entries(data.episodes).forEach(([k, v]) => {
      if (!v || !v.durMs) return;
      const prev = localEps[k];
      if (!prev || Number(v.updatedAt || 0) > Number(prev.updatedAt || 0)) {
        localEps[k] = v;
      }
    });
    safeSaveStorage("cn_cloud_episodes", localEps);
  }
  (data.history || []).forEach((h) => {
    if (!h || (!h.id && !h.title)) return;
    const item = {
      id: h.id || h.docId,
      title: h.title || "Untitled",
      posterUrl: h.poster || h.posterUrl || "",
      backdropUrl: h.poster || h.posterUrl || "",
      mediaType: h.mediaType || "MOVIE",
      source: h.source || "moviebox",
    };
    const k = progressKey(item);
    const prev = state.progressMap[k];
    const remoteTs = Number(h.updatedAt || 0);
    if (!prev || remoteTs > (prev.updatedAt || 0)) {
      state.progressMap[k] = {
        item,
        season: Number(h.season || 1),
        episode: Number(h.episode || 1),
        positionSec: Math.max(0, Number(h.posMs || 0) / 1000),
        durationSec: Math.max(0, Number(h.durMs || 0) / 1000),
        updatedAt: remoteTs || Date.now(),
      };
      changed = true;
    }
    if (!state.history.some((x) => x.id === item.id && x.source === item.source)) {
      state.history.unshift(item);
      changed = true;
    }
  });
  (data.watchlist || []).forEach((w) => {
    if (!w || (!w.id && !w.title)) return;
    const item = {
      id: w.id || w.docId,
      title: w.title || "Untitled",
      posterUrl: w.poster || w.posterUrl || "",
      backdropUrl: w.poster || w.posterUrl || "",
      mediaType: w.mediaType || "MOVIE",
      source: w.source || "moviebox",
      year: w.year || "",
      rating: w.rating || "",
      languageBadge: w.lang || w.languageBadge || "",
      updatedAt: Number(w.updatedAt || Date.now()),
    };
    if (!state.watchlist.some((x) => x.id === item.id && x.source === item.source)) {
      state.watchlist.unshift(item);
      changed = true;
    }
  });
  if (changed) {
    safeSaveStorage("cn_progress", state.progressMap);
    safeSaveStorage("cn_history", state.history.slice(0, 40));
    safeSaveStorage("cn_watchlist", state.watchlist.slice(0, 60));
    renderContinueWatchingDock();
    if (state.activeTab === "mylist") renderMyList();
  }
}

let cloudPushTimer = null;
function scheduleDesktopCloudPush(immediate = false) {
  const code = getCloudSyncCode();
  if (!code) return;
  clearTimeout(cloudPushTimer);
  cloudPushTimer = setTimeout(async () => {
    try {
      await fetch(`${CLOUD_SYNC_API}/push`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(buildCloudSyncPayload(code)),
      });
    } catch (e) {
      console.warn("Cloud sync push skipped:", e);
    }
  }, immediate ? 400 : 8000);
}

async function syncDesktopCloudNow(silent = false) {
  const code = getCloudSyncCode();
  if (!code) return;
  try {
    const res = await fetch(`${CLOUD_SYNC_API}/pull?code=${encodeURIComponent(code)}`, { cache: "no-store" });
    if (res.ok) {
      const data = await res.json();
      mergeRemoteCloudData(data);
    }
    await fetch(`${CLOUD_SYNC_API}/push`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(buildCloudSyncPayload(code)),
    });
    if (!silent) showToast(`Cloud Synced (${code}) across devices!`);
  } catch (e) {
    if (!silent) showToast("Cloud Sync offline right now.");
  }
}

function safeLoadStorage(key, fallback = []) {
  try {
    const parsed = JSON.parse(localStorage.getItem(key) || "null");
    if (Array.isArray(fallback)) return Array.isArray(parsed) ? parsed : fallback;
    return parsed && typeof parsed === "object" ? parsed : fallback;
  } catch {
    return fallback;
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
  return `${cleaned || "CineNova_Video"}_${quality || "HD"}.mp4`;
}

function isEpisodicItem(item) {
  const t = String(item?.mediaType || "").toUpperCase();
  return t === "TV_SERIES" || t === "SERIES" || t === "ANIME" || t === "DRAMA";
}

function progressKey(item) {
  return `${item.source || "mb"}:${item.id}`;
}

function formatRemaining(posSec, durSec) {
  if (!isFinite(durSec) || durSec <= 0) return "";
  const rem = Math.max(0, Math.floor(durSec - posSec));
  if (rem < 90) return "Almost done";
  const h = Math.floor(rem / 3600);
  const m = Math.floor((rem % 3600) / 60);
  if (h > 0) return `${h}h ${m}m left`;
  return `${m}m left`;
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

async function hashPin(pin) {
  const text = ADULT_SALT + String(pin || "");
  if (window.crypto?.subtle) {
    const data = new TextEncoder().encode(text);
    const buf = await window.crypto.subtle.digest("SHA-256", data);
    return Array.from(new Uint8Array(buf)).map((b) => b.toString(16).padStart(2, "0")).join("");
  }
  let h = 2166136261;
  for (let i = 0; i < text.length; i++) {
    h ^= text.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return (h >>> 0).toString(16);
}

function isPinEnabled() {
  try {
    return Boolean(localStorage.getItem(ADULT_PIN_KEY));
  } catch {
    return false;
  }
}

function compareVersions(a, b) {
  const pa = String(a || "").replace(/^v/i, "").split(".").map((n) => parseInt(n, 10) || 0);
  const pb = String(b || "").replace(/^v/i, "").split(".").map((n) => parseInt(n, 10) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) - (pb[i] || 0);
  }
  return 0;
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
  lastProgressSaveAt: 0,
  hasShownTgWelcome: false,
  hotPatchFlags: {
    enableTrailerButton: true,
    enableSceneGallery: true,
    enableEpisodeBadges: true,
  },
  selectedOttPlatform: "",
  selectedOttMonth: "",
  ottMonths: [],
  adultUnlockedThisSession: false,
  pinModalMode: "unlock", // "unlock" | "manage"
  pendingAdultSwitch: false,
  watchlist: safeLoadStorage("cn_watchlist", []),
  history: safeLoadStorage("cn_history", []),
  progressMap: safeLoadStorage("cn_progress", {}),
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

/* ---------- Init & Startup Popups ---------- */
async function init() {
  try {
    state.proxyPort = await invoke("get_proxy_port");
  } catch (e) {
    console.warn("Proxy init failed:", e);
  }
  // Sync live hot-patch config (MovieBox hosts, H5 headers & feature flags) without reinstalling PC app
  try {
    const hp = await invoke("sync_hot_patch_config");
    if (hp) {
      state.hotPatchFlags = {
        enableTrailerButton: hp.enableTrailerButton !== false,
        enableSceneGallery: hp.enableSceneGallery !== false,
        enableEpisodeBadges: hp.enableEpisodeBadges !== false,
      };
    }
  } catch (e) {
    console.warn("Hot-patch sync skipped:", e);
  }

  bindEvents();
  initOttCalendarBar();
  updatePinStatusUI();
  updateCloudSyncUI();
  renderContinueWatchingDock();
  if (getCloudSyncCode()) {
    syncDesktopCloudNow(true);
  }
  await loadHome();

  setTimeout(() => {
    const sp = el("splash");
    if (sp) {
      sp.classList.add("fade-out");
      setTimeout(() => sp.remove(), 450);
    }
    showTelegramWelcomeOnce();
    checkForUpdates(true);
  }, 850);
}

function showTelegramWelcomeOnce() {
  if (state.hasShownTgWelcome) return;
  state.hasShownTgWelcome = true;
  const popup = el("tgPopup");
  const fill = el("tgPopupTimer");
  if (!popup) return;
  popup.classList.remove("hidden");
  if (fill) {
    fill.style.transition = "none";
    fill.style.transform = "scaleX(1)";
    requestAnimationFrame(() => {
      fill.style.transition = "transform 3s linear";
      fill.style.transform = "scaleX(0)";
    });
  }
  clearTimeout(showTelegramWelcomeOnce._t);
  showTelegramWelcomeOnce._t = setTimeout(closeTelegramWelcome, 3000);
}

function closeTelegramWelcome() {
  clearTimeout(showTelegramWelcomeOnce._t);
  el("tgPopup")?.classList.add("hidden");
}

async function checkForUpdates(silent = false) {
  try {
    const resp = await fetch(RELEASES_API, { headers: { Accept: "application/vnd.github+json" } });
    if (!resp.ok) {
      if (!silent) showToast("Could not check updates right now.");
      return;
    }
    const rel = await resp.json();
    const remoteTag = String(rel.tag_name || "").trim();
    const assetMatch = IS_MACOS_CLIENT
      ? (rel.assets || []).find((a) => /\.dmg$/i.test(a.name))
      : (rel.assets || []).find((a) => /cinenova-windows-setup\.msi$/i.test(a.name) || /\.msi$/i.test(a.name));
    // Avoid infinite reinstall loop when CI copies an unchanged older MSI/DMG onto a newer Android release tag:
    // require the asset to be newer/different than the last installed asset signature AND tag > CURRENT_VERSION.
    const assetSig = assetMatch ? `${assetMatch.name}:${assetMatch.size}:${assetMatch.updated_at || ""}` : "";
    const lastSeenAssetSig = localStorage.getItem("cn_desktop_installed_asset_sig") || "";
    const bodyText = String(rel.body || "");
    const desktopExplicitVer = (bodyText.match(/(?:desktopVersion|winVersion|macVersion)\s*=\s*([0-9.]+)/i) || [])[1] || "";
    const effectiveDesktopVer = desktopExplicitVer || (remoteTag.includes("-pc") || remoteTag.includes("desktop") ? remoteTag : "");
    const isGenuineDesktopUpdate = Boolean(
      assetMatch?.browser_download_url &&
      effectiveDesktopVer &&
      compareVersions(effectiveDesktopVer, CURRENT_VERSION) > 0 &&
      assetSig !== lastSeenAssetSig
    );
    if (isGenuineDesktopUpdate) {
      pendingUpdateUrl = assetMatch.browser_download_url;
      el("updateVerPill").textContent = `v${CURRENT_VERSION} → v${effectiveDesktopVer.replace(/^v/i, "")}`;
      el("updateDesc").textContent = IS_MACOS_CLIENT
        ? "A newer CineNova macOS (.dmg) update is ready."
        : "A newer CineNova Windows (.msi) update is ready.";
      el("updatePopup").classList.remove("hidden");
    } else if (!silent) {
      showToast(`You are on the latest version (v${CURRENT_VERSION}).`);
    }
  } catch {
    if (!silent) showToast("Update check failed. Check your connection.");
  }
}

/* ---------- Events ---------- */
function bindEvents() {
  window.addEventListener("scroll", () => {
    el("topbar").classList.toggle("scrolled", window.scrollY > 24);
  });

  el("brandBtn").addEventListener("click", () => switchTab("home"));

  document.querySelectorAll(".nav-tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.dataset.tab;
      if (target === "adult18" && isPinEnabled() && !state.adultUnlockedThisSession) {
        state.pendingAdultSwitch = true;
        openPinDialog("unlock");
        return;
      }
      switchTab(target);
    });
  });

  document.querySelectorAll(".server-pill").forEach((btn) => {
    btn.addEventListener("click", async () => {
      document.querySelectorAll(".server-pill").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      state.source = btn.dataset.source;
      if (state.activeTab === "home") await loadHome(true);
      else if (state.activeTab === "search") await performSearch(el("searchInput").value);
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

  // Modals
  el("detailBackdrop").addEventListener("click", closeDetail);
  el("closeDetailBtn").addEventListener("click", closeDetail);
  el("cwBackdrop").addEventListener("click", () => el("cwModal").classList.add("hidden"));
  el("cwCloseBtn").addEventListener("click", () => el("cwModal").classList.add("hidden"));

  el("settingsBtn").addEventListener("click", () => {
    updatePinStatusUI();
    updateCloudSyncUI();
    el("settingsModal").classList.remove("hidden");
  });
  el("cloudSyncCodePill")?.addEventListener("click", () => {
    const code = getCloudSyncCode();
    if (code && navigator.clipboard) {
      navigator.clipboard.writeText(code).then(() => showToast(`Copied Sync Code: ${code}`)).catch(() => {});
    }
  });
  el("createSyncCodeBtn")?.addEventListener("click", async () => {
    try {
      showToast("Creating Cloud Sync Code...");
      const res = await fetch(`${CLOUD_SYNC_API}/create`, { method: "POST" });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const json = await res.json();
      if (!json.code) throw new Error("Empty code");
      setCloudSyncCode(json.code);
      await syncDesktopCloudNow(true);
      showToast(`Cloud Sync Code created: ${json.code} (enter on Phone/TV!)`, 5000);
    } catch {
      showToast("Could not create Sync Code right now.");
    }
  });
  el("linkSyncCodeBtn")?.addEventListener("click", async () => {
    const raw = el("linkSyncInput")?.value || "";
    const code = normalizeSyncCode(raw);
    if (!isValidSyncCode(code)) return showToast("Invalid code format (example: CN-A7K9-M2)");
    try {
      showToast(`Linking ${code}...`);
      const res = await fetch(`${CLOUD_SYNC_API}/pull?code=${encodeURIComponent(code)}`, { cache: "no-store" });
      if (!res.ok) return showToast("Sync Code not found. Check spelling.");
      const data = await res.json();
      setCloudSyncCode(code);
      mergeRemoteCloudData(data);
      scheduleDesktopCloudPush(true);
      showToast(`Linked ${code}! Watch progress & My List synced.`, 4500);
    } catch {
      showToast("Could not reach Cloud Sync server.");
    }
  });
  el("syncCloudNowBtn")?.addEventListener("click", () => syncDesktopCloudNow(false));
  el("unlinkSyncBtn")?.addEventListener("click", () => {
    setCloudSyncCode("");
    showToast("Cloud Sync unlinked (local history kept).");
  });
  el("settingsBackdrop").addEventListener("click", () => el("settingsModal").classList.add("hidden"));
  el("settingsCloseBtn").addEventListener("click", () => el("settingsModal").classList.add("hidden"));
  el("managePinBtn").addEventListener("click", () => {
    el("settingsModal").classList.add("hidden");
    openPinDialog("manage");
  });
  el("checkUpdateBtn").addEventListener("click", () => checkForUpdates(false));
  el("clearHistoryBtn").addEventListener("click", () => {
    state.progressMap = {};
    state.history = [];
    safeSaveStorage("cn_progress", {});
    safeSaveStorage("cn_history", []);
    renderContinueWatchingDock();
    if (state.activeTab === "mylist") renderMyList();
    showToast("Continue Watching cleared.");
  });

  // PIN Dialog
  el("pinBackdrop").addEventListener("click", closePinDialog);
  el("pinCancelBtn").addEventListener("click", closePinDialog);
  el("pinPrimaryBtn").addEventListener("click", submitPinDialog);
  el("pinInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") submitPinDialog();
  });
  el("pinRemoveBtn").addEventListener("click", () => {
    try { localStorage.removeItem(ADULT_PIN_KEY); } catch {}
    state.adultUnlockedThisSession = false;
    updatePinStatusUI();
    closePinDialog();
    showToast("18+ PIN lock removed.");
  });

  // Telegram & Update Popups
  el("tgPopupLaterBtn").addEventListener("click", closeTelegramWelcome);
  el("tgPopupJoinBtn").addEventListener("click", closeTelegramWelcome);
  el("tgPopup").addEventListener("click", (e) => {
    if (e.target === el("tgPopup")) closeTelegramWelcome();
  });
  el("updateLaterBtn").addEventListener("click", () => el("updatePopup").classList.add("hidden"));
  el("updateDownloadBtn").addEventListener("click", async () => {
    const btn = el("updateDownloadBtn");
    const targetUrl = pendingUpdateUrl || DEFAULT_INSTALLER_URL;
    if (btn) {
      btn.disabled = true;
      btn.textContent = "Downloading Update…";
    }
    showToast("Downloading CineNova Desktop installer…", 4500);
    try {
      const savedPath = await invoke("install_desktop_update", { url: targetUrl });
      showToast(`Installer launched! (${savedPath})`, 5000);
      el("updatePopup").classList.add("hidden");
    } catch (err) {
      console.warn("Direct installer failed, opening in browser:", err);
      showToast("Opening download in your browser…", 3500);
      try {
        await invoke("open_external_url", { url: DEFAULT_INSTALLER_URL });
      } catch {
        window.open(DEFAULT_INSTALLER_URL, "_blank");
      }
      el("updatePopup").classList.add("hidden");
    } finally {
      if (btn) {
        btn.disabled = false;
        btn.textContent = "Download & Install Update";
      }
    }
  });
  // Ensure external links (e.g. Telegram) always open in the user's system browser inside Tauri WebView2
  document.querySelectorAll('a[target="_blank"]').forEach((link) => {
    link.addEventListener("click", (e) => {
      const href = link.getAttribute("href");
      if (href && href.startsWith("http")) {
        e.preventDefault();
        invoke("open_external_url", { url: href }).catch(() => window.open(href, "_blank"));
      }
    });
  });
  el("updatePopup").addEventListener("click", (e) => {
    if (e.target === el("updatePopup")) el("updatePopup").classList.add("hidden");
  });

  // Detail Actions
  el("detailPlayBtn").addEventListener("click", () => {
    if (!state.detailItem) return;
    const item = state.detailItem;
    const saved = state.progressMap[progressKey(item)];
    const seasons = state.detailData?.seasons || [];
    const episodic = seasons.length > 0 || isEpisodicItem(item);
    const firstSe = saved?.season ?? (seasons[0]?.seasonNumber || (episodic ? 1 : 0));
    const firstEp = saved?.episode ?? (seasons[0]?.episodes?.[0]?.episode || (episodic ? 1 : 0));
    closeDetail();
    openPlayer(item, firstSe, firstEp, saved?.positionSec || 0);
  });

  el("detailListBtn").addEventListener("click", () => {
    if (!state.detailItem) return;
    toggleWatchlist(state.detailItem);
    updateDetailListBtn();
  });

  el("detailDownloadBtn").addEventListener("click", async () => {
    if (!state.detailItem) return;
    const item = state.detailItem;
    if (item.source === "youtube") return showToast("YouTube streams cannot be downloaded directly.");
    const seasons = state.detailData?.seasons || [];
    const episodic = seasons.length > 0 || isEpisodicItem(item);
    const dlSe = seasons[0]?.seasonNumber || (episodic ? 1 : 0);
    const dlEp = seasons[0]?.episodes?.[0]?.episode || (episodic ? 1 : 0);
    showToast("Preparing download stream...");
    try {
      const res = await invoke("get_streams", { item, se: dlSe, ep: dlEp });
      const streams = res.streams || [];
      const best = streams.find((s) => String(s.format || "").toUpperCase() !== "HLS" && !String(s.url || "").includes(".m3u8")) || streams[0];
      if (!best) return showToast("No downloadable stream found.");
      if (String(best.format || "").toUpperCase() === "HLS" || String(best.url || "").includes(".m3u8")) {
        return showToast("This server only offers live HLS; try Box server for MP4 download.");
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
    if (!el("playerOverlay").classList.contains("hidden")) handlePlayerKey(e);
    else if (e.key === "Escape") {
      closeDetail();
      el("cwModal").classList.add("hidden");
      el("settingsModal").classList.add("hidden");
      closePinDialog();
      closeTelegramWelcome();
    }
  });
}

/* ---------- 18+ PIN Lock ---------- */
function updatePinStatusUI() {
  const enabled = isPinEnabled();
  el("pinStatusSub").textContent = enabled
    ? "Protected · 4-digit PIN required for 18+ tab"
    : "Off · Anyone can open 18+ tab";
  el("managePinBtn").textContent = enabled ? "Change PIN" : "Set PIN";
}

function openPinDialog(mode) {
  state.pinModalMode = mode;
  const enabled = isPinEnabled();
  el("pinInput").value = "";
  el("pinError").classList.add("hidden");
  if (mode === "unlock") {
    el("pinDialogTitle").textContent = "Enter 18+ PIN";
    el("pinDialogDesc").textContent = "Enter your 4-digit PIN to access the 18+ category.";
    el("pinPrimaryBtn").textContent = "Unlock";
    el("pinRemoveBtn").classList.add("hidden");
  } else {
    el("pinDialogTitle").textContent = enabled ? "Change 18+ PIN" : "Set 18+ PIN";
    el("pinDialogDesc").textContent = "Choose a 4-digit PIN to lock the 18+ tab in CineNova.";
    el("pinPrimaryBtn").textContent = "Save PIN";
    el("pinRemoveBtn").classList.toggle("hidden", !enabled);
  }
  el("pinModal").classList.remove("hidden");
  setTimeout(() => el("pinInput").focus(), 60);
}

function closePinDialog() {
  state.pendingAdultSwitch = false;
  el("pinModal").classList.add("hidden");
}

async function submitPinDialog() {
  const pin = el("pinInput").value.trim();
  const errEl = el("pinError");
  if (!/^\d{4}$/.test(pin)) {
    errEl.textContent = "Please enter exactly 4 digits.";
    errEl.classList.remove("hidden");
    return;
  }
  const hashed = await hashPin(pin);
  if (state.pinModalMode === "unlock") {
    const stored = localStorage.getItem(ADULT_PIN_KEY);
    if (hashed !== stored) {
      errEl.textContent = "Incorrect PIN. Try again.";
      errEl.classList.remove("hidden");
      el("pinInput").value = "";
      return;
    }
    state.adultUnlockedThisSession = true;
    const goAdult = state.pendingAdultSwitch;
    closePinDialog();
    if (goAdult) switchTab("adult18");
  } else {
    try { localStorage.setItem(ADULT_PIN_KEY, hashed); } catch {}
    state.adultUnlockedThisSession = true;
    updatePinStatusUI();
    closePinDialog();
    showToast("18+ PIN saved.");
  }
}

/* ---------- Navigation ---------- */
async function switchTab(tab) {
  state.activeTab = tab;
  document.querySelectorAll(".nav-tab").forEach((b) => {
    b.classList.toggle("active", b.dataset.tab === tab);
  });
  document.querySelectorAll(".view").forEach((v) => v.classList.remove("active"));

  if (tab === "home") {
    el("homeView").classList.add("active");
    renderContinueWatchingDock();
    await loadHome();
  } else if (tab === "bangla") {
    el("catalogView").classList.add("active");
    state.catalogCategory = "bangla";
    state.catalogPage = 1;
    el("catalogTitle").textContent = "All Bangla Content";
    el("catalogSub").textContent = "Bangla Movies, Kolkata Cinema, Web Series, Hoichoi, Chorki & Natok";
    el("catalogSub").classList.remove("hidden");
    el("genreBar").classList.add("hidden");
    await loadBanglaCatalog();
  } else if (tab === "movie" || tab === "series" || tab === "anime" || tab === "drama") {
    el("catalogView").classList.add("active");
    state.catalogCategory = tab;
    state.catalogGenre = "";
    state.catalogPage = 1;
    el("catalogTitle").textContent =
      tab === "movie" ? "Movies" : tab === "series" ? "TV Series" : tab === "anime" ? "Anime" : "Dramas";
    el("catalogSub").classList.add("hidden");
    el("genreBar").classList.remove("hidden");
    renderGenreBar();
    await loadCatalog(false);
  } else if (tab === "adult18") {
    el("catalogView").classList.add("active");
    state.catalogCategory = "adult18";
    state.catalogPage = 1;
    el("catalogTitle").textContent = "18+ Mature";
    el("catalogSub").textContent = "Adults-only collection · Optional PIN protection available in Settings";
    el("catalogSub").classList.remove("hidden");
    el("genreBar").classList.add("hidden");
    await loadAdultCatalog();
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

async function loadBanglaCatalog() {
  const grid = el("catalogGrid");
  grid.innerHTML = `<p style="color:#9EB0CE;padding:12px 0;">Loading all Bangla content...</p>`;
  el("loadMoreBtn").classList.add("hidden");
  try {
    const [r1, r2, r3] = await Promise.all([
      invoke("search_media", { query: "Bangla", source: "all", page: 1 }),
      invoke("search_media", { query: "Bengali", source: "all", page: 1 }),
      invoke("get_platform_monthly", { platform: "Hoichoi", month: null, page: 1 }).catch(() => ({ items: [] })),
    ]);
    const seen = new Set();
    const merged = [...(r1 || []), ...(r2 || []), ...(r3?.items || [])].filter((it) => {
      const k = progressKey(it);
      if (seen.has(k)) return false;
      seen.add(k);
      return true;
    });
    grid.innerHTML = "";
    if (!merged.length) {
      grid.innerHTML = `<p style="color:#9EB0CE;padding:12px 0;">No Bangla titles found right now. Try Search.</p>`;
      return;
    }
    merged.forEach((it) => grid.appendChild(createPosterCard(it)));
  } catch (err) {
    grid.innerHTML = `<p style="color:#F87171;">Failed loading Bangla catalog: ${escapeHtml(err)}</p>`;
  }
}

async function loadAdultCatalog() {
  const grid = el("catalogGrid");
  grid.innerHTML = `<p style="color:#9EB0CE;padding:12px 0;">Loading 18+ collection...</p>`;
  el("loadMoreBtn").classList.add("hidden");
  try {
    const [r1, r2] = await Promise.all([
      invoke("search_media", { query: "18+", source: "all", page: 1 }),
      invoke("search_media", { query: "adult web series", source: "all", page: 1 }),
    ]);
    const seen = new Set();
    const merged = [...(r1 || []), ...(r2 || [])].filter((it) => {
      const k = progressKey(it);
      if (seen.has(k)) return false;
      seen.add(k);
      return true;
    });
    grid.innerHTML = "";
    if (!merged.length) {
      grid.innerHTML = `<p style="color:#9EB0CE;padding:12px 0;">No mature titles found right now. Try Search.</p>`;
      return;
    }
    merged.forEach((it) => grid.appendChild(createPosterCard(it)));
  } catch (err) {
    grid.innerHTML = `<p style="color:#F87171;">Failed loading 18+: ${escapeHtml(err)}</p>`;
  }
}

/* ---------- Home & Split Glass Hero ---------- */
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
    el("homeShelves").innerHTML = `<p style="padding:24px;color:#9EB0CE;">Failed loading catalog: ${escapeHtml(err)}</p>`;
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
  const poster = item.posterUrl || item.backdropUrl;
  const saved = state.watchlist.some((w) => w.id === item.id && w.source === item.source);
  heroEl.innerHTML = `
    <img class="hero-bg" src="${escapeHtml(bg)}" alt="" />
    <div class="hero-scrim"></div>
    <div class="hero-split">
      <div class="hero-poster-frame">
        <img src="${escapeHtml(poster)}" alt="${escapeHtml(item.title)}" />
      </div>
      <div class="hero-info">
        <div class="hero-badges">
          <span class="badge badge-sapphire">FEATURED</span>
          ${item.rating ? `<span class="badge badge-gold">&#9733; ${escapeHtml(item.rating)}</span>` : ""}
          ${item.year ? `<span class="badge">${escapeHtml(item.year)}</span>` : ""}
          <span class="badge">${escapeHtml(item.qualityBadge || "HD")}</span>
        </div>
        <h1 class="hero-title">${escapeHtml(item.title)}</h1>
        <p class="hero-desc">${escapeHtml(item.description || genresText(item) || "Stream sharp 4K/HD movies & series on CineNova Desktop.")}</p>
        <div class="hero-actions">
          <button class="btn-primary" id="heroPlayBtn" type="button">
            <svg viewBox="0 0 24 24" fill="currentColor" width="18" height="18"><path d="M8 5v14l11-7z"/></svg>
            Watch
          </button>
          <button class="btn-glass ${saved ? "active" : ""}" id="heroListBtn" type="button">${saved ? "✓ Saved" : "+ My List"}</button>
          <button class="btn-glass" id="heroInfoBtn" type="button">Info</button>
        </div>
      </div>
    </div>
    <div class="hero-dots">
      ${state.heroItems.map((_, idx) => `<button class="hero-dot ${idx === state.heroIndex ? "active" : ""}" data-idx="${idx}" type="button"></button>`).join("")}
    </div>
  `;

  el("heroPlayBtn").addEventListener("click", () => {
    const ep = isEpisodicItem(item);
    openPlayer(item, ep ? 1 : 0, ep ? 1 : 0);
  });
  el("heroListBtn").addEventListener("click", () => {
    toggleWatchlist(item);
    renderHero();
  });
  el("heroInfoBtn").addEventListener("click", () => openDetail(item));
  heroEl.querySelectorAll(".hero-dot").forEach((dot) => {
    dot.addEventListener("click", () => {
      state.heroIndex = Number(dot.dataset.idx);
      renderHero();
    });
  });
}

/* ---------- Continue Watching Glass Dock ---------- */
function getContinueWatchingItems() {
  return Object.values(state.progressMap || {})
    .filter((entry) => entry && entry.item && entry.positionSec >= 10 && (!entry.durationSec || entry.positionSec < entry.durationSec * 0.96))
    .sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
}

function renderContinueWatchingDock() {
  const dock = el("cwDock");
  if (!dock) return;
  const items = getContinueWatchingItems();
  if (!items.length) {
    dock.classList.add("hidden");
    dock.innerHTML = "";
    return;
  }
  const top = items[0];
  const pct = top.durationSec > 0 ? Math.min(100, Math.round((top.positionSec / top.durationSec) * 100)) : 20;
  const rem = formatRemaining(top.positionSec, top.durationSec);
  const subLabel = top.episode > 0 ? `S${Math.max(1, top.season)} E${top.episode} • ${rem || "Resume"}` : rem || "Resume watching";

  dock.classList.remove("hidden");
  dock.innerHTML = `
    <div class="cw-dock-inner">
      <img class="cw-thumb" src="${escapeHtml(top.item.backdropUrl || top.item.posterUrl)}" alt="" />
      <div class="cw-meta">
        <div class="cw-eyebrow">Continue Watching</div>
        <div class="cw-title">${escapeHtml(top.item.title)}</div>
        <div class="cw-bar"><div class="cw-bar-fill" style="width:${pct}%"></div></div>
      </div>
      <span class="cw-time-left">${escapeHtml(subLabel)}</span>
      <button class="btn-primary btn-sm" id="cwResumeBtn" type="button">Resume</button>
      ${items.length > 1 ? `<button class="cw-all-btn" id="cwAllBtn" type="button">All (${items.length}) &rsaquo;</button>` : ""}
    </div>
  `;

  el("cwResumeBtn").addEventListener("click", () => openPlayer(top.item, top.season || 0, top.episode || 0, top.positionSec || 0));
  el("cwAllBtn")?.addEventListener("click", () => openContinueWatchingModal(items));
}

function openContinueWatchingModal(items) {
  const list = el("cwModalList");
  list.innerHTML = "";
  items.forEach((entry) => {
    const pct = entry.durationSec > 0 ? Math.min(100, Math.round((entry.positionSec / entry.durationSec) * 100)) : 20;
    const rem = formatRemaining(entry.positionSec, entry.durationSec);
    const row = document.createElement("div");
    row.className = "cw-list-item";
    row.innerHTML = `
      <img class="cw-thumb" src="${escapeHtml(entry.item.backdropUrl || entry.item.posterUrl)}" alt="" />
      <div class="cw-meta">
        <div class="cw-title">${escapeHtml(entry.item.title)}</div>
        <div class="cw-bar"><div class="cw-bar-fill" style="width:${pct}%"></div></div>
      </div>
      <span class="cw-time-left">${escapeHtml(entry.episode > 0 ? `S${Math.max(1, entry.season)} E${entry.episode} • ${rem}` : rem || "Resume")}</span>
    `;
    row.addEventListener("click", () => {
      el("cwModal").classList.add("hidden");
      openPlayer(entry.item, entry.season || 0, entry.episode || 0, entry.positionSec || 0);
    });
    list.appendChild(row);
  });
  el("cwModal").classList.remove("hidden");
}

function savePlaybackProgress(item, se, ep, posSec, durSec) {
  if (!item || !isFinite(posSec) || posSec < 5) return;
  const k = progressKey(item);
  state.progressMap[k] = {
    item,
    season: se || 0,
    episode: ep || 0,
    positionSec: posSec,
    durationSec: isFinite(durSec) ? durSec : 0,
    updatedAt: Date.now(),
  };
  const keys = Object.keys(state.progressMap);
  if (keys.length > 35) {
    keys
      .sort((a, b) => (state.progressMap[a].updatedAt || 0) - (state.progressMap[b].updatedAt || 0))
      .slice(0, keys.length - 35)
      .forEach((old) => delete state.progressMap[old]);
  }
  safeSaveStorage("cn_progress", state.progressMap);
  scheduleDesktopCloudPush(false);
}

/* ---------- Shelves & Cards ---------- */
function createShelfNode(title, items) {
  const wrap = document.createElement("div");
  const isYt = items[0]?.source === "youtube";
  wrap.innerHTML = `
    <div class="shelf-header">
      <h2 class="shelf-title">${escapeHtml(title)}</h2>
      <div class="shelf-controls">
        <button class="shelf-arrow prev" title="Scroll Left" type="button">&lsaquo;</button>
        <button class="shelf-arrow next" title="Scroll Right" type="button">&rsaquo;</button>
      </div>
    </div>
    <div class="shelf-row"></div>
  `;
  const row = wrap.querySelector(".shelf-row");
  items.forEach((it) => row.appendChild(createPosterCard(it, isYt)));
  wrap.querySelector(".prev").addEventListener("click", () => row.scrollBy({ left: -560, behavior: "smooth" }));
  wrap.querySelector(".next").addEventListener("click", () => row.scrollBy({ left: 560, behavior: "smooth" }));
  return wrap;
}

function formatPosterQualityBadge(item) {
  const raw = String(item.qualityBadge || "").trim();
  const up = raw.toUpperCase();
  const titleUp = String(item.title || "").toUpperCase();
  const isDs4k = up.includes("DS4K") || titleUp.includes("DS4K");
  if (isDs4k) return "1080p";
  if ((up.includes("4K") || up.includes("UHD")) && String(item.source || "").toLowerCase() === "moviebox" && !up.includes("2160")) {
    return "HD";
  }
  return raw || "HD";
}

function createPosterCard(item, landscape = false) {
  const card = document.createElement("div");
  card.className = `poster-card${landscape || item.source === "youtube" ? " landscape" : ""}`;
  const hueStyle = /^#[0-9a-fA-F]{6}$/.test(item.accentColorHex || "") ? ` style="background:${item.accentColorHex}"` : "";
  const showEpBadge = state.hotPatchFlags?.enableEpisodeBadges !== false && item.updateBadge;
  const qualityLabel = formatPosterQualityBadge(item);
  card.innerHTML = `
    <div class="poster-img-wrap"${hueStyle}>
      <img class="poster-img" loading="lazy" src="${escapeHtml(item.posterUrl)}" alt="${escapeHtml(item.title)}" />
      <span class="poster-badge-top">${escapeHtml(qualityLabel)}</span>
      ${showEpBadge ? `<span class="poster-ep-badge">${escapeHtml(item.updateBadge)}</span>` : ""}
      ${item.rating ? `<span class="poster-rating-pill">&#9733; ${escapeHtml(item.rating)}</span>` : ""}
    </div>
    <div class="poster-title" title="${escapeHtml(item.title)}">${escapeHtml(item.title)}</div>
    <div class="poster-sub">${escapeHtml([item.year, item.languageBadge || genresText(item)].filter(Boolean).join(" • ") || item.source)}</div>
  `;
  card.addEventListener("click", () => {
    if (item.source === "youtube") openPlayer(item, 0, 0);
    else openDetail(item);
  });
  return card;
}

const OTT_CALENDAR_PLATFORMS = [
  { key: "Netflix", label: "Netflix" },
  { key: "PrimeVideo", label: "Prime Video" },
  { key: "Disney", label: "Disney+" },
  { key: "JioHotstar", label: "JioHotstar" },
  { key: "Hoichoi", label: "Hoichoi" },
  { key: "Chorki", label: "Chorki" },
  { key: "AppleTV", label: "Apple TV+" },
  { key: "Zee5", label: "ZEE5" },
  { key: "SonyLIV", label: "SonyLIV" },
  { key: "Crunchyroll", label: "Crunchyroll" },
  { key: "Hulu", label: "Hulu" },
  { key: "Viu", label: "Viu" },
];

function formatYmLabel(ym) {
  const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
  const yr = String(ym || "").slice(0, 4);
  const mo = parseInt(String(ym || "").slice(4, 6), 10) - 1;
  return mo >= 0 && mo < 12 ? `${months[mo]} ${yr}` : ym;
}

function initOttCalendarBar() {
  const wrap = el("ottPlatformPills");
  if (!wrap) return;
  wrap.innerHTML = OTT_CALENDAR_PLATFORMS.map(
    (p) => `<button class="ott-pill${state.selectedOttPlatform === p.key ? " active" : ""}" data-plat="${p.key}" type="button">${escapeHtml(p.label)}</button>`
  ).join("");
  wrap.querySelectorAll(".ott-pill").forEach((btn) => {
    btn.addEventListener("click", () => {
      const plat = btn.dataset.plat;
      if (state.selectedOttPlatform === plat) {
        state.selectedOttPlatform = "";
        state.selectedOttMonth = "";
        el("ottMonthPills")?.classList.add("hidden");
        el("ottCalendarRow")?.classList.add("hidden");
        initOttCalendarBar();
        return;
      }
      state.selectedOttPlatform = plat;
      state.selectedOttMonth = "";
      initOttCalendarBar();
      loadOttMonthlyReleases(plat, "");
    });
  });
}

async function loadOttMonthlyReleases(platform, month) {
  const row = el("ottCalendarRow");
  const monthWrap = el("ottMonthPills");
  if (!row || !monthWrap) return;
  row.classList.remove("hidden");
  row.innerHTML = `<p style="color:#9EB0CE;padding:12px 0;">Loading ${escapeHtml(platform)} monthly releases...</p>`;
  try {
    const res = await invoke("get_platform_monthly", { platform, month: month || null, page: 1 });
    if (state.selectedOttPlatform !== platform) return;
    state.selectedOttMonth = res.activeMonth || month || "";
    state.ottMonths = res.availableMonths || [];
    if (state.ottMonths.length) {
      monthWrap.classList.remove("hidden");
      monthWrap.innerHTML = state.ottMonths
        .map((ym) => `<button class="ott-pill ott-month-pill${ym === state.selectedOttMonth ? " active" : ""}" data-ym="${ym}" type="button">${escapeHtml(formatYmLabel(ym))}</button>`)
        .join("");
      monthWrap.querySelectorAll(".ott-month-pill").forEach((b) => {
        b.addEventListener("click", () => loadOttMonthlyReleases(platform, b.dataset.ym));
      });
    } else {
      monthWrap.classList.add("hidden");
    }
    row.innerHTML = "";
    const items = res.items || [];
    if (!items.length) {
      row.innerHTML = `<p style="color:#9EB0CE;padding:12px 0;">No releases found for this month.</p>`;
      return;
    }
    items.forEach((it) => row.appendChild(createPosterCard(it)));
  } catch (err) {
    row.innerHTML = `<p style="color:#F87171;">Failed loading monthly catalog: ${escapeHtml(err)}</p>`;
  }
}

function renderGenreBar() {
  const bar = el("genreBar");
  bar.innerHTML = GENRES.map(
    (g) => `<button class="genre-chip ${(g === "All" && !state.catalogGenre) || g === state.catalogGenre ? "active" : ""}" data-g="${g === "All" ? "" : g}" type="button">${g}</button>`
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
  container.innerHTML = `<p style="padding:12px 0;color:#9EB0CE;">Loading Bangla Natok &amp; Songs...</p>`;
  try {
    const feed = state.homeCache["all"] || (await invoke("get_home", { source: "all" }));
    state.homeCache["all"] = feed;
    container.innerHTML = "";
    const matched = (feed.sections || []).filter((s) => /natok|song|drama|music/i.test(s.title) && s.items?.length);
    if (!matched.length) {
      container.innerHTML = `<p style="padding:12px 0;color:#9EB0CE;">No Natok or Music items available right now.</p>`;
      return;
    }
    matched.forEach((s) => container.appendChild(createShelfNode(s.title, s.items)));
  } catch (err) {
    container.innerHTML = `<p style="padding:12px 0;color:#F87171;">Failed loading Natok &amp; Music: ${escapeHtml(err)}</p>`;
  }
}

async function performSearch(query) {
  switchTab("search");
  el("searchTitle").textContent = `Results for "${query.trim()}"`;
  const grid = el("searchGrid");
  grid.innerHTML = `<p style="color:#9EB0CE;">Searching servers...</p>`;
  try {
    const items = await invoke("search_media", { query: query.trim(), source: state.source, page: 1 });
    grid.innerHTML = "";
    if (!items.length) {
      grid.innerHTML = `<p style="color:#9EB0CE;">No matches found. Try another keyword or switch server.</p>`;
      return;
    }
    items.forEach((it) => grid.appendChild(createPosterCard(it)));
  } catch (err) {
    grid.innerHTML = `<p style="color:#F87171;">Search error: ${escapeHtml(err)}</p>`;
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
  scheduleDesktopCloudPush(true);
}

function addToHistory(item) {
  state.history = state.history.filter((h) => !(h.id === item.id && h.source === item.source));
  state.history.unshift(item);
  safeSaveStorage("cn_history", state.history.slice(0, 40));
}

function renderMyList() {
  const wl = el("watchlistGrid");
  const hg = el("historyGrid");
  wl.innerHTML = state.watchlist.length ? "" : `<p style="color:#9EB0CE;">Your watchlist is empty.</p>`;
  state.watchlist.forEach((it) => wl.appendChild(createPosterCard(it)));
  hg.innerHTML = state.history.length ? "" : `<p style="color:#9EB0CE;">No watch history yet.</p>`;
  state.history.forEach((it) => hg.appendChild(createPosterCard(it)));
}

/* ---------- Detail Modal ---------- */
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
  el("detailBadges").innerHTML = `<span class="badge badge-sapphire">${escapeHtml(formatPosterQualityBadge(item))}</span><span class="badge">${escapeHtml(item.source)}</span>`;
  el("detailTrailerBtn")?.classList.add("hidden");
  el("stillsSection")?.classList.add("hidden");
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
    const trailerBtn = el("detailTrailerBtn");
    if (trailerBtn && detail.trailerUrl && state.hotPatchFlags?.enableTrailerButton !== false) {
      trailerBtn.classList.remove("hidden");
      trailerBtn.onclick = () => {
        const it = state.detailItem || item;
        closeDetail();
        openTrailerPlayer(it, detail.trailerUrl);
      };
    }
    if (detail.stills && detail.stills.length && state.hotPatchFlags?.enableSceneGallery !== false) {
      el("stillsSection")?.classList.remove("hidden");
      el("stillsHeading").textContent = `Scenes & Stills (${detail.stills.length})`;
      el("stillsRow").innerHTML = detail.stills
        .map((u) => `<img class="still-thumb" src="${escapeHtml(u)}" alt="Scene still" loading="lazy" onerror="this.remove()" />`)
        .join("");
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
          return `<div class="cast-card"><div class="cast-photo-wrap">${photo}</div><div class="cast-name">${escapeHtml(m.name)}</div><div class="cast-role">${escapeHtml(m.role || "Cast")}</div></div>`;
        })
        .join("");
    }
    if (detail.seasons && detail.seasons.length) renderSeasons(detail.seasons);
    if (detail.comments && detail.comments.length) {
      el("commentsSection").classList.remove("hidden");
      el("commentsList").innerHTML = detail.comments
        .slice(0, 6)
        .map((c) => `<div class="comment-card"><div class="comment-author">${escapeHtml(c.author)}</div><div class="comment-text">${escapeHtml(c.text)}</div></div>`)
        .join("");
    }
  } catch (err) {
    console.warn("Detail fetch failed:", err);
    if (reqId === state.detailReqId) el("detailDesc").textContent = item.description || "Ready to stream in HD.";
  }
}

function updateDetailListBtn() {
  if (!state.detailItem) return;
  const saved = state.watchlist.some((w) => w.id === state.detailItem.id && w.source === state.detailItem.source);
  const btn = el("detailListBtn");
  btn.textContent = saved ? "✓ Saved" : "+ My List";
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
      b.type = "button";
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

/* ---------- Instant-Start 4K Video Player + Dolby EQ ---------- */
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
    if (isFinite(v.duration)) v.currentTime = (Number(e.target.value) / 100) * v.duration;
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
    if (chosen) startVideoStream(chosen, v.currentTime || 0, idx);
  });

  el("subtitleSelect").addEventListener("change", (e) => applySubtitleIndex(Number(e.target.value)));

  el("playerNextEpBtn").addEventListener("click", () => {
    if (!state.playerItem) return;
    openPlayer(state.playerItem, state.playerSeason || 1, (state.playerEpisode || 1) + 1);
  });

  el("playerDownloadBtn").addEventListener("click", async () => {
    const idx = Number(el("qualitySelect").value || 0);
    const streams = state.streamsResult?.streams || [];
    const chosen = streams[idx] || streams.find((s) => String(s.format || "").toUpperCase() !== "HLS" && !String(s.url || "").includes(".m3u8"));
    if (!chosen || !state.playerItem) return showToast("Stream not ready yet.");
    const target = (String(chosen.format || "").toUpperCase() === "HLS" || String(chosen.url || "").includes(".m3u8"))
      ? streams.find((s) => String(s.format || "").toUpperCase() !== "HLS" && !String(s.url || "").includes(".m3u8"))
      : chosen;
    if (!target) return showToast("Current server only provides HLS playlist; direct MP4 unavailable.");
    const safeName = safeDownloadFilename(state.playerItem.title, target.quality);
    showToast(`Downloading ${safeName} to Downloads/CineNova...`);
    try {
      const saved = await invoke("download_media", {
        url: target.url,
        filename: safeName,
        referer: target.headers?.Referer || null,
        userAgent: target.headers?.["User-Agent"] || null,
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
    const now = Date.now();
    if (state.playerItem && now - state.lastProgressSaveAt > 5000) {
      state.lastProgressSaveAt = now;
      savePlaybackProgress(state.playerItem, state.playerSeason, state.playerEpisode, v.currentTime, v.duration);
    }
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
    }, 3000);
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
  if (e.key === " ") { e.preventDefault(); return togglePlayPause(); }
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
    const low = ctx.createBiquadFilter(); low.type = "lowshelf"; low.frequency.value = 65;
    const warm = ctx.createBiquadFilter(); warm.type = "peaking"; warm.frequency.value = 220; warm.Q.value = 0.9;
    const mid = ctx.createBiquadFilter(); mid.type = "peaking"; mid.frequency.value = 1800; mid.Q.value = 1.0;
    const presence = ctx.createBiquadFilter(); presence.type = "peaking"; presence.frequency.value = 4800; presence.Q.value = 1.1;
    const high = ctx.createBiquadFilter(); high.type = "highshelf"; high.frequency.value = 11500;
    const comp = ctx.createDynamicsCompressor();
    comp.threshold.value = -20; comp.knee.value = 18; comp.ratio.value = 2.8; comp.attack.value = 0.008; comp.release.value = 0.16;
    const gain = ctx.createGain();
    const limiter = ctx.createDynamicsCompressor();
    limiter.threshold.value = -1.2; limiter.knee.value = 2; limiter.ratio.value = 14; limiter.attack.value = 0.002; limiter.release.value = 0.08;
    src.connect(low).connect(warm).connect(mid).connect(presence).connect(high).connect(comp).connect(gain).connect(limiter).connect(ctx.destination);
    state.audioCtx = ctx; state.eqLow = low; state.eqWarm = warm; state.eqMid = mid; state.eqPresence = presence; state.eqHigh = high; state.compNode = comp; state.gainNode = gain; state.limiterNode = limiter;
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
  const presets = {
    cinema: [6.2, 1.2, 2.6, 4.8, 5.6, 3.0, -22],
    atmos: [6.8, -0.5, 3.0, 6.2, 7.4, 3.4, -24],
    voice: [-3.0, -1.5, 6.8, 5.5, 2.5, 3.2, -24],
    bass: [9.5, 3.5, 0.5, 2.5, 3.2, 2.8, -19],
    standard: [0, 0, 0, 0, 0, 1.0, 0],
  };
  const [l, w, m, p, h, r, t] = presets[profile] || presets.cinema;
  state.eqLow.gain.value = l; state.eqWarm.gain.value = w; state.eqMid.gain.value = m; state.eqPresence.gain.value = p; state.eqHigh.gain.value = h;
  state.compNode.ratio.value = r; state.compNode.threshold.value = t;
}

async function openPlayer(item, se = 0, ep = 0, resumeTime = 0) {
  const reqId = ++state.playerReqId;
  addToHistory(item);
  state.playerItem = item;
  state.playerSeason = se;
  state.playerEpisode = ep;
  state.currentStreamIdx = 0;

  el("playerOverlay").classList.remove("hidden");
  el("playerNextEpBtn").classList.toggle("hidden", ep <= 0);
  el("introMutePill").classList.add("hidden");
  el("subtitleDisplay").textContent = "";

  const v = el("videoEl");
  const yt = el("ytContainer");
  delete v.dataset.introMuted;
  v.muted = false;
  el("muteBtn").textContent = "Vol";

  if (item.source === "youtube") {
    v.pause(); v.removeAttribute("src"); v.classList.add("hidden");
    yt.classList.remove("hidden");
    el("playerSpinner").classList.add("hidden");
    el("qualityWrap").classList.add("hidden");
    el("subtitleWrap").classList.add("hidden");
    el("playerDownloadBtn").classList.add("hidden");
    const vid = item.id.replace(/^yt_/, "");
    yt.innerHTML = `<iframe src="https://www.youtube.com/embed/${encodeURIComponent(vid)}?autoplay=1&rel=0" allow="autoplay; fullscreen" allowfullscreen></iframe>`;
    return;
  }

  yt.innerHTML = ""; yt.classList.add("hidden");
  v.classList.remove("hidden");
  el("qualityWrap").classList.remove("hidden");
  el("subtitleWrap").classList.remove("hidden");
  el("playerDownloadBtn").classList.remove("hidden");
  el("playerStatusText").textContent = "Starting stream...";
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
    el("subtitleSelect").innerHTML = `<option value="-1" selected>Off</option>${(res.captions || [])
      .map((c, idx) => `<option value="${idx}">${escapeHtml(c.label || c.language || `Sub ${idx + 1}`)}</option>`)
      .join("")}`;
    startVideoStream(res.streams[0], resumeTime, 0);
  } catch (err) {
    if (reqId === state.playerReqId) el("playerStatusText").textContent = `Error: ${err}`;
  }
}

function openTrailerPlayer(item, trailerUrl) {
  const reqId = ++state.playerReqId;
  state.playerItem = item;
  state.playerSeason = 0;
  state.playerEpisode = 0;
  state.currentStreamIdx = 0;
  const trailerStream = {
    id: `trailer_${item.id}`,
    label: "Official Trailer",
    quality: "Trailer",
    url: trailerUrl,
    format: "MP4",
    headers: { Referer: "https://movieboxhd.net/" },
  };
  state.streamsResult = { streams: [trailerStream], captions: [] };
  el("playerOverlay").classList.remove("hidden");
  el("playerNextEpBtn").classList.add("hidden");
  el("introMutePill").classList.add("hidden");
  el("subtitleDisplay").textContent = "";
  const v = el("videoEl");
  const yt = el("ytContainer");
  yt.innerHTML = "";
  yt.classList.add("hidden");
  v.classList.remove("hidden");
  v.muted = false;
  el("muteBtn").textContent = "Vol";
  el("qualitySelect").innerHTML = `<option value="0">Official Trailer</option>`;
  el("subtitleSelect").innerHTML = `<option value="-1" selected>Off</option>`;
  el("qualityWrap").classList.remove("hidden");
  el("subtitleWrap").classList.add("hidden");
  el("playerDownloadBtn").classList.add("hidden");
  if (reqId === state.playerReqId) startVideoStream(trailerStream, 0, 0);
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
  el("playerStatusText").textContent = `Loading ${stream.quality || "4K/HD"}...`;
  el("playerSpinner").classList.remove("hidden");

  const isHls = String(stream.format || "").toUpperCase() === "HLS" || String(stream.url || "").toLowerCase().includes(".m3u8");
  if (isHls && window.Hls && window.Hls.isSupported()) {
    // Instant-start + 10 Mbps initial estimate so adaptive streams start sharp (1080p/4K) immediately
    const hls = new window.Hls({
      enableWorker: true,
      maxBufferLength: 24,
      maxMaxBufferLength: 60,
      maxBufferHole: 0.3,
      startLevel: -1,
      abrEwmaDefaultEstimate: 10000000,
    });
    state.hlsInstance = hls;
    hls.loadSource(proxiedUrl);
    hls.attachMedia(v);
    hls.on(window.Hls.Events.MANIFEST_PARSED, () => {
      if (reqId !== state.playerReqId) return;
      if (resumeTime > 5) v.currentTime = resumeTime;
      v.play().catch(() => {});
    });
    hls.on(window.Hls.Events.ERROR, (_, data) => {
      if (reqId !== state.playerReqId || !data?.fatal) return;
      if (data.type === window.Hls.ErrorTypes.MEDIA_ERROR) hls.recoverMediaError();
      else {
        hls.destroy();
        state.hlsInstance = null;
        tryNextFallbackStream(streamIdx, resumeTime);
      }
    });
  } else {
    v.src = proxiedUrl;
    v.onloadedmetadata = () => {
      if (reqId !== state.playerReqId) return;
      if (resumeTime > 5) v.currentTime = resumeTime;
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
  const v = el("videoEl");
  if (state.playerItem && isFinite(v.currentTime) && v.currentTime >= 5) {
    savePlaybackProgress(state.playerItem, state.playerSeason, state.playerEpisode, v.currentTime, v.duration);
    scheduleDesktopCloudPush(true);
  }
  state.playerReqId += 1;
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
  renderContinueWatchingDock();
  window.__TAURI__?.window?.getCurrentWindow()?.setFullscreen(false).catch(() => {});
}

window.addEventListener("DOMContentLoaded", init);
