package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.CineNovaAnalytics
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadedMediaItem
import com.example.data.local.LocalLibraryRepository
import com.example.data.local.UpcomingReminder
import com.example.data.local.UserPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.VideoDownloadManager
import com.example.data.local.WatchHistoryItem
import com.example.data.local.WatchlistItem
import com.example.data.local.buildDownloadId
import com.example.data.local.sanitizeLocalDocId
import com.example.data.model.ApiStatusInfo
import com.example.data.model.CaptionTrack
import com.example.data.model.CastMember
import com.example.data.model.CategoryChip
import com.example.data.model.ContentLanguage
import com.example.data.model.ContentSource
import com.example.data.model.DubOption
import com.example.data.model.EpisodeInfo
import com.example.data.model.FilterOptions
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaDetail
import com.example.data.model.MediaItem
import com.example.data.model.SeasonInfo
import com.example.data.model.SportsMatch
import com.example.data.model.StaffDetail
import com.example.data.model.StreamOption
import com.example.data.model.deduplicateByCanonicalTitle
import com.example.data.remote.BanglaSubtitleEngine
import com.example.data.remote.CineNovaNetworkEngine
import com.example.data.remote.SubtitleTargetLanguage
import com.example.data.remote.CinePulseApiClient
import com.example.data.remote.CinePulseApiException
import com.example.data.remote.CinePulseJsonParser
import com.example.data.remote.CloudSyncManager
import com.example.data.remote.CloudSyncPayload
import com.example.data.remote.FastLoadCache
import com.example.data.remote.MovieBoxDirectClient
import com.example.data.remote.StreamSizeProbe
import com.example.data.remote.RemoteConfigRepository
import com.example.data.remote.ServerHealthScorer
import com.example.data.remote.YouTubeFeedClient
import com.example.ui.components.HardwareCodecCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

