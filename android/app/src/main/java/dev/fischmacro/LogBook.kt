package dev.fischmacro

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The app's own memory of recent log lines, for "Export log" (main screen). Android's log buffer only keeps the last
 * ~30 s while reeling (~60 FischReel lines a second), so a problem noticed later was already gone (the stall reported
 * 2026-12-07). Flow lines (casts, reels, catches, parries...) and per-frame reel lines are kept in two rings.
 */
object LogBook {
    private const val FLOW_MAX = 2000
    private const val REEL_MAX = 3000          // ~50 s of reel frames at 60 fps
    private val flow = ArrayDeque<String>()
    private val reel = ArrayDeque<String>()
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    /** Log.d plus a copy in memory. */
    fun d(tag: String, msg: String) {
        Log.d(tag, msg)
        val line = "${synchronized(time) { time.format(Date()) }} $tag: $msg"
        synchronized(this) {
            val ring = if (tag == MacroService.REEL_TAG) reel else flow
            ring.addLast(line); if (ring.size > (if (ring === reel) REEL_MAX else FLOW_MAX)) ring.removeFirst()
        }
    }

    /** Everything for a bug report as one text. */
    fun report(ctx: Context): String = buildString {
        val pi = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val active = Settings.activeProfile(ctx) ?: Settings.DEFAULT_CONFIG
        appendLine("Lunar Macro log  ${time.format(Date())}")
        appendLine("App ${pi?.versionName ?: "?"}${if (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) " (debug)" else ""}  ·  ${Build.MANUFACTURER} ${Build.MODEL}  ·  Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Active config: $active  ·  auto-pick ${if (Settings.autoConfig(ctx)) "on" else "off"}  ·  quick cast ${if (Settings.quickCast(ctx)) "on" else "off"}")
        appendLine("Macro: ${MacroService.instance?.let { if (it.paused) "paused" else "running" } ?: "stopped"}  ·  taps ${if (TapService.instance != null) "on" else "off"}")
        appendLine("Session: ${SessionStats.line()}")
        appendLine()
        appendLine("== Config \"$active\"")
        runCatching { File(Settings.profilesDir(ctx), "$active.properties").readText() }.getOrNull()?.let { append(it) }
        appendLine()
        synchronized(this) {
            appendLine("== Macro events (last ${flow.size})"); flow.forEach { appendLine(it) }
            appendLine()
            appendLine("== Reel frames (last ${reel.size})"); reel.forEach { appendLine(it) }
        }
        appendLine()
        appendLine("== Android log (this app)")
        runCatching {
            val p = ProcessBuilder("logcat", "-d", "-v", "time", "--pid", android.os.Process.myPid().toString()).redirectErrorStream(true).start()
            p.inputStream.bufferedReader().readText()
        }.getOrElse { "(couldn't read: $it)" }.let { append(it) }
    }

    /** Saves the report to Downloads (or the app's folder before Android 10) and opens the share sheet. */
    fun export(ctx: Context): String {
        val name = "LunarMacro-log-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt"
        val text = report(ctx)
        val uri: Uri; val where: String
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("couldn't create the file")
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
            where = "Downloads/$name"
        } else {
            val f = File(ctx.getExternalFilesDir(null), name); f.writeText(text)
            uri = Uri.fromFile(f); where = f.path
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_SUBJECT, name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Share log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return where
    }
}
