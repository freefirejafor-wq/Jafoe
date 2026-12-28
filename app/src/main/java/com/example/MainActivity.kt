package com.example

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon as AndroidIcon
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.local.CineNovaAnalytics
import com.example.data.local.CinePulseDatabase
import com.example.data.local.ContentAlertScheduler
import com.example.data.local.DownloadStatus
import com.example.data.local.LocalLibraryRepository
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.VideoDownloadManager
import com.example.data.local.sanitizeLocalDocId
import com.example.data.model.ContentSource
import com.example.data.model.MediaItem
import com.example.data.remote.CinePulseApiClient
import com.example.data.remote.MovieBoxDirectClient
import com.example.data.remote.RemoteConfigRepository
import com.example.ui.components.CineNovaLaunchSplash
import com.example.ui.components.CinedorNavDestination
import com.example.ui.components.CinedorPremium3DNavBar
import com.example.ui.components.MaintenanceOverlayScreen
import com.example.ui.components.PipPlaybackBridge
import com.example.ui.components.RemoteUpdateDialog
import com.example.ui.components.SecretControlBottomSheet
import com.example.ui.components.TvCategoryPillSpec
import com.example.ui.components.TvCategoryTopBar
import com.example.ui.components.TvNavRail
import com.example.ui.components.TvRailItem
import com.example.ui.components.isAndroidTvDevice
import com.example.ui.components.isBudgetRamHardware
import com.example.ui.components.isLowRamHardware
import com.example.ui.components.tvFocusHighlight
import com.example.ui.screens.DetailPlayerScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.ExploreScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryProfileScreen
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinemaTintedSurface
import com.example.ui.theme.CinePulseTheme
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.data.tv.TvDeepLinkTarget
import com.example.data.tv.TvHomeChannelManager
import com.example.ui.viewmodel.CinePulseViewModel
import com.example.ui.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private var isInPipModeState by mutableStateOf(false)
    private var pendingTvDeepLink by mutableStateOf<TvDeepLinkTarget?>(null)
    private var canAutoEnterPip: Boolean = false
    private var isPipMediaPlaying by mutableStateOf(false)
    private var pipReceiverRegistered: Boolean = false

    @Deprecated("Platform permission callback avoids legacy Fragment dependency lint on ActivityResult")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_NOTIF_PERMISSION &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            ContentAlertScheduler.schedule(applicationContext)
        }
    }

    private val pipControlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_CONTROL) return
            when (intent.getIntExtra(EXTRA_PIP_CMD, -1)) {
                CMD_PIP_REWIND -> PipPlaybackBridge.onSeekBy?.invoke(-10_000L)
                CMD_PIP_TOGGLE_PLAY -> PipPlaybackBridge.onTogglePlayPause?.invoke()
                CMD_PIP_FORWARD -> PipPlaybackBridge.onSeekBy?.invoke(10_000L)
            }
        }
    }

    companion object {
        private const val REQUEST_CODE_NOTIF_PERMISSION = 4901
        private const val ACTION_PIP_CONTROL = "com.example.ACTION_PIP_CONTROL"
        private const val EXTRA_PIP_CMD = "extra_pip_cmd"
        private const val CMD_PIP_REWIND = 1
        private const val CMD_PIP_TOGGLE_PLAY = 2
        private const val CMD_PIP_FORWARD = 3

        @Volatile
        private var sharedImageLoader: ImageLoader? = null

        @Volatile
        private var crashHandlerInstalled: Boolean = false

        private fun installCrashLogRecorder(appContext: Context) {
            if (crashHandlerInstalled) return
            synchronized(this) {
                if (crashHandlerInstalled) return
                crashHandlerInstalled = true
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                    runCatching {
                        val stackSummary = throwable.stackTrace
                            .take(12)
                            .joinToString(" | ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                        val record = "ts=${System.currentTimeMillis()} thread=${thread.name} " +
                            "err=${throwable.javaClass.name}: ${throwable.message.orEmpty().take(180)} " +
                            "trace=[$stackSummary]"
                        android.util.Log.e("CineNovaCrash", record, throwable)
                        appContext.getSharedPreferences("cinenova_crash_log", Context.MODE_PRIVATE)
                            .edit()
                            .putString("last_crash", record)
                            .commit()
                    }
                    previous?.uncaughtException(thread, throwable)
                }
            }
        }

        private fun getOrCreateImageLoader(context: android.content.Context): ImageLoader {
            sharedImageLoader?.let { return it }
            return synchronized(this) {
                sharedImageLoader?.let { return@synchronized it }
                val appCtx = context.applicationContext
                val isTv = appCtx.isAndroidTvDevice()
                val isLowRam = appCtx.isLowRamHardware()
                val isBudgetRam = appCtx.isBudgetRamHardware()
                val imageOkHttp = OkHttpClient.Builder()
                    .dispatcher(
                        Dispatcher().apply {
                            maxRequests = when {
                                isLowRam -> 4
                                isTv -> 6
                                isBudgetRam -> 8
                                else -> 14
                            }
                            maxRequestsPerHost = when {
                                isLowRam -> 2
                                isTv -> 3
                                isBudgetRam -> 4
                                else -> 6
                            }
                        }
                    )
                    .connectionPool(com.example.data.remote.CineNovaNetworkEngine.sharedConnectionPool)
                    .dns(com.example.data.remote.CineNovaNetworkEngine.dohDns)
                    .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                    .connectTimeout(6, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .addInterceptor { chain ->
                        val orig = chain.request()
                        val host = orig.url.host.lowercase()
                        val req = orig.newBuilder()
                            .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                        val isMovieBoxImageHost = host.contains("aoneroom") ||
                            host.contains("hakunaymatata") ||
                            host.contains("pbcdn") ||
                            host.contains("pacdn") ||
                            host.contains("moviebox") ||
                            host.contains("movie-box")
                        if (isMovieBoxImageHost) {
                            req.header("Referer", MovieBoxDirectClient.DEFAULT_REFERER)
                        } else if (host.contains("movielinkbd")) {
                            req.header("Referer", "https://${orig.url.host}/")
                        }
                        chain.proceed(req.build())
                    }
                    .build()

                ImageLoader.Builder(appCtx)
                    .okHttpClient(imageOkHttp)
                    .allowRgb565(true)
                    // Budget Android TV boxes & 1-4GB RAM devices frequently crash/OOM on GPU Hardware Bitmaps;
                    // software RGB_565 eliminates native GPU crashes and halves bitmap RAM!
                    .allowHardware(!isLowRam && !isTv && !isBudgetRam)
                    .memoryCache {
                        MemoryCache.Builder(appCtx)
                            .maxSizePercent(
                                when {
                                    isLowRam -> 0.09
                                    isBudgetRam -> 0.12
                                    isTv -> 0.16
                                    else -> 0.15
                                }
                            )
                            .build()
                    }
                    .diskCache {
                        DiskCache.Builder()
                            .directory(appCtx.cacheDir.resolve("cinedor_image_cache"))
                            .maxSizeBytes(
                                when {
                                    isLowRam -> 40L * 1024L * 1024L
                                    isBudgetRam -> 64L * 1024L * 1024L
                                    else -> 96L * 1024L * 1024L
                                }
                            )
                            .build()
                    }
                    .respectCacheHeaders(false)
                    .crossfade(false)
                    .build()
                    .also { sharedImageLoader = it }
            }
        }
    }

    /** Asked only AFTER the launch splash finishes, so the system dialog never covers the intro. */
    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQUEST_CODE_NOTIF_PERMISSION
                )
            }
        }
    }

    private fun buildPipActions(): List<RemoteAction> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        fun makeAction(cmd: Int, iconRes: Int, title: String): RemoteAction {
            val intent = Intent(ACTION_PIP_CONTROL)
                .setPackage(packageName)
                .putExtra(EXTRA_PIP_CMD, cmd)
            val pi = PendingIntent.getBroadcast(this, cmd, intent, piFlags)
            return RemoteAction(
                AndroidIcon.createWithResource(this, iconRes),
                title,
                title,
                pi
            )
        }
        val playPauseAction = if (isPipMediaPlaying) {
            makeAction(CMD_PIP_TOGGLE_PLAY, android.R.drawable.ic_media_pause, "Pause")
        } else {
            makeAction(CMD_PIP_TOGGLE_PLAY, android.R.drawable.ic_media_play, "Play")
        }
        return listOf(
            makeAction(CMD_PIP_REWIND, android.R.drawable.ic_media_rew, "Rewind 10s"),
            playPauseAction,
            makeAction(CMD_PIP_FORWARD, android.R.drawable.ic_media_ff, "Forward 10s")
        )
    }

    private fun supportsPip(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return runCatching {
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
                !applicationContext.isAndroidTvDevice()
        }.getOrDefault(false)
    }

    private fun buildPipParams(autoEnter: Boolean = canAutoEnterPip): PictureInPictureParams? {
        if (!supportsPip()) return null
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(buildPipActions())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun refreshPipParams() {
        if (!supportsPip()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || isInPipModeState) {
            runCatching {
                buildPipParams(autoEnter = canAutoEnterPip)?.let { setPictureInPictureParams(it) }
            }
        }
    }

    private fun updateAutoPipConfig(enabled: Boolean) {
        canAutoEnterPip = enabled && supportsPip()
        refreshPipParams()
    }

    fun tryEnterPipMode(): Boolean {
        if (!supportsPip()) return false
        val params = buildPipParams(autoEnter = canAutoEnterPip) ?: return false
        // Mark PiP active BEFORE enterPictureInPictureMode so ON_PAUSE never pauses playback
        isInPipModeState = true
        val entered = runCatching {
            enterPictureInPictureMode(params)
        }.getOrDefault(false)
        if (!entered) {
            isInPipModeState = false
        }
        return entered
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            refreshPipParams()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // On Android 12+ (API 31+), setAutoEnterEnabled handles Home/gesture PiP seamlessly without
        // firing on Activity launches like file picker / browser / APK installer.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            canAutoEnterPip && supportsPip() && !isInPipModeState
        ) {
            tryEnterPipMode()
        }
    }

    private var pipStateCallbackRef: ((Boolean) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashLogRecorder(applicationContext)
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !pipReceiverRegistered) {
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    pipControlReceiver,
                    IntentFilter(ACTION_PIP_CONTROL),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                pipReceiverRegistered = true
            }
        }
        val stateCb: (Boolean) -> Unit = { playing ->
            if (com.example.data.local.BackgroundPlaybackService.isServiceRunning) {
                com.example.data.local.BackgroundPlaybackService.syncPlaybackState(playing)
            }
            runOnUiThread {
                if (isPipMediaPlaying != playing) {
                    isPipMediaPlaying = playing
                    refreshPipParams()
                }
            }
        }
        pipStateCallbackRef = stateCb
        PipPlaybackBridge.onPlaybackStateChanged = stateCb

        val loader = getOrCreateImageLoader(applicationContext)
        Coil.setImageLoader(loader)

        // Pre-warm codec capabilities + SharedPrefs + caches off the Main Thread with crash isolation
        val startupExceptionHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, err ->
            android.util.Log.w("CineNovaStartup", "Deferred startup task skipped: ${err.message}")
        }
        lifecycleScope.launch(Dispatchers.IO + startupExceptionHandler) {
            runCatching { com.example.ui.components.HardwareCodecCapabilities.profile }
            runCatching { com.example.data.local.InAppApkUpdater.clearStaleUpdateApks(applicationContext) }
            runCatching { com.example.data.remote.ServerHealthScorer.init(applicationContext) }
            runCatching { com.example.data.remote.FastLoadCache.init(applicationContext) }
            delay(if (applicationContext.isAndroidTvDevice()) 3_500L else 1_500L)
            runCatching { CineNovaAnalytics.initialize(applicationContext) }
            runCatching { ContentAlertScheduler.ensureNotificationChannel(applicationContext) }
            runCatching { ContentAlertScheduler.schedule(applicationContext) }
            runCatching { ContentAlertScheduler.catchUpIfDue(applicationContext) }
        }

        if (savedInstanceState == null) {
            pendingTvDeepLink = TvHomeChannelManager.parseWatchDeepLink(intent)
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            CinePulseTheme {
                CinedorMainShell(
                    onSplashFinished = {
                        if (!applicationContext.isAndroidTvDevice() && pendingTvDeepLink == null) {
                            requestNotificationPermissionIfNeeded()
                        }
                    },
                    isInPipMode = isInPipModeState,
                    isPipMediaPlaying = isPipMediaPlaying,
                    onCanAutoPipChanged = { updateAutoPipConfig(it) },
                    onEnterPip = if (supportsPip()) {
                        { tryEnterPipMode() }
                    } else null,
                    pendingTvDeepLink = pendingTvDeepLink,
                    onConsumeTvDeepLink = { pendingTvDeepLink = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.data?.scheme.equals("cinenova", ignoreCase = true) &&
            intent.data?.host.equals("home", ignoreCase = true)
        ) {
            pendingTvDeepLink = null
            return
        }
        TvHomeChannelManager.parseWatchDeepLink(intent)?.let { target ->
            pendingTvDeepLink = target
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching {
            when {
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                    level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                    sharedImageLoader?.memoryCache?.clear()
                }
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                    sharedImageLoader?.memoryCache?.trimMemory(level)
                }
            }
        }
    }

    override fun onDestroy() {
        if (PipPlaybackBridge.onPlaybackStateChanged === pipStateCallbackRef) {
            PipPlaybackBridge.onPlaybackStateChanged = null
        }
        pipStateCallbackRef = null
        if (pipReceiverRegistered) {
            runCatching { unregisterReceiver(pipControlReceiver) }
            pipReceiverRegistered = false
        }
        super.onDestroy()
    }
}

