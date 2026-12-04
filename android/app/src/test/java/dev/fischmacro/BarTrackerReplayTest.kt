package dev.fischmacro

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.nio.file.Files
import kotlin.math.abs

/**
 * Replays real reel recordings (ReelRecorder, .bin files pulled to tune/reel_rec; local only, skipped
 * without them) through the classic reader and BarTracker, with each recording's own config.
 * Prints a report per recording; checks that the tracker gives a reading whenever classic does.
 */
class BarTrackerReplayTest {
    private lateinit var dir: File
    private val ctx = android.content.ContextWrapper(null)

    @Before fun setUp() { dir = Files.createTempDirectory("lunar").toFile(); Settings.baseDirOverride = dir; Settings.load(ctx) }
    @After fun tearDown() { Settings.baseDirOverride = null; dir.deleteRecursively() }

    /** The recorded rows of one frame; other rows/columns read as black. */
    private class RecFrame(override val w: Int, override val h: Int, val x0: Int, val nx: Int, rows: IntArray, val data: ByteArray) : Pixels {
        private val rowIndex = IntArray(h) { -1 }.also { for ((i, y) in rows.withIndex()) it[y] = i }
        override fun pixel(x: Int, y: Int): Int {
            val r = rowIndex[y]; val i = x - x0
            if (r < 0 || i !in 0 until nx) return 0
            val o = (r * nx + i) * 3
            return (data[o].toInt() and 0xFF shl 16) or (data[o + 1].toInt() and 0xFF shl 8) or (data[o + 2].toInt() and 0xFF)
        }
    }

    @Test fun replayRecordings() {
        val files = File(File("../..").canonicalFile, "tune/reel_rec").listFiles { f -> f.name.endsWith(".bin") }?.sorted() ?: emptyList()
        assumeTrue("no recordings in tune/reel_rec", files.isNotEmpty())
        for (file in files) DataInputStream(file.inputStream().buffered(1 shl 16)).use { inp ->
            check(String(ByteArray(4).also { inp.readFully(it) }) == "RREC")
            val profile = inp.readUTF()
            val w = inp.readInt(); val h = inp.readInt(); val x0 = inp.readInt(); val nx = inp.readInt()
            val rows = IntArray(inp.readInt()) { inp.readInt() }
            File(dir, "active_profile.txt").writeText(profile); Settings.load(ctx)
            val tracker = BarTracker(Settings.reelXStart, Settings.reelXEnd, Settings.accelHold.coerceAtLeast(0.01f),
                Settings.accelRelease.coerceAtLeast(0.01f), Settings.latency)
            var n = 0; var classicN = 0; var trackN = 0; var differ = 0; var missing = 0
            val src = HashMap<String, Int>(); var proof = "-"
            while (true) {
                val t = try { inp.readLong() } catch (e: EOFException) { break }
                val hold = inp.readByte().toInt() == 1
                val f = RecFrame(w, h, x0, nx, rows, ByteArray(rows.size * nx * 3).also { inp.readFully(it) })
                val c = ReelReader.read(f)
                val r = tracker.update(f, t, hold)
                n++; if (c != null) classicN++; if (r != null) trackN++
                if (c != null && r == null) missing++
                if (c != null && r != null && abs(c.bar - r.bar) > 0.01f) differ++
                val s = Regex("src=(\\S+)").find(tracker.info)!!.groupValues[1]; src[s] = (src[s] ?: 0) + 1
                proof = Regex("proved=(\\S+)").find(tracker.info)!!.groupValues[1]
            }
            println("${file.name} [$profile]: $n frames, classic $classicN, tracker $trackN, differ>0.01 $differ, sources $src, proved $proof")
            assertTrue("${file.name}: tracker lost $missing frames classic read", missing == 0)
        }
    }
}