class CinePulseViewModel(
    private val apiClient: CinePulseApiClient,
    private val libraryRepository: LocalLibraryRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val downloadManager: VideoDownloadManager,
    private val remoteConfigRepository: RemoteConfigRepository = RemoteConfigRepository(),
    private val isTvDevice: Boolean = BuildConfig.APP_PLATFORM.equals("TV", ignoreCase = true)
) : ViewModel() {

    private val _isDualSiteActive = MutableStateFlow(true)
    val isDualSiteActive: StateFlow<Boolean> = _isDualSiteActive.asStateFlow()

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    val watchlistState: StateFlow<UiState<List<WatchlistItem>>> = libraryRepository.observeWatchlist()
        .map<List<WatchlistItem>, UiState<List<WatchlistItem>>> { UiState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing watchlist", error)
            emit(UiState.Error(error.message ?: "Failed to load watchlist"))
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    val historyState: StateFlow<UiState<List<WatchHistoryItem>>> = libraryRepository.observeHistory()
        .map<List<WatchHistoryItem>, UiState<List<WatchHistoryItem>>> { UiState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing watch history", error)
            emit(UiState.Error(error.message ?: "Failed to load history"))
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    private val _episodeProgress = MutableStateFlow(preferencesRepository.getAllEpisodeProgress())
    val episodeProgress: StateFlow<Map<String, com.example.data.local.EpisodeWatchProgress>> = _episodeProgress.asStateFlow()

    val remindersState: StateFlow<UiState<List<UpcomingReminder>>> = libraryRepository.observeReminders()
        .map<List<UpcomingReminder>, UiState<List<UpcomingReminder>>> { UiState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing reminders", error)
            emit(UiState.Error(error.message ?: "Failed to load reminders"))
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiState.Loading)

    val downloadsState: StateFlow<List<DownloadedMediaItem>> = libraryRepository.observeDownloads()
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing downloads", error)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun getAvailableStorageBytes(): Long = downloadManager.getAvailableDeviceBytes()

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _exploreState = MutableStateFlow(ExploreUiState())
    val exploreState: StateFlow<ExploreUiState> = _exploreState.asStateFlow()

    private val _detailState = MutableStateFlow(DetailUiState())
    val detailState: StateFlow<DetailUiState> = _detailState.asStateFlow()

    private val _apiStatus = MutableStateFlow<ApiStatusInfo?>(null)
    val apiStatus: StateFlow<ApiStatusInfo?> = _apiStatus.asStateFlow()

    private val _staffState = MutableStateFlow<UiState<StaffDetail>?>(null)
    val staffState: StateFlow<UiState<StaffDetail>?> = _staffState.asStateFlow()

    private val _toastChannel = Channel<String>(Channel.BUFFERED)
    val toastEvents: Flow<String> = _toastChannel.receiveAsFlow()

    private val _remoteConfigState = MutableStateFlow(RemoteConfigUiState())
    val remoteConfigState: StateFlow<RemoteConfigUiState> = _remoteConfigState.asStateFlow()

    private val _cloudSyncBusy = MutableStateFlow(false)
    val cloudSyncBusy: StateFlow<Boolean> = _cloudSyncBusy.asStateFlow()
    private var cloudPushJob: Job? = null

    private var homeJob: Job? = null
    private var curatedShelvesJob: Job? = null
    private var homeTabJob: Job? = null
    private var movieSubTabJob: Job? = null
    private var seriesSubTabJob: Job? = null
    private var exploreMetaJob: Job? = null
    private var exploreCatalogJob: Job? = null
    private var remoteConfigJob: Job? = null
    private var suggestJob: Job? = null
    private var detailJob: Job? = null
    private var streamJob: Job? = null
    private var prewarmJob: Job? = null
    private var nextEpisodePrewarmJob: Job? = null
    private var captionResolveJob: Job? = null
    private var staffJob: Job? = null
    private var userDisabledCaptionForSession: Boolean = false
    private var userPinnedCaptionId: String? = null
    private var lastSavedProgressMs: Long = -1L
    private var activeDetailSeq: Long = 0L
    private var lastHomeAutoSyncMs: Long = 0L
    private var lastHomeFeedKey: String = ""
    private var exploreMetaLoadedKey: String? = null
    private var exploreMetaJobKey: String? = null
    private var homeTabMoreJob: Job? = null
    private var homeDiscoverMoreJob: Job? = null
    private val prewarmedTimestamps = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val decoyFallbackTriedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    // 10-minute in-memory tab cache so switching between Home / Movies / Series / Bangla / Anime / 18+
    // or returning from Explore/Settings NEVER shows a loading spinner or re-fetches already loaded tabs.
    private val homeTabCache = java.util.concurrent.ConcurrentHashMap<String, Triple<List<MediaItem>, Int, Long>>()
    private val homeTabCacheTtlMs = 10L * 60L * 1000L

    init {
        // Pre-warm Home instantaneously from disk snapshot BEFORE DataStore preferencesFlow even emits
        viewModelScope.launch(Dispatchers.IO) {
            val bootCache = runCatching { preferencesRepository.loadCachedHomeFeed(ContentSource.ALL) }.getOrNull()
            if (bootCache != null && _homeState.value.feedState is UiState.Loading) {
                _homeState.update { cur ->
                    if (cur.feedState is UiState.Loading) {
                        cur.copy(feedState = UiState.Success(bootCache), isRefreshingHome = false)
                    } else cur
                }
            }
        }
        viewModelScope.launch {
            var initialized = false
            preferencesRepository.preferencesFlow.collect { prefs ->
                _isDualSiteActive.value = prefs.source == ContentSource.ALL
                if (!initialized) {
                    initialized = true
                    refreshRemoteConfig(showToast = false, prefsOverride = prefs)
                    loadHome(forceRefresh = false, prefsOverride = prefs)
                    if (prefs.cloudSyncCode.isNotBlank()) {
                        // Wait until Room history & watchlist finish loading before merging/pushing so we never wipe cloud data!
                        viewModelScope.launch {
                            var waited = 0
                            while (waited < 40 && (historyState.value !is UiState.Success || watchlistState.value !is UiState.Success)) {
                                delay(100L)
                                waited++
                            }
                            if (historyState.value is UiState.Success && watchlistState.value is UiState.Success) {
                                syncCloudNow(silent = true, codeOverride = prefs.cloudSyncCode)
                            }
                        }
                    }
                    // Explore metadata/charts are loaded lazily on first Explore open so they
                    // never compete with the Home hero & poster requests during startup.
                }
            }
        }
    }

    private fun emitToast(message: String) {
        if (message.isNotBlank()) {
            _toastChannel.trySend(message)
        }
    }

    fun refreshRemoteConfig(
        showToast: Boolean = false,
        prefsOverride: UserPreferences? = null
    ) {
        remoteConfigJob?.cancel()
        remoteConfigJob = viewModelScope.launch {
            val prefs = prefsOverride ?: preferences.value
            _remoteConfigState.update { it.copy(isLoading = true) }
            val result = remoteConfigRepository.fetchConfig(prefs.remoteConfigUrl, isTvDevice = isTvDevice)
            _remoteConfigState.update { prev ->
                val noticeChanged = result.isLiveSuccess && (
                    prev.config.noticeMessage != result.config.noticeMessage ||
                        prev.config.noticeTitle != result.config.noticeTitle
                    )
                prev.copy(
                    config = if (result.isLiveSuccess) result.config else prev.config,
                    isLoading = false,
                    isLiveSynced = result.isLiveSuccess,
                    lastSyncedAtMs = if (result.isLiveSuccess) result.fetchedAtMs else prev.lastSyncedAtMs,
                    activeUrl = result.resolvedUrl,
                    lastError = result.errorMessage,
                    noticeDismissed = if (noticeChanged) false else prev.noticeDismissed
                )
            }
            if (result.isLiveSuccess && result.config.defaultSource.isNotBlank() && !prefs.hasLocalSourceOverride) {
                val targetSource = ContentSource.fromApi(result.config.defaultSource)
                if (targetSource != prefs.source) {
                    preferencesRepository.setSource(targetSource, markLocalOverride = false)
                    val updated = prefs.copy(source = targetSource, hasLocalSourceOverride = false)
                    loadHome(forceRefresh = true, prefsOverride = updated)
                    loadFilteredCatalog(reset = true, prefsOverride = updated)
                    refreshExploreMetadataIfLoaded(updated)
                }
            }
            if (showToast) {
                emitToast(
                    if (result.isLiveSuccess) {
                        "Remote config synced"
                    } else {
                        "Remote config offline (${result.errorMessage ?: "using defaults"})"
                    }
                )
            }
        }
    }

    fun updateRemoteConfigUrl(rawUrl: String) {
        viewModelScope.launch {
            val trimmed = rawUrl.trim()
            if (trimmed.isNotBlank() && !trimmed.startsWith("https://", ignoreCase = true)) {
                emitToast("Remote config URL must start with https://")
                return@launch
            }
            preferencesRepository.setRemoteConfigUrl(trimmed)
            refreshRemoteConfig(
                showToast = true,
                prefsOverride = preferences.value.copy(remoteConfigUrl = trimmed)
            )
        }
    }

    fun followRemoteSource() {
        viewModelScope.launch {
            preferencesRepository.clearLocalSourceOverride()
            val remoteSrc = _remoteConfigState.value.config.defaultSource
            if (remoteSrc.isNotBlank()) {
                val target = ContentSource.fromApi(remoteSrc)
                preferencesRepository.setSource(target, markLocalOverride = false)
                val updated = preferences.value.copy(source = target, hasLocalSourceOverride = false)
                loadHome(forceRefresh = true, prefsOverride = updated)
                loadFilteredCatalog(reset = true, prefsOverride = updated)
                refreshExploreMetadataIfLoaded(updated)
            }
            emitToast("Following remote default source")
        }
    }

    fun dismissRemoteNotice() {
        _remoteConfigState.update { it.copy(noticeDismissed = true) }
    }

    fun dismissUpdateDialog() {
        _remoteConfigState.update { it.copy(updateDismissed = true) }
    }

    fun checkForAppUpdates() {
        remoteConfigJob?.cancel()
        remoteConfigJob = viewModelScope.launch {
            _remoteConfigState.update { it.copy(isLoading = true) }
            val result = remoteConfigRepository.fetchConfig(preferences.value.remoteConfigUrl, isTvDevice = isTvDevice)
            _remoteConfigState.update { prev ->
                val nextConfig = if (result.isLiveSuccess) result.config else prev.config
                val noticeChanged = prev.config.noticeMessage != result.config.noticeMessage ||
                    prev.config.noticeTitle != result.config.noticeTitle
                prev.copy(
                    config = nextConfig,
                    isLoading = false,
                    isLiveSynced = result.isLiveSuccess,
                    lastSyncedAtMs = if (result.isLiveSuccess) result.fetchedAtMs else prev.lastSyncedAtMs,
                    activeUrl = result.resolvedUrl,
                    lastError = result.errorMessage,
                    noticeDismissed = if (noticeChanged) false else prev.noticeDismissed,
                    updateDismissed = if (result.isLiveSuccess && result.config.hasUpdateAvailable) false else prev.updateDismissed
                )
            }
            emitToast(
                when {
                    !result.isLiveSuccess -> "Couldn't check for updates (${result.errorMessage ?: "Network error"})"
                    result.config.hasUpdateAvailable -> "New update v${result.config.latestVersionName} available!"
                    else -> "CineNova v${BuildConfig.VERSION_NAME} is up to date"
                }
            )
        }
    }

    fun updateSource(source: ContentSource) {
        viewModelScope.launch {
            preferencesRepository.setSource(source)
            homeTabCache.clear()
            val updated = preferences.value.copy(source = source, hasLocalSourceOverride = true)
            _isDualSiteActive.value = source == ContentSource.ALL
            emitToast(
                when (source) {
                    ContentSource.ALL -> "Catalog: All Servers"
                    ContentSource.MOVIEBOX -> "Catalog: Server 1"
                    ContentSource.MOVIELINKBD -> "Catalog: Server 2"
                    ContentSource.HDHUB4U -> "Catalog: 4K Server"
                    ContentSource.MYFLIXBD -> "Catalog: Server 3"
                }
            )
            loadHome(forceRefresh = true, prefsOverride = updated)
            refreshExploreMetadataIfLoaded(updated)
            loadFilteredCatalog(reset = true, prefsOverride = updated)
            val curTab = _homeState.value.selectedTab
            if (curTab in setOf("Movies", "Series", "Anime", "Dramas", "Bangla", "4K", "Natok", "Music", "18+")) {
                selectHomeTab(curTab, prefsOverride = updated)
            }
        }
    }

    fun updateLanguage(language: ContentLanguage) {
        viewModelScope.launch {
            preferencesRepository.setLanguage(language)
            homeTabCache.clear()
            val updated = preferences.value.copy(language = language)
            emitToast("Content language: ${language.label}")
            loadHome(forceRefresh = true, prefsOverride = updated)
            refreshExploreMetadataIfLoaded(updated)
            loadFilteredCatalog(reset = true, prefsOverride = updated)
            val curTab = _homeState.value.selectedTab
            if (curTab in setOf("Movies", "Series", "Anime", "Dramas", "Bangla", "4K", "Natok", "Music", "18+")) {
                selectHomeTab(curTab, prefsOverride = updated)
            }
        }
    }

    fun updateSafeMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSafeMode(enabled)
            homeTabCache.clear()
            val updated = preferences.value.copy(safeMode = enabled)
            if (enabled && _homeState.value.selectedTab == "18+") {
                homeTabJob?.cancel()
        homeTabMoreJob?.cancel()
                _homeState.update {
                    it.copy(
                        selectedTab = "All",
                        filteredItems = emptyList(),
                        isCategoryLoading = false,
                        canLoadMoreHomeTab = false,
                        isLoadingMoreHomeTab = false
                    )
                }
            }
            emitToast(
                if (enabled) "18+ hidden • Kids-Safe Mode ON" else "18+ category enabled"
            )
            loadHome(forceRefresh = true, prefsOverride = updated)
            refreshExploreMetadataIfLoaded(updated)
            loadFilteredCatalog(reset = true, prefsOverride = updated)
            val curTab = _homeState.value.selectedTab
            if (curTab in setOf("Movies", "Series", "Anime", "Dramas", "Bangla", "4K", "Natok", "Music")) {
                selectHomeTab(curTab, prefsOverride = updated)
            }
        }
    }

    fun updatePreferredQuality(quality: String) {
        viewModelScope.launch {
            preferencesRepository.setPreferredQuality(quality)
            emitToast("Default quality: $quality")
        }
    }

    fun updateWifiOnlyDownloads(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setWifiOnlyDownloads(enabled)
        }
    }

    fun updateAutoPlayNextEpisode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoPlayNextEpisode(enabled)
        }
    }

    fun updateSubtitleScale(scale: Float) {
        viewModelScope.launch {
            preferencesRepository.setSubtitleScale(scale)
        }
    }

    fun updateLitePerformanceMode(enabled: Boolean) {
        com.example.ui.components.CineNovaPerf.liteModeEnabled = enabled
        viewModelScope.launch {
            preferencesRepository.setLitePerformanceMode(enabled)
            emitToast(if (enabled) "Lite / Fast Mode ON" else "Lite / Fast Mode OFF")
        }
    }

    fun updateHideTelegramWelcomePopup(hide: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHideTelegramWelcomePopup(hide)
        }
    }

    fun updateTvHomePreviewEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setTvHomePreviewEnabled(enabled)
            emitToast(
                if (enabled) {
                    "Google TV Home preview ON"
                } else {
                    "Google TV Home preview OFF • Channel & Play Next removed"
                }
            )
        }
    }

    /**
     * Silently checks MovieBox, MovieLinkBD & YouTube for newly released titles whenever the user
     * returns to the app after [minIntervalMs], keeping existing posters visible with zero flicker.
     */
    fun autoRefreshHomeIfStale(minIntervalMs: Long = 10 * 60 * 1000L) {
        val now = System.currentTimeMillis()
        if (lastHomeAutoSyncMs <= 0L || now - lastHomeAutoSyncMs < minIntervalMs) return
        if (homeJob?.isActive == true) return
        if (_homeState.value.feedState !is UiState.Success) return
        lastHomeAutoSyncMs = now
        val prefs = preferences.value
        homeJob = viewModelScope.launch {
            runCatching {
                supervisorScope {
                    launch {
                        val updates = runCatching { apiClient.getUpdates24h(prefs.source, prefs.safeMode) }
                            .getOrDefault(emptyList())
                        if (updates.isNotEmpty()) {
                            _homeState.update { it.copy(updates24h = updates) }
                        }
                    }
                    val fresh = apiClient.getHome(prefs.source, prefs.language, prefs.safeMode, forceRefresh = true)
                    _homeState.update { cur -> cur.copy(feedState = UiState.Success(fresh)) }
                    val mbRecovered = runCatching {
                        apiClient.enrichHomeFeedWithMovieBox(
                            baseFeed = fresh,
                            source = prefs.source,
                            language = prefs.language,
                            safeMode = prefs.safeMode
                        )
                    }.getOrNull() ?: fresh
                    if (mbRecovered !== fresh) {
                        _homeState.update { cur -> cur.copy(feedState = UiState.Success(mbRecovered)) }
                    }
                    val enriched = runCatching {
                        apiClient.enrichHomeFeedWithMovieLinkBd(
                            baseFeed = mbRecovered,
                            source = prefs.source,
                            language = prefs.language,
                            safeMode = prefs.safeMode
                        )
                    }.getOrNull()
                    if (enriched != null) {
                        _homeState.update { cur -> cur.copy(feedState = UiState.Success(enriched)) }
                    }
                }
            }
        }
    }

    fun loadHome(
        forceRefresh: Boolean = false,
        prefsOverride: UserPreferences? = null
    ) {
        homeJob?.cancel()
        if (forceRefresh) {
            homeTabCache.clear()
        }
        homeJob = viewModelScope.launch {
            val prefs = prefsOverride ?: preferences.value
            if (forceRefresh && prefsOverride == null) {
                val curTab = _homeState.value.selectedTab
                if (curTab in setOf("Movies", "Series", "Anime", "Dramas", "Bangla", "4K", "Natok", "Music", "18+")) {
                    selectHomeTab(curTab, prefsOverride = prefs)
                }
            }
            val cachedFeed = if (!forceRefresh) {
                runCatching { apiClient.getCachedHome(prefs.source, prefs.language, prefs.safeMode) }.getOrNull()
                    ?: runCatching {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            preferencesRepository.loadCachedHomeFeed(prefs.source)
                        }
                    }.getOrNull()
            } else {
                null
            }
            val currentFeed = (_homeState.value.feedState as? UiState.Success)?.data
            val keepExistingFeed = cachedFeed != null || currentFeed != null
            if (cachedFeed != null) {
                _homeState.update {
                    it.copy(
                        feedState = UiState.Success(cachedFeed),
                        isRefreshingHome = false,
                        subTabMovies = emptyList(),
                        subTabSeries = emptyList()
                    )
                }
            } else if (currentFeed == null) {
                _homeState.update {
                    it.copy(
                        feedState = UiState.Loading,
                        isRefreshingHome = false,
                        subTabMovies = emptyList(),
                        subTabSeries = emptyList()
                    )
                }
            } else {
                // Pull-to-refresh / source refresh: keep the current Home posters, hero and scroll
                // position on screen instead of flashing the skeleton for the whole refresh.
                _homeState.update {
                    it.copy(
                        isRefreshingHome = forceRefresh,
                        subTabMovies = emptyList(),
                        subTabSeries = emptyList()
                    )
                }
            }
            try {
                supervisorScope {
                    val updatesJob = launch {
                        val updates = runCatching { apiClient.getUpdates24h(prefs.source, prefs.safeMode) }
                            .getOrDefault(emptyList())
                        _homeState.update { it.copy(updates24h = updates) }
                    }
                    // On brand-new install (empty disk cache), paint fast ~1s shelves immediately while full 4-server feed loads
                    val fastPaintJob = if (!keepExistingFeed) {
                        launch {
                            val quick = runCatching { apiClient.getFastInitialHome(prefs.source, prefs.safeMode) }.getOrNull()
                            if (quick != null) {
                                _homeState.update { cur ->
                                    if (cur.feedState is UiState.Loading) {
                                        cur.copy(feedState = UiState.Success(quick), isRefreshingHome = false)
                                    } else cur
                                }
                            }
                        }
                    } else {
                        null
                    }
                    val feed = apiClient.getHome(prefs.source, prefs.language, prefs.safeMode, forceRefresh)
                    fastPaintJob?.cancel()
                    val feedHasContent = feed.banners.isNotEmpty() || feed.sections.isNotEmpty() || feed.trendingItems.isNotEmpty()
                    lastHomeAutoSyncMs = System.currentTimeMillis()
                    val feedKey = "${prefs.source.apiValue}|${prefs.language.code}|${prefs.safeMode}"
                    val resetDiscoverPagination = forceRefresh || feedKey != lastHomeFeedKey
                    lastHomeFeedKey = feedKey
                    if (feedHasContent || !keepExistingFeed) {
                        _homeState.update { cur ->
                            if (resetDiscoverPagination) {
                                cur.copy(
                                    feedState = UiState.Success(feed),
                                    isRefreshingHome = false,
                                    discoverMoreItems = emptyList(),
                                    discoverMorePage = 1,
                                    canLoadMoreDiscover = true,
                                    isLoadingDiscoverMore = false
                                )
                            } else {
                                // Background/auto refresh for the same source must keep already-paginated
                                // Discover rows so Home never shrinks or reloads them when returning.
                                cur.copy(
                                    feedState = UiState.Success(feed),
                                    isRefreshingHome = false
                                )
                            }
                        }
                        if (feedHasContent) {
                            launch(kotlinx.coroutines.Dispatchers.IO) {
                                preferencesRepository.saveCachedHomeFeed(prefs.source, feed)
                            }
                        }
                    } else {
                        _homeState.update { it.copy(isRefreshingHome = false) }
                    }
                    // If MovieBox or Server 2 missed cold start on a slow network, recover silently in background
                    val supplementJob = launch {
                        val mbRecovered = runCatching {
                            apiClient.enrichHomeFeedWithMovieBox(
                                baseFeed = feed,
                                source = prefs.source,
                                language = prefs.language,
                                safeMode = prefs.safeMode
                            )
                        }.getOrNull()
                        val currentBase = mbRecovered ?: feed
                        if (mbRecovered != null) {
                            _homeState.update { cur ->
                                val currentData = (cur.feedState as? UiState.Success)?.data
                                if (currentData != null) cur.copy(feedState = UiState.Success(mbRecovered)) else cur
                            }
                            launch(kotlinx.coroutines.Dispatchers.IO) {
                                preferencesRepository.saveCachedHomeFeed(prefs.source, mbRecovered)
                            }
                        }
                        val enriched = runCatching {
                            apiClient.enrichHomeFeedWithMovieLinkBd(
                                baseFeed = currentBase,
                                source = prefs.source,
                                language = prefs.language,
                                safeMode = prefs.safeMode
                            )
                        }.getOrNull()
                        if (enriched != null) {
                            _homeState.update { cur ->
                                val currentData = (cur.feedState as? UiState.Success)?.data
                                if (currentData != null) cur.copy(feedState = UiState.Success(enriched)) else cur
                            }
                            launch(kotlinx.coroutines.Dispatchers.IO) {
                                preferencesRepository.saveCachedHomeFeed(prefs.source, enriched)
                            }
                        }
                    }
                    // Stagger extra curated shelves on Android TV so cold-start posters & RAM never spike
                    curatedShelvesJob?.cancel()
                    curatedShelvesJob = viewModelScope.launch {
                        delay(if (isTvDevice) 2_200L else 250L)
                        val emitThrottleMs = if (isTvDevice) 2_400L else 450L
                        val streamed = mutableListOf<com.example.data.model.HomeSection>()
                        var lastEmitMs = 0L
                        runCatching {
                            apiClient.fetchCuratedHomeShelves(
                                source = prefs.source,
                                safeMode = prefs.safeMode,
                                lang = prefs.language.code,
                                onShelfReady = { shelf ->
                                    streamed.add(shelf)
                                    val nowMs = System.currentTimeMillis()
                                    if (streamed.size == 1 || nowMs - lastEmitMs >= emitThrottleMs) {
                                        lastEmitMs = nowMs
                                        val snapshot = streamed.toList()
                                        _homeState.update { cur -> cur.copy(curatedShelves = snapshot) }
                                    }
                                }
                            )
                        }
                        if (streamed.isNotEmpty()) {
                            val finalSnapshot = streamed.toList()
                            _homeState.update { cur -> cur.copy(curatedShelves = finalSnapshot) }
                        }
                    }
                    // Pre-warm top Hero Banner item streams + CDN DNS silently after feed renders so tapping Play starts instantly
                    val heroCandidate = feed.banners.firstOrNull() ?: feed.trendingItems.firstOrNull()
                    if (heroCandidate != null) {
                        schedulePrewarmMediaItem(heroCandidate, initialDelayMs = if (isTvDevice) 2_200L else 450L)
                    }
                    updatesJob.join()
                    supplementJob.join()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CinePulseApiException) {
                if (keepExistingFeed) {
                    _homeState.update { it.copy(isRefreshingHome = false) }
                    if (forceRefresh) emitToast("Couldn't refresh Home • showing current feed")
                } else {
                    _homeState.update {
                        it.copy(
                            feedState = UiState.Error(e.message ?: "API error", e.isAuthMissing),
                            isRefreshingHome = false
                        )
                    }
                }
            } catch (e: Exception) {
                if (keepExistingFeed) {
                    _homeState.update { it.copy(isRefreshingHome = false) }
                    if (forceRefresh) emitToast("Couldn't refresh Home • showing current feed")
                } else {
                    _homeState.update {
                        it.copy(
                            feedState = UiState.Error(e.localizedMessage ?: "Failed to load home feed"),
                            isRefreshingHome = false
                        )
                    }
                }
            }
        }
    }

    fun selectSportsLeague(league: String) {
        _homeState.update { it.copy(selectedSportsLeague = league) }
    }

    fun selectMovieSubTab(subTab: String) {
        movieSubTabJob?.cancel()
        _homeState.update {
            it.copy(
                selectedMovieSubTab = subTab,
                isSubTabMoviesLoading = subTab != "Cinema"
            )
        }
        if (subTab == "Cinema") {
            _homeState.update { it.copy(subTabMovies = emptyList(), isSubTabMoviesLoading = false) }
            return
        }
        movieSubTabJob = viewModelScope.launch {
            val prefs = preferences.value
            val items = runCatching {
                when (subTab) {
                    "TOP Movies" -> apiClient.getRanking(prefs.source, prefs.safeMode, prefs.language.code)
                        .ifEmpty { apiClient.filterCatalog(prefs.source, "movies", "", "", 1, prefs.safeMode, prefs.language.code) }
                    "New Bengali" -> apiClient.filterCatalog(prefs.source, "movies", "Bengali", "", 1, prefs.safeMode, prefs.language.code)
                        .ifEmpty { apiClient.search("Bengali", 1, prefs.source, prefs.safeMode, "bn") }
                    "Bollywood" -> apiClient.filterCatalog(prefs.source, "movies", "Bollywood", "", 1, prefs.safeMode, prefs.language.code)
                        .ifEmpty { apiClient.search("Hindi", 1, prefs.source, prefs.safeMode, "hi") }
                    "Hollywood" -> apiClient.filterCatalog(prefs.source, "movies", "Action", "", 1, prefs.safeMode, prefs.language.code)
                        .ifEmpty { apiClient.search("Hollywood", 1, prefs.source, prefs.safeMode, "en") }
                    "South Indian" -> apiClient.getCatalog("genre:south", 1, prefs.source, prefs.safeMode, prefs.language.code)
                        .ifEmpty { apiClient.search("South Hindi Dubbed", 1, prefs.source, prefs.safeMode, "hi") }
                    "New Release" -> apiClient.filterCatalog(prefs.source, "movies", "", "2026", 1, prefs.safeMode, prefs.language.code)
                        .ifEmpty { apiClient.getUpdates24h(prefs.source, prefs.safeMode) }
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
            val valid = items.filter { it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank() }
            val (mbItems, otherItems) = valid.partition { it.source.equals("moviebox", ignoreCase = true) }
            val ordered = (mbItems + otherItems).deduplicateByCanonicalTitle()
            if (_homeState.value.selectedMovieSubTab == subTab) {
                _homeState.update {
                    it.copy(
                        subTabMovies = ordered.take(15),
                        isSubTabMoviesLoading = false
                    )
                }
            }
        }
    }

    fun selectSeriesSubTab(subTab: String) {
        seriesSubTabJob?.cancel()
        _homeState.update {
            it.copy(
                selectedSeriesSubTab = subTab,
                isSubTabSeriesLoading = subTab != "Top Series"
            )
        }
        if (subTab == "Top Series") {
            _homeState.update { it.copy(subTabSeries = emptyList(), isSubTabSeriesLoading = false) }
            return
        }
        seriesSubTabJob = viewModelScope.launch {
            val prefs = preferences.value
            val items = runCatching {
                when (subTab) {
                    "Anime" -> apiClient.filterCatalog(prefs.source, "anime", "", "", 1, prefs.safeMode, prefs.language.code)
                    "Asian Drama" -> apiClient.filterCatalog(prefs.source, "kdrama", "", "", 1, prefs.safeMode, prefs.language.code)
                    "Indian Drama" -> apiClient.filterCatalog(prefs.source, "drama", "Hindi", "", 1, prefs.safeMode, prefs.language.code)
                        .ifEmpty { apiClient.filterCatalog(prefs.source, "drama", "", "", 1, prefs.safeMode, prefs.language.code) }
                    "Western TV" -> apiClient.filterCatalog(prefs.source, "series", "Drama", "", 1, prefs.safeMode, "en")
                        .ifEmpty { apiClient.search("Western TV", 1, prefs.source, prefs.safeMode, "en") }
                    "New Release" -> apiClient.filterCatalog(prefs.source, "series", "", "2026", 1, prefs.safeMode, prefs.language.code)
                    "New Bengali" -> apiClient.search("Bengali Series", 1, prefs.source, prefs.safeMode, "bn")
                    "Pakistan TV" -> apiClient.search("Pakistani Drama", 1, prefs.source, prefs.safeMode, "ur")
                    "Reality-TV" -> apiClient.filterCatalog(prefs.source, "series", "Reality-TV", "", 1, prefs.safeMode, prefs.language.code)
                        .ifEmpty { apiClient.search("Bigg Boss", 1, prefs.source, prefs.safeMode, "hi") }
                    "Turkish Drama" -> apiClient.search("Turkish Drama", 1, prefs.source, prefs.safeMode, prefs.language.code)
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
            val valid = items.filter { it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank() }
            val (mbItems, otherItems) = valid.partition { it.source.equals("moviebox", ignoreCase = true) }
            val ordered = (mbItems + otherItems).deduplicateByCanonicalTitle()
            if (_homeState.value.selectedSeriesSubTab == subTab) {
                _homeState.update {
                    it.copy(
                        subTabSeries = ordered.take(15),
                        isSubTabSeriesLoading = false
                    )
                }
            }
        }
    }

    fun selectHomeTab(tab: String, prefsOverride: UserPreferences? = null) {
        val activePrefs = prefsOverride ?: preferences.value
        val effectiveTab = if (tab == "18+" && activePrefs.safeMode) "All" else tab
        val currentState = _homeState.value

        // Already on this exact tab with data loaded — do nothing (zero reload flash!)
        if (prefsOverride == null && effectiveTab == currentState.selectedTab) {
            if (effectiveTab == "All" || effectiveTab == "Live Sports" || effectiveTab == "Upcoming" ||
                currentState.filteredItems.isNotEmpty() || currentState.isCategoryLoading
            ) {
                return
            }
        }

        homeTabJob?.cancel()
        homeTabMoreJob?.cancel()

        if (effectiveTab == "All" || effectiveTab == "Live Sports" || effectiveTab == "Upcoming") {
            _homeState.update {
                it.copy(
                    selectedTab = effectiveTab,
                    filteredItems = emptyList(),
                    isCategoryLoading = false,
                    homeTabPage = 1,
                    canLoadMoreHomeTab = false,
                    isLoadingMoreHomeTab = false
                )
            }
            return
        }

        val cacheKey = "$effectiveTab|${activePrefs.source.apiValue}|${activePrefs.language.code}|${activePrefs.safeMode}"
        val now = System.currentTimeMillis()
        val cached = if (prefsOverride == null) {
            homeTabCache[cacheKey]?.takeIf { now - it.third < homeTabCacheTtlMs && it.first.isNotEmpty() }
        } else {
            null
        }
        if (cached != null) {
            _homeState.update {
                it.copy(
                    selectedTab = effectiveTab,
                    filteredItems = cached.first,
                    isCategoryLoading = false,
                    homeTabPage = cached.second,
                    canLoadMoreHomeTab = cached.first.size >= 8,
                    isLoadingMoreHomeTab = false
                )
            }
            return
        }

        _homeState.update {
            it.copy(
                selectedTab = effectiveTab,
                homeTabPage = 1,
                canLoadMoreHomeTab = false,
                isLoadingMoreHomeTab = false
            )
        }
        homeTabJob = viewModelScope.launch {
            val prefs = prefsOverride ?: preferences.value
            if (effectiveTab == "18+" && prefs.safeMode) {
                _homeState.update { it.copy(selectedTab = "All", filteredItems = emptyList(), isCategoryLoading = false) }
                return@launch
            }
            _homeState.update { it.copy(isCategoryLoading = true) }
            val catParam = when (effectiveTab) {
                "Bangla" -> "bangla"
                "Movies" -> "movies"
                "Series" -> "tv"
                "Anime" -> "anime"
                "Dramas" -> "drama"
                "18+" -> "adult"
                "Natok" -> "natok"
                "Music" -> "music"
                else -> "movies"
            }
            val items = runCatching {
                if (effectiveTab == "4K") {
                    apiClient.getCatalog(
                        category = "genre:4k",
                        page = 1,
                        source = prefs.source,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code
                    )
                } else {
                    apiClient.filterCatalog(
                        source = prefs.source,
                        category = catParam,
                        genre = "",
                        year = "",
                        page = 1,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code
                    )
                }
            }.getOrDefault(emptyList())
            if (items.isNotEmpty()) {
                homeTabCache[cacheKey] = Triple(items, 1, System.currentTimeMillis())
            }
            if (_homeState.value.selectedTab == effectiveTab) {
                _homeState.update {
                    it.copy(
                        filteredItems = items,
                        isCategoryLoading = false,
                        homeTabPage = 1,
                        canLoadMoreHomeTab = items.size >= 8,
                        isLoadingMoreHomeTab = false
                    )
                }
            }
        }
    }

    fun loadMoreHomeTab() {
        val current = _homeState.value
        val tab = current.selectedTab
        if (current.isLoadingMoreHomeTab || !current.canLoadMoreHomeTab) return
        if (tab == "All" || tab == "Live Sports" || tab == "Upcoming") return
        if (tab == "18+" && preferences.value.safeMode) return

        val nextPage = current.homeTabPage + 1
        val catParam = when (tab) {
            "Bangla" -> "bangla"
            "Movies" -> "movies"
            "Series" -> "tv"
            "Anime" -> "anime"
            "Dramas" -> "drama"
            "18+" -> "adult"
            "Natok" -> "natok"
            "Music" -> "music"
            else -> "movies"
        }
        homeTabMoreJob?.cancel()
        homeTabMoreJob = viewModelScope.launch {
            _homeState.update { it.copy(isLoadingMoreHomeTab = true) }
            val prefs = preferences.value
            val fetched = runCatching {
                if (tab == "4K") {
                    apiClient.getCatalog(
                        category = "genre:4k",
                        page = nextPage,
                        source = prefs.source,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code
                    )
                } else {
                    apiClient.filterCatalog(
                        source = prefs.source,
                        category = catParam,
                        genre = "",
                        year = "",
                        page = nextPage,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code
                    )
                }
            }.getOrDefault(emptyList())
            if (_homeState.value.selectedTab == tab) {
                val previous = _homeState.value.filteredItems
                val merged = (previous + fetched)
                    .deduplicateByCanonicalTitle()
                val cacheKey = "$tab|${prefs.source.apiValue}|${prefs.language.code}|${prefs.safeMode}"
                if (merged.isNotEmpty()) {
                    homeTabCache[cacheKey] = Triple(merged, nextPage, System.currentTimeMillis())
                }
                _homeState.update {
                    it.copy(
                        filteredItems = merged,
                        homeTabPage = nextPage,
                        // Stop paginating when a page adds nothing new (prevents endless auto-load spinners).
                        canLoadMoreHomeTab = fetched.size >= 6 && merged.size > previous.size,
                        isLoadingMoreHomeTab = false
                    )
                }
            }
        }
    }

    fun loadMoreHomeDiscover() {
        val current = _homeState.value
        if (current.isLoadingDiscoverMore || !current.canLoadMoreDiscover) return
        val nextPage = current.discoverMorePage + 1
        val discoverToken = (_homeState.value.feedState as? UiState.Success)?.data?.banners?.firstOrNull()?.id.orEmpty()
        homeDiscoverMoreJob?.cancel()
        homeDiscoverMoreJob = viewModelScope.launch {
            _homeState.update { it.copy(isLoadingDiscoverMore = true) }
            val prefs = preferences.value
            val fetched = supervisorScope {
                val movDef = async {
                    runCatching {
                        apiClient.filterCatalog(prefs.source, "movies", "", "", nextPage, prefs.safeMode, prefs.language.code)
                    }.getOrDefault(emptyList())
                }
                val serDef = async {
                    runCatching {
                        apiClient.filterCatalog(prefs.source, "tv", "", "", nextPage, prefs.safeMode, prefs.language.code)
                    }.getOrDefault(emptyList())
                }
                val m = movDef.await()
                val s = serDef.await()
                buildList {
                    val maxLen = maxOf(m.size, s.size)
                    for (i in 0 until maxLen) {
                        if (i < m.size) add(m[i])
                        if (i < s.size) add(s[i])
                    }
                }
            }
            val currentToken = (_homeState.value.feedState as? UiState.Success)?.data?.banners?.firstOrNull()?.id.orEmpty()
            if (currentToken != discoverToken || _homeState.value.discoverMorePage != nextPage - 1) {
                _homeState.update { it.copy(isLoadingDiscoverMore = false) }
                return@launch
            }
            val previous = _homeState.value.discoverMoreItems
            val merged = (previous + fetched)
                .deduplicateByCanonicalTitle()
            _homeState.update {
                it.copy(
                    discoverMoreItems = merged,
                    discoverMorePage = nextPage,
                    // Stop paginating when a page adds nothing new (prevents endless auto-load spinners).
                    canLoadMoreDiscover = fetched.size >= 6 && merged.size > previous.size,
                    isLoadingDiscoverMore = false
                )
            }
        }
    }

    fun openExploreSection(
        title: String,
        categoryPath: String = "",
        fallbackItems: List<MediaItem> = emptyList()
    ) {
        val cleanPath = categoryPath.trim()
        if (cleanPath.isNotBlank()) {
            val syntheticChip = CategoryChip(
                id = "section_${cleanPath.hashCode()}",
                name = title,
                path = cleanPath,
                group = "Section"
            )
            selectExploreCategoryChip(syntheticChip, fallbackItems)
            return
        }
        if (fallbackItems.isNotEmpty()) {
            exploreCatalogJob?.cancel()
            _exploreState.update {
                it.copy(
                    query = "",
                    hasSubmittedSearch = false,
                    suggestions = emptyList(),
                    selectedPlatform = null,
                    selectedCategoryChip = null,
                    customSectionActive = true,
                    resultSourceFilter = ContentSource.ALL,
                    activeCatalogTitle = title,
                    itemsState = UiState.Success(fallbackItems),
                    page = 1,
                    canLoadMore = false,
                    isLoadingMore = false
                )
            }
        } else {
            resetExploreToHub()
        }
    }

    fun selectExploreCategoryGroup(group: String) {
        _exploreState.update { it.copy(selectedCategoryGroup = group) }
    }

    fun setExploreResultSourceFilter(filter: ContentSource) {
        _exploreState.update { it.copy(resultSourceFilter = filter) }
    }

    fun setExploreSearchScope(scope: String) {
        val current = _exploreState.value
        if (current.searchScope == scope) return
        _exploreState.update { it.copy(searchScope = scope) }
        if (current.hasSubmittedSearch && current.query.isNotBlank()) {
            loadFilteredCatalog(reset = true)
        }
    }

    private fun explorePrefsKey(prefs: UserPreferences): String =
        "${prefs.source.apiValue}|${prefs.language.code}|${prefs.safeMode}"

    /**
     * Called when the Explore tab becomes visible. Charts/categories are expensive (7 parallel
     * network calls) and must never start at app launch where they compete with Home posters.
     */
    fun ensureExploreLoaded() {
        val prefs = preferences.value
        val key = explorePrefsKey(prefs)
        if (exploreMetaLoadedKey == key) return
        if (exploreMetaJob?.isActive == true && exploreMetaJobKey == key) return
        loadExploreMetadata(prefsOverride = prefs)
    }

    /** Refresh Explore only when the user has already opened it at least once this session. */
    private fun refreshExploreMetadataIfLoaded(prefs: UserPreferences) {
        if (exploreMetaLoadedKey != null || exploreMetaJob?.isActive == true) {
            loadExploreMetadata(prefsOverride = prefs)
        }
    }

    fun loadExploreMetadata(prefsOverride: UserPreferences? = null) {
        exploreMetaJob?.cancel()
        val prefs = prefsOverride ?: preferences.value
        val prefsKey = explorePrefsKey(prefs)
        exploreMetaJobKey = prefsKey
        exploreMetaJob = viewModelScope.launch {
            val previousKey = exploreMetaLoadedKey
            _exploreState.update {
                it.copy(
                    isChartsLoading = true,
                    // Source/language/safe-mode change: old charts belong to another catalog.
                    rankedCharts = if (previousKey != null && previousKey != prefsKey) emptyMap() else it.rankedCharts
                )
            }
            supervisorScope {
                launch {
                    val hot = runCatching { apiClient.getHotSearch(prefs.safeMode, prefs.language.code) }.getOrDefault(emptyList())
                    val cats = runCatching { apiClient.getCategories(prefs.safeMode) }.getOrDefault(emptyList())
                    val filterOpts = runCatching { apiClient.getFilterOptions(prefs.safeMode, prefs.language.code) }.getOrDefault(FilterOptions())
                    _exploreState.update {
                        it.copy(
                            hotSearches = hot,
                            categories = cats,
                            filterOptions = filterOpts
                        )
                    }
                }
                val chartJobs = mutableListOf<Job>()
                chartJobs += launch {
                    val rankedMovies = runCatching {
                        apiClient.getRanking(prefs.source, prefs.safeMode, prefs.language.code)
                    }.getOrDefault(emptyList()).ifEmpty {
                        runCatching {
                            apiClient.filterCatalog(prefs.source, "movies", "", "", 1, prefs.safeMode, prefs.language.code)
                        }.getOrDefault(emptyList())
                    }
                    _exploreState.update { cur ->
                        cur.copy(rankedCharts = cur.rankedCharts + ("movies" to rankedMovies.take(12)))
                    }
                }
                listOf("tv", "anime", "drama").forEach { catKey ->
                    chartJobs += launch {
                        val items = runCatching {
                            apiClient.filterCatalog(
                                source = prefs.source,
                                category = catKey,
                                genre = "",
                                year = "",
                                page = 1,
                                safeMode = prefs.safeMode,
                                lang = prefs.language.code
                            )
                        }.getOrDefault(emptyList())
                        _exploreState.update { cur ->
                            cur.copy(rankedCharts = cur.rankedCharts + (catKey to items.take(12)))
                        }
                    }
                }
                chartJobs.forEach { it.join() }
                _exploreState.update { it.copy(isChartsLoading = false) }
            }
            exploreMetaLoadedKey = prefsKey
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            preferencesRepository.clearRecentSearches()
        }
    }

    fun resetExploreToHub() {
        suggestJob?.cancel()
        exploreCatalogJob?.cancel()
        _exploreState.update {
            it.copy(
                query = "",
                hasSubmittedSearch = false,
                suggestions = emptyList(),
                suggestedMovies = emptyList(),
                isSuggestLoading = false,
                selectedPlatform = null,
                selectedCategoryChip = null,
                customSectionActive = false,
                resultSourceFilter = ContentSource.ALL,
                selectedGenre = "All",
                selectedYear = "All",
                activeCatalogTitle = "Discover Catalog"
            )
        }
    }

    private fun localMediaCatalogPool(): List<MediaItem> {
        val homeFeed = (_homeState.value.feedState as? UiState.Success)?.data
        val fromHome = if (homeFeed != null) {
            homeFeed.banners + homeFeed.trendingItems + homeFeed.sections.flatMap { it.items } + homeFeed.upcomingItems
        } else {
            emptyList()
        }
        val fromSubTabs = _homeState.value.subTabMovies + _homeState.value.subTabSeries
        val fromCharts = _exploreState.value.rankedCharts.values.flatten()
        val fromUpdates = _homeState.value.updates24h
        return (fromHome + fromSubTabs + fromCharts + fromUpdates)
            .filter { it.title.isNotBlank() }
            .distinctBy { "${it.source.lowercase()}:${it.id.ifBlank { it.title.lowercase() }}" }
    }

    private fun rankMediaSuggestions(items: List<MediaItem>, query: String): List<MediaItem> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return emptyList()
        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        return items
            .filter { item ->
                val t = item.title.lowercase()
                t.contains(q) || (tokens.size > 1 && tokens.all { t.contains(it) })
            }
            .distinctBy { it.title.lowercase().trim() }
            .sortedWith(
                compareByDescending<MediaItem> { it.title.lowercase().startsWith(q) }
                    .thenByDescending { it.title.lowercase().contains(" $q") }
                    .thenByDescending { it.posterUrl.isNotBlank() }
                    .thenByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            )
            .take(6)
    }

    private fun rankNameSuggestions(names: List<String>, query: String): List<String> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return emptyList()
        return names
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .sortedWith(
                compareByDescending<String> { it.lowercase().startsWith(q) }
                    .thenByDescending { it.lowercase().contains(q) }
                    .thenBy { it.length }
            )
            .take(8)
    }

    fun onSearchQueryChanged(newQuery: String) {
        val trimmed = newQuery.trim()
        suggestJob?.cancel()

        if (trimmed.isEmpty()) {
            _exploreState.update {
                it.copy(
                    query = newQuery,
                    hasSubmittedSearch = false,
                    suggestions = emptyList(),
                    suggestedMovies = emptyList(),
                    isSuggestLoading = false
                )
            }
            return
        }

        val localPool = localMediaCatalogPool()
        val localMovies = rankMediaSuggestions(localPool, trimmed)
        val localNames = rankNameSuggestions(
            (localMovies.map { it.title } +
                _exploreState.value.hotSearches.filter { it.contains(trimmed, ignoreCase = true) } +
                preferences.value.recentSearches.filter { it.contains(trimmed, ignoreCase = true) }),
            trimmed
        )

        _exploreState.update {
            it.copy(
                query = newQuery,
                hasSubmittedSearch = false,
                suggestions = localNames,
                suggestedMovies = localMovies,
                isSuggestLoading = trimmed.length >= 2
            )
        }

        if (trimmed.length < 2) return

        suggestJob = viewModelScope.launch {
            delay(140)
            val prefs = preferences.value
            val accumulatedNames = mutableListOf<String>().apply { addAll(localNames) }
            val accumulatedMovies = mutableListOf<MediaItem>().apply { addAll(localMovies) }

            fun publishProgress(stillLoading: Boolean) {
                if (_exploreState.value.query.trim() != trimmed || _exploreState.value.hasSubmittedSearch) {
                    return
                }
                val qLower = trimmed.lowercase()
                val mergedMovies = accumulatedMovies
                    .filter { it.title.isNotBlank() }
                    .distinctBy { it.title.lowercase().trim() }
                    .sortedWith(
                        compareByDescending<MediaItem> { it.title.lowercase().startsWith(qLower) }
                            .thenByDescending { it.title.lowercase().contains(qLower) }
                            .thenByDescending { it.posterUrl.isNotBlank() }
                    )
                    .take(8)
                val mergedNames = rankNameSuggestions(
                    accumulatedNames + mergedMovies.map { it.title },
                    trimmed
                )
                _exploreState.update {
                    it.copy(
                        suggestions = mergedNames,
                        suggestedMovies = mergedMovies,
                        isSuggestLoading = stillLoading
                    )
                }
            }

            supervisorScope {
                val namesJob = launch {
                    val fetchedNames = runCatching {
                        apiClient.suggest(trimmed, prefs.source, prefs.safeMode, prefs.language.code)
                    }.getOrDefault(emptyList())
                    if (fetchedNames.isNotEmpty()) {
                        accumulatedNames.addAll(0, fetchedNames)
                        publishProgress(stillLoading = true)
                    }
                }
                val primaryMoviesJob = launch {
                    val fetchedPrimary = runCatching {
                        apiClient.quickSuggestPrimaryMovies(trimmed, prefs.safeMode, prefs.language.code)
                    }.getOrDefault(emptyList())
                    if (fetchedPrimary.isNotEmpty()) {
                        accumulatedMovies.addAll(0, fetchedPrimary)
                        publishProgress(stillLoading = true)
                    }
                }
                val secondaryMoviesJob = launch {
                    val fetchedSecondary = runCatching {
                        apiClient.quickSuggestSecondaryMovies(trimmed, prefs.safeMode)
                    }.getOrDefault(emptyList())
                    if (fetchedSecondary.isNotEmpty()) {
                        accumulatedMovies.addAll(fetchedSecondary)
                        publishProgress(stillLoading = true)
                    }
                }
                namesJob.join()
                primaryMoviesJob.join()
                secondaryMoviesJob.join()
            }

            publishProgress(stillLoading = false)
        }
    }

    fun executeSearch(explicitQuery: String? = null) {
        val q = (explicitQuery ?: _exploreState.value.query).trim()
        if (q.isBlank()) {
            resetExploreToHub()
            return
        }
        if (q.startsWith("http", ignoreCase = true) && YouTubeFeedClient.extractVideoId(q) != null) {
            viewModelScope.launch {
                val ytItem = runCatching { apiClient.resolveDirectYouTubeItem(q) }.getOrNull()
                if (ytItem != null) {
                    openMediaDetail(ytItem)
                } else {
                    emitToast("Unable to load YouTube video")
                }
            }
            return
        }
        if (q.startsWith("http", ignoreCase = true) && q.contains("movielinkbd", ignoreCase = true)) {
            val cleanUri = runCatching { Uri.parse(q) }.getOrNull()
            val path = cleanUri?.path.orEmpty().trim()
            val slug = path.trimEnd('/').substringAfterLast('/').ifBlank { q }
            val mediaType = when {
                path.contains("/series/", ignoreCase = true) || path.contains("/tv/", ignoreCase = true) ->
                    MediaCategoryType.SERIES
                path.contains("/anime/", ignoreCase = true) -> MediaCategoryType.ANIME
                path.contains("/drama/", ignoreCase = true) -> MediaCategoryType.DRAMA
                else -> MediaCategoryType.MOVIE
            }
            openMediaDetail(
                MediaItem(
                    id = slug,
                    title = slug.replace('-', ' ').replace('_', ' '),
                    mediaType = mediaType,
                    source = "movielinkbd",
                    detailPath = q
                )
            )
            return
        }
        suggestJob?.cancel()
        exploreCatalogJob?.cancel()
        CineNovaAnalytics.logSearch(q)
        _exploreState.update {
            it.copy(
                query = q,
                hasSubmittedSearch = true,
                suggestions = emptyList(),
                suggestedMovies = emptyList(),
                isSuggestLoading = false,
                selectedPlatform = null,
                selectedCategoryChip = null,
                customSectionActive = false,
                resultSourceFilter = ContentSource.ALL,
                activeCatalogTitle = "Results for \"$q\"",
                itemsState = UiState.Loading,
                page = 1,
                isLoadingMore = false
            )
        }
        exploreCatalogJob = viewModelScope.launch {
            preferencesRepository.addRecentSearch(q)
            val prefs = preferences.value
            val activeScope = _exploreState.value.searchScope
            try {
                val results = when (activeScope) {
                    "YOUTUBE" -> apiClient.searchYouTubeOnly(q, page = 1, sortByLatest = false)
                    "YOUTUBE_NEW" -> apiClient.searchYouTubeOnly(q, page = 1, sortByLatest = true)
                    else -> {
                        val excludeYt = activeScope == "MOVIES"
                        fun filterScope(items: List<MediaItem>): List<MediaItem> =
                            if (!excludeYt) items
                            else items.filterNot { it.source.equals("youtube", ignoreCase = true) || it.id.startsWith("yt_") }

                        val raw = apiClient.searchProgressive(q, 1, prefs.source, prefs.safeMode, prefs.language.code) { partial ->
                            val scopedPartial = filterScope(partial)
                            if (scopedPartial.isNotEmpty()) {
                                _exploreState.update { cur ->
                                    if (cur.query == q && cur.hasSubmittedSearch) {
                                        cur.copy(
                                            itemsState = UiState.Success(scopedPartial),
                                            canLoadMore = scopedPartial.size >= 8
                                        )
                                    } else cur
                                }
                            }
                        }
                        filterScope(raw)
                    }
                }
                _exploreState.update {
                    it.copy(
                        itemsState = UiState.Success(results),
                        canLoadMore = results.size >= 8
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CinePulseApiException) {
                _exploreState.update {
                    it.copy(itemsState = UiState.Error(e.message ?: "Search failed", e.isAuthMissing))
                }
            } catch (e: Exception) {
                _exploreState.update {
                    it.copy(itemsState = UiState.Error(e.localizedMessage ?: "Search failed"))
                }
            }
        }
    }

    fun selectPlatform(platformKey: String?, platformLabel: String) {
        suggestJob?.cancel()
        exploreCatalogJob?.cancel()
        _exploreState.update {
            it.copy(
                query = "",
                hasSubmittedSearch = false,
                suggestions = emptyList(),
                suggestedMovies = emptyList(),
                isSuggestLoading = false,
                selectedPlatform = platformKey,
                selectedPlatformMonth = null,
                availablePlatformMonths = emptyList(),
                selectedCategoryChip = null,
                customSectionActive = false,
                resultSourceFilter = ContentSource.ALL,
                activeCatalogTitle = if (platformKey != null) "$platformLabel Catalog" else "Discover Catalog",
                page = 1,
                isLoadingMore = false
            )
        }
        if (platformKey == null) return

        exploreCatalogJob = viewModelScope.launch {
            val prefs = preferences.value
            _exploreState.update { it.copy(itemsState = UiState.Loading) }
            try {
                val monthlyMetaDef = async {
                    runCatching {
                        apiClient.getPlatformMonthlyCatalog(
                            platform = platformKey,
                            month = "",
                            page = 1,
                            safeMode = prefs.safeMode,
                            lang = prefs.language.code
                        )
                    }.getOrNull()
                }
                val items = apiClient.getPlatformCatalog(
                    platform = platformKey,
                    page = 1,
                    safeMode = prefs.safeMode,
                    lang = prefs.language.code,
                    source = prefs.source
                )
                val months = monthlyMetaDef.await()?.availableMonths.orEmpty().take(12)
                _exploreState.update {
                    it.copy(
                        itemsState = UiState.Success(items),
                        availablePlatformMonths = months,
                        canLoadMore = items.size >= 10
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CinePulseApiException) {
                _exploreState.update {
                    it.copy(itemsState = UiState.Error(e.message ?: "Failed to load platform", e.isAuthMissing))
                }
            } catch (e: Exception) {
                _exploreState.update {
                    it.copy(itemsState = UiState.Error(e.localizedMessage ?: "Failed to load platform"))
                }
            }
        }
    }

    fun selectPlatformMonth(month: String?) {
        val platformKey = _exploreState.value.selectedPlatform ?: return
        exploreCatalogJob?.cancel()
        _exploreState.update {
            it.copy(
                selectedPlatformMonth = month,
                page = 1,
                isLoadingMore = false,
                itemsState = UiState.Loading
            )
        }
        exploreCatalogJob = viewModelScope.launch {
            val prefs = preferences.value
            try {
                val items = if (month.isNullOrBlank()) {
                    apiClient.getPlatformCatalog(
                        platform = platformKey,
                        page = 1,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code,
                        source = prefs.source
                    )
                } else {
                    apiClient.getPlatformMonthlyCatalog(
                        platform = platformKey,
                        month = month,
                        page = 1,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code
                    ).items
                }
                _exploreState.update {
                    it.copy(
                        itemsState = UiState.Success(items),
                        canLoadMore = items.size >= 6
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _exploreState.update {
                    it.copy(itemsState = UiState.Error(e.localizedMessage ?: "Failed to load monthly releases"))
                }
            }
        }
    }

    fun selectExploreCategoryChip(chip: CategoryChip, fallbackItems: List<MediaItem> = emptyList()) {
        val togglingOff = _exploreState.value.selectedCategoryChip?.id == chip.id
        if (togglingOff) {
            resetExploreToHub()
            return
        }
        suggestJob?.cancel()
        exploreCatalogJob?.cancel()
        _exploreState.update {
            it.copy(
                query = "",
                hasSubmittedSearch = false,
                suggestions = emptyList(),
                suggestedMovies = emptyList(),
                isSuggestLoading = false,
                selectedPlatform = null,
                selectedCategoryChip = chip,
                customSectionActive = false,
                resultSourceFilter = ContentSource.ALL,
                activeCatalogTitle = chip.name,
                itemsState = UiState.Loading,
                page = 1,
                isLoadingMore = false
            )
        }
        exploreCatalogJob = viewModelScope.launch {
            val prefs = preferences.value
            try {
                val items = apiClient.getCatalog(chip.path, 1, prefs.source, prefs.safeMode, prefs.language.code)
                    .ifEmpty { fallbackItems }
                _exploreState.update {
                    it.copy(itemsState = UiState.Success(items), canLoadMore = items.size >= 10)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CinePulseApiException) {
                if (fallbackItems.isNotEmpty()) {
                    _exploreState.update { it.copy(itemsState = UiState.Success(fallbackItems), canLoadMore = false) }
                } else {
                    _exploreState.update {
                        it.copy(itemsState = UiState.Error(e.message ?: "Failed to load catalog", e.isAuthMissing))
                    }
                }
            } catch (e: Exception) {
                if (fallbackItems.isNotEmpty()) {
                    _exploreState.update { it.copy(itemsState = UiState.Success(fallbackItems), canLoadMore = false) }
                } else {
                    _exploreState.update {
                        it.copy(itemsState = UiState.Error(e.localizedMessage ?: "Failed to load catalog"))
                    }
                }
            }
        }
    }

    fun updateFilter(category: String? = null, genre: String? = null, year: String? = null) {
        _exploreState.update {
            it.copy(
                query = "",
                hasSubmittedSearch = false,
                selectedPlatform = null,
                selectedCategoryChip = null,
                customSectionActive = false,
                resultSourceFilter = ContentSource.ALL,
                selectedCategory = category ?: it.selectedCategory,
                selectedGenre = genre ?: it.selectedGenre,
                selectedYear = year ?: it.selectedYear,
                activeCatalogTitle = "Discover Catalog"
            )
        }
        loadFilteredCatalog(reset = true)
    }

    fun loadFilteredCatalog(
        reset: Boolean,
        prefsOverride: UserPreferences? = null
    ) {
        val preSnapshot = _exploreState.value
        if (!reset && (preSnapshot.isLoadingMore || !preSnapshot.canLoadMore)) return

        exploreCatalogJob?.cancel()
        exploreCatalogJob = viewModelScope.launch {
            if (reset) {
                _exploreState.update { it.copy(itemsState = UiState.Loading, page = 1, isLoadingMore = false) }
            } else {
                _exploreState.update { it.copy(isLoadingMore = true) }
            }

            val state = _exploreState.value
            val nextPage = if (reset) 1 else state.page + 1
            val prefs = prefsOverride ?: preferences.value

            try {
                val fetched = when {
                    state.query.isNotBlank() -> when (state.searchScope) {
                        "YOUTUBE" -> apiClient.searchYouTubeOnly(state.query, page = nextPage, sortByLatest = false)
                        "YOUTUBE_NEW" -> apiClient.searchYouTubeOnly(state.query, page = nextPage, sortByLatest = true)
                        "MOVIES" -> apiClient.search(state.query, nextPage, prefs.source, prefs.safeMode, prefs.language.code)
                            .filterNot { it.source.equals("youtube", ignoreCase = true) || it.id.startsWith("yt_") }
                        else -> apiClient.search(state.query, nextPage, prefs.source, prefs.safeMode, prefs.language.code)
                    }
                    state.selectedPlatform != null && !state.selectedPlatformMonth.isNullOrBlank() -> apiClient.getPlatformMonthlyCatalog(
                        platform = state.selectedPlatform,
                        month = state.selectedPlatformMonth,
                        page = nextPage,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code
                    ).items
                    state.selectedPlatform != null -> apiClient.getPlatformCatalog(
                        platform = state.selectedPlatform,
                        page = nextPage,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code,
                        source = prefs.source
                    )
                    state.selectedCategoryChip != null -> apiClient.getCatalog(
                        category = state.selectedCategoryChip.path,
                        page = nextPage,
                        source = prefs.source,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code
                    )
                    else -> apiClient.filterCatalog(
                        source = prefs.source,
                        category = state.selectedCategory,
                        genre = state.selectedGenre,
                        year = state.selectedYear,
                        page = nextPage,
                        safeMode = prefs.safeMode,
                        lang = prefs.language.code
                    )
                }
                val currentList = if (reset) emptyList() else (_exploreState.value.itemsState as? UiState.Success)?.data.orEmpty()
                val merged = (currentList + fetched).distinctBy { "${it.source}:${it.id}:${it.title}" }
                _exploreState.update {
                    it.copy(
                        itemsState = UiState.Success(merged),
                        page = nextPage,
                        canLoadMore = fetched.size >= 8 && (reset || merged.size > currentList.size),
                        isLoadingMore = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CinePulseApiException) {
                _exploreState.update {
                    it.copy(
                        itemsState = if (reset) UiState.Error(e.message ?: "Filter failed", e.isAuthMissing) else it.itemsState,
                        isLoadingMore = false
                    )
                }
            } catch (e: Exception) {
                _exploreState.update {
                    it.copy(
                        itemsState = if (reset) UiState.Error(e.localizedMessage ?: "Failed to load catalog") else it.itemsState,
                        isLoadingMore = false
                    )
                }
            }
        }
    }

    private fun buildSportsStreamOptions(match: SportsMatch): List<StreamOption> {
        val rawOptions = if (match.streamOptions.isNotEmpty()) {
            match.streamOptions
        } else if (match.streamUrl.startsWith("http", ignoreCase = true)) {
            val lower = match.streamUrl.lowercase()
            val fmt = when {
                lower.contains(".m3u8") || lower.contains("/hls/") -> "HLS"
                lower.contains(".mpd") -> "DASH"
                lower.contains(".mp4") -> "MP4"
                else -> "HLS"
            }
            listOf(
                StreamOption(
                    id = "sport_stream_${match.id}",
                    label = "Live Channel 1",
                    quality = "HD",
                    url = match.streamUrl,
                    format = fmt
                )
            )
        } else {
            emptyList()
        }

        return rawOptions
            .filter { it.url.startsWith("http", ignoreCase = true) }
            .distinctBy { it.url }
            .map { opt ->
                val headers = LinkedHashMap<String, String>(opt.headers).apply {
                    if (!containsKey("User-Agent")) {
                        put("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                    }
                }
                opt.copy(headers = headers)
            }
    }

    fun openSportsMatch(match: SportsMatch) {
        val options = buildSportsStreamOptions(match)
        if (options.isNotEmpty()) {
            detailJob?.cancel()
            streamJob?.cancel()
            lastSavedProgressMs = -1L

            val sportsItem = MediaItem(
                id = match.id,
                title = "${match.homeTeam} vs ${match.awayTeam}",
                backdropUrl = match.homeLogo.ifBlank { match.awayLogo },
                posterUrl = match.homeLogo.ifBlank { match.awayLogo },
                mediaType = MediaCategoryType.MOVIE,
                source = "sports",
                description = listOf(match.league, match.statusText, match.scoreText)
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
            )
            _detailState.value = DetailUiState(
                selectedItem = sportsItem,
                detailState = UiState.Success(MediaDetail(item = sportsItem, synopsis = sportsItem.description)),
                isMovie = true,
                streams = options,
                selectedStream = options.first(),
                isStreamLoading = false,
                streamError = null,
                resumePositionMs = 0L
            )
        } else {
            toggleReminder(
                MediaItem(
                    id = "sport_${match.id}",
                    title = "${match.homeTeam} vs ${match.awayTeam}",
                    posterUrl = match.homeLogo.ifBlank { match.awayLogo },
                    releaseDate = match.league
                )
            )
            emitToast(
                if (match.isLive) {
                    "Live video feed not available for this match yet"
                } else {
                    "Match hasn't started yet — reminder updated"
                }
            )
        }
    }

    private fun extractAudioTokenFromStream(opt: StreamOption): String {
        val explicit = opt.audioLanguage.trim()
        if (explicit.isNotBlank()) return explicit
        val match = Regex(
            """\b(Hindi|Bengali|Bangla|English|Tamil|Telugu|Malayalam|Kannada|Korean|Japanese|Urdu)\b""",
            RegexOption.IGNORE_CASE
        ).find(opt.label)
        return match?.value?.trim().orEmpty()
    }

    /**
     * Pre-resolves metadata, stream URLs, and stream CDN DNS in the background BEFORE the user
     * taps Play so playback starts immediately from CinePulseApiClient's warm cache.
     */
    fun schedulePrewarmMediaItem(item: MediaItem, initialDelayMs: Long = 600L) {
        if (item.id.isBlank() ||
            item.source.equals("youtube", ignoreCase = true) ||
            item.source.equals("sports", ignoreCase = true) ||
            item.source.equals("direct", ignoreCase = true)
        ) return
        val key = "${item.source.lowercase()}:${item.id}"
        val now = System.currentTimeMillis()
        val last = prewarmedTimestamps[key] ?: 0L
        if (now - last < 150_000L) return
        prewarmedTimestamps[key] = now

        prewarmJob?.cancel()
        prewarmJob = viewModelScope.launch(Dispatchers.IO) {
            if (initialDelayMs > 0L) delay(initialDelayMs)
            // Don't compete with an active player screen
            if (_detailState.value.selectedItem != null) return@launch
            val prefs = preferences.value
            val isMovie = item.mediaType == MediaCategoryType.MOVIE
            val detail = runCatching {
                apiClient.getDetails(item, prefs.safeMode, prefs.language.code)
            }.getOrNull()
            val resolvedItem = detail?.item ?: item
            val resolvedMovie = if (detail != null) {
                detail.seasons.isEmpty() && resolvedItem.mediaType != MediaCategoryType.SERIES
            } else {
                isMovie
            }
            val firstSeason = if (resolvedMovie) 0 else (detail?.seasons?.firstOrNull()?.seasonNumber ?: 1)
            val firstEp = if (resolvedMovie) 0 else (detail?.seasons?.firstOrNull()?.episodes?.firstOrNull()?.episode ?: 1)
            val streams = runCatching {
                apiClient.getStreams(
                    item = resolvedItem,
                    isMovie = resolvedMovie,
                    season = firstSeason,
                    episode = firstEp,
                    lang = prefs.language.code,
                    forceRefresh = false
                ).first
            }.getOrDefault(emptyList()).ifEmpty { detail?.streams.orEmpty() }

            // FastLoad: warm DNS for every ranked host, probe candidates in parallel and remember
            // the winning server so the very first tap starts on the proven source immediately.
            val fastKey = FastLoadCache.key(
                itemId = resolvedItem.id,
                season = firstSeason,
                episode = firstEp,
                isMovie = resolvedMovie,
                langCode = prefs.language.code
            )
            val ranked = FastLoadCache.orderWithRemembered(fastKey, rankCandidateStreams(streams, resolvedItem))
            if (ranked.isEmpty()) return@launch
            val freshRemembered = FastLoadCache.freshStream(fastKey, ranked)
            if (freshRemembered != null &&
                ranked.firstOrNull()?.url == freshRemembered.url &&
                ServerHealthScorer.getScore(freshRemembered.url) >= 40
            ) {
                CineNovaNetworkEngine.prewarmHost(freshRemembered.url)
                return@launch
            }
            val distinctTop = ranked
                .distinctBy { CineNovaNetworkEngine.extractHost(it.url).ifBlank { it.url } }
                .take(5)
            val probeCandidates = if (distinctTop.size >= 2) distinctTop else ranked.take(2)
            val winner = if (probeCandidates.size >= 2) {
                ServerHealthScorer.probeBestStream(
                    candidates = probeCandidates,
                    preferredUrl = FastLoadCache.get(fastKey)?.streamUrl?.takeIf { ranked.firstOrNull()?.url == it },
                    maxProbes = 5,
                    timeoutMs = 2_300L,
                    qualityHoldMs = 650L
                ) ?: ranked.firstOrNull()
            } else {
                probeCandidates.firstOrNull()
            }
            if (winner != null) {
                CineNovaNetworkEngine.prewarmHost(winner.url)
                if (fastKey.isNotBlank()) FastLoadCache.remember(fastKey, winner, verified = true)
            }
        }
    }

    private fun fastLoadKey(item: MediaItem?, season: Int, episode: Int, isMovie: Boolean): String {
        val id = item?.id.orEmpty()
        if (id.isBlank()) return ""
        return FastLoadCache.key(
            itemId = id,
            season = season,
            episode = episode,
            isMovie = isMovie,
            langCode = preferences.value.language.code
        )
    }

    private fun schedulePrewarmNextEpisode(item: MediaItem, currentSeason: Int, currentEpisode: Int) {
        nextEpisodePrewarmJob?.cancel()
        val detail = (_detailState.value.detailState as? UiState.Success)?.data ?: return
        val seasons = detail.seasons
        if (seasons.isEmpty()) return
        val curSeasonIdx = seasons.indexOfFirst { it.seasonNumber == currentSeason }.takeIf { it >= 0 } ?: return
        val curSeasonObj = seasons[curSeasonIdx]
        val curEpIdx = curSeasonObj.episodes.indexOfFirst { it.episode == currentEpisode }
        val nextTarget = when {
            curEpIdx >= 0 && curEpIdx + 1 < curSeasonObj.episodes.size -> {
                val ep = curSeasonObj.episodes[curEpIdx + 1]
                ep.season to ep.episode
            }
            curSeasonIdx + 1 < seasons.size -> {
                seasons[curSeasonIdx + 1].episodes.firstOrNull()?.let { it.season to it.episode }
            }
            else -> null
        } ?: return

        nextEpisodePrewarmJob = viewModelScope.launch(Dispatchers.IO) {
            delay(10_000L)
            if (_detailState.value.selectedItem?.id != item.id) return@launch
            val lang = preferences.value.language.code
            val (nextStreams, _) = runCatching {
                apiClient.getStreams(
                    item = item,
                    isMovie = false,
                    season = nextTarget.first,
                    episode = nextTarget.second,
                    lang = lang,
                    forceRefresh = false
                )
            }.getOrDefault(emptyList<StreamOption>() to emptyList())
            if (nextStreams.isEmpty()) return@launch

            val nextKey = FastLoadCache.key(
                itemId = item.id,
                season = nextTarget.first,
                episode = nextTarget.second,
                isMovie = false,
                langCode = lang
            )
            val rankedNext = FastLoadCache.orderWithRemembered(nextKey, rankCandidateStreams(nextStreams, item))
            if (rankedNext.isEmpty()) return@launch
            val freshRemembered = FastLoadCache.freshStream(nextKey, rankedNext)
            if (freshRemembered != null &&
                rankedNext.firstOrNull()?.url == freshRemembered.url &&
                ServerHealthScorer.getScore(freshRemembered.url) >= 40
            ) {
                CineNovaNetworkEngine.prewarmHost(freshRemembered.url)
                return@launch
            }
            // Resolution + parallel probe of the next episode now: when the current episode ends,
            // the next one opens on the already-verified winning server with near-zero wait.
            val distinctNext = rankedNext
                .distinctBy { CineNovaNetworkEngine.extractHost(it.url).ifBlank { it.url } }
                .take(5)
            val probeCandidates = if (distinctNext.size >= 2) distinctNext else rankedNext.take(2)
            val winner = if (probeCandidates.size >= 2) {
                ServerHealthScorer.probeBestStream(
                    candidates = probeCandidates,
                    preferredUrl = FastLoadCache.get(nextKey)?.streamUrl?.takeIf { rankedNext.firstOrNull()?.url == it },
                    maxProbes = 4,
                    timeoutMs = 2_100L,
                    qualityHoldMs = 500L
                ) ?: rankedNext.firstOrNull()
            } else {
                probeCandidates.firstOrNull()
            }
            if (winner != null && _detailState.value.selectedItem?.id == item.id) {
                CineNovaNetworkEngine.prewarmHost(winner.url)
                FastLoadCache.remember(nextKey, winner, verified = true)
            }
        }
    }

    private fun rankCandidateStreams(streams: List<StreamOption>, item: MediaItem? = null): List<StreamOption> {
        if (streams.isEmpty()) return emptyList()
        val savedAudio = item?.let { preferencesRepository.getResumeAudioHint(it.id, it.title)?.audioLabel }.orEmpty()
        val preferredAudioRaw = savedAudio.ifBlank { item?.languageBadge.orEmpty() }.trim()
        val inferredFromTitle = item?.let { CinePulseJsonParser.inferDubLabel(it.title, preferredAudioRaw) }.orEmpty()
        val effectiveAudioLabel = when {
            preferredAudioRaw.isNotBlank() &&
                !preferredAudioRaw.equals("Original audio", ignoreCase = true) &&
                !preferredAudioRaw.equals("Multi Dub", ignoreCase = true) &&
                !preferredAudioRaw.equals("Multi audio", ignoreCase = true) -> preferredAudioRaw
            else -> inferredFromTitle
        }
        val audioToken = effectiveAudioLabel
            .takeUnless {
                it.equals("Original audio", ignoreCase = true) ||
                    it.equals("Multi Dub", ignoreCase = true) ||
                    it.equals("Multi audio", ignoreCase = true)
            }
            ?.removeSuffix(" dub")
            ?.removeSuffix(" Dub")
            ?.removeSuffix(" audio")
            ?.trim()
            .orEmpty()

        val exactAudioMatched = if (audioToken.isNotBlank() && !audioToken.equals("dual", ignoreCase = true)) {
            streams.filter { opt ->
                opt.audioLanguage.contains(audioToken, ignoreCase = true) ||
                    opt.label.contains(audioToken, ignoreCase = true)
            }
        } else {
            emptyList()
        }
        val dualMatched = if (audioToken.isNotBlank() && exactAudioMatched.isEmpty()) {
            streams.filter { opt ->
                opt.audioLanguage.contains("dual", ignoreCase = true) ||
                    opt.audioLanguage.contains("multi", ignoreCase = true) ||
                    opt.label.contains("dual", ignoreCase = true) ||
                    opt.label.contains("multi", ignoreCase = true)
            }
        } else {
            emptyList()
        }
        val audioMatched = exactAudioMatched.ifEmpty { dualMatched }
        val primaryPool = audioMatched.ifEmpty { streams }
        val preferred = preferences.value.preferredQuality.trim()
        val rankedPrimary = HardwareCodecCapabilities.rankStreamsForDevice(
            streams = primaryPool,
            preferredQuality = preferred,
            isTvDevice = isTvDevice
        )
        val combined = if (audioMatched.isEmpty() || audioMatched.size == streams.size) {
            rankedPrimary
        } else {
            val remainder = HardwareCodecCapabilities.rankStreamsForDevice(
                streams = streams.filter { it !in audioMatched },
                preferredQuality = preferred,
                isTvDevice = isTvDevice
            )
            rankedPrimary + remainder
        }
        val (previewOnly, fullLength) = combined.partition { it.label.contains("15m Preview", ignoreCase = true) }
        return if (fullLength.isNotEmpty() && previewOnly.isNotEmpty()) fullLength + previewOnly else combined
    }

    private fun pickPreferredStream(streams: List<StreamOption>, item: MediaItem? = null): StreamOption? {
        return rankCandidateStreams(streams, item).firstOrNull()
    }

    fun openMediaDetail(
        item: MediaItem,
        initialSeason: Int = 1,
        initialEpisode: Int = 1,
        resumeMs: Long = 0L,
        directStreamUrl: String = "",
        explicitEpisodeSelection: Boolean = false
    ) {
        val resumeHint = preferencesRepository.getResumeAudioHint(item.id, item.title)
        val effectiveItem = if (resumeHint != null) {
            val useSavedDub = resumeHint.dubSubjectId.isNotBlank() && resumeHint.dubSubjectId != item.id
            item.copy(
                id = if (useSavedDub) resumeHint.dubSubjectId else item.id,
                detailPath = when {
                    useSavedDub && resumeHint.dubDetailPath.isNotBlank() -> resumeHint.dubDetailPath
                    item.detailPath.isNotBlank() -> item.detailPath
                    else -> resumeHint.detailPath
                },
                languageBadge = resumeHint.audioLabel.ifBlank { item.languageBadge }
            )
        } else {
            item
        }
        openHydratedMediaDetail(
            item = effectiveItem,
            initialSeason = initialSeason,
            initialEpisode = initialEpisode,
            resumeMs = resumeMs,
            directStreamUrl = directStreamUrl,
            explicitEpisodeSelection = explicitEpisodeSelection
        )
    }

    private fun openHydratedMediaDetail(
        item: MediaItem,
        initialSeason: Int,
        initialEpisode: Int,
        resumeMs: Long,
        directStreamUrl: String,
        explicitEpisodeSelection: Boolean
    ) {
        val reqSeq = ++activeDetailSeq
        curatedShelvesJob?.cancel()
        detailJob?.cancel()
        streamJob?.cancel()
        captionResolveJob?.cancel()
        CineNovaAnalytics.logMediaOpen(item.title, item.mediaType.label, item.source)
        userDisabledCaptionForSession = false
        userPinnedCaptionId = null
        lastSavedProgressMs = -1L
        if (item.detailPath.isNotBlank() || item.languageBadge.isNotBlank()) {
            preferencesRepository.saveResumeAudioHint(
                contentId = item.id,
                title = item.title,
                detailPath = item.detailPath,
                audioLabel = item.languageBadge
            )
        }

        val historyMatch = (historyState.value as? UiState.Success)?.data?.firstOrNull {
            it.id == sanitizeLocalDocId(item.id, item.title) || it.contentId == item.id
        }
        val initialIsMovie = item.mediaType == MediaCategoryType.MOVIE
        val titleSeasonHint = if (!initialIsMovie) {
            Regex("""(?i)(?:\bS|\bSeason\s*)(\d{1,2})\b""")
                .find(item.title)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
                ?.takeIf { it in 1..60 }
        } else {
            null
        }
        val useExplicit = explicitEpisodeSelection || resumeMs > 0L || initialSeason > 1 || initialEpisode > 1
        val startSeason = when {
            useExplicit -> initialSeason.coerceAtLeast(1)
            titleSeasonHint != null -> titleSeasonHint
            else -> historyMatch?.season?.coerceAtLeast(1) ?: 1
        }
        val startEpisode = when {
            useExplicit -> initialEpisode.coerceAtLeast(1)
            titleSeasonHint != null && historyMatch?.season != titleSeasonHint -> 1
            else -> historyMatch?.episode?.coerceAtLeast(1) ?: 1
        }
        val rawSavedPos = when {
            resumeMs > 0L -> resumeMs
            titleSeasonHint != null && historyMatch?.season != titleSeasonHint -> 0L
            else -> historyMatch?.positionMs ?: 0L
        }
        val savedDuration = historyMatch?.durationMs ?: 0L
        val isNearEndCredits = savedDuration > 60_000L && rawSavedPos >= (savedDuration * 95L) / 100L
        val startPos = if (resumeMs <= 0L && isNearEndCredits) 0L else rawSavedPos.coerceAtLeast(0L)
        lastSavedProgressMs = startPos

        // Security: only trust explicit internal directStreamUrl (e.g. sports/offline), never an external
        // cinenova://watch deep-link supplying source="direct" with an arbitrary untrusted URL!
        val effectiveDirectStreamUrl = directStreamUrl.trim()
        val directUri = android.net.Uri.parse(effectiveDirectStreamUrl)
        val isValidDirectHttpUrl = (directUri.scheme.equals("http", ignoreCase = true) ||
            directUri.scheme.equals("https", ignoreCase = true)) &&
            !directUri.host.isNullOrBlank()
        if (isValidDirectHttpUrl) {
            val lower = effectiveDirectStreamUrl.lowercase()
            val detectedFormat = when {
                lower.contains(".m3u8") || lower.contains("/hls/") -> "HLS"
                lower.contains(".mpd") -> "DASH"
                lower.contains(".mp4") -> "MP4"
                item.source.equals("sports", ignoreCase = true) -> "HLS"
                else -> "MP4"
            }
            val directHeaders = buildMap {
                put("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                if (effectiveDirectStreamUrl.contains("hakunaymatata.com", ignoreCase = true) ||
                    effectiveDirectStreamUrl.contains("aoneroom.com", ignoreCase = true)
                ) {
                    put("Referer", MovieBoxDirectClient.DEFAULT_REFERER)
                }
            }
            val directOption = StreamOption(
                id = "direct_${item.id}",
                label = "Live Stream • HD",
                quality = "HD",
                url = effectiveDirectStreamUrl,
                format = detectedFormat,
                headers = directHeaders
            )
            _detailState.value = DetailUiState(
                selectedItem = item,
                detailState = UiState.Success(MediaDetail(item = item, synopsis = item.description)),
                isMovie = true,
                streams = listOf(directOption),
                selectedStream = directOption,
                isStreamLoading = false,
                resumePositionMs = startPos
            )
            return
        }

        // Instant 0ms start for YouTube videos (mount player immediately; fetch "More Like This" in background!)
        if (item.source.equals("youtube", ignoreCase = true) || item.id.startsWith("yt_")) {
            val instantDetail = apiClient.buildInstantYouTubeDetail(item)
            _detailState.value = DetailUiState(
                selectedItem = instantDetail.item,
                detailState = UiState.Success(instantDetail),
                isMovie = true,
                streams = instantDetail.streams,
                selectedStream = instantDetail.streams.firstOrNull(),
                isStreamLoading = false,
                resumePositionMs = startPos
            )
            detailJob = viewModelScope.launch {
                launch {
                    val relatedYt = apiClient.fetchYouTubeRelated(instantDetail.item, maxResults = 12)
                    if (relatedYt.isNotEmpty() && _detailState.value.selectedItem?.id == instantDetail.item.id) {
                        _detailState.update { cur ->
                            val existing = (cur.detailState as? UiState.Success)?.data ?: instantDetail
                            cur.copy(detailState = UiState.Success(existing.copy(related = relatedYt)))
                        }
                    }
                }
                launch {
                    val extras = apiClient.fetchYouTubeVideoExtras(instantDetail.item, maxComments = 25)
                    if (extras != null && _detailState.value.selectedItem?.id == instantDetail.item.id) {
                        _detailState.update { cur ->
                            val existing = (cur.detailState as? UiState.Success)?.data ?: instantDetail
                            val updatedItem = if (existing.item.viewCountText.isBlank() && extras.viewCountText.isNotBlank()) {
                                existing.item.copy(viewCountText = extras.viewCountText)
                            } else {
                                existing.item
                            }
                            cur.copy(
                                selectedItem = updatedItem,
                                detailState = UiState.Success(
                                    existing.copy(
                                        item = updatedItem,
                                        comments = extras.comments,
                                        totalCommentsCount = maxOf(extras.totalCommentsCount, extras.comments.size)
                                    )
                                )
                            )
                        }
                    }
                }
            }
            return
        }

        _detailState.value = DetailUiState(
            selectedItem = item,
            detailState = UiState.Loading,
            isMovie = initialIsMovie,
            selectedSeason = startSeason,
            selectedEpisode = startEpisode,
            isStreamLoading = true,
            resumePositionMs = startPos
        )

        val speculativeSe = if (initialIsMovie) 0 else startSeason
        val speculativeEp = if (initialIsMovie) 0 else startEpisode
        val speculativeStarted = item.id.isNotBlank() && (item.id.all(Char::isDigit) || item.detailPath.isNotBlank() || item.source.equals("movielinkbd", ignoreCase = true))
        if (speculativeStarted) {
            loadStreamForEpisode(
                item = item,
                season = speculativeSe,
                episode = speculativeEp,
                isMovie = initialIsMovie
            )
        }

        detailJob = viewModelScope.launch {
            val prefs = preferences.value
            try {
                val detail = apiClient.getDetails(item, prefs.safeMode, prefs.language.code)
                if (activeDetailSeq != reqSeq) return@launch
                if (detail.item.detailPath.isNotBlank() || detail.item.languageBadge.isNotBlank()) {
                    preferencesRepository.saveResumeAudioHint(
                        contentId = detail.item.id,
                        title = detail.item.title,
                        detailPath = detail.item.detailPath,
                        audioLabel = detail.item.languageBadge
                    )
                }
                val resolvedIsMovie = detail.seasons.isEmpty() &&
                    detail.item.mediaType != MediaCategoryType.SERIES
                val firstSeasonNum = detail.seasons.firstOrNull()?.seasonNumber ?: 1
                val firstEpNum = detail.seasons.firstOrNull()?.episodes?.firstOrNull()?.episode ?: 1
                val effectiveSeason = if (resolvedIsMovie) 0 else if (detail.seasons.any { it.seasonNumber == startSeason }) startSeason else firstSeasonNum
                val rawEffectiveEp = if (resolvedIsMovie) 0 else if (useExplicit || startEpisode > 1) startEpisode else firstEpNum
                val targetSeasonObj = detail.seasons.firstOrNull { it.seasonNumber == effectiveSeason }
                val effectiveEpisode = if (resolvedIsMovie) 0 else if (
                    targetSeasonObj != null &&
                    targetSeasonObj.episodes.isNotEmpty() &&
                    targetSeasonObj.episodes.none { it.episode == rawEffectiveEp }
                ) {
                    targetSeasonObj.episodes.first().episode
                } else {
                    rawEffectiveEp
                }

                _detailState.update {
                    it.copy(
                        selectedItem = detail.item,
                        detailState = UiState.Success(detail),
                        isMovie = resolvedIsMovie,
                        selectedSeason = effectiveSeason.coerceAtLeast(1),
                        selectedEpisode = effectiveEpisode.coerceAtLeast(1)
                    )
                }

                val currentStreams = _detailState.value.streams
                val missingInitialPath = item.detailPath.isBlank() || item.detailPath.equals("movie", ignoreCase = true)
                val resolvedRealPath = detail.item.detailPath.isNotBlank() && !detail.item.detailPath.equals("movie", ignoreCase = true)
                val paramsMismatch = speculativeStarted && (
                    resolvedIsMovie != initialIsMovie ||
                        effectiveSeason != speculativeSe ||
                        effectiveEpisode != speculativeEp ||
                        (currentStreams.isEmpty() && missingInitialPath && resolvedRealPath)
                    )

                val canUseEmbeddedStreams = detail.streams.isNotEmpty() &&
                    currentStreams.isEmpty() &&
                    (resolvedIsMovie || (effectiveSeason == firstSeasonNum && effectiveEpisode == firstEpNum))

                if (paramsMismatch) {
                    loadStreamForEpisode(
                        item = detail.item,
                        season = effectiveSeason,
                        episode = effectiveEpisode,
                        isMovie = resolvedIsMovie,
                        fallbackStreams = detail.streams
                    )
                } else if (canUseEmbeddedStreams && (!speculativeStarted || !_detailState.value.isStreamLoading)) {
                    val orderedEmbedded = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(detail.captions)
                    val isAnimeTitle = detail.item.mediaType == MediaCategoryType.ANIME ||
                        detail.item.genres.any { it.equals("anime", ignoreCase = true) }
                    val initialAutoCap = if (!userDisabledCaptionForSession) {
                        BanglaSubtitleEngine.pickPreferredBanglaTrack(orderedEmbedded)
                            ?: if (isAnimeTitle) orderedEmbedded.firstOrNull { BanglaSubtitleEngine.isEnglishTrack(it) } else null
                    } else {
                        null
                    }
                    _detailState.update {
                        it.copy(
                            streams = detail.streams,
                            selectedStream = pickPreferredStream(detail.streams, detail.item),
                            captions = orderedEmbedded,
                            selectedCaption = initialAutoCap,
                            isStreamLoading = false,
                            streamError = null
                        )
                    }
                    if (!userDisabledCaptionForSession) {
                        startBanglaCaptionResolution(
                            item = detail.item,
                            season = effectiveSeason,
                            episode = effectiveEpisode,
                            isMovie = resolvedIsMovie,
                            initialCaptions = orderedEmbedded,
                            streams = detail.streams
                        )
                    }
                } else if (!speculativeStarted || (currentStreams.isEmpty() && !_detailState.value.isStreamLoading)) {
                    loadStreamForEpisode(
                        item = detail.item,
                        season = effectiveSeason,
                        episode = effectiveEpisode,
                        isMovie = resolvedIsMovie,
                        fallbackStreams = detail.streams
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CinePulseApiException) {
                if (activeDetailSeq != reqSeq) return@launch
                _detailState.update {
                    it.copy(
                        detailState = UiState.Error(e.message ?: "Failed to load details", e.isAuthMissing),
                        isStreamLoading = if (streamJob?.isActive == true) it.isStreamLoading else false
                    )
                }
            } catch (e: Exception) {
                if (activeDetailSeq != reqSeq) return@launch
                _detailState.update {
                    it.copy(
                        detailState = UiState.Error(e.localizedMessage ?: "Failed to load details"),
                        isStreamLoading = if (streamJob?.isActive == true) it.isStreamLoading else false
                    )
                }
            }
        }
    }

    fun switchDubLanguage(dub: DubOption) {
        val current = _detailState.value
        val currentItem = current.selectedItem ?: return
        if (dub.subjectId.isNotBlank() && dub.subjectId != currentItem.id) {
            val targetPath = dub.detailPath.ifBlank { currentItem.detailPath }
            // Remember user's chosen dub for BOTH original subject and dub subject across Continue Watching / Home
            preferencesRepository.saveResumeAudioHint(
                contentId = currentItem.id,
                title = currentItem.title,
                detailPath = targetPath,
                audioLabel = dub.label,
                dubSubjectId = dub.subjectId,
                dubDetailPath = targetPath
            )
            preferencesRepository.saveResumeAudioHint(
                contentId = dub.subjectId,
                title = currentItem.title,
                detailPath = targetPath,
                audioLabel = dub.label,
                dubSubjectId = dub.subjectId,
                dubDetailPath = targetPath
            )
            val cleanedTitle = currentItem.title
                .replace(Regex("""\s*\[[^]]*(?:dub|sub|hindi|english|bengali|bangla|tamil|telugu|dual|multi)[^]]*]""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*\([^)]*(?:dub|sub|hindi|english|bengali|bangla|tamil|telugu|dual|multi)[^)]*\)""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { currentItem.title }
            val targetItem = currentItem.copy(
                id = dub.subjectId,
                title = cleanedTitle,
                detailPath = targetPath,
                languageBadge = dub.label
            )
            val resumeMs = if (lastSavedProgressMs > 0L) lastSavedProgressMs else current.resumePositionMs
            emitToast("Switching to ${dub.label}…")
            openMediaDetail(
                item = targetItem,
                initialSeason = current.selectedSeason,
                initialEpisode = current.selectedEpisode,
                resumeMs = resumeMs,
                explicitEpisodeSelection = true
            )
            return
        }
        val langToken = dub.label
            .replace(Regex("""(?i)\s+(?:dub|sub|audio)$"""), "")
            .trim()
        preferencesRepository.saveResumeAudioHint(
            contentId = currentItem.id,
            title = currentItem.title,
            detailPath = currentItem.detailPath,
            audioLabel = dub.label
        )
        // Always update UI selected dub state so dropdown/sheet reflects user's choice immediately
        _detailState.update { st ->
            val curDetail = (st.detailState as? UiState.Success)?.data
            val updatedDetailState = if (curDetail != null && curDetail.dubs.isNotEmpty()) {
                UiState.Success(
                    curDetail.copy(
                        dubs = curDetail.dubs.map { opt ->
                            opt.copy(isCurrent = opt.label.equals(dub.label, ignoreCase = true))
                        }
                    )
                )
            } else {
                st.detailState
            }
            st.copy(
                selectedItem = st.selectedItem?.copy(languageBadge = dub.label),
                detailState = updatedDetailState
            )
        }
        val matchingStream = current.streams.firstOrNull { opt ->
            langToken.isNotBlank() && (
                opt.audioLanguage.contains(langToken, ignoreCase = true) ||
                    opt.label.contains(langToken, ignoreCase = true)
                )
        }
        if (matchingStream != null && matchingStream.url != current.selectedStream?.url) {
            selectStreamOption(matchingStream)
            emitToast("Audio: ${dub.label}")
        }
    }

    fun selectEpisode(season: Int, episode: Int) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        // If playing offline downloads, switch straight to the downloaded episode without touching the network!
        if (current.selectedStream?.format.equals("OFFLINE", ignoreCase = true)) {
            val targetKey = item.title.trim().lowercase()
            val offlineMatch = downloadsState.value.firstOrNull { dl ->
                dl.status == DownloadStatus.COMPLETED &&
                    isOfflinePathAvailable(dl.localFilePath) &&
                    (dl.contentId == item.id || dl.title.trim().lowercase() == targetKey) &&
                    dl.season == season &&
                    dl.episode == episode
            }
            if (offlineMatch != null) {
                openOfflineDownload(offlineMatch)
                return
            }
        }
        captionResolveJob?.cancel()
        userPinnedCaptionId = null
        val epKey = com.example.data.local.buildEpisodeProgressKey(item.id, item.title, season, episode)
        val epSaved = _episodeProgress.value[epKey]
        val historyMatch = (historyState.value as? UiState.Success)?.data?.firstOrNull {
            (it.id == sanitizeLocalDocId(item.id, item.title) || it.contentId == item.id) &&
                it.season == season &&
                it.episode == episode
        }
        // Pick whichever of local per-episode progress vs synced WatchHistory has the newer timestamp
        val preferHistory = historyMatch != null &&
            (epSaved == null || historyMatch.updatedAtMillis > epSaved.updatedAtMillis)
        val savedPos = if (preferHistory && historyMatch != null) {
            val finished = historyMatch.durationMs > 60_000L && historyMatch.positionMs >= (historyMatch.durationMs * 95L) / 100L
            if (finished) 0L else historyMatch.positionMs.coerceAtLeast(0L)
        } else {
            epSaved?.let { e ->
                val finished = e.durationMs > 60_000L && e.positionMs >= (e.durationMs * 95L) / 100L
                if (finished) 0L else e.positionMs.coerceAtLeast(0L)
            } ?: 0L
        }
        lastSavedProgressMs = savedPos
        // Guard against old player onDispose writing previous episode's timestamp onto the newly selected episode
        _detailState.update {
            it.copy(
                isMovie = false,
                selectedSeason = season,
                selectedEpisode = episode,
                resumePositionMs = savedPos,
                selectedStream = null
            )
        }
        loadStreamForEpisode(item, season, episode, isMovie = false)
    }

    fun playNextEpisodeIfAvailable(): Boolean {
        val current = _detailState.value
        if (current.isMovie) return false
        val detail = (current.detailState as? UiState.Success)?.data ?: return false
        val seasons = detail.seasons
        if (seasons.isEmpty()) return false
        val curSeasonIdx = seasons.indexOfFirst { it.seasonNumber == current.selectedSeason }.takeIf { it >= 0 } ?: 0
        val curSeason = seasons[curSeasonIdx]
        val curEpIdx = curSeason.episodes.indexOfFirst { it.episode == current.selectedEpisode }
        if (curEpIdx >= 0 && curEpIdx + 1 < curSeason.episodes.size) {
            val nextEp = curSeason.episodes[curEpIdx + 1]
            selectEpisode(curSeason.seasonNumber, nextEp.episode)
            emitToast("Playing S${curSeason.seasonNumber} E${nextEp.episode}")
            return true
        }
        if (curSeasonIdx + 1 < seasons.size) {
            val nextSeason = seasons[curSeasonIdx + 1]
            val firstEp = nextSeason.episodes.firstOrNull() ?: return false
            selectEpisode(nextSeason.seasonNumber, firstEp.episode)
            emitToast("Playing S${nextSeason.seasonNumber} E${firstEp.episode}")
            return true
        }
        return false
    }

    fun loadStreamForEpisode(
        item: MediaItem,
        season: Int,
        episode: Int,
        isMovie: Boolean = _detailState.value.isMovie,
        fallbackStreams: List<StreamOption> = emptyList(),
        forceRefresh: Boolean = false
    ) {
        val reqSeq = activeDetailSeq
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            _detailState.update { it.copy(isStreamLoading = true, streamError = null) }
            try {
                val lang = preferences.value.language.code
                val (fetchedStreams, captions) = apiClient.getStreams(
                    item = item,
                    isMovie = isMovie,
                    season = season,
                    episode = episode,
                    lang = lang,
                    forceRefresh = forceRefresh
                )
                if (activeDetailSeq != reqSeq) return@launch
                val detailFallback = fallbackStreams.ifEmpty {
                    (_detailState.value.detailState as? UiState.Success)?.data?.streams.orEmpty()
                }
                val resolvedStreams = fetchedStreams.ifEmpty { detailFallback }
                val fastKey = FastLoadCache.key(item.id, season, episode, isMovie, lang)
                val rememberedEntry = FastLoadCache.get(fastKey)
                val rankedStreams = FastLoadCache.orderWithRemembered(fastKey, rankCandidateStreams(resolvedStreams, item))
                val freshRemembered = FastLoadCache.freshStream(fastKey, rankedStreams)
                    ?.takeIf { stream ->
                        ServerHealthScorer.getScore(stream.url) >= 40 &&
                            rankedStreams.firstOrNull()?.url == stream.url
                    }
                val fullLengthPool = rankedStreams.filterNot { it.label.contains("15m Preview", ignoreCase = true) }
                val probePool = fullLengthPool.ifEmpty { rankedStreams }
                val selectedBest = when {
                    probePool.isEmpty() -> null
                    freshRemembered != null && (fullLengthPool.isEmpty() || !freshRemembered.label.contains("15m Preview", ignoreCase = true)) -> {
                        // Verified recently (e.g. by next-episode/pre-open FastLoad prefetch) -> zero probe wait
                        withContext(Dispatchers.IO) { CineNovaNetworkEngine.prewarmHost(freshRemembered.url) }
                        freshRemembered
                    }
                    else -> {
                        // Instant-Start: if rank #0 stream has a healthy score (>= 65), hand it directly to ExoPlayer
                        // with 0ms blocking probe wait! Only run a fast parallel probe when top host is degraded.
                        val topCandidate = probePool.first()
                        val topScore = ServerHealthScorer.getScore(topCandidate.url)
                        if (topScore >= 65) {
                            withContext(Dispatchers.IO) { CineNovaNetworkEngine.prewarmHost(topCandidate.url) }
                            topCandidate
                        } else {
                            val distinctHostTop = probePool
                                .distinctBy { CineNovaNetworkEngine.extractHost(it.url).ifBlank { it.url } }
                                .take(4)
                            val probeCandidates = if (distinctHostTop.size >= 2) distinctHostTop else probePool.take(2)
                            if (probeCandidates.size >= 2) {
                                ServerHealthScorer.probeBestStream(
                                    candidates = probeCandidates,
                                    preferredUrl = rememberedEntry?.streamUrl?.takeIf { probePool.firstOrNull()?.url == it },
                                    maxProbes = 3,
                                    timeoutMs = 1_200L,
                                    qualityHoldMs = 350L
                                ) ?: topCandidate
                            } else {
                                withContext(Dispatchers.IO) { CineNovaNetworkEngine.prewarmHost(topCandidate.url) }
                                topCandidate
                            }
                        }
                    }
                }
                if (activeDetailSeq != reqSeq) return@launch
                if (selectedBest != null && fastKey.isNotBlank() &&
                    !selectedBest.label.contains("15m Preview", ignoreCase = true)
                ) {
                    FastLoadCache.remember(fastKey, selectedBest, verified = true)
                }
                if (rankedStreams.isNotEmpty() && fullLengthPool.isEmpty()) {
                    emitToast("This title is VIP-locked on MovieBox (15 min preview only). Checking backup servers via Server menu.")
                }

                val orderedCaptions = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(captions)
                val isAnimeTitle = item.mediaType == MediaCategoryType.ANIME ||
                    item.genres.any { it.equals("anime", ignoreCase = true) }
                val initialAutoCap = if (!userDisabledCaptionForSession) {
                    BanglaSubtitleEngine.pickPreferredBanglaTrack(orderedCaptions)
                        ?: if (isAnimeTitle) orderedCaptions.firstOrNull { BanglaSubtitleEngine.isEnglishTrack(it) } else null
                } else {
                    null
                }
                _detailState.update {
                    it.copy(
                        streams = rankedStreams,
                        selectedStream = selectedBest,
                        failedStreamUrls = emptySet(),
                        captions = orderedCaptions,
                        selectedCaption = initialAutoCap,
                        isStreamLoading = false,
                        streamError = if (rankedStreams.isEmpty()) {
                            if (isMovie) {
                                "No playable stream available yet for this movie."
                            } else {
                                "No playable stream found for S${season} E${episode}. Try another episode."
                            }
                        } else {
                            null
                        }
                    )
                }

                if (rankedStreams.isNotEmpty() && !isMovie) {
                    schedulePrewarmNextEpisode(item, season, episode)
                }

                if (rankedStreams.isNotEmpty() && !userDisabledCaptionForSession) {
                    startBanglaCaptionResolution(
                        item = item,
                        season = season,
                        episode = episode,
                        isMovie = isMovie,
                        initialCaptions = orderedCaptions,
                        streams = rankedStreams
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (activeDetailSeq != reqSeq) return@launch
                _detailState.update {
                    it.copy(
                        isStreamLoading = false,
                        streamError = e.localizedMessage ?: "Failed to fetch stream URL"
                    )
                }
            }
        }
    }

    fun selectStreamOption(option: StreamOption) {
        val curState = _detailState.value
        val curItem = curState.selectedItem
        if (curItem != null) {
            val audioToken = extractAudioTokenFromStream(option)
            if (audioToken.isNotBlank() || curItem.detailPath.isNotBlank()) {
                preferencesRepository.saveResumeAudioHint(
                    contentId = curItem.id,
                    title = curItem.title,
                    detailPath = curItem.detailPath,
                    audioLabel = audioToken
                )
            }
            // Remember the user's manual server pick for this exact title/episode (FastLoad memory).
            val key = fastLoadKey(curItem, curState.selectedSeason, curState.selectedEpisode, curState.isMovie)
            if (key.isNotBlank()) {
                FastLoadCache.remember(key, option, verified = false, pinned = true)
            }
        }
        _detailState.update {
            it.copy(
                selectedStream = option,
                resumePositionMs = lastSavedProgressMs.takeIf { pos -> pos > 0L } ?: it.resumePositionMs,
                failedStreamUrls = it.failedStreamUrls - option.url
            )
        }
    }

    fun refreshCurrentStream() {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        if (item.source.equals("sports", ignoreCase = true)) {
            streamJob?.cancel()
            streamJob = viewModelScope.launch {
                _detailState.update { it.copy(isStreamLoading = true, streamError = null) }
                val refreshedMatches = runCatching { apiClient.getSportsMatches() }.getOrDefault(emptyList())
                val matched = refreshedMatches.firstOrNull { m ->
                    m.id == item.id || "${m.homeTeam} vs ${m.awayTeam}".equals(item.title, ignoreCase = true)
                }
                val freshOptions = matched?.let { buildSportsStreamOptions(it) }.orEmpty()
                if (freshOptions.isNotEmpty()) {
                    _detailState.update {
                        it.copy(
                            streams = freshOptions,
                            selectedStream = freshOptions.first(),
                            failedStreamUrls = emptySet(),
                            isStreamLoading = false,
                            streamError = null
                        )
                    }
                    emitToast("Refreshed live sports channel")
                } else {
                    _detailState.update {
                        it.copy(
                            isStreamLoading = false,
                            streamError = "Live stream is temporarily unavailable. Try another match or retry shortly."
                        )
                    }
                }
            }
            return
        }
        apiClient.rotateDirectHost()
        loadStreamForEpisode(
            item = item,
            season = current.selectedSeason,
            episode = current.selectedEpisode,
            isMovie = current.isMovie,
            forceRefresh = true
        )
    }

    /**
     * Host-aware stream failover:
     * - On HTTP 429 (CDN rate-limit), marks ALL streams on that exact throttled host as failed
     *   and ONLY auto-switches to a stream on a DIFFERENT host.
     */
    fun fallbackToNextStream(failedStream: StreamOption, httpCode: Int? = null): Boolean {
        ServerHealthScorer.recordFailure(failedStream.url, httpCode)
        FastLoadCache.forgetUrl(failedStream.url)
        val current = _detailState.value
        val failedHost = runCatching { Uri.parse(failedStream.url).host?.lowercase().orEmpty() }.getOrDefault("")
        val sameHostUrls = if (httpCode == 429 && failedHost.isNotBlank()) {
            current.streams
                .filter { runCatching { Uri.parse(it.url).host?.lowercase().orEmpty() }.getOrDefault("") == failedHost }
                .map { it.url }
                .toSet()
        } else {
            emptySet()
        }
        val updatedFailed = current.failedStreamUrls + failedStream.url + sameHostUrls
        val remaining = rankCandidateStreams(
            streams = current.streams.filter { it.url !in updatedFailed },
            item = current.selectedItem
        )

        val nonMovieBoxCandidate = if (httpCode == 451) {
            remaining.firstOrNull { candidate ->
                !CinePulseJsonParser.isMovieBoxCdnUrl(candidate.url)
            }
        } else {
            null
        }
        val differentHostCandidate = remaining.firstOrNull { candidate ->
            val candidateHost = runCatching { Uri.parse(candidate.url).host?.lowercase().orEmpty() }.getOrDefault("")
            candidateHost.isNotBlank() && candidateHost != failedHost
        }
        val next = when {
            httpCode == 451 -> nonMovieBoxCandidate
            httpCode == 429 && failedHost.isNotBlank() -> differentHostCandidate
            else -> differentHostCandidate ?: remaining.firstOrNull()
        }

        return if (next != null) {
            val fastKey = fastLoadKey(current.selectedItem, current.selectedSeason, current.selectedEpisode, current.isMovie)
            if (fastKey.isNotBlank() && !next.url.equals(failedStream.url, ignoreCase = true)) {
                FastLoadCache.remember(fastKey, next, verified = false, pinned = false)
            }
            _detailState.update {
                it.copy(
                    failedStreamUrls = updatedFailed,
                    selectedStream = next
                )
            }
            val switchMsg = when (httpCode) {
                451 -> "Notice video skipped — switching to ${next.label}…"
                402 -> "15 min preview detected — trying full server (${next.label})…"
                else -> "Switching server to ${next.label}…"
            }
            emitToast(switchMsg)
            true
        } else if (current.selectedItem != null) {
            val item = current.selectedItem
            val isPreviewOnlyFail = httpCode == 402
            val isDecoyNotice = httpCode == 451
            val attemptKey = "fb:${item.id}:${current.selectedSeason}:${current.selectedEpisode}:${current.isMovie}"
            if (decoyFallbackTriedKeys.add(attemptKey)) {
                val reqSeq = activeDetailSeq
                val blockedMovieBoxUrls = if (!isDecoyNotice) {
                    emptySet()
                } else {
                    current.streams
                        .filter { CinePulseJsonParser.isMovieBoxCdnUrl(it.url) }
                        .map { it.url }
                        .toSet()
                }
                val failedAllMb = updatedFailed + blockedMovieBoxUrls
                _detailState.update {
                    it.copy(
                        failedStreamUrls = failedAllMb,
                        selectedStream = null,
                        isStreamLoading = true,
                        streamError = null
                    )
                }
                emitToast(
                    when {
                        isPreviewOnlyFail -> "15 min preview detected — searching full-length backup servers…"
                        isDecoyNotice -> "MovieBox notice clip blocked — searching backup servers…"
                        else -> "Server unavailable — searching backup servers…"
                    }
                )
                streamJob?.cancel()
                streamJob = viewModelScope.launch {
                    val (backupStreams, backupCaptions) = try {
                        apiClient.getCrossSourceFallbackStreams(
                            item = item,
                            isMovie = current.isMovie,
                            season = current.selectedSeason,
                            episode = current.selectedEpisode
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList<StreamOption>() to emptyList()
                    }
                    if (activeDetailSeq != reqSeq) return@launch
                    val filteredBackups = backupStreams.filter { it.url !in failedAllMb }
                    val rankedBackups = rankCandidateStreams(filteredBackups, item)
                    if (rankedBackups.isNotEmpty()) {
                        val picked = rankedBackups.first()
                        val mergedStreams = (rankedBackups + _detailState.value.streams).distinctBy { it.url }
                        val mergedCaptions = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
                            _detailState.value.captions + backupCaptions
                        )
                        _detailState.update {
                            it.copy(
                                streams = mergedStreams,
                                selectedStream = picked,
                                failedStreamUrls = failedAllMb,
                                captions = mergedCaptions,
                                isStreamLoading = false,
                                streamError = null
                            )
                        }
                        emitToast("Switched to backup server: ${picked.label}")
                    } else {
                        _detailState.update {
                            it.copy(
                                isStreamLoading = false,
                                streamError = when {
                                    isPreviewOnlyFail -> "This episode is VIP-locked on MovieBox (15 min preview only) and no backup server has the full episode yet."
                                    isDecoyNotice -> "Upstream returned a discontinued-version notice video and no backup server has this title yet."
                                    else -> "All servers failed for this title. Tap Server or Retry to try again."
                                }
                            )
                        }
                        emitToast(
                            when {
                                isPreviewOnlyFail -> "No full-length backup server found yet (15 min preview only)."
                                isDecoyNotice -> "Notice clip blocked. No backup server available right now."
                                else -> "No backup server available right now."
                            }
                        )
                    }
                }
                true
            } else {
                _detailState.update {
                    it.copy(
                        failedStreamUrls = updatedFailed,
                        streamError = when {
                            isPreviewOnlyFail -> "This server only has a 15 min preview right now. Tap Retry or try another server."
                            isDecoyNotice -> "Upstream returned a discontinued-version notice clip. Tap Retry or try another server."
                            else -> "Playback failed across available mirrors. Tap Retry or switch Server."
                        }
                    )
                }
                emitToast(
                    when {
                        isPreviewOnlyFail -> "This server only has a 15 min preview right now. Tap Server to try another source."
                        isDecoyNotice -> "Upstream returned a notice clip. Tap Server to switch source."
                        else -> "No backup server available right now. Tap Retry."
                    }
                )
                false
            }
        } else {
            _detailState.update { it.copy(failedStreamUrls = updatedFailed) }
            if (httpCode == 402) {
                emitToast("This server only has a 15 min preview right now. Tap Server to try another source.")
            } else if (httpCode == 451) {
                emitToast("Upstream returned a notice clip. Tap Server to switch source.")
            }
            false
        }
    }

    private fun startBanglaCaptionResolution(
        item: MediaItem,
        season: Int,
        episode: Int,
        isMovie: Boolean,
        initialCaptions: List<CaptionTrack>,
        streams: List<StreamOption>
    ) {
        if (initialCaptions.any { BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(it) }) {
            _detailState.update { it.copy(isTranslatingBangla = false, subtitleStatusMessage = null) }
            return
        }
        captionResolveJob?.cancel()
        val firstStreamId = streams.firstOrNull { !it.id.startsWith("stream_") }?.id.orEmpty()
        captionResolveJob = viewModelScope.launch {
            // Give the video player 950ms of uncontested bandwidth so the MP4 moov header & first frame start immediately
            delay(950L)
            _detailState.update {
                it.copy(
                    isTranslatingBangla = true,
                    subtitleStatusMessage = "বাংলা সাবটাইটেল তৈরি হচ্ছে…"
                )
            }
            val result = runCatching {
                apiClient.ensureBanglaCaptionsDetailed(
                    item = item,
                    season = season,
                    episode = episode,
                    isMovie = isMovie,
                    existingCaptions = initialCaptions,
                    firstStreamId = firstStreamId
                )
            }.getOrNull()

            _detailState.update { cur ->
                if (cur.selectedItem?.id != item.id ||
                    (!isMovie && (cur.selectedSeason != season || cur.selectedEpisode != episode))
                ) {
                    return@update cur
                }
                if (result == null || result.captions.isEmpty()) {
                    return@update cur.copy(
                        isTranslatingBangla = false,
                        subtitleStatusMessage = null
                    )
                }
                val invalidUrls = result.invalidUrls
                val mergedList = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
                    result.captions + cur.captions.filterNot { it.url in invalidUrls }
                )
                val verifiedBangla = result.banglaTrack
                    ?: result.captions.firstOrNull { BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(it) }
                val currentSelectionValid = cur.selectedCaption?.takeIf { it.url !in invalidUrls }
                val userPinnedValid = userPinnedCaptionId != null &&
                    currentSelectionValid != null &&
                    currentSelectionValid.id == userPinnedCaptionId
                val fallbackNonBangla = mergedList.firstOrNull {
                    !BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(it)
                }
                val autoPick = when {
                    userDisabledCaptionForSession -> null
                    userPinnedValid -> currentSelectionValid
                    verifiedBangla != null -> verifiedBangla
                    else -> currentSelectionValid ?: fallbackNonBangla
                }
                cur.copy(
                    captions = mergedList,
                    selectedCaption = autoPick,
                    isTranslatingBangla = false,
                    subtitleStatusMessage = if (verifiedBangla == null && result.errorMessage != null) result.errorMessage else null
                )
            }
        }
    }

    fun selectCaptionTrack(track: CaptionTrack?) {
        userDisabledCaptionForSession = (track == null)
        userPinnedCaptionId = track?.id
        if (track == null) {
            captionResolveJob?.cancel()
        }
        _detailState.update {
            it.copy(
                selectedCaption = track,
                isTranslatingBangla = if (track == null) false else it.isTranslatingBangla,
                subtitleStatusMessage = if (track == null) null else it.subtitleStatusMessage
            )
        }
    }

    fun translateCaptionToBangla(context: Context, track: CaptionTrack) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        userDisabledCaptionForSession = false
        emitToast("বাংলায় অনুবাদ হচ্ছে…")
        captionResolveJob?.cancel()
        captionResolveJob = viewModelScope.launch {
            _detailState.update {
                it.copy(
                    isTranslatingBangla = true,
                    subtitleStatusMessage = "বাংলা সাবটাইটেল তৈরি হচ্ছে…"
                )
            }
            val firstStreamId = current.streams.firstOrNull { !it.id.startsWith("stream_") }?.id.orEmpty()
            val result = runCatching {
                apiClient.ensureBanglaCaptionsDetailed(
                    item = item,
                    season = current.selectedSeason,
                    episode = current.selectedEpisode,
                    isMovie = current.isMovie,
                    existingCaptions = listOf(track) + current.captions,
                    firstStreamId = firstStreamId
                )
            }.getOrNull()
            val bnTrack = result?.banglaTrack
            if (result != null && bnTrack != null) {
                _detailState.update { cur ->
                    if (cur.selectedItem?.id != item.id) return@update cur
                    val invalidUrls = result.invalidUrls
                    val merged = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
                        result.captions + cur.captions.filterNot { it.url in invalidUrls }
                    )
                    cur.copy(
                        captions = merged,
                        selectedCaption = bnTrack,
                        isTranslatingBangla = false,
                        subtitleStatusMessage = null
                    )
                }
                emitToast("বাংলা সাবটাইটেল প্রস্তুত (${bnTrack.label})")
            } else {
                _detailState.update { cur ->
                    if (cur.selectedItem?.id != item.id) return@update cur
                    val invalidUrls = result?.invalidUrls.orEmpty()
                    val merged = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
                        result?.captions.orEmpty() + cur.captions.filterNot { it.url in invalidUrls }
                    )
                    cur.copy(
                        captions = if (merged.isEmpty()) cur.captions else merged,
                        isTranslatingBangla = false,
                        subtitleStatusMessage = result?.errorMessage
                    )
                }
                emitToast(result?.errorMessage ?: "বাংলায় অনুবাদ করা যায়নি — ইন্টারনেট চেক করুন")
            }
        }
    }

    fun translateCaptionToLanguage(context: Context, targetLang: SubtitleTargetLanguage) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        userDisabledCaptionForSession = false
        val sourceTrack = current.selectedCaption?.takeIf { !it.id.startsWith("auto_${targetLang.code}_") }
            ?: current.captions.firstOrNull { BanglaSubtitleEngine.isEnglishTrack(it) }
            ?: current.captions.firstOrNull { !it.id.startsWith("auto_${targetLang.code}_") }
        if (sourceTrack == null) {
            if (targetLang == SubtitleTargetLanguage.BENGALI) {
                translateBestAvailableToBangla(context)
            } else {
                emitToast("No subtitle track available yet to translate to ${targetLang.displayLabel}")
            }
            return
        }
        emitToast("Translating subtitles to ${targetLang.displayLabel}…")
        viewModelScope.launch {
            _detailState.update {
                it.copy(
                    isTranslatingBangla = true,
                    subtitleStatusMessage = "Translating to ${targetLang.displayLabel}…"
                )
            }
            val result = runCatching {
                BanglaSubtitleEngine.translateTrackToLanguage(
                    cacheDir = apiClient.subtitleCacheDir ?: context.cacheDir,
                    sourceTrack = sourceTrack,
                    targetLang = targetLang,
                    mediaTitle = item.title,
                    season = current.selectedSeason,
                    episode = current.selectedEpisode
                )
            }.getOrNull()
            val newTrack = result?.banglaTrack
            if (result != null && result.translatedSuccess && newTrack != null) {
                _detailState.update { cur ->
                    if (cur.selectedItem?.id != item.id) return@update cur
                    val merged = (listOf(newTrack) + cur.captions).distinctBy { it.url }
                    cur.copy(
                        captions = merged,
                        selectedCaption = newTrack,
                        isTranslatingBangla = false,
                        subtitleStatusMessage = null
                    )
                }
                emitToast("${targetLang.displayLabel} subtitle ready!")
            } else {
                _detailState.update { cur ->
                    if (cur.selectedItem?.id != item.id) return@update cur
                    cur.copy(
                        isTranslatingBangla = false,
                        subtitleStatusMessage = result?.errorMessage ?: "Could not translate to ${targetLang.displayLabel}"
                    )
                }
                emitToast(result?.errorMessage ?: "Translation failed")
            }
        }
    }

    fun translateBestAvailableToBangla(context: Context) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        userDisabledCaptionForSession = false

        val active = current.selectedCaption
        if (active != null && !BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(active)) {
            translateCaptionToBangla(context, active)
            return
        }

        val candidate = current.captions.firstOrNull { BanglaSubtitleEngine.isEnglishTrack(it) }
            ?: current.captions.firstOrNull { !BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(it) }
        if (candidate != null) {
            translateCaptionToBangla(context, candidate)
            return
        }

        if (active != null && BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(active)) {
            emitToast("বাংলা সাবটাইটেল ইতিমধ্যেই চালু আছে")
            return
        }

        // No tracks loaded yet — search cross-source captions by title and translate
        val firstStreamId = current.streams.firstOrNull { !it.id.startsWith("stream_") }?.id.orEmpty()
        captionResolveJob?.cancel()
        captionResolveJob = viewModelScope.launch {
            _detailState.update {
                it.copy(
                    isTranslatingBangla = true,
                    subtitleStatusMessage = "মুভির সাবটাইটেল খুঁজে বাংলা করা হচ্ছে…"
                )
            }
            val result = runCatching {
                apiClient.ensureBanglaCaptionsDetailed(
                    item = item,
                    season = current.selectedSeason,
                    episode = current.selectedEpisode,
                    isMovie = current.isMovie,
                    existingCaptions = current.captions,
                    firstStreamId = firstStreamId
                )
            }.getOrNull()

            val bnTrack = result?.banglaTrack
            if (result != null && bnTrack != null) {
                _detailState.update { cur ->
                    if (cur.selectedItem?.id != item.id) return@update cur
                    val merged = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(result.captions + cur.captions)
                    cur.copy(
                        captions = merged,
                        selectedCaption = bnTrack,
                        isTranslatingBangla = false,
                        subtitleStatusMessage = null
                    )
                }
                emitToast("বাংলা সাবটাইটেল প্রস্তুত (${bnTrack.label})")
            } else {
                _detailState.update { cur ->
                    if (cur.selectedItem?.id != item.id) return@update cur
                    cur.copy(
                        isTranslatingBangla = false,
                        subtitleStatusMessage = "অনলাইন সাবটাইটেল পাওয়া যায়নি — ভিডিওর নিজস্ব ক্যাপশন থাকলে লাইভ বাংলা হবে অথবা + Add Subtitle দিন।"
                    )
                }
                emitToast("অনলাইন সাবটাইটেল ফাইল পাওয়া যায়নি")
            }
        }
    }

    fun addCustomSubtitleFile(
        context: Context,
        uri: Uri,
        displayName: String,
        translateToBangla: Boolean
    ) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        val season = current.selectedSeason
        val episode = current.selectedEpisode
        userDisabledCaptionForSession = false
        emitToast(if (translateToBangla) "ফাইল থেকে বাংলা সাবটাইটেল তৈরি হচ্ছে…" else "সাবটাইটেল যুক্ত হচ্ছে…")

        viewModelScope.launch {
            val savedFile = withContext(Dispatchers.IO) {
                runCatching {
                    val subDir = File(context.cacheDir, "subs_custom").apply { mkdirs() }
                    val ext = displayName.substringAfterLast('.', "").lowercase()
                        .takeIf { it in setOf("srt", "vtt", "ass", "ssa") } ?: "srt"
                    val safeStem = displayName.substringBeforeLast('.').ifBlank { "custom" }
                        .replace(Regex("[^A-Za-z0-9._-]"), "_").take(36)
                    val out = File(subDir, "${System.currentTimeMillis()}_${safeStem}.$ext")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@runCatching null
                    if (out.length() > 0L) out else null
                }.getOrNull()
            }

            if (savedFile == null) {
                emitToast("Could not read subtitle file")
                return@launch
            }

            val baseLabel = displayName.substringBeforeLast('.').ifBlank { "Custom" }.take(24)
            val rawTrack = CaptionTrack(
                id = "custom_${System.currentTimeMillis()}",
                language = "und",
                label = baseLabel,
                url = Uri.fromFile(savedFile).toString()
            )
            attachCustomTrackAndMaybeTranslate(
                item = item,
                season = season,
                episode = episode,
                rawTrack = rawTrack,
                translateToBangla = translateToBangla,
                cacheDir = apiClient.subtitleCacheDir ?: context.cacheDir,
                forceTranslate = false
            )
        }
    }

    fun addCustomSubtitleUrl(
        context: Context,
        url: String,
        label: String,
        translateToBangla: Boolean
    ) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            emitToast("Enter a valid subtitle link")
            return
        }
        val current = _detailState.value
        val item = current.selectedItem ?: return
        userDisabledCaptionForSession = false
        emitToast(if (translateToBangla) "লিংক থেকে বাংলা সাবটাইটেল তৈরি হচ্ছে…" else "সাবটাইটেল লোড হচ্ছে…")
        val rawTrack = CaptionTrack(
            id = "custom_url_${System.currentTimeMillis()}",
            language = "und",
            label = label.ifBlank { "Custom" }.take(24),
            url = cleanUrl
        )
        viewModelScope.launch {
            attachCustomTrackAndMaybeTranslate(
                item = item,
                season = current.selectedSeason,
                episode = current.selectedEpisode,
                rawTrack = rawTrack,
                translateToBangla = translateToBangla,
                cacheDir = apiClient.subtitleCacheDir ?: context.cacheDir,
                forceTranslate = false
            )
        }
    }

    fun addCustomSubtitleText(
        context: Context,
        rawText: String,
        label: String,
        translateToBangla: Boolean
    ) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        if (rawText.isBlank()) {
            emitToast("Enter dialogue or subtitle text")
            return
        }
        userDisabledCaptionForSession = false
        emitToast(if (translateToBangla) "কথা বাংলায় অনুবাদ হচ্ছে…" else "সাবটাইটেল তৈরি হচ্ছে…")
        viewModelScope.launch {
            _detailState.update {
                it.copy(
                    isTranslatingBangla = translateToBangla,
                    subtitleStatusMessage = if (translateToBangla) "বাংলায় অনুবাদ হচ্ছে…" else null
                )
            }
            val dir = apiClient.subtitleCacheDir ?: context.cacheDir
            val result = BanglaSubtitleEngine.createTrackFromDialogueText(
                cacheDir = dir,
                rawText = rawText,
                label = label,
                translateToBangla = translateToBangla
            )
            val createdTrack = result.banglaTrack
            if (createdTrack == null) {
                _detailState.update { it.copy(isTranslatingBangla = false, subtitleStatusMessage = null) }
                emitToast(result.errorMessage ?: "Could not create subtitle")
                return@launch
            }
            _detailState.update { cur ->
                if (cur.selectedItem?.id != item.id) return@update cur
                val merged = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(listOf(createdTrack) + cur.captions)
                cur.copy(
                    captions = merged,
                    selectedCaption = createdTrack,
                    isTranslatingBangla = false,
                    subtitleStatusMessage = null
                )
            }
            emitToast("Subtitle ready: ${createdTrack.label}")
        }
    }

    private suspend fun attachCustomTrackAndMaybeTranslate(
        item: MediaItem,
        season: Int,
        episode: Int,
        rawTrack: CaptionTrack,
        translateToBangla: Boolean,
        cacheDir: File?,
        forceTranslate: Boolean
    ) {
        _detailState.update { cur ->
            if (cur.selectedItem?.id != item.id) return@update cur
            val merged = (listOf(rawTrack) + cur.captions).distinctBy { it.url }
            cur.copy(
                captions = merged,
                selectedCaption = rawTrack,
                isTranslatingBangla = translateToBangla,
                subtitleStatusMessage = if (translateToBangla) "বাংলায় অনুবাদ হচ্ছে…" else null
            )
        }

        if (translateToBangla && cacheDir != null) {
            val result = runCatching {
                BanglaSubtitleEngine.ensureBanglaSubtitleDetailed(
                    cacheDir = cacheDir,
                    captions = listOf(rawTrack),
                    mediaTitle = item.title,
                    season = season,
                    episode = episode,
                    forceTranslate = forceTranslate
                )
            }.getOrNull()

            val bnTrack = result?.banglaTrack
            if (result != null && result.translatedSuccess && bnTrack != null) {
                _detailState.update { cur ->
                    if (cur.selectedItem?.id != item.id) return@update cur
                    val merged = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(result.captions + cur.captions)
                    cur.copy(
                        captions = merged,
                        selectedCaption = bnTrack,
                        isTranslatingBangla = false,
                        subtitleStatusMessage = null
                    )
                }
                emitToast("বাংলা সাবটাইটেল প্রস্তুত (${bnTrack.label})")
            } else {
                _detailState.update { cur ->
                    if (cur.selectedItem?.id != item.id) return@update cur
                    cur.copy(isTranslatingBangla = false, subtitleStatusMessage = null)
                }
                emitToast(result?.errorMessage ?: "বাংলায় অনুবাদ করা যায়নি — ইন্টারনেট চেক করুন")
            }
        } else {
            _detailState.update { cur ->
                if (cur.selectedItem?.id != item.id) return@update cur
                cur.copy(isTranslatingBangla = false, subtitleStatusMessage = null)
            }
            emitToast("Subtitle ready: ${rawTrack.label}")
        }
    }

    fun openStaff(member: CastMember) {
        staffJob?.cancel()
        _staffState.value = UiState.Loading
        staffJob = viewModelScope.launch {
            try {
                val detail = apiClient.getStaffDetail(member, preferences.value.safeMode)
                _staffState.value = UiState.Success(detail)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _staffState.value = UiState.Error(e.localizedMessage ?: "Failed to load cast profile")
            }
        }
    }

    fun closeStaff() {
        staffJob?.cancel()
        _staffState.value = null
    }

    fun closeDetail() {
        activeDetailSeq++
        detailJob?.cancel()
        streamJob?.cancel()
        staffJob?.cancel()
        captionResolveJob?.cancel()
        _staffState.value = null
        _detailState.value = DetailUiState()
    }

    fun onPlaybackProgress(positionMs: Long, durationMs: Long, force: Boolean = false) {
        val state = _detailState.value
        val item = state.selectedItem ?: return
        if (durationMs <= 0L || positionMs < 3000L) return
        if (!force && lastSavedProgressMs >= 0L && kotlin.math.abs(positionMs - lastSavedProgressMs) < 8_000L) return
        lastSavedProgressMs = positionMs
        val activeAudio = state.selectedStream?.let { extractAudioTokenFromStream(it) }
            .orEmpty()
            .ifBlank { item.languageBadge }
        if (item.detailPath.isNotBlank() || activeAudio.isNotBlank()) {
            preferencesRepository.saveResumeAudioHint(
                contentId = item.id,
                title = item.title,
                detailPath = item.detailPath,
                audioLabel = activeAudio
            )
        }
        val saveSeason = if (state.isMovie) 0 else state.selectedSeason
        val saveEpisode = if (state.isMovie) 0 else state.selectedEpisode
        preferencesRepository.saveEpisodeProgress(
            contentId = item.id,
            title = item.title,
            season = saveSeason,
            episode = saveEpisode,
            positionMs = positionMs,
            durationMs = durationMs
        )
        val epKey = com.example.data.local.buildEpisodeProgressKey(item.id, item.title, saveSeason, saveEpisode)
        val updatedEntry = com.example.data.local.EpisodeWatchProgress(
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs,
            updatedAtMillis = System.currentTimeMillis()
        )
        _episodeProgress.update { it + (epKey to updatedEntry) }
        viewModelScope.launch {
            libraryRepository.saveWatchProgress(
                item = item,
                season = state.selectedSeason,
                episode = state.selectedEpisode,
                positionMs = positionMs,
                durationMs = durationMs
            )
            scheduleCloudPush(immediate = force)
        }
    }

    fun setEpisodeWatched(season: Int, episode: Int, watched: Boolean) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        val detail = (current.detailState as? UiState.Success)?.data
        val epInfo = detail?.seasons
            ?.firstOrNull { it.seasonNumber == season }
            ?.episodes
            ?.firstOrNull { it.episode == episode }
        if (updateEpisodeWatchedState(item, season, episode, epInfo?.durationText.orEmpty(), watched)) {
            emitToast(if (watched) "S$season E$episode marked watched" else "S$season E$episode marked unwatched")
            scheduleCloudPush(immediate = true)
        }
    }

    fun setSeasonWatched(season: Int, watched: Boolean) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        val detail = (current.detailState as? UiState.Success)?.data ?: return
        val seasonInfo = detail.seasons.firstOrNull { it.seasonNumber == season } ?: return
        var changed = 0
        seasonInfo.episodes.forEach { ep ->
            if (updateEpisodeWatchedState(item, season, ep.episode, ep.durationText, watched)) {
                changed++
            }
        }
        if (changed > 0) {
            emitToast(if (watched) "Season $season marked watched" else "Season $season marked unwatched")
            scheduleCloudPush(immediate = true)
        }
    }

    private fun updateEpisodeWatchedState(
        item: MediaItem,
        season: Int,
        episode: Int,
        durationText: String,
        watched: Boolean
    ): Boolean {
        val key = com.example.data.local.buildEpisodeProgressKey(item.id, item.title, season, episode)
        val existing = _episodeProgress.value[key]
        if (watched && existing?.isWatched == true) return false
        if (!watched && (existing == null || (!existing.isWatched && existing.positionMs <= 0L))) return false
        val fallbackDurationMs = parseEpisodeDurationMs(durationText) ?: 45L * 60L * 1000L
        val durationMs = existing?.durationMs?.takeIf { it > 60_000L } ?: fallbackDurationMs
        val now = System.currentTimeMillis()
        val positionMs = if (watched) durationMs else 0L
        preferencesRepository.saveEpisodeProgress(
            contentId = item.id,
            title = item.title,
            season = season,
            episode = episode,
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAtMillis = now
        )
        _episodeProgress.update {
            it + (key to com.example.data.local.EpisodeWatchProgress(
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAtMillis = now
            ))
        }
        return true
    }

    private fun parseEpisodeDurationMs(raw: String): Long? {
        val text = raw.trim()
        if (text.isBlank()) return null
        val clock = Regex("""^(?:(\d{1,2}):)?(\d{1,2}):(\d{2})$""").find(text.substringBefore(' '))
        if (clock != null) {
            val h = clock.groupValues[1].toLongOrNull() ?: 0L
            val m = clock.groupValues[2].toLongOrNull() ?: 0L
            val sec = clock.groupValues[3].toLongOrNull() ?: 0L
            val ms = ((h * 3600L) + (m * 60L) + sec) * 1000L
            if (ms > 0L) return ms
        }
        val h = Regex("""(\d+)\s*(?:h|hr|hour)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val m = Regex("""(\d+)\s*(?:m|min|minute)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val sec = Regex("""(\d+)\s*(?:s|sec|second)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val ms = ((h * 3600L) + (m * 60L) + sec) * 1000L
        return ms.takeIf { it > 0L }
    }

    fun createCloudSyncCode() {
        if (_cloudSyncBusy.value) return
        viewModelScope.launch {
            _cloudSyncBusy.value = true
            try {
                val created = CloudSyncManager.createSyncCode()
                created.onSuccess { code ->
                    preferencesRepository.setCloudSyncCode(code)
                    val hist = (historyState.value as? UiState.Success)?.data.orEmpty()
                    val wl = (watchlistState.value as? UiState.Success)?.data.orEmpty()
                    val eps = _episodeProgress.value
                    val pushed = CloudSyncManager.pushSync(code, hist, wl, eps)
                    if (pushed.isSuccess) {
                        preferencesRepository.setLastCloudSyncAtMs(pushed.getOrDefault(System.currentTimeMillis()))
                    }
                    emitToast("Cloud Sync Ready: $code (enter this code on PC, TV or Phone)")
                }.onFailure { err ->
                    emitToast(err.localizedMessage ?: "Could not create sync code")
                }
            } finally {
                _cloudSyncBusy.value = false
            }
        }
    }

    fun linkCloudSyncCode(rawCode: String) {
        val normalized = CloudSyncManager.normalizeCode(rawCode)
        if (!CloudSyncManager.isValidCodeFormat(normalized)) {
            emitToast("Invalid Sync Code. Example: CN-A7K9-M2")
            return
        }
        if (_cloudSyncBusy.value) return
        viewModelScope.launch {
            _cloudSyncBusy.value = true
            try {
                val pulled = CloudSyncManager.pullSync(normalized)
                pulled.onSuccess { payload ->
                    preferencesRepository.setCloudSyncCode(payload.code)
                    val (mergedHist, mergedWl, mergedEps) = mergeCloudPayload(payload)
                    // Push merged local+remote snapshot directly (never stale Room StateFlow!)
                    val ts = CloudSyncManager.pushSync(payload.code, mergedHist, mergedWl, mergedEps)
                        .getOrDefault(System.currentTimeMillis())
                    preferencesRepository.setLastCloudSyncAtMs(ts)
                    emitToast("Linked ${payload.code} • ${mergedHist.size} watched & ${mergedWl.size} saved synced!")
                }.onFailure { err ->
                    emitToast(err.localizedMessage ?: "Could not link sync code")
                }
            } finally {
                _cloudSyncBusy.value = false
            }
        }
    }

    fun disconnectCloudSync() {
        cloudPushJob?.cancel()
        viewModelScope.launch {
            preferencesRepository.setCloudSyncCode("")
            preferencesRepository.setLastCloudSyncAtMs(0L)
            emitToast("Cloud Sync disconnected (local history kept)")
        }
    }

    fun syncCloudNow(silent: Boolean = false, codeOverride: String? = null) {
        val code = (codeOverride ?: preferences.value.cloudSyncCode).trim()
        if (code.isBlank()) {
            if (!silent) emitToast("Create or link a Sync Code first")
            return
        }
        if (_cloudSyncBusy.value) return
        viewModelScope.launch {
            _cloudSyncBusy.value = true
            try {
                val pulled = CloudSyncManager.pullSync(code)
                pulled.onSuccess { payload ->
                    val (mergedHist, mergedWl, mergedEps) = mergeCloudPayload(payload)
                    val ts = CloudSyncManager.pushSync(code, mergedHist, mergedWl, mergedEps)
                        .getOrDefault(System.currentTimeMillis())
                    preferencesRepository.setLastCloudSyncAtMs(ts)
                    if (!silent) emitToast("Cloud Sync updated across devices")
                }.onFailure { err ->
                    if (!silent) emitToast(err.localizedMessage ?: "Cloud Sync offline")
                }
            } finally {
                _cloudSyncBusy.value = false
            }
        }
    }

    private suspend fun mergeCloudPayload(
        payload: CloudSyncPayload
    ): Triple<List<WatchHistoryItem>, List<WatchlistItem>, Map<String, com.example.data.local.EpisodeWatchProgress>> {
        val mergedHistoryMap = LinkedHashMap<String, WatchHistoryItem>()
        (historyState.value as? UiState.Success)?.data.orEmpty().forEach { mergedHistoryMap[it.id] = it }
        val mergedWatchlistMap = LinkedHashMap<String, WatchlistItem>()
        (watchlistState.value as? UiState.Success)?.data.orEmpty().forEach { mergedWatchlistMap[it.id] = it }
        val incomingEpisodeMap = LinkedHashMap<String, com.example.data.local.EpisodeWatchProgress>()
        incomingEpisodeMap.putAll(payload.episodeProgress)

        for (remote in payload.history) {
            val existing = mergedHistoryMap[remote.id]
            if (existing == null || remote.updatedAtMillis > existing.updatedAtMillis) {
                libraryRepository.upsertSyncedHistory(remote)
                mergedHistoryMap[remote.id] = remote
                // Mirror newer synced history timestamp into per-episode progress so selectEpisode resumes accurately
                if (remote.durationMs > 0L) {
                    val isMovie = remote.mediaType.equals(MediaCategoryType.MOVIE.wireValue, ignoreCase = true)
                    val epKey = com.example.data.local.buildEpisodeProgressKey(
                        contentId = remote.contentId.ifBlank { remote.id },
                        title = remote.title,
                        season = if (isMovie) 0 else remote.season,
                        episode = if (isMovie) 0 else remote.episode
                    )
                    val prevEp = incomingEpisodeMap[epKey]
                    if (prevEp == null || remote.updatedAtMillis > prevEp.updatedAtMillis) {
                        incomingEpisodeMap[epKey] = com.example.data.local.EpisodeWatchProgress(
                            positionMs = remote.positionMs,
                            durationMs = remote.durationMs,
                            updatedAtMillis = remote.updatedAtMillis
                        )
                    }
                }
            }
        }
        for (remote in payload.watchlist) {
            val existing = mergedWatchlistMap[remote.id]
            if (existing == null || remote.updatedAtMillis > existing.updatedAtMillis) {
                libraryRepository.upsertSyncedWatchlist(remote)
                mergedWatchlistMap[remote.id] = remote
            }
        }
        val mergedEps = if (incomingEpisodeMap.isNotEmpty()) {
            preferencesRepository.mergeSyncedEpisodeProgress(incomingEpisodeMap).also {
                _episodeProgress.value = it
            }
        } else {
            _episodeProgress.value
        }
        return Triple(
            mergedHistoryMap.values.sortedByDescending { it.updatedAtMillis },
            mergedWatchlistMap.values.sortedByDescending { it.updatedAtMillis },
            mergedEps
        )
    }

    private fun scheduleCloudPush(immediate: Boolean = false) {
        val code = preferences.value.cloudSyncCode.trim()
        if (code.isBlank()) return
        cloudPushJob?.cancel()
        cloudPushJob = viewModelScope.launch(Dispatchers.IO) {
            if (!immediate) delay(9_000L) else delay(450L)
            val histState = historyState.value
            val wlState = watchlistState.value
            // Never overwrite cloud data if local Room state is still Loading or Error!
            if (histState !is UiState.Success || wlState !is UiState.Success) return@launch
            val hist = histState.data
            val wl = wlState.data
            val eps = _episodeProgress.value
            val pushed = CloudSyncManager.pushSync(code, hist, wl, eps)
            if (pushed.isSuccess) {
                preferencesRepository.setLastCloudSyncAtMs(pushed.getOrDefault(System.currentTimeMillis()))
            }
        }
    }

    fun toggleWatchlist(item: MediaItem) {
        val docId = sanitizeLocalDocId(item.id, item.title)
        val currentlyInList = (watchlistState.value as? UiState.Success)?.data
            ?.any { it.id == docId || it.contentId == item.id } == true
        viewModelScope.launch {
            val result = libraryRepository.toggleWatchlist(item, currentlyInList)
            result.onSuccess { added ->
                emitToast(if (added) "Added \"${item.title}\" to My List" else "Removed from My List")
                scheduleCloudPush(immediate = true)
            }.onFailure { err ->
                emitToast(err.localizedMessage ?: "Could not update watchlist")
            }
        }
    }

    fun removeHistoryItem(docId: String) {
        viewModelScope.launch {
            libraryRepository.removeHistoryItem(docId).onSuccess {
                scheduleCloudPush(immediate = true)
            }.onFailure { err ->
                emitToast(err.localizedMessage ?: "Could not remove history item")
            }
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            libraryRepository.clearAllHistory().onSuccess {
                scheduleCloudPush(immediate = true)
                emitToast("Watch history cleared")
            }.onFailure { err ->
                emitToast(err.localizedMessage ?: "Could not clear history")
            }
        }
    }

    fun toggleReminder(item: MediaItem) {
        val docId = sanitizeLocalDocId(item.id, item.title)
        val booked = (remindersState.value as? UiState.Success)?.data
            ?.any { it.id == docId || it.contentId == item.id } == true
        viewModelScope.launch {
            libraryRepository.toggleReminder(item, booked).onSuccess { nowBooked ->
                emitToast(if (nowBooked) "Reminder set for ${item.title}" else "Reminder removed")
            }.onFailure { err ->
                emitToast(err.localizedMessage ?: "Could not update reminder")
            }
        }
    }

    fun postComment(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val newComment = com.example.data.model.CommentItem(
            id = "local_${System.currentTimeMillis()}",
            author = "You",
            avatarUrl = "",
            text = trimmed,
            timeText = "Just now",
            likes = 0,
            likesText = ""
        )
        _detailState.update { st ->
            val cur = (st.detailState as? UiState.Success)?.data ?: return@update st
            val updatedComments = listOf(newComment) + cur.comments
            st.copy(
                detailState = UiState.Success(
                    cur.copy(
                        comments = updatedComments,
                        totalCommentsCount = maxOf(cur.totalCommentsCount + 1, updatedComments.size)
                    )
                )
            )
        }
        emitToast("Comment posted")
    }

    private suspend fun resolveDownloadCaptions(
        item: MediaItem,
        season: Int,
        episode: Int,
        isMovie: Boolean,
        streams: List<StreamOption>,
        baseCaptions: List<CaptionTrack>,
        selectedCaption: CaptionTrack?
    ): Pair<List<CaptionTrack>, CaptionTrack?> {
        val preferredUrl = selectedCaption?.url?.trim().orEmpty()
        val firstStreamId = streams.firstOrNull { !it.id.startsWith("stream_") }?.id.orEmpty()
        val result = runCatching {
            apiClient.ensureBanglaCaptionsDetailed(
                item = item,
                season = season,
                episode = episode,
                isMovie = isMovie,
                existingCaptions = baseCaptions,
                firstStreamId = firstStreamId
            )
        }.getOrNull()
        val invalidUrls = result?.invalidUrls.orEmpty()
        val merged = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
            buildList {
                if (selectedCaption != null && selectedCaption.url !in invalidUrls) add(selectedCaption)
                addAll(result?.captions.orEmpty())
                addAll(baseCaptions.filterNot { it.url in invalidUrls })
            }.filter { it.url.isNotBlank() }.distinctBy { it.url.trim() }
        )
        val preferred = when {
            preferredUrl.isNotBlank() -> merged.firstOrNull { it.url.trim() == preferredUrl }
            else -> null
        } ?: result?.banglaTrack?.let { bn -> merged.firstOrNull { it.url.trim() == bn.url.trim() } }
            ?: BanglaSubtitleEngine.pickPreferredBanglaTrack(merged)
            ?: merged.firstOrNull()
        return merged to preferred
    }

    fun startOfflineDownload(
        stream: StreamOption,
        saveToGallery: Boolean = true,
        dubLabel: String = ""
    ) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        val detailDubs = (current.detailState as? UiState.Success)?.data?.dubs.orEmpty()
        val effectiveDubLabel = dubLabel.trim().ifBlank {
            if (detailDubs.size > 1) {
                detailDubs.firstOrNull { it.isCurrent }?.label.orEmpty()
            } else {
                ""
            }
        }
        val initialCaptions = buildList {
            if (current.selectedCaption != null) add(current.selectedCaption)
            addAll(current.captions)
        }.filter { it.url.isNotBlank() }.distinctBy { it.url.trim() }
        val result = downloadManager.startDownload(
            media = item,
            stream = stream,
            isMovie = current.isMovie,
            season = current.selectedSeason,
            episode = current.selectedEpisode,
            wifiOnly = preferences.value.wifiOnlyDownloads,
            saveToGallery = saveToGallery,
            captions = initialCaptions,
            selectedCaption = current.selectedCaption,
            dubLabel = effectiveDubLabel
        )
        result.onSuccess { downloadId ->
            val isMovieSnap = current.isMovie
            val seasonSnap = current.selectedSeason
            val episodeSnap = current.selectedEpisode
            val langSnap = preferences.value.language.code
            val refererSnap = stream.headers["Referer"].orEmpty()
            val selectedSnap = current.selectedCaption
            val streamSnap = stream
            val streamsSnap = current.streams.ifEmpty { listOf(stream) }
            // Always resolve full subtitles (online lookup + verified Bangla/translated track) in background
            // so downloaded files opened in MX Player/VLC have matching external .srt sidecars.
            viewModelScope.launch(Dispatchers.IO) {
                fun serializedCaptions(seed: List<CaptionTrack>): List<CaptionTrack> =
                    buildList {
                        if (selectedSnap != null) add(selectedSnap)
                        addAll(seed)
                    }.filter { it.url.isNotBlank() }.distinctBy { it.url.trim() }
                var baseCaptions = serializedCaptions(initialCaptions)
                if (baseCaptions.isEmpty()) {
                    val fetchedCaptions = runCatching {
                        apiClient.getStreams(
                            item = item,
                            isMovie = isMovieSnap,
                            season = seasonSnap,
                            episode = episodeSnap,
                            lang = langSnap,
                            forceRefresh = false,
                            awaitOnlineCaptions = true
                        ).second
                    }.getOrDefault(emptyList())
                    baseCaptions = serializedCaptions(fetchedCaptions)
                }
                val (merged, preferred) = resolveDownloadCaptions(
                    item = item,
                    season = seasonSnap,
                    episode = episodeSnap,
                    isMovie = isMovieSnap,
                    streams = streamsSnap,
                    baseCaptions = baseCaptions,
                    selectedCaption = selectedSnap
                )
                if (merged.isNotEmpty()) {
                    downloadManager.saveSubtitlesForDownload(
                        downloadId = downloadId,
                        captions = merged,
                        preferredCaption = preferred,
                        refererHeader = refererSnap
                    )
                }
            }
            CineNovaAnalytics.logDownloadStarted(item.title, stream.quality)
            val epTag = if (!current.isMovie) " (S${current.selectedSeason} E${current.selectedEpisode})" else ""
            val destTag = if (saveToGallery) "Phone" else "In-App"
            emitToast("Downloading \"${item.title}\"$epTag • ${stream.quality.ifBlank { "HD" }} ($destTag)")
        }.onFailure { err ->
            emitToast(err.localizedMessage ?: "Cannot download this stream")
        }
    }

    /**
     * Downloads one or multiple chosen audio/dub versions (e.g. Hindi + English, or Hindi + Bangla)
     * for either a Movie or selected Series episodes at the requested quality tier, keeping each dub
     * as its own clean, exact-size offline file with matching subtitles.
     */
    fun downloadWithDubs(
        selectedDubs: List<DubOption>,
        episodeNumbers: Set<Int>,
        preferredQuality: String,
        saveToGallery: Boolean = true
    ) {
        val current = _detailState.value
        val baseItem = current.selectedItem ?: return
        val detail = (current.detailState as? UiState.Success)?.data
        val activeDubs = selectedDubs.ifEmpty {
            listOfNotNull(detail?.dubs?.firstOrNull { it.isCurrent })
        }
        if (activeDubs.isEmpty()) {
            if (current.isMovie) {
                val stream = current.streams.firstOrNull { !StreamSizeProbe.isDashStream(it) } ?: return
                startOfflineDownload(stream, saveToGallery)
            } else {
                downloadSelectedEpisodes(episodeNumbers, preferredQuality, saveToGallery)
            }
            return
        }

        val isMovie = current.isMovie
        val season = detail?.seasons?.firstOrNull { it.seasonNumber == current.selectedSeason }
            ?: detail?.seasons?.firstOrNull()
        val targetEpisodes: List<Pair<Int, Int>> = if (isMovie) {
            listOf(0 to 0)
        } else {
            val eps = when {
                episodeNumbers.isNotEmpty() && season != null ->
                    season.episodes.filter { it.episode in episodeNumbers }.map { it.season to it.episode }
                episodeNumbers.isNotEmpty() ->
                    episodeNumbers.sorted().map { current.selectedSeason.coerceAtLeast(1) to it }
                else ->
                    listOf(current.selectedSeason.coerceAtLeast(1) to current.selectedEpisode.coerceAtLeast(1))
            }
            eps.ifEmpty { listOf(current.selectedSeason.coerceAtLeast(1) to current.selectedEpisode.coerceAtLeast(1)) }
        }

        val wifiOnly = preferences.value.wifiOnlyDownloads
        val lang = preferences.value.language.code
        val destTag = if (saveToGallery) "Phone" else "In-App"
        val dubSummary = activeDubs.joinToString(" + ") { it.label }
        emitToast("Preparing $dubSummary (${preferredQuality.ifBlank { "Auto" }}) → $destTag…")

        val targetHeight = when {
            preferredQuality.contains("2160") || preferredQuality.contains("4k", true) -> 2160
            preferredQuality.contains("1080") -> 1080
            preferredQuality.contains("720") -> 720
            preferredQuality.contains("480") -> 480
            preferredQuality.contains("360") -> 360
            else -> 0
        }

        fun pickStreamForQuality(pool: List<StreamOption>): StreamOption? {
            if (pool.isEmpty()) return null
            val directMp4s = pool.filter { s ->
                val url = s.url.trim()
                (url.startsWith("http://", true) || url.startsWith("https://", true)) &&
                    !StreamSizeProbe.isDashStream(s) &&
                    !StreamSizeProbe.isHlsStream(s)
            }
            val hlsFallback = pool.filter { s ->
                val url = s.url.trim()
                (url.startsWith("http://", true) || url.startsWith("https://", true)) &&
                    StreamSizeProbe.isHlsStream(s)
            }
            val candidates = directMp4s.ifEmpty { hlsFallback }
            if (candidates.isEmpty()) return null

            fun pickCompact(sub: List<StreamOption>): StreamOption? = sub.sortedWith(
                compareBy<StreamOption> { opt ->
                    val b = StreamSizeProbe.parseSizeTextToBytes(opt.sizeText)
                    if (b > 0L) b else Long.MAX_VALUE
                }.thenByDescending { opt ->
                    val l = opt.label.lowercase()
                    if ("compact" in l || "hevc" in l || "265" in l) 2 else 0
                }
            ).firstOrNull()

            return if (targetHeight > 0) {
                val exact = candidates.filter { s ->
                    val h = com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(s)
                    h in (targetHeight - 80)..(targetHeight + 80)
                }
                pickCompact(exact) ?: candidates.minByOrNull { s ->
                    val h = com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(s)
                    kotlin.math.abs(h - targetHeight)
                }
            } else {
                val grouped = candidates.groupBy { s ->
                    val h = com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(s)
                    when {
                        h >= 1000 -> 1080
                        h >= 680 -> 720
                        h >= 440 -> 480
                        else -> 360
                    }
                }
                val bestTier = grouped.keys.maxOrNull()
                bestTier?.let { pickCompact(grouped[it].orEmpty()) } ?: candidates.firstOrNull()
            }
        }

        val cleanedBaseTitle = MovieBoxDirectClient.cleanDubBaseTitle(baseItem.title).ifBlank { baseItem.title }

        viewModelScope.launch(Dispatchers.IO) {
            var queuedCount = 0
            var failedCount = 0
            val captionSemaphore = kotlinx.coroutines.sync.Semaphore(2)
            var fetchCounter = 0

            for (dub in activeDubs) {
                val isSeparateSubject = dub.subjectId.isNotBlank() && dub.subjectId != baseItem.id
                val dubTargetItem = if (isSeparateSubject) {
                    baseItem.copy(
                        id = dub.subjectId,
                        title = cleanedBaseTitle,
                        detailPath = dub.detailPath.ifBlank { baseItem.detailPath },
                        languageBadge = dub.label
                    )
                } else {
                    baseItem.copy(
                        title = cleanedBaseTitle,
                        languageBadge = dub.label
                    )
                }
                val langToken = dub.label
                    .replace(Regex("""(?i)\s+(?:dub|dubbed|sub|audio|version)$"""), "")
                    .trim()

                for ((epSe, epNum) in targetEpisodes) {
                    val isCurrentLoaded = !isSeparateSubject &&
                        (isMovie || (epSe == current.selectedSeason && epNum == current.selectedEpisode)) &&
                        current.streams.isNotEmpty()

                    val (fetchedStreams, fetchedCaptions) = if (isCurrentLoaded) {
                        current.streams to current.captions
                    } else {
                        if (fetchCounter > 0) delay(350L)
                        fetchCounter++
                        runCatching {
                            apiClient.getStreams(
                                item = dubTargetItem,
                                isMovie = isMovie,
                                season = if (isMovie) 1 else epSe,
                                episode = if (isMovie) 1 else epNum,
                                lang = lang,
                                forceRefresh = false,
                                awaitOnlineCaptions = true
                            )
                        }.getOrDefault(emptyList<StreamOption>() to emptyList())
                    }

                    // If multiple audio tracks share one subject (e.g. MovieLinkBD/MyFlixBD/HDHub4u streams),
                    // narrow to streams matching this dub's language token when available.
                    val dubFilteredStreams = if (!isSeparateSubject && langToken.isNotBlank()) {
                        val matched = fetchedStreams.filter { opt ->
                            opt.audioLanguage.contains(langToken, ignoreCase = true) ||
                                opt.label.contains(langToken, ignoreCase = true)
                        }
                        matched.ifEmpty { fetchedStreams }
                    } else {
                        fetchedStreams
                    }

                    val chosenStream = pickStreamForQuality(dubFilteredStreams)
                    if (chosenStream == null) {
                        failedCount++
                        continue
                    }

                    val seedCaptions = buildList {
                        if (isCurrentLoaded && current.selectedCaption != null) add(current.selectedCaption)
                        addAll(fetchedCaptions)
                    }.filter { it.url.isNotBlank() }.distinctBy { it.url.trim() }

                    val res = downloadManager.startDownload(
                        media = dubTargetItem,
                        stream = chosenStream,
                        isMovie = isMovie,
                        season = epSe,
                        episode = epNum,
                        wifiOnly = wifiOnly,
                        saveToGallery = saveToGallery,
                        captions = seedCaptions,
                        selectedCaption = if (isCurrentLoaded) current.selectedCaption else null,
                        dubLabel = dub.label
                    )

                    if (res.isSuccess) {
                        queuedCount++
                        val dlId = res.getOrNull()
                        if (dlId != null) {
                            val refererSnap = chosenStream.headers["Referer"].orEmpty()
                            val streamsSnap = dubFilteredStreams
                            val selectedSnap = if (isCurrentLoaded) current.selectedCaption else null
                            viewModelScope.launch(Dispatchers.IO) {
                                captionSemaphore.withPermit {
                                    runCatching {
                                        val (merged, preferred) = resolveDownloadCaptions(
                                            item = dubTargetItem,
                                            season = if (isMovie) 1 else epSe,
                                            episode = if (isMovie) 1 else epNum,
                                            isMovie = isMovie,
                                            streams = streamsSnap,
                                            baseCaptions = seedCaptions,
                                            selectedCaption = selectedSnap
                                        )
                                        if (merged.isNotEmpty()) {
                                            downloadManager.saveSubtitlesForDownload(
                                                downloadId = dlId,
                                                captions = merged,
                                                preferredCaption = preferred,
                                                refererHeader = refererSnap
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        failedCount++
                    }
                }
            }

            val msg = buildString {
                if (queuedCount > 0) append("Downloading $queuedCount file(s) • $dubSummary ($destTag)")
                if (failedCount > 0 && queuedCount == 0) append("Selected dub stream unavailable for download")
                else if (failedCount > 0) append(" • $failedCount unavailable")
            }.ifBlank { "No downloadable streams found" }
            emitToast(msg)
        }
    }

    fun downloadAllSeasonEpisodes(saveToGallery: Boolean = true) {
        val current = _detailState.value
        val detail = (current.detailState as? UiState.Success)?.data ?: return
        val season = detail.seasons.firstOrNull { it.seasonNumber == current.selectedSeason }
            ?: detail.seasons.firstOrNull()
            ?: return
        downloadSelectedEpisodes(
            episodeNumbers = season.episodes.map { it.episode }.toSet(),
            preferredQuality = preferences.value.preferredQuality,
            saveToGallery = saveToGallery
        )
    }

    fun downloadSelectedEpisodes(
        episodeNumbers: Set<Int>,
        preferredQuality: String,
        saveToGallery: Boolean = true
    ) {
        val current = _detailState.value
        val item = current.selectedItem ?: return
        val detail = (current.detailState as? UiState.Success)?.data ?: return
        val season = detail.seasons.firstOrNull { it.seasonNumber == current.selectedSeason }
            ?: detail.seasons.firstOrNull()
            ?: return
        val episodes = if (episodeNumbers.isEmpty()) season.episodes
        else season.episodes.filter { it.episode in episodeNumbers }
        if (episodes.isEmpty()) {
            emitToast("No episodes selected to download")
            return
        }
        val wifiOnly = preferences.value.wifiOnlyDownloads
        val lang = preferences.value.language.code
        val destTag = if (saveToGallery) "Phone" else "In-App"
        emitToast("Preparing ${episodes.size} episode(s) → $destTag…")

        val targetHeight = when {
            preferredQuality.contains("2160") || preferredQuality.contains("4k", true) -> 2160
            preferredQuality.contains("1080") -> 1080
            preferredQuality.contains("720") -> 720
            preferredQuality.contains("480") -> 480
            preferredQuality.contains("360") -> 360
            else -> 0
        }

        viewModelScope.launch(Dispatchers.IO) {
            val existingIds = downloadsState.value
                .filter {
                    it.isActive || (it.status == DownloadStatus.COMPLETED && isOfflinePathAvailable(it.localFilePath))
                }
                .map { it.id }
                .toSet()

            var queuedCount = 0
            var skippedCount = 0
            var failedCount = 0
            val captionSemaphore = kotlinx.coroutines.sync.Semaphore(2)

            episodes.forEachIndexed { epIdx, ep ->
                val dlId = buildDownloadId(item.id, item.title, isMovie = false, season = ep.season, episode = ep.episode)
                if (existingIds.contains(dlId)) {
                    skippedCount++
                    return@forEachIndexed
                }
                // Polite spacing between episode stream fetches prevents MovieBox throttling Ep 2+ to 360p/480p
                if (epIdx > 0) delay(350L)

                val (fetched, fetchedCaptions) = runCatching {
                    apiClient.getStreams(
                        item = item,
                        isMovie = false,
                        season = ep.season,
                        episode = ep.episode,
                        lang = lang,
                        forceRefresh = false,
                        awaitOnlineCaptions = true
                    )
                }.getOrDefault(emptyList<StreamOption>() to emptyList())

                val directMp4s = fetched.filter { s ->
                    val url = s.url.trim()
                    (url.startsWith("http://", true) || url.startsWith("https://", true)) &&
                        !StreamSizeProbe.isDashStream(s) &&
                        !StreamSizeProbe.isHlsStream(s)
                }
                val hlsFallback = fetched.filter { s ->
                    val url = s.url.trim()
                    (url.startsWith("http://", true) || url.startsWith("https://", true)) &&
                        StreamSizeProbe.isHlsStream(s)
                }
                val candidates = directMp4s.ifEmpty { hlsFallback }

                fun pickCompactAtHeight(pool: List<StreamOption>): StreamOption? {
                    if (pool.isEmpty()) return null
                    // Within the matched resolution, prefer compact HEVC / Compact Download / smallest known MB!
                    return pool.sortedWith(
                        compareBy<StreamOption> { opt ->
                            val b = StreamSizeProbe.parseSizeTextToBytes(opt.sizeText)
                            if (b > 0L) b else Long.MAX_VALUE
                        }.thenByDescending { opt ->
                            val l = opt.label.lowercase()
                            when {
                                "compact" in l || "hevc" in l || "265" in l -> 2
                                else -> 0
                            }
                        }
                    ).firstOrNull()
                }

                val bestStream = if (targetHeight > 0) {
                    val exactHeightMatches = candidates.filter { s ->
                        val h = com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(s)
                        h in (targetHeight - 80)..(targetHeight + 80)
                    }
                    pickCompactAtHeight(exactHeightMatches)
                        ?: candidates.minByOrNull { s ->
                            val h = com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(s)
                            kotlin.math.abs(h - targetHeight)
                        }
                } else {
                    // Auto: pick highest resolution up to 1080p, preferring compact file within that tier
                    val grouped = candidates.groupBy { s ->
                        val h = com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(s)
                        when {
                            h >= 1000 -> 1080
                            h >= 680 -> 720
                            h >= 440 -> 480
                            else -> 360
                        }
                    }
                    val bestTier = grouped.keys.maxOrNull()
                    bestTier?.let { pickCompactAtHeight(grouped[it].orEmpty()) } ?: candidates.firstOrNull()
                }

                if (bestStream != null) {
                    val isCurrentEpisode = ep.season == current.selectedSeason && ep.episode == current.selectedEpisode
                    val selectedForEpisode = if (isCurrentEpisode) current.selectedCaption else null
                    val seedCaptions = buildList {
                        if (selectedForEpisode != null) add(selectedForEpisode)
                        if (isCurrentEpisode) addAll(current.captions)
                        addAll(fetchedCaptions)
                    }.filter { it.url.isNotBlank() }.distinctBy { it.url.trim() }
                    val res = downloadManager.startDownload(
                        media = item,
                        stream = bestStream,
                        isMovie = false,
                        season = ep.season,
                        episode = ep.episode,
                        wifiOnly = wifiOnly,
                        saveToGallery = saveToGallery,
                        captions = seedCaptions,
                        selectedCaption = selectedForEpisode
                    )
                    if (res.isSuccess) {
                        queuedCount++
                        val targetDownloadId = res.getOrNull()
                        if (targetDownloadId != null) {
                            // Resolve online/Bangla/translated subtitle tracks for this exact episode and
                            // re-save sidecars once ready (they also export beside public video for MX Player).
                            val epSeason = ep.season
                            val epNumber = ep.episode
                            val refererSnap = bestStream.headers["Referer"].orEmpty()
                            val streamsSnap = fetched
                            val baseForEp = seedCaptions
                            viewModelScope.launch(Dispatchers.IO) {
                                captionSemaphore.withPermit {
                                    runCatching {
                                        val (merged, preferred) = resolveDownloadCaptions(
                                            item = item,
                                            season = epSeason,
                                            episode = epNumber,
                                            isMovie = false,
                                            streams = streamsSnap,
                                            baseCaptions = baseForEp,
                                            selectedCaption = selectedForEpisode
                                        )
                                        if (merged.isNotEmpty()) {
                                            downloadManager.saveSubtitlesForDownload(
                                                downloadId = targetDownloadId,
                                                captions = merged,
                                                preferredCaption = preferred,
                                                refererHeader = refererSnap
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else failedCount++
                } else {
                    failedCount++
                }
            }

            val summary = buildString {
                if (queuedCount > 0) append("Queued $queuedCount episode(s) ($destTag)")
                if (skippedCount > 0) {
                    if (isNotEmpty()) append(" • ")
                    append("$skippedCount already saved")
                }
                if (failedCount > 0 && queuedCount == 0) {
                    if (isNotEmpty()) append(" • ")
                    append("$failedCount unavailable as MP4")
                }
            }.ifBlank { "No downloadable MP4 episodes found" }
            emitToast(summary)
        }
    }

    fun exportDownloadToGallery(item: DownloadedMediaItem) {
        viewModelScope.launch(Dispatchers.IO) {
            downloadManager.exportDownloadToGallery(item)
                .onSuccess { path ->
                    emitToast("Saved to Gallery: $path")
                }
                .onFailure { err ->
                    emitToast(err.localizedMessage ?: "Could not save to Gallery")
                }
        }
    }

    fun pauseOfflineDownload(downloadId: String) {
        downloadManager.pauseDownload(downloadId)
        emitToast("Download paused")
    }

    fun retryOfflineDownload(item: DownloadedMediaItem) {
        val res = downloadManager.retryDownload(item, wifiOnly = preferences.value.wifiOnlyDownloads)
        res.onSuccess {
            emitToast("Resuming \"${item.title}\"…")
        }.onFailure { err ->
            emitToast(err.localizedMessage ?: "Cannot resume download")
        }
    }

    fun deleteOfflineDownload(downloadId: String) {
        downloadManager.deleteDownload(downloadId)
        emitToast("Removed downloaded video")
    }

    fun clearAllDownloads() {
        downloadManager.deleteAllDownloads()
        emitToast("All offline downloads cleared")
    }

    private fun isOfflinePathAvailable(path: String): Boolean =
        downloadManager.isOfflinePathAvailable(path)

    fun openOfflineDownload(download: DownloadedMediaItem) {
        if (!isOfflinePathAvailable(download.localFilePath)) {
            emitToast("Offline video file not found. Tap Retry to download again.")
            return
        }
        curatedShelvesJob?.cancel()
        detailJob?.cancel()
        streamJob?.cancel()
        captionResolveJob?.cancel()
        CineNovaAnalytics.logMediaOpen(download.title, download.mediaType, "offline")
        userDisabledCaptionForSession = true
        lastSavedProgressMs = -1L

        val isMovie = download.season <= 0
        val showKey = download.title.trim().lowercase()
        val targetSeason = download.season.coerceAtLeast(1)
        val targetEpisode = download.episode.coerceAtLeast(1)
        val docId = sanitizeLocalDocId(download.contentId, download.title)

        // Match exact per-episode watch progress first, falling back to single-row WatchHistoryItem
        val epKey = com.example.data.local.buildEpisodeProgressKey(
            contentId = download.contentId,
            title = download.title,
            season = if (isMovie) 0 else targetSeason,
            episode = if (isMovie) 0 else targetEpisode
        )
        val epProgress = _episodeProgress.value[epKey]
        val historyMatch = (historyState.value as? UiState.Success)?.data?.firstOrNull { h ->
            val sameShow = h.id == docId || h.contentId == download.contentId || h.title.trim().lowercase() == showKey
            sameShow && (isMovie || (h.season == targetSeason && h.episode == targetEpisode))
        }
        val resumeMs = when {
            epProgress != null -> if (epProgress.isWatched) 0L else epProgress.positionMs.coerceAtLeast(0L)
            historyMatch != null -> {
                val finished = historyMatch.durationMs > 60_000L && historyMatch.positionMs >= (historyMatch.durationMs * 95L) / 100L
                if (finished) 0L else historyMatch.positionMs.coerceAtLeast(0L)
            }
            else -> 0L
        }

        // Build sorted offline seasons from all ready episodes of this series so Next Episode works offline!
        val offlineSeasons = if (!isMovie) {
            downloadsState.value
                .filter { dl ->
                    dl.status == DownloadStatus.COMPLETED &&
                        dl.season > 0 &&
                        dl.episode > 0 &&
                        isOfflinePathAvailable(dl.localFilePath) &&
                        (dl.contentId == download.contentId || dl.title.trim().lowercase() == showKey)
                }
                .distinctBy { it.season to it.episode }
                .groupBy { it.season }
                .toSortedMap()
                .map { (seasonNum, eps) ->
                    SeasonInfo(
                        seasonNumber = seasonNum,
                        title = "Season $seasonNum",
                        episodes = eps.sortedBy { it.episode }.map { epDl ->
                            EpisodeInfo(
                                season = epDl.season,
                                episode = epDl.episode,
                                title = "Episode ${epDl.episode} • Offline",
                                thumbnailUrl = epDl.posterUrl
                            )
                        }
                    )
                }
        } else {
            emptyList()
        }

        val mediaItem = download.toMediaItem()
        val offlineOption = StreamOption(
            id = "offline_${download.id}",
            label = "Offline • ${download.quality.ifBlank { "HD" }}",
            quality = download.quality.ifBlank { "HD" },
            url = if (download.localFilePath.startsWith("content://", ignoreCase = true)) {
                download.localFilePath
            } else {
                Uri.fromFile(File(download.localFilePath)).toString()
            },
            format = "OFFLINE",
            sizeText = download.sizeSummary
        )
        _detailState.value = DetailUiState(
            selectedItem = mediaItem,
            detailState = UiState.Success(
                MediaDetail(
                    item = mediaItem,
                    synopsis = "Saved locally on your device. Plays anytime with zero internet connection.",
                    seasons = offlineSeasons
                )
            ),
            isMovie = isMovie,
            selectedSeason = targetSeason,
            selectedEpisode = targetEpisode,
            streams = listOf(offlineOption),
            selectedStream = offlineOption,
            isStreamLoading = false,
            streamError = null,
            resumePositionMs = resumeMs
        )
        viewModelScope.launch(Dispatchers.IO) {
            val (offlineCaptions, defaultOfflineCaption) = downloadManager.loadOfflineCaptions(download)
            if (offlineCaptions.isNotEmpty()) {
                _detailState.update { cur ->
                    if (cur.selectedStream?.id != offlineOption.id) {
                        cur
                    } else {
                        userDisabledCaptionForSession = false
                        cur.copy(
                            captions = offlineCaptions,
                            selectedCaption = defaultOfflineCaption
                        )
                    }
                }
            }
        }
    }

    fun checkApiStatus() {
        viewModelScope.launch {
            try {
                _apiStatus.value = apiClient.getStatus()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _apiStatus.value = ApiStatusInfo(
                    isOnline = false,
                    statusText = e.localizedMessage ?: "Offline / Key Missing"
                )
            }
        }
    }

    private companion object {
        const val TAG = "CinePulseVM"
    }
}
