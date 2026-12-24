package com.cinenova.admin.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cinenova.admin.data.model.AdminConfig
import com.cinenova.admin.data.model.FirebaseMetricsState
import com.cinenova.admin.data.model.GitHubCommitInfo
import com.cinenova.admin.data.model.GitHubReleaseInfo
import com.cinenova.admin.data.model.InstantPushPayload
import com.cinenova.admin.data.model.PinnedMediaItem
import com.cinenova.admin.data.model.PosterFeedCategory
import com.cinenova.admin.data.model.ServerHealthEntry
import com.cinenova.admin.data.network.CatalogSearchClient
import com.cinenova.admin.data.network.FirebaseMetricsClient
import com.cinenova.admin.data.network.GitHubAdminClient
import com.cinenova.admin.data.network.ServerHealthClient
import com.cinenova.admin.data.storage.SecureTokenStore
import com.cinenova.admin.data.storage.StoredFirebaseSettings
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

enum class AdminTab(val label: String) {
    OVERVIEW("Overview"),
    POSTERS("Posters"),
    LAYOUT("Layout"),
    UPDATES("Updates"),
    SYSTEM("Tools")
}

data class AdminUiState(
    val isAuthenticated: Boolean = false,
    val isVerifying: Boolean = false,
    val loginError: String? = null,
    val selectedTab: AdminTab = AdminTab.OVERVIEW,
    val isSyncing: Boolean = false,
    val isPublishing: Boolean = false,
    val isDirty: Boolean = false,
    val statusBanner: String = "Ready",
    val statusIsError: Boolean = false,
    val config: AdminConfig = AdminConfig(),
    val rawConfigJson: String = "",
    val releases: List<GitHubReleaseInfo> = emptyList(),
    val commits: List<GitHubCommitInfo> = emptyList(),
    val firebaseSettings: StoredFirebaseSettings = StoredFirebaseSettings(),
    val firebaseMetrics: FirebaseMetricsState = FirebaseMetricsState.NotConfigured,
    val activePosterCategory: PosterFeedCategory = PosterFeedCategory.TRENDING,
    val posterItems: List<PinnedMediaItem> = emptyList(),
    val isLoadingPosters: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<PinnedMediaItem> = emptyList(),
    val isSearching: Boolean = false,
    val healthChecks: List<ServerHealthEntry> = emptyList(),
    val isCheckingHealth: Boolean = false,
    val apkDownloadProgress: Float? = null,
    val downloadingApkName: String = "",
    val pendingApkMessage: String? = null
) {
    val totalGitHubDownloads: Int get() = releases.sumOf { it.totalDownloads }
    val mobileGitHubDownloads: Int get() = releases.sumOf { it.mobileDownloads }
    val tvGitHubDownloads: Int get() = releases.sumOf { it.tvDownloads }
    val latestRelease: GitHubReleaseInfo? get() = releases.firstOrNull { !it.isPrerelease } ?: releases.firstOrNull()
    val pendingApprovalRelease: GitHubReleaseInfo?
        get() {
            val latest = latestRelease ?: return null
            val releaseCode = latest.derivedVersionCode ?: return null
            val liveMobile = if (config.mobileLatestVersionCode > 0) config.mobileLatestVersionCode else config.latestVersionCode
            val liveTv = if (config.tvLatestVersionCode > 0) config.tvLatestVersionCode else config.latestVersionCode
            return if (releaseCode > liveMobile || releaseCode > liveTv) latest else null
        }
}

class AdminViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SecureTokenStore(application)
    private val gitHub = GitHubAdminClient()
    private val catalog = CatalogSearchClient()
    private val fbMetrics = FirebaseMetricsClient()
    private val healthClient = ServerHealthClient()

    private var activeToken: String = ""
    private var baseJson: JSONObject = JSONObject()

    private val _uiState = MutableStateFlow(
        AdminUiState(firebaseSettings = store.getFirebaseSettings())
    )
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    init {
        val saved = store.getGitHubToken()
        if (saved.isNotBlank()) {
            loginWithToken(saved)
        }
    }

    fun selectTab(tab: AdminTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        if (tab == AdminTab.POSTERS && _uiState.value.posterItems.isEmpty()) {
            loadPosterCategory(_uiState.value.activePosterCategory)
        }
    }

    fun loginWithToken(rawToken: String) {
        val token = rawToken.trim()
        if (token.isBlank()) {
            _uiState.update { it.copy(loginError = "Please paste your GitHub Admin token.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isVerifying = true, loginError = null) }
            gitHub.verifyWriteAccess(token)
                .onSuccess {
                    activeToken = token
                    store.saveGitHubToken(token)
                    _uiState.update {
                        it.copy(
                            isAuthenticated = true,
                            isVerifying = false,
                            loginError = null,
                            statusBanner = "Connected to ${GitHubAdminClient.RELEASE_REPO}"
                        )
                    }
                    syncAll()
                    loadPosterCategory(PosterFeedCategory.TRENDING)
                }
                .onFailure { err ->
                    store.clearGitHubToken()
                    activeToken = ""
                    _uiState.update {
                        it.copy(
                            isAuthenticated = false,
                            isVerifying = false,
                            loginError = err.message ?: "Authentication failed"
                        )
                    }
                }
        }
    }

    fun signOut() {
        store.clearGitHubToken()
        activeToken = ""
        baseJson = JSONObject()
        _uiState.value = AdminUiState(firebaseSettings = store.getFirebaseSettings())
    }

    fun syncAll() {
        if (activeToken.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, statusBanner = "Syncing GitHub & Firebase…", statusIsError = false) }
            val cfgDeferred = async { gitHub.fetchConfig(activeToken) }
            val relDeferred = async { gitHub.fetchReleases(activeToken) }
            val comDeferred = async { gitHub.fetchRecentCommits(activeToken) }
            val fbDeferred = async { fbMetrics.fetchLiveMetrics(_uiState.value.firebaseSettings) }

            val cfgRes = cfgDeferred.await()
            val relRes = relDeferred.await()
            val comRes = comDeferred.await()
            val fbState = fbDeferred.await()

            cfgRes.onSuccess { payload ->
                baseJson = payload.rawBaseJson
                _uiState.update {
                    it.copy(
                        config = payload.config,
                        rawConfigJson = payload.rawBaseJson.toString(2),
                        releases = relRes.getOrDefault(it.releases),
                        commits = comRes.getOrDefault(it.commits),
                        firebaseMetrics = fbState,
                        isSyncing = false,
                        isDirty = false,
                        statusBanner = "Synced live • config.json ready",
                        statusIsError = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        releases = relRes.getOrDefault(it.releases),
                        commits = comRes.getOrDefault(it.commits),
                        firebaseMetrics = fbState,
                        isSyncing = false,
                        statusBanner = "Sync failed: ${err.message}",
                        statusIsError = true
                    )
                }
            }
        }
    }

    fun updateConfig(transform: (AdminConfig) -> AdminConfig) {
        _uiState.update { state ->
            val next = transform(state.config)
            state.copy(
                config = next,
                rawConfigJson = next.toMergedJsonObject(baseJson).toString(2),
                isDirty = true,
                statusBanner = "Unsaved changes — tap Publish Live",
                statusIsError = false
            )
        }
    }

    fun publishChanges(commitMessage: String = "CineNova Admin App update") {
        if (activeToken.isBlank()) return
        val pending = _uiState.value.config
        viewModelScope.launch {
            _uiState.update { it.copy(isPublishing = true, statusBanner = "Publishing config.json…", statusIsError = false) }
            gitHub.publishConfig(activeToken, pending, commitMessage)
                .onSuccess { payload ->
                    baseJson = payload.rawBaseJson
                    _uiState.update {
                        it.copy(
                            config = payload.config,
                            rawConfigJson = payload.rawBaseJson.toString(2),
                            isPublishing = false,
                            isDirty = false,
                            statusBanner = "Published live! All CineNova apps sync automatically.",
                            statusIsError = false
                        )
                    }
                    gitHub.fetchRecentCommits(activeToken).onSuccess { commits ->
                        _uiState.update { it.copy(commits = commits) }
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isPublishing = false,
                            statusBanner = "Publish failed: ${err.message}",
                            statusIsError = true
                        )
                    }
                }
        }
    }

    fun sendPosterPushNow(
        item: PinnedMediaItem,
        customTitle: String,
        customBody: String,
        actionLabel: String = "Watch Now"
    ) {
        if (activeToken.isBlank()) return
        val now = System.currentTimeMillis()
        val payload = InstantPushPayload(
            id = "push_${item.id.take(18)}_$now",
            title = customTitle.trim().ifBlank { "Now Trending: ${item.title}" },
            body = customBody.trim().ifBlank {
                listOfNotNull(
                    item.year.takeIf { it.isNotBlank() },
                    item.rating.takeIf { it.isNotBlank() }?.let { "IMDb $it" },
                    item.mediaType
                ).joinToString(" • ").ifBlank { "Tap to stream in HD on CineNova." }
            },
            imageUrl = item.posterUrl,
            actionLabel = actionLabel.trim().ifBlank { "Watch Now" },
            contentId = item.id,
            mediaType = item.mediaType,
            source = item.source,
            year = item.year,
            rating = item.rating,
            detailPath = item.detailPath,
            sentAtMs = now
        )
        val updated = _uiState.value.config.copy(
            instantPush = payload,
            noticeEnabled = true,
            noticeTitle = payload.title,
            noticeMessage = payload.body,
            noticeActionLabel = payload.actionLabel
        )
        _uiState.update { it.copy(config = updated, isPublishing = true, statusBanner = "Sending poster alert…") }
        viewModelScope.launch {
            gitHub.publishConfig(activeToken, updated, "Push poster alert: ${item.title}")
                .onSuccess { res ->
                    baseJson = res.rawBaseJson
                    _uiState.update {
                        it.copy(
                            config = res.config,
                            rawConfigJson = res.rawBaseJson.toString(2),
                            isPublishing = false,
                            isDirty = false,
                            statusBanner = "Poster push sent for \"${item.title}\"!",
                            statusIsError = false
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isPublishing = false,
                            statusBanner = "Push failed: ${err.message}",
                            statusIsError = true
                        )
                    }
                }
        }
    }

    fun pinToHero(item: PinnedMediaItem) {
        updateConfig { cfg ->
            val next = (listOf(item) + cfg.pinnedHero.filterNot { it.id == item.id }).take(12)
            cfg.copy(pinnedHero = next)
        }
    }

    fun pinToShelf(item: PinnedMediaItem) {
        updateConfig { cfg ->
            val next = (listOf(item) + cfg.pinnedShelf.filterNot { it.id == item.id }).take(24)
            cfg.copy(pinnedShelf = next)
        }
    }

    fun removeHeroPin(itemId: String) {
        updateConfig { cfg -> cfg.copy(pinnedHero = cfg.pinnedHero.filterNot { it.id == itemId }) }
    }

    fun removeShelfPin(itemId: String) {
        updateConfig { cfg -> cfg.copy(pinnedShelf = cfg.pinnedShelf.filterNot { it.id == itemId }) }
    }

    fun moveHomeSection(index: Int, delta: Int) {
        updateConfig { cfg ->
            val list = cfg.homeLayoutOrder.toMutableList()
            val target = index + delta
            if (index !in list.indices || target !in list.indices) return@updateConfig cfg
            val moved = list.removeAt(index)
            list.add(target, moved)
            cfg.copy(homeLayoutOrder = list)
        }
    }

    fun toggleHomeSection(key: String) {
        updateConfig { cfg ->
            val next = cfg.hiddenHomeSections.toMutableSet()
            if (!next.add(key)) next.remove(key)
            cfg.copy(hiddenHomeSections = next)
        }
    }

    fun moveCategoryTab(index: Int, delta: Int) {
        updateConfig { cfg ->
            val list = cfg.categoryTabOrder.toMutableList()
            val target = index + delta
            if (index !in list.indices || target !in list.indices) return@updateConfig cfg
            val moved = list.removeAt(index)
            list.add(target, moved)
            cfg.copy(categoryTabOrder = list)
        }
    }

    fun toggleCategoryTab(key: String) {
        updateConfig { cfg ->
            val next = cfg.hiddenCategoryTabs.toMutableSet()
            val willHide = next.add(key)
            if (!willHide) next.remove(key)
            cfg.copy(
                hiddenCategoryTabs = next,
                adultTabEnabled = if (key == "adult") !willHide else cfg.adultTabEnabled
            )
        }
    }

    fun setAdultTabEnabled(enabled: Boolean) {
        updateConfig { cfg ->
            val nextHidden = cfg.hiddenCategoryTabs.toMutableSet()
            if (enabled) nextHidden.remove("adult") else nextHidden.add("adult")
            cfg.copy(adultTabEnabled = enabled, hiddenCategoryTabs = nextHidden)
        }
    }

    fun loadPosterCategory(category: PosterFeedCategory) {
        _uiState.update { it.copy(activePosterCategory = category, isLoadingPosters = true) }
        viewModelScope.launch {
            val items = catalog.loadCategoryPosters(category)
            _uiState.update {
                it.copy(
                    posterItems = items,
                    isLoadingPosters = false,
                    statusBanner = if (items.isEmpty()) "No posters returned right now." else "Loaded ${items.size} ${category.label} posters"
                )
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun runCatalogSearch() {
        val q = _uiState.value.searchQuery.trim()
        if (q.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList()) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true) }
            val results = catalog.search(q, 0)
            _uiState.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    fun rolloutReleaseToAll(
        release: GitHubReleaseInfo,
        includeMobile: Boolean,
        includeTv: Boolean,
        forceUpdate: Boolean,
        changelog: String
    ) {
        val code = release.derivedVersionCode ?: return
        val verName = release.cleanVersionName
        val mobileUrl = release.mobileApkAsset?.downloadUrl.orEmpty()
        val tvUrl = release.tvApkAsset?.downloadUrl.orEmpty()

        val updated = _uiState.value.config.copy(
            latestVersionCode = if (includeMobile) code else _uiState.value.config.latestVersionCode,
            latestVersionName = if (includeMobile) verName else _uiState.value.config.latestVersionName,
            mobileLatestVersionCode = if (includeMobile) code else _uiState.value.config.mobileLatestVersionCode,
            mobileLatestVersionName = if (includeMobile) verName else _uiState.value.config.mobileLatestVersionName,
            mobileUpdateUrl = if (includeMobile && mobileUrl.isNotBlank()) mobileUrl else _uiState.value.config.mobileUpdateUrl,
            tvLatestVersionCode = if (includeTv) code else _uiState.value.config.tvLatestVersionCode,
            tvLatestVersionName = if (includeTv) verName else _uiState.value.config.tvLatestVersionName,
            tvUpdateUrl = if (includeTv && tvUrl.isNotBlank()) tvUrl else _uiState.value.config.tvUpdateUrl,
            updateUrl = mobileUrl.ifBlank { tvUrl }.ifBlank { _uiState.value.config.updateUrl },
            updateTitle = "CineNova v$verName Update Ready",
            updateMessage = changelog.trim().ifBlank { "Faster streaming, bug fixes, and smoother playback." },
            forceUpdate = forceUpdate,
            noticeEnabled = true,
            noticeTitle = "New Update v$verName Available!",
            noticeMessage = changelog.trim().ifBlank { "Tap to update CineNova to the latest version." },
            noticeActionLabel = "Update Now",
            noticeActionUrl = GitHubAdminClient.DOWNLOAD_PAGE_URL
        )
        _uiState.update { it.copy(config = updated, isDirty = true) }
        publishChanges("Rollout approved update v$verName to users")
    }

    fun downloadAndTestApk(url: String, fileName: String) {
        if (url.isBlank()) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    apkDownloadProgress = 0f,
                    downloadingApkName = fileName,
                    pendingApkMessage = null
                )
            }
            gitHub.downloadApkForTesting(ctx, url, fileName) { progress ->
                _uiState.update { it.copy(apkDownloadProgress = progress) }
            }.onSuccess { file ->
                _uiState.update {
                    it.copy(
                        apkDownloadProgress = null,
                        downloadingApkName = "",
                        pendingApkMessage = "Downloaded $fileName (${file.length() / (1024 * 1024)} MB). Opening installer…"
                    )
                }
                launchApkInstaller(file)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        apkDownloadProgress = null,
                        downloadingApkName = "",
                        pendingApkMessage = "Download failed: ${err.message}"
                    )
                }
            }
        }
    }

    private fun launchApkInstaller(file: File) {
        val ctx = getApplication<Application>()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${ctx.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(permIntent)
                return
            }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(intent)
        }
    }

    fun runHealthCheck() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingHealth = true) }
            val results = healthClient.runChecks()
            _uiState.update { it.copy(healthChecks = results, isCheckingHealth = false) }
        }
    }

    fun saveFirebaseSettings(settings: StoredFirebaseSettings) {
        store.saveFirebaseSettings(settings)
        _uiState.update { it.copy(firebaseSettings = settings, firebaseMetrics = FirebaseMetricsState.Loading) }
        viewModelScope.launch {
            val metrics = fbMetrics.fetchLiveMetrics(settings)
            _uiState.update {
                it.copy(
                    firebaseMetrics = metrics,
                    statusBanner = "Firebase settings saved & refreshed"
                )
            }
        }
    }

    fun applyRawJson(raw: String): String? {
        return runCatching {
            val parsed = JSONObject(raw)
            val cfg = AdminConfig.fromJson(parsed)
            baseJson = parsed
            _uiState.update {
                it.copy(
                    config = cfg,
                    rawConfigJson = parsed.toString(2),
                    isDirty = true,
                    statusBanner = "JSON applied — tap Publish Live to deploy",
                    statusIsError = false
                )
            }
            null
        }.getOrElse { it.message ?: "Invalid JSON" }
    }

    fun buildFcmPayloadJson(title: String, body: String, imageUrl: String, deepUrl: String): String {
        val data = JSONObject().apply {
            put("title", title.ifBlank { "CineNova Update" })
            put("body", body.ifBlank { "New HD movies & episodes are live now!" })
            if (imageUrl.isNotBlank()) put("image", imageUrl)
            if (deepUrl.isNotBlank()) put("url", deepUrl)
        }
        return JSONObject().apply {
            put("to", "/topics/cinenova_all")
            put("priority", "high")
            put("data", data)
        }.toString(2)
    }
}
