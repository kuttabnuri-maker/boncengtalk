package com.example.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.example.BuildConfig
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val versionName: String,
    val tagName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Checking(val isManual: Boolean) : UpdateState
    data class UpToDate(val currentVersion: String, val isManual: Boolean) : UpdateState
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateState
    data class Downloading(
        val release: ReleaseInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateState

    data class NeedsInstallPermission(
        val release: ReleaseInfo,
        val apkFile: File
    ) : UpdateState

    data class Error(
        val message: String,
        val isManual: Boolean
    ) : UpdateState
}

/**
 * Lightweight 1-Click Auto-Updater backed by GitHub Releases API using built-in
 * [HttpURLConnection] and [JSONObject] (zero heavy third-party dependencies).
 *
 * Offline-safe: automatic startup checks fail silently when there is no internet connection.
 */
class AppUpdater(private val context: Context) {

    companion object {
        private const val TAG = "BoncengAppUpdater"
        const val GITHUB_OWNER = "kuttabnuri-maker"
        const val GITHUB_REPO = "boncengtalk"
        const val LATEST_RELEASE_API =
            "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

        private const val CHECK_TIMEOUT_MS = 5_000
        private const val DOWNLOAD_CONNECT_TIMEOUT_MS = 10_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 20_000
        private const val MAX_REDIRECTS = 5
        private const val UPDATE_DIR_NAME = "updates"
        private const val UPDATE_APK_NAME = "boncengtalk-update.apk"

        /**
         * Compares semantic version strings numerically per segment (major.minor.patch),
         * stripping any leading 'v'/'V' or pre-release suffix.
         * Example: "v1.0.10" > "1.0.9" returns true.
         */
        fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
            val remoteParts = parseVersionSegments(remoteTag)
            val currentParts = parseVersionSegments(currentVersion)
            val maxLen = maxOf(remoteParts.size, currentParts.size)

            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        fun normalizeVersion(rawTag: String): String {
            return rawTag.trim().removePrefix("v").removePrefix("V")
        }

        private fun parseVersionSegments(version: String): List<Int> {
            val cleaned = normalizeVersion(version).substringBefore("-")
            if (cleaned.isEmpty()) return listOf(0)
            return cleaned.split(".").map { segment ->
                segment.filter { it.isDigit() }.toIntOrNull() ?: 0
            }
        }
    }

    private val appContext = context.applicationContext

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    suspend fun checkForUpdate(isManual: Boolean) {
        val currentState = _state.value
        if (currentState is UpdateState.Downloading || currentState is UpdateState.Checking) {
            return
        }

        _state.value = UpdateState.Checking(isManual = isManual)

        val result = withContext(Dispatchers.IO) {
            fetchLatestRelease()
        }

        result.fold(
            onSuccess = { release ->
                if (release == null) {
                    _state.value = if (isManual) {
                        UpdateState.UpToDate(BuildConfig.VERSION_NAME, isManual = true)
                    } else {
                        UpdateState.Idle
                    }
                    return
                }

                if (isNewerVersion(release.tagName, BuildConfig.VERSION_NAME)) {
                    _state.value = UpdateState.UpdateAvailable(release)
                } else {
                    _state.value = if (isManual) {
                        UpdateState.UpToDate(BuildConfig.VERSION_NAME, isManual = true)
                    } else {
                        UpdateState.Idle
                    }
                }
            },
            onFailure = { error ->
                if (error is CancellationException) throw error
                Log.d(TAG, "Update check skipped/failed (manual=$isManual): ${error.message}")
                _state.value = if (isManual) {
                    UpdateState.Error(
                        message = "Sedang offline atau server GitHub tidak terjangkau.",
                        isManual = true
                    )
                } else {
                    // Fail silently on automatic startup check when offline
                    UpdateState.Idle
                }
            }
        )
    }

    suspend fun downloadAndInstall(release: ReleaseInfo) {
        if (!isTrustedHttpsUrl(release.apkDownloadUrl)) {
            _state.value = UpdateState.Error(
                message = "URL unduhan APK tidak valid.",
                isManual = true
            )
            return
        }

        _state.value = UpdateState.Downloading(
            release = release,
            progress = 0f,
            downloadedBytes = 0L,
            totalBytes = -1L
        )

        val downloadResult = withContext(Dispatchers.IO) {
            downloadApkToCache(release)
        }

        downloadResult.fold(
            onSuccess = { apkFile ->
                installApkOrRequestPermission(release, apkFile)
            },
            onFailure = { error ->
                if (error is CancellationException) {
                    _state.value = UpdateState.Idle
                    throw error
                }
                Log.w(TAG, "APK download failed: ${error.message}")
                _state.value = UpdateState.Error(
                    message = "Gagal mengunduh update: ${error.localizedMessage ?: "Cek koneksi internet"}",
                    isManual = true
                )
            }
        )
    }

    fun installApkOrRequestPermission(release: ReleaseInfo, apkFile: File) {
        if (!apkFile.exists()) {
            _state.value = UpdateState.Error(
                message = "File update tidak ditemukan. Silakan unduh ulang.",
                isManual = true
            )
            return
        }

        val compatIssue = checkApkCompatibility(apkFile)
        if (compatIssue != null) {
            _state.value = UpdateState.Error(
                message = compatIssue,
                isManual = true
            )
            return
        }

        if (!appContext.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsInstallPermission(release = release, apkFile = apkFile)
            return
        }

        launchSystemApkInstaller(apkFile)
        _state.value = UpdateState.Idle
    }

