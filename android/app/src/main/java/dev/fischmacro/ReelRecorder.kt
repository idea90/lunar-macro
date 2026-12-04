package dev.fischmacro

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Records reel rounds for BarTrackerReplayTest: each frame's reel rows (the bar row, the fish check
 * rows and BarTracker's shape rows, track span + 40 px) with the frame time and our hold state.
 * Only in debug builds with the "Record reels" setting on. ~14 KB per frame (~15 MB per 20 s reel).
 *
 * File (big-endian): "RREC", profile (UTF), w, h, x0, nx, nrows, rows[nrows], then per frame:
 * time ns (long), hold (byte), nrows*nx RGB bytes.
 */
class ReelRecorder private constructor(file: File, private val x0: Int, private val nx: Int, private val rows: IntArray) {
    private val out = DataOutputStream(BufferedOutputStream(FileOutputStream(file), 1 shl 16))
    private val buf = ByteArray(nx * 3)

    fun frame(f: Pixels, nowNs: Long, hold: Boolean) {
        out.writeLong(nowNs); out.writeByte(if (hold) 1 else 0)
        for (y in rows) {
            for (i in 0 until nx) {
                val c = f.pixel((x0 + i).coerceAtMost(f.w - 1), y)
                buf[i * 3] = (c shr 16).toByte(); buf[i * 3 + 1] = (c shr 8).toByte(); buf[i * 3 + 2] = c.toByte()
            }
            out.write(buf)
        }
    }

    fun close() = runCatching { out.close() }

    companion object {
        /** A recorder for this reel round, or null (release build, setting off, or no frame size yet). */
        fun startIfOn(ctx: Context, w: Int, h: Int): ReelRecorder? {
            if (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 || !Settings.recordReels) return null
            // The rows ReelReader and BarTracker read, for the bar row and the second bar row (if any).
            val rows = listOf(Settings.reelY, Settings.reelYAlt).filter { it > 0f }.flatMap { ry ->
                val y = (ry * h).toInt()
                listOf(y, (y - Settings.fishCheckUp * h).toInt(), (y + Settings.fishCheckDown * h).toInt(),
                    (y + 0.0056f * h).toInt(), (y + 0.011f * h).toInt())
            }.map { it.coerceIn(0, h - 1) }.distinct().toIntArray()
            val x0 = ((Settings.reelXStart * w).toInt() - 40).coerceAtLeast(0)
            val x1 = ((Settings.reelXEnd * w).toInt() + 40).coerceAtMost(w - 1)
            val dir = File(ctx.getExternalFilesDir(null), "reel_rec").apply { mkdirs() }
            return runCatching {
                ReelRecorder(File(dir, "reel_${System.currentTimeMillis()}.bin"), x0, x1 - x0 + 1, rows).also { r ->
                    r.out.write("RREC".toByteArray()); r.out.writeUTF(Settings.activeProfile(ctx) ?: "")
                    r.out.writeInt(w); r.out.writeInt(h); r.out.writeInt(x0); r.out.writeInt(r.nx)
                    r.out.writeInt(rows.size); rows.forEach { r.out.writeInt(it) }
                }
            }.getOrNull()
        }
    }
}
