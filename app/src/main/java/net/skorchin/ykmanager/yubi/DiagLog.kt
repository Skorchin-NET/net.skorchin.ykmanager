package net.skorchin.ykmanager.yubi

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * App-wide diagnostics log (Settings > Diagnostics): steps such as QR scanning, plus the stack
 * trace of any crash, kept across restarts so it can be copied after FobHelm closes unexpectedly.
 *
 * Never log secrets. Scanned QR contents are never written: only their length and link type.
 * Crash messages go through [redact] so an otpauth:// link or secret in an exception message
 * can't end up in the log.
 */
object DiagLog {
    private const val MAX_LINES = 300
    private var file: File? = null
    private var header = ""

    /** Set when the previous run ended in a crash, until the user has seen the notice. */
    @Volatile var crashedLastRun = false
        private set

    fun init(context: Context) {
        if (file != null) return
        val app = context.applicationContext
        file = File(app.filesDir, "diagnostics.log")
        val version = runCatching {
            val p = app.packageManager.getPackageInfo(app.packageName, 0)
            @Suppress("DEPRECATION")
            "${p.versionName} (${if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()})"
        }.getOrDefault("?")
        header = "FobHelm $version, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}"
        val marker = File(app.filesDir, "diagnostics.crashed")
        crashedLastRun = marker.exists()
        marker.delete()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                append("CRASH on thread ${thread.name}:\n" + redact(sw.toString()).trimEnd())
                marker.createNewFile()
            }
            previous?.uncaughtException(thread, e)
        }
        log("app started")
    }

    fun acknowledgeCrash() { crashedLastRun = false }

    fun log(event: String) = runCatching { append(redact(event)) }.let { }

    @Synchronized private fun append(line: String) {
        val f = file ?: return
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        val lines = (if (f.exists()) f.readLines() else emptyList()) + "$stamp $line"
        f.writeText(lines.takeLast(MAX_LINES).joinToString("\n") + "\n")
    }

    fun text(): String = header + "\n" + (file?.takeIf { it.exists() }?.readText() ?: "(empty)")

    fun clear() { file?.delete(); log("log cleared") }

    /** What a scanned value looks like, without its contents: length and link type only. */
    fun describe(value: String?): String {
        if (value == null) return "nothing"
        val t = value.trim()
        val kind = if ("://" in t) t.substringBefore("://").take(24).lowercase() + "://" else "not a link"
        return "${t.length} characters, $kind"
    }

    private val otpLink = Regex("(?i)otpauth(-migration)?://\\S*")
    private val secretParam = Regex("(?i)(secret|data)=[^&\\s]*")
    fun redact(s: String): String = s.replace(otpLink) { "otpauth${it.groupValues[1]}://[redacted]" }
        .replace(secretParam) { "${it.groupValues[1]}=[redacted]" }
}
