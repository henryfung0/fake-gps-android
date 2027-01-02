package com.example.fakegps

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * User log collection: everything the app logs through [AppLog] (plus
 * crashes) is also written to a small rotating file in the app's private
 * storage, so the user can share it from Settings -> General -> Logs
 * when something misbehaves - no computer / adb needed.
 *
 * The shared report contains:
 *  - a header snapshot (app + Android version, device model, mock and
 *    Bluetooth GPS state, relevant permission states),
 *  - the collected app log (last ~1 MB, oldest rotated out),
 *  - this app process's own logcat tail (captures Bluetooth/system
 *    messages about this app; Android only allows reading own logs).
 *
 * Nothing is uploaded automatically: the file only leaves the phone when
 * the user taps Share and picks a destination. Tokens/secrets and email
 * addresses are scrubbed from log lines before writing; coordinates are
 * kept (they are the point of the app) and the Settings help text warns
 * the user to check before sharing.
 */
object LogCollector {

    private const val DIR = "logs"
    private const val FILE = "fake-gps.log"
    private const val MAX_BYTES = 512 * 1024L // per file, one rotated copy kept
    private const val LOGCAT_MAX_LINES = 2000
    private const val LOGCAT_MAX_BYTES = 256 * 1024

    @Volatile private var appContext: Context? = null
    private val lock = Any()
    private val timeFormat =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private val scrubPatterns = listOf(
        // key=value / key: value secrets
        Regex(
            "(?i)(token|secret|password|authorization|api[_-]?key|client_secret)" +
                "(\\s*[:=]\\s*)(\\S+)"
        ) to "$1$2<redacted>",
        // Bearer <token>
        Regex("(?i)(bearer\\s+)\\S+") to "$1<redacted>",
        // JWT-looking strings
        Regex("eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,}") to "<redacted-jwt>",
        // email addresses
        Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}") to "<redacted-email>"
    )

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        installCrashHandler()
        append(
            "I", "LogCollector",
            "App started v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) " +
                "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) " +
                "${Build.MANUFACTURER} ${Build.MODEL}",
            null
        )
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                append("E", "Crash", "Uncaught exception on ${thread.name}", error)
            } catch (_: Exception) {}
            previous?.uncaughtException(thread, error)
        }
    }

    private fun logDir(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, DIR).apply { mkdirs() }
    }

    private fun scrub(text: String): String {
        var out = text
        for ((pattern, replacement) in scrubPatterns) {
            out = pattern.replace(out, replacement)
        }
        return out
    }

    /** Append one entry; safe to call from any thread, never throws. */
    fun append(level: String, tag: String, message: String, throwable: Throwable?) {
        try {
            val dir = logDir() ?: return
            val stamp = synchronized(timeFormat) { timeFormat.format(Date()) }
            val sb = StringBuilder()
            sb.append(stamp).append(' ').append(level).append('/').append(tag)
                .append(": ").append(scrub(message)).append('\n')
            if (throwable != null) {
                sb.append(scrub(throwable.stackTraceToString())).append('\n')
            }
            synchronized(lock) {
                val file = File(dir, FILE)
                if (file.exists() && file.length() > MAX_BYTES) {
                    val rotated = File(dir, "$FILE.1")
                    try {
                        if (rotated.exists()) rotated.delete()
                        file.renameTo(rotated)
                    } catch (_: Exception) {}
                }
                file.appendText(sb.toString(), Charsets.UTF_8)
            }
        } catch (_: Exception) {
            // Logging must never break the app.
        }
    }

    /** Total bytes of collected log on disk (current + rotated). */
    fun logSizeBytes(): Long {
        val dir = logDir() ?: return 0L
        return listOf(FILE, "$FILE.1").sumOf { name ->
            val f = File(dir, name)
            if (f.exists()) f.length() else 0L
        }
    }

    fun clear() {
        synchronized(lock) {
            val dir = logDir() ?: return
            for (name in listOf(FILE, "$FILE.1")) {
                try { File(dir, name).delete() } catch (_: Exception) {}
            }
        }
        append("I", "LogCollector", "Logs cleared by user", null)
    }

    private fun readCollected(): String {
        val dir = logDir() ?: return "(no log directory)\n"
        val sb = StringBuilder()
        synchronized(lock) {
            for (name in listOf("$FILE.1", FILE)) {
                val f = File(dir, name)
                if (f.exists()) {
                    try { sb.append(f.readText(Charsets.UTF_8)) } catch (_: Exception) {}
                }
            }
        }
        return if (sb.isEmpty()) "(empty)\n" else sb.toString()
    }

    /** Own-process logcat tail; Android allows an app to read only its own. */
    private fun readLogcatTail(): String {
        return try {
            val process = Runtime.getRuntime().exec(
                arrayOf(
                    "logcat", "-d", "-v", "time",
                    "--pid=${Process.myPid()}", "-t", LOGCAT_MAX_LINES.toString()
                )
            )
            val text = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            try { process.waitFor() } catch (_: Exception) {}
            if (text.length > LOGCAT_MAX_BYTES) {
                text.substring(text.length - LOGCAT_MAX_BYTES)
            } else {
                text
            }
        } catch (e: Exception) {
            "(logcat unavailable: ${e.message})\n"
        }
    }

    private fun permissionState(context: Context, permission: String): String =
        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            "granted"
        } else {
            "denied"
        }

    private fun header(context: Context): String {
        val mock = MockLocationState.status
        val bt = BluetoothGpsState
        val adapter = try {
            context.getSystemService(BluetoothManager::class.java)?.adapter
        } catch (_: Exception) { null }
        val overlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context).toString()
        } else {
            "n/a"
        }
        val sb = StringBuilder()
        sb.appendLine("Fake GPS log report")
        sb.appendLine("Generated: ${synchronized(timeFormat) { timeFormat.format(Date()) }}")
        sb.appendLine(
            "App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" +
                if (BuildConfig.DEBUG) " debug" else " release"
        )
        sb.appendLine(
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}, " +
                "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        )
        sb.appendLine("Language: ${Loc.currentLang(context)}")
        sb.appendLine(
            "Mock location: running=${mock.isRunning} " +
                "lat=${MockLocationState.formatCoord(mock.latitude)} " +
                "lng=${MockLocationState.formatCoord(mock.longitude)} " +
                "jitter=${mock.jitterEnabled}"
        )
        sb.appendLine(
            "Bluetooth GPS: running=${bt.running} ble=${bt.bleAdvertising} " +
                "spp=${bt.sppListening} connected=${bt.connectedNames} " +
                "error=${bt.lastError}"
        )
        sb.appendLine(
            "Bluetooth adapter: present=${adapter != null} " +
                "enabled=${adapter?.isEnabled} " +
                "bleAdvertiser=${adapter?.bluetoothLeAdvertiser != null}"
        )
        sb.appendLine("Permissions:")
        sb.appendLine("  fine location: ${permissionState(context, android.Manifest.permission.ACCESS_FINE_LOCATION)}")
        if (Build.VERSION.SDK_INT >= 31) {
            sb.appendLine("  bluetooth connect: ${permissionState(context, android.Manifest.permission.BLUETOOTH_CONNECT)}")
            sb.appendLine("  bluetooth advertise: ${permissionState(context, android.Manifest.permission.BLUETOOTH_ADVERTISE)}")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            sb.appendLine("  notifications: ${permissionState(context, android.Manifest.permission.POST_NOTIFICATIONS)}")
        }
        sb.appendLine("  draw over apps: $overlay")
        return sb.toString()
    }

    /**
     * Build the shareable report file in cacheDir/logs/ and return it.
     * Call off the UI thread (reads logcat). Returns null on failure.
     */
    fun buildReportFile(context: Context): File? {
        return try {
            append("I", "LogCollector", "Log report shared by user", null)
            val dir = File(context.cacheDir, DIR).apply { mkdirs() }
            // Keep only the newest report in cache.
            dir.listFiles()?.forEach { try { it.delete() } catch (_: Exception) {} }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(dir, "fake-gps-log-$stamp.txt")
            val sb = StringBuilder()
            sb.append(header(context))
            sb.appendLine()
            sb.appendLine("===== App log =====")
            sb.append(scrub(readCollected()))
            sb.appendLine()
            sb.appendLine("===== Logcat (this app process, tail) =====")
            sb.append(scrub(readLogcatTail()))
            file.writeText(sb.toString(), Charsets.UTF_8)
            file
        } catch (_: Exception) {
            null
        }
    }
}