    fun resumePendingInstallIfPermitted() {
        val current = _state.value
        if (current is UpdateState.NeedsInstallPermission &&
            appContext.packageManager.canRequestPackageInstalls()
        ) {
            val compatIssue = checkApkCompatibility(current.apkFile)
            if (compatIssue != null) {
                _state.value = UpdateState.Error(
                    message = compatIssue,
                    isManual = true
                )
            } else {
                launchSystemApkInstaller(current.apkFile)
                _state.value = UpdateState.Idle
            }
        }
    }

    private fun checkApkCompatibility(apkFile: File): String? {
        return runCatching {
            val pm = appContext.packageManager
            val archiveFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }

            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(archiveFlags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, archiveFlags)
            } ?: return "File APK update rusak atau tidak terbaca. Silakan unduh ulang."

            if (archiveInfo.packageName != appContext.packageName) {
                return "Paket APK (${archiveInfo.packageName}) tidak sesuai dengan BoncengTalk."
            }

            val installedInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    appContext.packageName,
                    PackageManager.PackageInfoFlags.of(archiveFlags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(appContext.packageName, archiveFlags)
            }

            val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.versionCode.toLong()
            }
            val installedVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                installedInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                installedInfo.versionCode.toLong()
            }
            if (archiveVersionCode < installedVersionCode) {
                return "Versi APK update (code $archiveVersionCode) lebih rendah dari aplikasi terpasang (code $installedVersionCode). Android menolak downgrade."
            }

            val archiveSig = extractFirstSignatureSha256(archiveInfo)
            val installedSig = extractFirstSignatureSha256(installedInfo)
            if (archiveSig != null && installedSig != null && archiveSig != installedSig) {
                Log.w(TAG, "APK signature mismatch: installed=$installedSig archive=$archiveSig")
                return "Tanda tangan APK berbeda dengan aplikasi yang terpasang (installed ${installedSig.take(8)}… vs update ${archiveSig.take(8)}…). Uninstall versi lama sekali saja lalu pasang APK rilis terbaru agar update berikutnya mulus."
            }
            null
        }.getOrElse { err ->
            Log.d(TAG, "Could not pre-check APK compatibility: ${err.message}")
            null
        }
    }

    private fun extractFirstSignatureSha256(pkgInfo: android.content.pm.PackageInfo): String? {
        val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo ?: return null
            val sigs = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
            sigs?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures?.firstOrNull()?.toByteArray()
        } ?: return null

        val digest = MessageDigest.getInstance("SHA-256").digest(sigBytes)
        return digest.joinToString("") { "%02X".format(it) }
    }

    fun openUnknownSourcesSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun dismiss() {
        _state.value = UpdateState.Idle
    }

    private fun fetchLatestRelease(): Result<ReleaseInfo?> = runCatching {
        val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CHECK_TIMEOUT_MS
            readTimeout = CHECK_TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BoncengTalk/${BuildConfig.VERSION_NAME}")
        }

        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                // Repository has no published GitHub Release yet
                return@runCatching null
            }
            if (code !in 200..299) {
                throw IllegalStateException("GitHub API HTTP $code")
            }

            val jsonText = connection.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val tagName = root.optString("tag_name").trim()
            if (tagName.isEmpty()) return@runCatching null

            val body = root.optString("body").trim()
                .ifBlank { "Perbaikan performa dan peningkatan kestabilan BoncengTalk." }

            val assets = root.optJSONArray("assets") ?: return@runCatching null
            var apkUrl: String? = null
            var apkName: String? = null

            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                val downloadUrl = asset.optString("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && isTrustedHttpsUrl(downloadUrl)) {
                    apkUrl = downloadUrl
                    apkName = name
                    break
                }
            }

            if (apkUrl == null || apkName == null) {
                return@runCatching null
            }

            ReleaseInfo(
                versionName = normalizeVersion(tagName),
                tagName = tagName,
                releaseNotes = body,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadApkToCache(release: ReleaseInfo): Result<File> = runCatching {
        val updatesDir = File(appContext.cacheDir, UPDATE_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
        val targetFile = File(updatesDir, UPDATE_APK_NAME)
        val tempFile = File(updatesDir, "$UPDATE_APK_NAME.part")
        if (tempFile.exists()) tempFile.delete()

        val connection = openFollowingRedirects(release.apkDownloadUrl)
        try {
            val totalBytes = connection.contentLengthLong
            var downloadedBytes = 0L
            var lastEmitMs = 0L

            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 60L) {
                            lastEmitMs = now
                            val progress = if (totalBytes > 0L) {
                                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            _state.value = UpdateState.Downloading(
                                release = release,
                                progress = progress,
                                downloadedBytes = downloadedBytes,
                                totalBytes = totalBytes
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            _state.value = UpdateState.Downloading(
                release = release,
                progress = 1f,
                downloadedBytes = downloadedBytes,
                totalBytes = maxOf(totalBytes, downloadedBytes)
            )
            targetFile
        } finally {
            connection.disconnect()
        }
    }

    private fun openFollowingRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0 until MAX_REDIRECTS) {
            if (!isTrustedHttpsUrl(currentUrl)) {
                throw SecurityException("Redirect tidak aman diblokir")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = DOWNLOAD_CONNECT_TIMEOUT_MS
                readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "BoncengTalk/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in listOf(
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308
                )
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect tanpa header Location")
                }
                currentUrl = location
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("Gagal mengunduh APK (HTTP $code)")
            }
        }
        throw IllegalStateException("Terlalu banyak redirect saat mengunduh APK")
    }

    private fun launchSystemApkInstaller(apkFile: File) {
        val apkUri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(installIntent)
    }

    private fun isTrustedHttpsUrl(url: String): Boolean {
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        if (!parsed.scheme.equals("https", ignoreCase = true)) return false
        val host = parsed.host?.lowercase().orEmpty()
        return host == "github.com" ||
            host.endsWith(".github.com") ||
            host.endsWith(".githubusercontent.com")
    }
}
