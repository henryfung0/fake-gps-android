package com.example.fakegps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val releaseUrl: String
)

object UpdateManager {
    private const val TAG = "UpdateManager"
    private const val RELEASES_API =
        "https://api.github.com/repos/henryfung0/fake-gps-android/releases/latest"
    private const val USER_AGENT = "FakeGPSAndroid"
    private const val CONNECT_TIMEOUT_MS = 8000
    private const val READ_TIMEOUT_MS = 15000
    private const val UPDATE_DIR = "update"
    private const val APK_NAME = "app-update.apk"

    fun currentVersionName(context: Context): String {
        return try {
            @Suppress("DEPRECATION")
            val name = context.packageManager
                .getPackageInfo(context.packageName, 0).versionName
            name ?: "0.0.0"
        } catch (e: Exception) {
            AppLog.warn("Failed to read app version", e, tag = TAG)
            "0.0.0"
        }
    }

    fun isNewerVersion(remote: String, current: String): Boolean {
        val r = parseVersion(remote) ?: return false
        val c = parseVersion(current) ?: return false
        val size = maxOf(r.size, c.size)
        for (i in 0 until size) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun parseVersion(raw: String): List<Int>? {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val main = cleaned.substringBefore('-').substringBefore('+')
        if (main.isEmpty()) return null
        val parts = main.split('.')
        val nums = ArrayList<Int>(parts.size)
        for (part in parts) {
            val n = part.toIntOrNull() ?: return null
            nums.add(n)
        }
        return nums
    }

    /**
     * Checks the latest GitHub release on a background thread and calls [onResult]
     * on that same background thread with update info only when the release has a
     * newer version and an APK asset; otherwise calls it with null.
     */
    fun checkForUpdate(context: Context, onResult: (UpdateInfo?) -> Unit) {
        val appContext = context.applicationContext
        Thread {
            val info = try {
                val latest = fetchLatestRelease()
                val current = currentVersionName(appContext)
                if (latest != null && isNewerVersion(latest.versionName, current)) {
                    latest
                } else {
                    null
                }
            } catch (e: Exception) {
                AppLog.error("Update check failed", e, tag = TAG)
                null
            }
            onResult(info)
        }.start()
    }

    private fun fetchLatestRelease(): UpdateInfo? {
        val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                AppLog.warn("Update check HTTP ${connection.responseCode}", tag = TAG)
                return null
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) return null
            val version = tag.removePrefix("v").removePrefix("V")
            val releaseUrl = json.optString("html_url")
            val assets = json.optJSONArray("assets") ?: return null

            var apkUrl: String? = null
            var apkSize = 0L
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url")
                    apkSize = asset.optLong("size")
                    break
                }
            }
            if (apkUrl.isNullOrBlank()) return null

            return UpdateInfo(
                versionName = version,
                tagName = tag,
                apkUrl = apkUrl,
                apkSizeBytes = apkSize,
                releaseUrl = releaseUrl
            )
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Downloads the release APK into cache on a background thread.
     * [onProgress] and [onDone] are invoked on the background thread.
     */
    fun downloadUpdate(
        context: Context,
        info: UpdateInfo,
        onProgress: (percent: Int, bytesRead: Long, totalBytes: Long) -> Unit,
        onDone: (File?) -> Unit
    ) {
        val appContext = context.applicationContext
        Thread {
            val result = try {
                downloadApk(appContext, info, onProgress)
            } catch (e: Exception) {
                AppLog.error("Update download failed", e, tag = TAG)
                null
            }
            onDone(result)
        }.start()
    }

    private fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int, Long, Long) -> Unit
    ): File {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        val tmp = File(dir, "$APK_NAME.tmp")
        val dest = File(dir, APK_NAME)
        if (tmp.exists()) tmp.delete()
        if (dest.exists()) dest.delete()

        val connection = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/octet-stream")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val contentLength = connection.contentLengthLong
            val total = if (contentLength > 0) contentLength else info.apkSizeBytes
            var read = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        read += n
                        val percent = if (total > 0) {
                            ((read * 100) / total).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent, read, total)
                        }
                    }
                    output.flush()
                }
            }
            if (tmp.length() <= 0L) throw IllegalStateException("Empty APK")
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            return dest
        } finally {
            connection.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            AppLog.warn("Cannot open unknown-sources settings, falling back", e, tag = TAG)
            try {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            } catch (e2: Exception) {
                AppLog.warn("No settings screen for unknown sources", e2, tag = TAG)
            }
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            AppLog.warn("No installer activity found", e, tag = TAG)
            false
        } catch (e: Exception) {
            AppLog.warn("Failed to launch installer", e, tag = TAG)
            false
        }
    }
}
