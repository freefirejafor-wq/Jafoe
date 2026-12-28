package com.example.data.local

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.remote.CineNovaNetworkEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

enum class InstallLaunchResult {
    LAUNCHED,
    NEEDS_PERMISSION,
    FAILED
}

data class ApkDownloadUiState(
    val isDownloading: Boolean = false,
    val apkUrl: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val progressFraction: Float = 0f,
    val downloadedFile: File? = null,
    val errorMessage: String? = null
)

object InAppApkUpdater {

    private val updaterScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeDownloadJob: Job? = null

    private val _downloadState = MutableStateFlow(ApkDownloadUiState())
    val downloadState: StateFlow<ApkDownloadUiState> = _downloadState.asStateFlow()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
            .dns(CineNovaNetworkEngine.dohDns)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                if (!request.url.isHttps) {
                    throw java.io.IOException("App updates require HTTPS")
                }
                chain.proceed(request)
            }
            .build()
    }

    fun isDirectApkUrl(url: String): Boolean {
        val parsed = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return false
        return parsed.scheme.equals("https", ignoreCase = true) &&
            !parsed.host.isNullOrBlank() &&
            parsed.path.orEmpty().endsWith(".apk", ignoreCase = true)
    }

    private fun requireHttpsUrl(raw: String, label: String): String {
        val clean = raw.trim()
        val uri = Uri.parse(clean)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "$label must use HTTPS"
        }
        return clean
    }

    private fun resolveUpdatesDir(context: Context): File {
        val cacheUpdates = File(context.cacheDir, "updates")
        val usableCache = runCatching { context.cacheDir.usableSpace }.getOrDefault(0L)
        val target = if (usableCache >= 80L * 1024L * 1024L) {
            cacheUpdates
        } else {
            File(context.filesDir, "updates")
        }
        if (!target.exists()) target.mkdirs()
        return target
    }

    fun isApkNewerThanInstalled(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() < 500_000L) return false
        val pkg = readApkPackageName(context, apkFile)
        if (!pkg.isNullOrBlank() && pkg != context.packageName) return false
        val code = readApkVersionCode(context, apkFile) ?: return false
        return code > BuildConfig.VERSION_CODE.toLong()
    }

    fun clearStaleUpdateApks(context: Context) {
        listOf(File(context.cacheDir, "updates"), File(context.filesDir, "updates")).forEach { dir ->
            val apk = File(dir, "CineNova-update.apk")
            if (apk.exists() && !isApkNewerThanInstalled(context, apk)) {
                runCatching { apk.delete() }
            }
        }
    }

    fun getDownloadedApkFile(context: Context): File {
        val cacheFile = File(File(context.cacheDir, "updates"), "CineNova-update.apk")
        if (cacheFile.exists() && cacheFile.length() >= 500_000L) return cacheFile
        val filesFile = File(File(context.filesDir, "updates"), "CineNova-update.apk")
        if (filesFile.exists() && filesFile.length() >= 500_000L) return filesFile
        return File(resolveUpdatesDir(context), "CineNova-update.apk")
    }

    fun startBackgroundDownload(
        context: Context,
        apkUrl: String,
        patchUrl: String = "",
        patchFromVersionCode: Int = 0,
        patchTargetSha256: String = "",
        onCompleted: (Result<File>) -> Unit = {}
    ) {
        if (_downloadState.value.isDownloading && _downloadState.value.apkUrl == apkUrl) return
        activeDownloadJob?.cancel()
        val appCtx = context.applicationContext
        _downloadState.value = ApkDownloadUiState(
            isDownloading = true,
            apkUrl = apkUrl
        )
        activeDownloadJob = updaterScope.launch {
            val result = downloadApk(
                context = appCtx,
                apkUrl = apkUrl,
                patchUrl = patchUrl,
                patchFromVersionCode = patchFromVersionCode,
                patchTargetSha256 = patchTargetSha256,
                onProgress = { dl, tot ->
                    val frac = if (tot > 0L) (dl.toFloat() / tot.toFloat()).coerceIn(0f, 1f) else 0f
                    _downloadState.value = _downloadState.value.copy(
                        isDownloading = true,
                        downloadedBytes = dl,
                        totalBytes = tot,
                        progressFraction = frac
                    )
                }
            )
            result.onSuccess { file ->
                _downloadState.value = _downloadState.value.copy(
                    isDownloading = false,
                    progressFraction = 1f,
                    downloadedFile = file,
                    errorMessage = null
                )
            }.onFailure { err ->
                _downloadState.value = _downloadState.value.copy(
                    isDownloading = false,
                    errorMessage = err.message ?: "Download failed. Please retry."
                )
            }
            withContext(Dispatchers.Main) {
                onCompleted(result)
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        patchUrl: String = "",
        patchFromVersionCode: Int = 0,
        patchTargetSha256: String = "",
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanApkUrl = requireHttpsUrl(apkUrl, "APK URL")
            val cleanPatchUrl = if (patchUrl.isNotBlank()) requireHttpsUrl(patchUrl, "Patch URL") else ""
            val dir = resolveUpdatesDir(context)
            val tempFile = File(dir, "CineNova-update.apk.tmp")
            val finalFile = File(dir, "CineNova-update.apk")
            if (tempFile.exists()) tempFile.delete()

            // Smart Delta Patch fast path (~2-6 MB instead of 50 MB full APK).
            // Automatically falls back to full APK download if base version doesn't match or patch fails.
            val canTryDeltaPatch = cleanPatchUrl.startsWith("https://", ignoreCase = true) &&
                patchFromVersionCode > 0 &&
                patchFromVersionCode == BuildConfig.VERSION_CODE
            if (canTryDeltaPatch) {
                val baseApk = ApkDeltaPatcher.getInstalledBaseApk(context)
                if (baseApk != null) {
                    val patchFile = File(dir, "CineNova-update.cndelta.tmp")
                    val deltaResult = runCatching {
                        if (patchFile.exists()) patchFile.delete()
                        val patchReq = Request.Builder()
                            .url(cleanPatchUrl)
                            .header("User-Agent", "CineNova-Updater/1.0")
                            .header("Accept", "application/octet-stream, */*")
                            .build()
                        client.newCall(patchReq).execute().use { response ->
                            if (!response.isSuccessful) error("Delta HTTP ${response.code}")
                            val body = response.body ?: error("Empty delta response")
                            val total = body.contentLength()
                            var downloaded = 0L
                            var lastReportMs = 0L
                            body.byteStream().use { input ->
                                FileOutputStream(patchFile).use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read <= 0) break
                                        output.write(buffer, 0, read)
                                        downloaded += read
                                        val now = System.currentTimeMillis()
                                        if (now - lastReportMs >= 100L || (total > 0L && downloaded >= total)) {
                                            lastReportMs = now
                                            onProgress(downloaded, total)
                                        }
                                    }
                                    output.flush()
                                }
                            }
                        }
                        ApkDeltaPatcher.applyPatch(
                            baseApk = baseApk,
                            patchFile = patchFile,
                            outputApk = finalFile,
                            expectedSha256Hex = patchTargetSha256
                        ).getOrThrow()
                    }
                    runCatching { patchFile.delete() }
                    if (deltaResult.isSuccess) {
                        val apkPackageName = readApkPackageName(context, finalFile)
                        val apkVersionCode = readApkVersionCode(context, finalFile)
                        if (apkPackageName == context.packageName &&
                            isApkAbiCompatible(finalFile) &&
                            isApkSignatureCompatible(context, finalFile) &&
                            apkVersionCode != null && apkVersionCode > BuildConfig.VERSION_CODE.toLong()
                        ) {
                            return@runCatching finalFile
                        }
                        runCatching { finalFile.delete() }
                    }
                }
            }

            val request = Request.Builder()
                .url(cleanApkUrl)
                .header("User-Agent", "CineNova-Updater/1.0")
                .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                .build()

            var lastIoError: Throwable? = null
            var downloadedOk = false
            for (attempt in 1..2) {
                if (tempFile.exists()) tempFile.delete()
                val attemptResult = runCatching {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException("Download failed (HTTP ${response.code})")
                        }
                        val body = response.body ?: throw IllegalStateException("Empty APK response")
                        val total = body.contentLength()
                        var downloaded = 0L
                        var lastReportMs = 0L

                        body.byteStream().use { input ->
                            FileOutputStream(tempFile).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    downloaded += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastReportMs >= 100L || (total > 0L && downloaded >= total)) {
                                        lastReportMs = now
                                        onProgress(downloaded, total)
                                    }
                                }
                                output.flush()
                            }
                        }
                        if (downloaded < 500_000L || (total > 0L && downloaded < total)) {
                            tempFile.delete()
                            throw IllegalStateException("Downloaded file looks incomplete (${downloaded / 1024} KB)")
                        }
                    }
                }
                if (attemptResult.isSuccess) {
                    downloadedOk = true
                    break
                } else {
                    lastIoError = attemptResult.exceptionOrNull()
                    if (attempt == 1) {
                        kotlinx.coroutines.delay(600L)
                    }
                }
            }
            if (!downloadedOk) {
                throw (lastIoError ?: IllegalStateException("Download failed. Please retry."))
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            // Fail CLOSED on corrupted/non-APK files or wrong package name
            val apkPackageName = readApkPackageName(context, finalFile)
            if (apkPackageName.isNullOrBlank() || apkPackageName != context.packageName) {
                finalFile.delete()
                throw IllegalStateException("Corrupted or incompatible update package (${apkPackageName ?: "invalid APK"}). Please retry.")
            }

            // Guard against ABI mismatch (e.g. arm64-only Mobile APK on 32-bit armeabi-v7a Android TV)
            if (!isApkAbiCompatible(finalFile)) {
                finalFile.delete()
                throw IllegalStateException("This APK does not support your device CPU (${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}).")
            }

            // Verify signing certificate matches installed package so incompatible/tampered APKs fail cleanly
            if (!isApkSignatureCompatible(context, finalFile)) {
                finalFile.delete()
                throw IllegalStateException("Update signing certificate does not match the installed app.")
            }

            // Guard against server metadata mismatch: never reinstall the same or older APK in a loop
            val apkVersionCode = readApkVersionCode(context, finalFile)
            if (apkVersionCode == null || apkVersionCode <= BuildConfig.VERSION_CODE.toLong()) {
                finalFile.delete()
                throw IllegalStateException("Already up to date (v${BuildConfig.VERSION_NAME}).")
            }

            // Optional remote-config SHA-256 binds the downloaded APK to the release metadata.
            val expectedSha = patchTargetSha256.trim().lowercase()
            if (expectedSha.isNotBlank()) {
                if (!expectedSha.matches(Regex("[0-9a-f]{64}"))) {
                    finalFile.delete()
                    throw IllegalStateException("Invalid update checksum metadata.")
                }
                val actualSha = sha256Hex(finalFile)
                if (!java.security.MessageDigest.isEqual(
                        expectedSha.toByteArray(Charsets.UTF_8),
                        actualSha.toByteArray(Charsets.UTF_8)
                    )
                ) {
                    finalFile.delete()
                    throw IllegalStateException("Update checksum verification failed.")
                }
            }

            finalFile
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun readApkPackageName(context: Context, apkFile: File): String? {
        return runCatching {
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)?.packageName
        }.getOrNull()
    }

    private fun isApkAbiCompatible(apkFile: File): Boolean {
        val supportedAbis = Build.SUPPORTED_ABIS?.toSet().orEmpty()
        if (supportedAbis.isEmpty()) return true
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val apkAbis = mutableSetOf<String>()
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name.startsWith("lib/") && name.endsWith(".so")) {
                        val abi = name.removePrefix("lib/").substringBefore('/')
                        if (abi.isNotBlank()) apkAbis.add(abi)
                    }
                }
                apkAbis.isEmpty() || apkAbis.any { it in supportedAbis }
            }
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun isApkSignatureCompatible(context: Context, apkFile: File): Boolean {
        return runCatching {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                android.content.pm.PackageManager.GET_SIGNATURES
            }
            val installedInfo = pm.getPackageInfo(context.packageName, flags) ?: return@runCatching true
            val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return@runCatching false
            fun certSet(info: android.content.pm.PackageInfo): Set<String> {
                val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.signingInfo?.apkContentsSigners ?: info.signingInfo?.signingCertificateHistory
                } else {
                    info.signatures
                }
                return sigs?.map { it.toCharsString() }?.toSet().orEmpty()
            }
            val installedCerts = certSet(installedInfo)
            val archiveCerts = certSet(archiveInfo)
            if (installedCerts.isEmpty() || archiveCerts.isEmpty()) return@runCatching false
            installedCerts.intersect(archiveCerts).isNotEmpty()
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun readApkVersionCode(context: Context, apkFile: File): Long? {
        return runCatching {
            val info = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
                ?: return@runCatching null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                info.versionCode.toLong()
            }
        }.getOrNull()
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }
            add(Intent(Settings.ACTION_SECURITY_SETTINGS))
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = runCatching {
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
            if (opened) return true
        }
        return false
    }

    private fun hasUnknownSourcesSettingsScreen(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
        return runCatching {
            intent.resolveActivity(context.packageManager) != null
        }.getOrDefault(false)
    }

    fun launchApkInstall(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists() || apkFile.length() < 500_000L) return InstallLaunchResult.FAILED
        // Some OEM Android TV boxes omit the unknown-sources settings screen; let the system installer attempt it directly.
        if (!canInstallPackages(context) && hasUnknownSourcesSettingsScreen(context)) {
            return InstallLaunchResult.NEEDS_PERMISSION
        }
        val contentUri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
        }.getOrNull() ?: return InstallLaunchResult.FAILED

        // Try ACTION_VIEW first, then fall back to deprecated ACTION_INSTALL_PACKAGE (better on older OEM phones & Android TV).
        val apkClip = ClipData.newRawUri("CineNova Update", contentUri)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            clipData = apkClip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val installPackageIntent = @Suppress("DEPRECATION") Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            data = contentUri
            clipData = apkClip
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            putExtra(Intent.EXTRA_RETURN_RESULT, false)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        for (intent in listOf(viewIntent, installPackageIntent)) {
            val launched = runCatching {
                val resInfos = context.packageManager.queryIntentActivities(intent, 0)
                for (info in resInfos) {
                    val pkg = info.activityInfo?.packageName ?: continue
                    runCatching {
                        context.grantUriPermission(pkg, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return InstallLaunchResult.LAUNCHED
        }
        return InstallLaunchResult.FAILED
    }
}