private enum class CinedorTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    HOME(R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    EXPLORE(R.string.nav_explore, CinedorIcons.Explore, CinedorIcons.ExploreOutlined, "nav_explore"),
    DOWNLOADS(R.string.nav_downloads, CinedorIcons.DownloadForOffline, CinedorIcons.DownloadForOfflineOutlined, "nav_downloads"),
    ME(R.string.nav_me, Icons.Rounded.Person, Icons.Outlined.Person, "nav_me")
}

@Composable
fun CinedorMainShell(
    onSplashFinished: () -> Unit = {},
    isInPipMode: Boolean = false,
    isPipMediaPlaying: Boolean = true,
    onCanAutoPipChanged: (Boolean) -> Unit = {},
    onEnterPip: (() -> Unit)? = null,
    pendingTvDeepLink: TvDeepLinkTarget? = null,
    onConsumeTvDeepLink: () -> Unit = {}
) {
    val viewModel: CinePulseViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val db = CinePulseDatabase.getInstance(app)
                val libraryRepo = LocalLibraryRepository(db.libraryDao())
                CinePulseViewModel(
                    apiClient = CinePulseApiClient(cacheDir = app.cacheDir),
                    libraryRepository = libraryRepo,
                    preferencesRepository = UserPreferencesRepository(app),
                    downloadManager = VideoDownloadManager(app, libraryRepo),
                    remoteConfigRepository = RemoteConfigRepository(),
                    isTvDevice = app.isAndroidTvDevice()
                )
            }
        }
    )

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    LaunchedEffect(preferences.litePerformanceMode) {
        com.example.ui.components.CineNovaPerf.liteModeEnabled = preferences.litePerformanceMode
    }
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val exploreState by viewModel.exploreState.collectAsStateWithLifecycle()
    val detailState by viewModel.detailState.collectAsStateWithLifecycle()
    val watchlistState by viewModel.watchlistState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val episodeProgress by viewModel.episodeProgress.collectAsStateWithLifecycle()
    val remindersState by viewModel.remindersState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloadsState.collectAsStateWithLifecycle()
    val apiStatus by viewModel.apiStatus.collectAsStateWithLifecycle()
    val isDualSiteActive by viewModel.isDualSiteActive.collectAsStateWithLifecycle()
    val staffState by viewModel.staffState.collectAsStateWithLifecycle()
    val remoteConfigState by viewModel.remoteConfigState.collectAsStateWithLifecycle()
    val isCloudSyncing by viewModel.cloudSyncBusy.collectAsStateWithLifecycle()

    val watchlist = (watchlistState as? UiState.Success)?.data.orEmpty()
    val watchlistIds = remember(watchlist) {
        watchlist.map { it.contentId }.toSet() + watchlist.map { it.id }.toSet()
    }
    val history = (historyState as? UiState.Success)?.data.orEmpty()
    val reminders = (remindersState as? UiState.Success)?.data.orEmpty()
    val activeDownloadCount = remember(downloads) { downloads.count { it.isActive } }
    val readyOfflineCount = remember(downloads) { downloads.count { it.status == DownloadStatus.COMPLETED } }
    var currentTab by rememberSaveable { mutableStateOf(CinedorTab.HOME) }
    val homeListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val liveRecommendations = remember(homeState.feedState, currentTab) {
        if (currentTab != CinedorTab.DOWNLOADS) {
            emptyList()
        } else {
            val feed = (homeState.feedState as? UiState.Success)?.data
            if (feed == null) {
                emptyList()
            } else {
                (feed.trendingItems + feed.sections.flatMap { it.items })
                    .distinctBy { "${it.source.lowercase()}:${it.id}" }
                    .take(12)
            }
        }
    }
    var homeScrollToTopTick by remember { mutableIntStateOf(0) }
    var isDetailMinimized by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(currentTab) {
        CineNovaAnalytics.logTabView(currentTab.name)
        if (currentTab == CinedorTab.EXPLORE) {
            viewModel.ensureExploreLoaded()
        }
    }
    val shellContext = LocalContext.current
    val isTvDevice = remember(shellContext) { shellContext.isAndroidTvDevice() }
    var showLaunchSplash by rememberSaveable { mutableStateOf(true) }
    var showSecretControl by remember { mutableStateOf(false) }
    var showTvAdultPinUnlock by remember { mutableStateOf(false) }
    var bypassMaintenanceForOffline by rememberSaveable { mutableStateOf(false) }
    var availableStorageBytes by remember { mutableLongStateOf(0L) }
    val storageTick = remember(downloads) {
        downloads.size * 31L + downloads.sumOf { it.downloadedBytes / (10L * 1024L * 1024L) }
    }
    LaunchedEffect(storageTick, currentTab) {
        if (currentTab == CinedorTab.DOWNLOADS || availableStorageBytes == 0L) {
            availableStorageBytes = withContext(Dispatchers.IO) {
                viewModel.getAvailableStorageBytes()
            }
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val shellHaptics = LocalHapticFeedback.current
    val initialTvNavFocusRequester = remember { FocusRequester() }
    val tvTopBarFocusRequester = remember { FocusRequester() }
    val tvContentFocusRequester = remember { FocusRequester() }
    var hasDoneInitialTvFocus by rememberSaveable { mutableStateOf(false) }

    // Open movie/series directly when launched from Android TV Home Channel or Auto Notification
    LaunchedEffect(pendingTvDeepLink) {
        val target = pendingTvDeepLink ?: return@LaunchedEffect
        showLaunchSplash = false
        isDetailMinimized = false
        viewModel.openMediaDetail(
            item = target.item,
            initialSeason = target.season,
            initialEpisode = target.episode,
            resumeMs = target.resumeMs,
            explicitEpisodeSelection = target.explicitEpisodeSelection
        )
        onConsumeTvDeepLink()
    }

    // Mirror the user's Google TV Home preview preference (also clears existing channel/programs on OFF)
    LaunchedEffect(isTvDevice, preferences.tvHomePreviewEnabled) {
        if (isTvDevice) {
            withContext(Dispatchers.IO) {
                runCatching {
                    TvHomeChannelManager.setHomePreviewEnabled(shellContext, preferences.tvHomePreviewEnabled)
                }
            }
        }
    }

    // Sync CineNova's Android TV Home Screen Recommendation Channel (debounced + adult-filtered)
    val successHomeFeed = (homeState.feedState as? UiState.Success)?.data
    LaunchedEffect(isTvDevice, successHomeFeed, preferences.safeMode, preferences.tvHomePreviewEnabled) {
        if (isTvDevice && preferences.tvHomePreviewEnabled && successHomeFeed != null) {
            delay(3_500L)
            withContext(Dispatchers.IO) {
                runCatching { TvHomeChannelManager.syncHomeChannel(shellContext, successHomeFeed) }
            }
        }
    }

    // Sync unfinished Continue Watching items to Android TV / Google TV Play Next shelf (debounced)
    LaunchedEffect(isTvDevice, history, preferences.tvHomePreviewEnabled) {
        if (isTvDevice && preferences.tvHomePreviewEnabled) {
            delay(2_500L)
            withContext(Dispatchers.IO) {
                runCatching { TvHomeChannelManager.syncWatchNext(shellContext, history) }
            }
        }
    }

    // Live Network Connectivity Observer (shows Offline Vault banner & auto-reloads when online returns)
    var isOnline by remember { mutableStateOf(true) }
    var wasOffline by remember { mutableStateOf(false) }
    DisposableEffect(shellContext) {
        val cm = shellContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val mainHandler = Handler(Looper.getMainLooper())
        var disposed = false
        fun checkOnlineNow(): Boolean {
            if (cm == null) return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        fun postOnline(value: Boolean) {
            // NetworkCallback runs on a binder thread; Compose state must only be written on main.
            mainHandler.post {
                if (!disposed) isOnline = value
            }
        }
        isOnline = checkOnlineNow()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                postOnline(true)
            }
            override fun onLost(network: Network) {
                postOnline(checkOnlineNow())
            }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                postOnline(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }
        }
        val registered = runCatching {
            cm?.registerDefaultNetworkCallback(cb)
            cm != null
        }.getOrDefault(false)
        onDispose {
            disposed = true
            mainHandler.removeCallbacksAndMessages(null)
            if (registered) {
                runCatching { cm?.unregisterNetworkCallback(cb) }
            }
        }
    }
    LaunchedEffect(isOnline) {
        if (!isOnline) {
            wasOffline = true
        } else if (wasOffline) {
            wasOffline = false
            viewModel.loadHome(forceRefresh = true)
            viewModel.refreshRemoteConfig(showToast = false)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.autoRefreshHomeIfStale()
                viewModel.refreshRemoteConfig(showToast = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Foreground polling: relaxed to 120s on Android TV to avoid unnecessary JSON/GC churn while watching
    LaunchedEffect(lifecycleOwner, isOnline, isTvDevice) {
        if (!isOnline) return@LaunchedEffect
        val pollIntervalMs = if (isTvDevice) 120_000L else 90_000L
        while (true) {
            kotlinx.coroutines.delay(pollIntervalMs)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                viewModel.refreshRemoteConfig(showToast = false)
            }
        }
    }

    // Seed 28-item local auto-notification pool whenever Home finishes loading (off main thread!)
    LaunchedEffect(homeState.feedState, homeState.curatedShelves, preferences.safeMode, isTvDevice) {
        val feed = (homeState.feedState as? UiState.Success)?.data ?: return@LaunchedEffect
        if (isTvDevice) delay(4_000L)
        withContext(Dispatchers.IO) {
            val poolCandidates = buildList {
                addAll(feed.banners)
                addAll(feed.trendingItems)
                homeState.curatedShelves.forEach { addAll(it.items.take(6)) }
                feed.sections.filterNot { it.isUpcoming }.forEach { addAll(it.items.take(4)) }
            }
            if (poolCandidates.isNotEmpty()) {
                runCatching {
                    com.example.data.local.ContentAlertScheduler.seedLocalPushPool(shellContext, poolCandidates)
                }
            }
        }
    }

    // Sync Admin Panel auto-push settings (ON/OFF, daily cap 0..50, interval) & fire instant new notices
    LaunchedEffect(remoteConfigState.config, remoteConfigState.isLiveSynced) {
        if (remoteConfigState.isLiveSynced) {
            withContext(Dispatchers.IO) {
                runCatching {
                    com.example.data.local.ContentAlertScheduler.applyRemotePushSettings(shellContext, remoteConfigState.config)
                }
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val selectedDetail = detailState.selectedItem
    LaunchedEffect(selectedDetail?.id) {
        // Automatically expand whenever a different movie/series is opened or detail is closed
        isDetailMinimized = false
    }
    LaunchedEffect(selectedDetail, detailState.selectedStream, isPipMediaPlaying, isDetailMinimized, remoteConfigState.config.maintenanceMode, bypassMaintenanceForOffline) {
        val inMaintenance = remoteConfigState.config.maintenanceMode && !bypassMaintenanceForOffline
        onCanAutoPipChanged(
            !inMaintenance &&
                selectedDetail != null &&
                detailState.selectedStream != null &&
                isPipMediaPlaying &&
                !isDetailMinimized
        )
    }

    // Return cleanly to Home tab on system Back when on Explore/Vault/Me or a TV category
    BackHandler(
        enabled = (selectedDetail == null || isDetailMinimized) &&
            (currentTab != CinedorTab.HOME || (isTvDevice && homeState.selectedTab != "All"))
    ) {
        if (currentTab != CinedorTab.HOME) {
            currentTab = CinedorTab.HOME
        } else if (isTvDevice && homeState.selectedTab != "All") {
            viewModel.selectHomeTab("All")
        }
    }

    val remoteConfig = remoteConfigState.config
    if (remoteConfig.maintenanceMode && !bypassMaintenanceForOffline) {
        MaintenanceOverlayScreen(
            config = remoteConfig,
            isRefreshing = remoteConfigState.isLoading,
            readyOfflineCount = readyOfflineCount,
            onRetry = { viewModel.refreshRemoteConfig(showToast = true) },
            onOpenOfflineDownloads = {
                bypassMaintenanceForOffline = true
                currentTab = CinedorTab.DOWNLOADS
            },
            onOpenSecretControl = { showSecretControl = true }
        )
        if (showSecretControl) {
            SecretControlBottomSheet(
                preferences = preferences,
                remoteState = remoteConfigState,
                apiStatus = apiStatus,
                isDualSiteActive = isDualSiteActive,
                onDismiss = { showSecretControl = false },
                onSyncRemoteConfig = { viewModel.refreshRemoteConfig(showToast = true) },
                onUpdateRemoteConfigUrl = { viewModel.updateRemoteConfigUrl(it) },
                onUpdateSource = { viewModel.updateSource(it) },
                onFollowRemoteSource = { viewModel.followRemoteSource() },
                onPingEngine = { viewModel.checkApiStatus() }
            )
        }
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
    ) {
        val useNavRail = maxWidth >= 600.dp || isTvDevice

        LaunchedEffect(isTvDevice, useNavRail, showLaunchSplash, hasDoneInitialTvFocus) {
            if (isTvDevice && useNavRail && !showLaunchSplash && !hasDoneInitialTvFocus) {
                hasDoneInitialTvFocus = true
                delay(240L)
                val focusedContent = runCatching { tvContentFocusRequester.requestFocus() }.isSuccess
                if (!focusedContent) {
                    runCatching { initialTvNavFocusRequester.requestFocus() }
                }
            }
        }

        LaunchedEffect(isTvDevice, selectedDetail) {
            if (isTvDevice && selectedDetail == null && hasDoneInitialTvFocus) {
                delay(140L)
                val focusedContent = runCatching { tvContentFocusRequester.requestFocus() }.isSuccess
                if (!focusedContent) {
                    runCatching { initialTvNavFocusRequester.requestFocus() }
                }
            }
        }

        // On Android TV, unmount the hidden Home/NavRail tree while DetailPlayerScreen is active so
        // D-pad focus can NEVER stay trapped on invisible Home cards and TV RAM/GPU go 100% to playback.
        if (!(isTvDevice && selectedDetail != null && !isDetailMinimized)) {
        Scaffold(
            containerColor = ObsidianBackground,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (useNavRail) 12.dp else 90.dp)
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (isTvDevice) {
                        val tvSidebarItems = listOf(
                            TvRailItem(
                                label = "Search",
                                selectedIcon = Icons.Rounded.Search,
                                unselectedIcon = Icons.Rounded.Search,
                                selected = currentTab == CinedorTab.EXPLORE && exploreState.query.isNotBlank(),
                                tag = "tv_nav_search",
                                onClick = {
                                    viewModel.resetExploreToHub()
                                    currentTab = CinedorTab.EXPLORE
                                }
                            ),
                            TvRailItem(
                                label = stringResource(CinedorTab.HOME.labelRes),
                                selectedIcon = CinedorTab.HOME.selectedIcon,
                                unselectedIcon = CinedorTab.HOME.unselectedIcon,
                                selected = currentTab == CinedorTab.HOME,
                                tag = "tv_nav_home",
                                onClick = {
                                    if (currentTab == CinedorTab.HOME) {
                                        if (homeState.selectedTab == "All") {
                                            homeScrollToTopTick++
                                        } else {
                                            viewModel.selectHomeTab("All")
                                        }
                                    } else {
                                        // Return straight to Home without resetting/reloading the active Home tab!
                                        currentTab = CinedorTab.HOME
                                    }
                                },
                                modifier = Modifier.focusRequester(initialTvNavFocusRequester)
                            ),
                            TvRailItem(
                                label = stringResource(CinedorTab.EXPLORE.labelRes),
                                selectedIcon = CinedorTab.EXPLORE.selectedIcon,
                                unselectedIcon = CinedorTab.EXPLORE.unselectedIcon,
                                selected = currentTab == CinedorTab.EXPLORE && exploreState.query.isBlank(),
                                tag = "tv_nav_explore",
                                onClick = { currentTab = CinedorTab.EXPLORE }
                            ),
                            TvRailItem(
                                label = stringResource(CinedorTab.DOWNLOADS.labelRes),
                                selectedIcon = CinedorTab.DOWNLOADS.selectedIcon,
                                unselectedIcon = CinedorTab.DOWNLOADS.unselectedIcon,
                                selected = currentTab == CinedorTab.DOWNLOADS,
                                tag = "tv_nav_downloads",
                                onClick = { currentTab = CinedorTab.DOWNLOADS }
                            ),
                            TvRailItem(
                                label = stringResource(CinedorTab.ME.labelRes),
                                selectedIcon = CinedorTab.ME.selectedIcon,
                                unselectedIcon = CinedorTab.ME.unselectedIcon,
                                selected = currentTab == CinedorTab.ME,
                                tag = "tv_nav_me",
                                onClick = { currentTab = CinedorTab.ME }
                            )
                        )
                        TvNavRail(
                            items = tvSidebarItems,
                            rightFocusRequester = tvContentFocusRequester.takeIf {
                                currentTab == CinedorTab.HOME || currentTab == CinedorTab.DOWNLOADS
                            }
                        )
                    } else if (useNavRail) {
                        NavigationRail(
                            containerColor = ObsidianBackground,
                            contentColor = TextPrimary,
                            modifier = Modifier.windowInsetsPadding(
                                WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
                            )
                        ) {
                            CinedorTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                val tabLabel = stringResource(tab.labelRes)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        if (tab == CinedorTab.HOME && currentTab == CinedorTab.HOME) {
                                            homeScrollToTopTick++
                                        }
                                        currentTab = tab
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tabLabel
                                        )
                                    },
                                    label = { Text(tabLabel) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = PureWhite,
                                        selectedTextColor = PureWhite,
                                        indicatorColor = com.example.ui.theme.GlassActiveFill,
                                        unselectedIconColor = TextMuted,
                                        unselectedTextColor = TextMuted
                                    ),
                                    modifier = Modifier
                                        .then(
                                            if (tab == CinedorTab.HOME) {
                                                Modifier.focusRequester(initialTvNavFocusRequester)
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .tvFocusHighlight(RoundedCornerShape(14.dp), PureWhite)
                                        .testTag(tab.tag)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (isTvDevice && currentTab == CinedorTab.HOME) {
                            val tvCategoryTabs = remember(
                                preferences.safeMode,
                                remoteConfig.adultTabEnabled,
                                remoteConfig.hiddenCategoryTabs,
                                remoteConfig.categoryTabOrder
                            ) {
                                // Dedicated Bangla category right after Trending for all Bengali movies, series, Hoichoi/Chorki & Natok.
                                val base = listOf("All", "Bangla", "Movies", "Series", "Anime", "Dramas", "4K", "Natok", "Music", "18+", "Upcoming")
                                val adultAllowed = !preferences.safeMode && remoteConfig.adultTabEnabled
                                val hidden = remoteConfig.hiddenCategoryTabs
                                fun adminKey(tab: String): String = when (tab) {
                                    "All" -> "trending"
                                    "18+" -> "adult"
                                    else -> tab.lowercase()
                                }
                                val filtered = base.filter { tab ->
                                    if (tab == "18+" && !adultAllowed) return@filter false
                                    val k = adminKey(tab)
                                    k == "trending" || k !in hidden
                                }
                                val order = remoteConfig.categoryTabOrder
                                if (order.isEmpty()) filtered else {
                                    val rank = order.withIndex().associate { (i, k) -> k to i }
                                    filtered.sortedBy { tab -> rank[adminKey(tab)] ?: (order.size + base.indexOf(tab)) }
                                }
                            }
                            val tvPills = tvCategoryTabs.mapIndexed { idx, tabKey ->
                                val label = if (tabKey == "All") "Trending" else tabKey
                                TvCategoryPillSpec(
                                    tabKey = tabKey,
                                    label = label,
                                    selected = homeState.selectedTab == tabKey,
                                    showDot = tabKey == "18+",
                                    tag = "tv_cat_${label.lowercase().replace("+", "plus")}",
                                    onClick = {
                                        if (tabKey == "18+" &&
                                            homeState.selectedTab != "18+" &&
                                            com.example.data.local.AdultPinLock.isPinSet(shellContext) &&
                                            !com.example.data.local.AdultPinLock.isUnlockedThisSession()
                                        ) {
                                            showTvAdultPinUnlock = true
                                        } else {
                                            if (homeState.selectedTab == tabKey) {
                                                homeScrollToTopTick++
                                            }
                                            viewModel.selectHomeTab(tabKey)
                                        }
                                    },
                                    modifier = if (idx == 0) {
                                        Modifier.focusRequester(tvTopBarFocusRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                            }
                            TvCategoryTopBar(
                                pills = tvPills,
                                sourceLabel = preferences.source.label,
                                onCycleSource = {
                                    val values = ContentSource.entries
                                    viewModel.updateSource(values[(preferences.source.ordinal + 1) % values.size])
                                },
                                leftFocusRequester = initialTvNavFocusRequester,
                                downFocusRequester = tvContentFocusRequester
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            // Direct switch: avoids composing two heavy tabs at once during a fade,
                            // which caused visible jank on low-RAM phones and Android TV boxes.
                            when (currentTab) {
                                CinedorTab.HOME -> HomeScreen(
                                homeState = homeState,
                                preferences = preferences,
                                watchlist = watchlist,
                                history = history,
                                reminders = reminders,
                                onSelectTab = { viewModel.selectHomeTab(it) },
                                onCycleSource = { viewModel.updateSource(it) },
                                onOpenSearch = { currentTab = CinedorTab.EXPLORE },
                                onOpenMedia = { viewModel.openMediaDetail(it) },
                                onResumeHistory = { entry ->
                                    viewModel.openMediaDetail(
                                        item = entry.toMediaItem(),
                                        initialSeason = entry.season.coerceAtLeast(1),
                                        initialEpisode = entry.episode.coerceAtLeast(1),
                                        resumeMs = entry.positionMs,
                                        explicitEpisodeSelection = true
                                    )
                                },
                                onToggleWatchlist = { viewModel.toggleWatchlist(it) },
                                onToggleReminder = { viewModel.toggleReminder(it) },
                                onSportsClick = { match -> viewModel.openSportsMatch(match) },
                                onRetry = { viewModel.loadHome(forceRefresh = true) },
                                onSelectSportsLeague = { viewModel.selectSportsLeague(it) },
                                onSelectMovieSubTab = { viewModel.selectMovieSubTab(it) },
                                onSelectSeriesSubTab = { viewModel.selectSeriesSubTab(it) },
                                onOpenSection = { title, path, items ->
                                    viewModel.openExploreSection(title, path, items)
                                    currentTab = CinedorTab.EXPLORE
                                },
                                onOpenPlatform = { key, label ->
                                    viewModel.selectPlatform(key, label)
                                    currentTab = CinedorTab.EXPLORE
                                },
                                onLoadMoreHomeTab = { viewModel.loadMoreHomeTab() },
                                onLoadMoreHomeDiscover = { viewModel.loadMoreHomeDiscover() },
                                onPrewarmMedia = { viewModel.schedulePrewarmMediaItem(it) },
                                activeNoticeConfig = remoteConfig.takeIf {
                                    it.hasActiveNotice && !remoteConfigState.noticeDismissed
                                },
                                onDismissNotice = { viewModel.dismissRemoteNotice() },
                                activeSponsorConfig = null,
                                remoteConfig = remoteConfig,
                                onSetHideTelegramWelcome = { viewModel.updateHideTelegramWelcomePopup(it) },
                                onRemoveHistory = { viewModel.removeHistoryItem(it) },
                                onClearHistory = { viewModel.clearAllHistory() },
                                contentEntryFocusRequester = if (isTvDevice) tvContentFocusRequester else null,
                                railFocusRequester = if (isTvDevice) tvTopBarFocusRequester else null,
                                sidebarFocusRequester = if (isTvDevice) initialTvNavFocusRequester else null,
                                scrollToTopTick = homeScrollToTopTick,
                                listState = homeListState
                            )

                            CinedorTab.EXPLORE -> ExploreScreen(
                                state = exploreState,
                                recentSearches = preferences.recentSearches,
                                onQueryChanged = { viewModel.onSearchQueryChanged(it) },
                                onExecuteSearch = { viewModel.executeSearch(it) },
                                onClearRecentSearches = { viewModel.clearRecentSearches() },
                                onResetSearchHub = { viewModel.resetExploreToHub() },
                                onBackToHome = { currentTab = CinedorTab.HOME },
                                onSelectPlatform = { key, label -> viewModel.selectPlatform(key, label) },
                                onSelectPlatformMonth = { month -> viewModel.selectPlatformMonth(month) },
                                onSelectCategoryChip = { viewModel.selectExploreCategoryChip(it) },
                                onSelectCategoryGroup = { viewModel.selectExploreCategoryGroup(it) },
                                onSelectResultSourceFilter = { viewModel.setExploreResultSourceFilter(it) },
                                onSelectSearchScope = { viewModel.setExploreSearchScope(it) },
                                onUpdateFilter = { cat, genre, yr -> viewModel.updateFilter(cat, genre, yr) },
                                onLoadMore = { viewModel.loadFilteredCatalog(reset = false) },
                                onOpenMedia = { viewModel.openMediaDetail(it) },
                                onRetry = { viewModel.loadFilteredCatalog(reset = true) }
                            )

                            CinedorTab.DOWNLOADS -> DownloadsScreen(
                                downloads = downloads,
                                availableStorageBytes = availableStorageBytes,
                                history = history,
                                episodeProgress = episodeProgress,
                                forYouRecommendations = liveRecommendations,
                                onPlayOffline = { viewModel.openOfflineDownload(it) },
                                onPauseDownload = { viewModel.pauseOfflineDownload(it) },
                                onRetryDownload = { viewModel.retryOfflineDownload(it) },
                                onDeleteDownload = { viewModel.deleteOfflineDownload(it) },
                                onClearAllDownloads = { viewModel.clearAllDownloads() },
                                onExploreClick = { currentTab = CinedorTab.EXPLORE },
                                onOpenMedia = { viewModel.openMediaDetail(it) },
                                onSaveToGallery = { viewModel.exportDownloadToGallery(it) },
                                contentEntryFocusRequester = if (isTvDevice) tvContentFocusRequester else null,
                                railFocusRequester = if (isTvDevice) initialTvNavFocusRequester else null
                            )

                            CinedorTab.ME -> LibraryProfileScreen(
                                preferences = preferences,
                                watchlist = watchlist,
                                history = history,
                                reminders = reminders,
                                downloads = downloads,
                                onOpenMedia = { viewModel.openMediaDetail(it) },
                                onOpenDownloadsTab = { currentTab = CinedorTab.DOWNLOADS },
                                onResumeHistory = { entry ->
                                    viewModel.openMediaDetail(
                                        item = entry.toMediaItem(),
                                        initialSeason = entry.season.coerceAtLeast(1),
                                        initialEpisode = entry.episode.coerceAtLeast(1),
                                        resumeMs = entry.positionMs,
                                        explicitEpisodeSelection = true
                                    )
                                },
                                onRemoveHistory = { viewModel.removeHistoryItem(it) },
                                onClearHistory = { viewModel.clearAllHistory() },
                                onRemoveReminder = { rem ->
                                    viewModel.toggleReminder(
                                        MediaItem(
                                            id = rem.contentId,
                                            title = rem.title,
                                            posterUrl = rem.posterUrl,
                                            releaseDate = rem.releaseDate
                                        )
                                    )
                                },
                                onUpdateLanguage = { viewModel.updateLanguage(it) },
                                onUpdateSafeMode = { viewModel.updateSafeMode(it) },
                                onUpdatePreferredQuality = { viewModel.updatePreferredQuality(it) },
                                onUpdateWifiOnlyDownloads = { viewModel.updateWifiOnlyDownloads(it) },
                                onUpdateAutoPlayNext = { viewModel.updateAutoPlayNextEpisode(it) },
                                onUpdateSubtitleScale = { viewModel.updateSubtitleScale(it) },
                                onUpdateLiteMode = { viewModel.updateLitePerformanceMode(it) },
                                onUpdateTvHomePreview = { viewModel.updateTvHomePreviewEnabled(it) },
                                supportLabel = remoteConfig.supportLabel,
                                supportUrl = remoteConfig.supportUrl,
                                isCheckingUpdate = remoteConfigState.isLoading,
                                hasUpdateAvailable = remoteConfig.hasUpdateAvailable,
                                onCheckForUpdates = { viewModel.checkForAppUpdates() },
                                isCloudSyncing = isCloudSyncing,
                                onCreateCloudSyncCode = { viewModel.createCloudSyncCode() },
                                onLinkCloudSyncCode = { viewModel.linkCloudSyncCode(it) },
                                onSyncCloudNow = { viewModel.syncCloudNow(silent = false) },
                                onDisconnectCloudSync = { viewModel.disconnectCloudSync() },
                                onOpenSecretControl = { showSecretControl = true }
                            )
                        }
                        }
                    }
                }

                // Smart Offline Connectivity Banner (1-tap jump to Offline Vault, auto-hides & reloads when back online)
                AnimatedVisibility(
                    visible = !isOnline && currentTab != CinedorTab.DOWNLOADS && !showLaunchSplash,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = when {
                                selectedDetail != null && isDetailMinimized && useNavRail -> 94.dp
                                selectedDetail != null && isDetailMinimized -> 170.dp
                                useNavRail -> 18.dp
                                else -> 96.dp
                            }
                        )
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianCard.copy(alpha = 0.96f),
                        border = BorderStroke(0.8.dp, GlassHairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(CinemaRed)
                                )
                                Text(
                                    text = "No Internet Connection",
                                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    ),
                                    color = TextPrimary
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(PureWhite)
                                    .tvFocusHighlight(CircleShape, PureWhite)
                                    .clickable {
                                        shellHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentTab = CinedorTab.DOWNLOADS
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Open Vault",
                                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    ),
                                    color = OnPureWhite
                                )
                            }
                        }
                    }
                }

                if (!useNavRail && !(isInPipMode && selectedDetail != null)) {
                    val activeDestination = when (currentTab) {
                        CinedorTab.HOME -> CinedorNavDestination.HOME
                        CinedorTab.EXPLORE -> CinedorNavDestination.EXPLORE
                        CinedorTab.DOWNLOADS -> CinedorNavDestination.DOWNLOADS
                        CinedorTab.ME -> CinedorNavDestination.ME
                    }
                    CinedorPremium3DNavBar(
                        currentDestination = activeDestination,
                        activeDownloadCount = activeDownloadCount,
                        onSelectDestination = { dest ->
                            shellHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val targetTab = when (dest) {
                                CinedorNavDestination.HOME -> CinedorTab.HOME
                                CinedorNavDestination.EXPLORE -> CinedorTab.EXPLORE
                                CinedorNavDestination.DOWNLOADS -> CinedorTab.DOWNLOADS
                                CinedorNavDestination.ME -> CinedorTab.ME
                            }
                            if (targetTab == CinedorTab.HOME && currentTab == CinedorTab.HOME) {
                                homeScrollToTopTick++
                            }
                            currentTab = targetTab
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        }

        // Persistent Detail/Player overlay: full-screen when expanded, floating mini-player bar when minimized
        if (selectedDetail != null) {
            val detailDocId = sanitizeLocalDocId(selectedDetail.id, selectedDetail.title)
            val inWatchlist = watchlist.any { it.id == detailDocId || it.contentId == selectedDetail.id }
            val subtitleContext = LocalContext.current.applicationContext
            Box(modifier = Modifier.fillMaxSize()) {
                DetailPlayerScreen(
                    state = detailState,
                    isInWatchlist = inWatchlist,
                    downloads = downloads,
                    episodeProgress = episodeProgress,
                    onSetEpisodeWatched = { season, episode, watched ->
                        viewModel.setEpisodeWatched(season, episode, watched)
                    },
                    onSetSeasonWatched = { season, watched ->
                        viewModel.setSeasonWatched(season, watched)
                    },
                    staffState = staffState,
                    subtitleScale = preferences.subtitleScale,
                    onUpdateSubtitleScale = { viewModel.updateSubtitleScale(it) },
                    autoPlayNextEpisode = preferences.autoPlayNextEpisode,
                    isInPipMode = isInPipMode,
                    onEnterPip = onEnterPip,
                    isMinimized = isDetailMinimized,
                    isMiniPlaying = isPipMediaPlaying,
                    miniBottomPadding = if (useNavRail) 14.dp else 70.dp,
                    onMinimize = { isDetailMinimized = true },
                    onExpandFromMini = { isDetailMinimized = false },
                    onCloseMini = {
                        isDetailMinimized = false
                        viewModel.closeDetail()
                    },
                    onBack = {
                        isDetailMinimized = false
                        viewModel.closeDetail()
                    },
                    onToggleWatchlist = { viewModel.toggleWatchlist(it) },
                    onSelectEpisode = { se, ep -> viewModel.selectEpisode(se, ep) },
                    onSelectStream = { viewModel.selectStreamOption(it) },
                    onSelectCaption = { viewModel.selectCaptionTrack(it) },
                    onAddSubtitleFile = { uri, name, tr ->
                        viewModel.addCustomSubtitleFile(subtitleContext, uri, name, tr)
                    },
                    onAddSubtitleUrl = { url, label, tr ->
                        viewModel.addCustomSubtitleUrl(subtitleContext, url, label, tr)
                    },
                    onAddSubtitleText = { rawText, label, tr ->
                        viewModel.addCustomSubtitleText(subtitleContext, rawText, label, tr)
                    },
                    onTranslateCaptionToBangla = { track ->
                        viewModel.translateCaptionToBangla(subtitleContext, track)
                    },
                    onTranslateToLanguage = { lang ->
                        viewModel.translateCaptionToLanguage(subtitleContext, lang)
                    },
                    onTranslateMovieToBangla = {
                        viewModel.translateBestAvailableToBangla(subtitleContext)
                    },
                    onSelectDub = { viewModel.switchDubLanguage(it) },
                    onPostComment = { viewModel.postComment(it) },
                    onDownloadStream = { stream, saveToGallery -> viewModel.startOfflineDownload(stream, saveToGallery) },
                    onDownloadSelectedEpisodes = { eps, qual, saveToGallery ->
                        viewModel.downloadSelectedEpisodes(eps, qual, saveToGallery)
                    },
                    onDownloadWithDubs = { dubs, eps, qual, saveToGallery ->
                        viewModel.downloadWithDubs(dubs, eps, qual, saveToGallery)
                    },
                    onDownloadAllEpisodes = { viewModel.downloadAllSeasonEpisodes() },
                    onPlayOffline = { viewModel.openOfflineDownload(it) },
                    onViewDownloads = {
                        if (detailState.selectedStream != null && !isTvDevice) {
                            isDetailMinimized = true
                        } else {
                            isDetailMinimized = false
                            viewModel.closeDetail()
                        }
                        currentTab = CinedorTab.DOWNLOADS
                    },
                    onRetryStream = { viewModel.refreshCurrentStream() },
                    onRetryDetail = { viewModel.openMediaDetail(selectedDetail) },
                    onOpenRelated = {
                        isDetailMinimized = false
                        viewModel.openMediaDetail(it)
                    },
                    onOpenStaff = { viewModel.openStaff(it) },
                    onCloseStaff = { viewModel.closeStaff() },
                    onProgressUpdate = { pos, dur, force -> viewModel.onPlaybackProgress(pos, dur, force) },
                    onStreamExhausted = { failed, httpCode -> viewModel.fallbackToNextStream(failed, httpCode) }
                )
            }
        }

        if (showLaunchSplash && !isInPipMode) {
            CineNovaLaunchSplash(
                onFinished = {
                    showLaunchSplash = false
                    onSplashFinished()
                }
            )
        }

        // Keep SnackbarHost mounted on TV even while DetailPlayerScreen unmounts the background Scaffold
        // so viewModel.toastEvents never deadlocks during playback!
        if (isTvDevice && selectedDetail != null && !isDetailMinimized) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            )
        }
    }

    if (showTvAdultPinUnlock) {
        com.example.ui.components.AdultPinUnlockDialog(
            onUnlocked = {
                showTvAdultPinUnlock = false
                viewModel.selectHomeTab("18+")
            },
            onDismiss = { showTvAdultPinUnlock = false }
        )
    }

    if (!showLaunchSplash && remoteConfig.hasUpdateAvailable && (remoteConfig.forceUpdate || !remoteConfigState.updateDismissed)) {
        RemoteUpdateDialog(
            config = remoteConfig,
            onDismiss = { viewModel.dismissUpdateDialog() }
        )
    }

    if (showSecretControl) {
        SecretControlBottomSheet(
            preferences = preferences,
            remoteState = remoteConfigState,
            apiStatus = apiStatus,
            isDualSiteActive = isDualSiteActive,
            onDismiss = { showSecretControl = false },
            onSyncRemoteConfig = { viewModel.refreshRemoteConfig(showToast = true) },
            onUpdateRemoteConfigUrl = { viewModel.updateRemoteConfigUrl(it) },
            onUpdateSource = { viewModel.updateSource(it) },
            onFollowRemoteSource = { viewModel.followRemoteSource() },
            onPingEngine = { viewModel.checkApiStatus() }
        )
    }
}
