package dev.fischmacro

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Masterline's mastery copies other rods' passives (wiki), so its config runs the other rods' watchers too. They must
 * not fire on Masterline's own visuals (Heaven's Ray beam every 1-3 s, the Lucis skin's gold). Streams the two
 * hand-recorded Masterline videos through ffmpeg (20 fps, 1212x540, local only) and counts what each watcher does.
 * Neither video has another rod's passive in it, so every trigger is false. Parry is NOT checked: it stays off for
 * Masterline (its marker search finds "brackets" all over the pale track: 25 false starts, 3 taps). Zone warnings
 * may fire on Heaven's Ray's white beam; what matters is that no zone target (= steering) follows. Only frames during a reel count (the
 * macro runs the watchers only in reel()): a frame is "in a reel" if Masterline's own config read a bar within 1 s.
 */
class MasterlineWatchersTest {
    private val root = File("../..").canonicalFile
    private lateinit var dir: File

    @Before fun setUp() {
        dir = Files.createTempDirectory("lunar").toFile(); Settings.baseDirOverride = dir
        val ctx = android.content.ContextWrapper(null)
        Settings.load(ctx); File(dir, "active_profile.txt").writeText("Masterline Rod"); Settings.load(ctx)
    }
    @After fun tearDown() { Settings.baseDirOverride = null; dir.deleteRecursively() }

    private class Half(val buf: ByteArray) : Pixels {
        override val w = 2424; override val h = 1080
        override fun pixel(x: Int, y: Int): Int {
            val i = ((y / 2) * 1212 + x / 2) * 3
            return (buf[i].toInt() and 0xFF shl 16) or (buf[i + 1].toInt() and 0xFF shl 8) or (buf[i + 2].toInt() and 0xFF)
        }
    }

    private fun run(video: String): Map<String, Int> {
        val f = File(root, video); assumeTrue("missing $f", f.exists()); assumeTrue("video replay: set VIDEO_TESTS=1", System.getenv("VIDEO_TESTS") != null)
        val p = try {
            ProcessBuilder("ffmpeg", "-loglevel", "error", "-threads", "1", "-i", f.path, "-vf", "fps=20,scale=1212:540",
                "-f", "rawvideo", "-pix_fmt", "rgb24", "-").redirectError(File("/dev/null")).start()
        } catch (e: java.io.IOException) { assumeTrue("no ffmpeg", false); throw e }
        var laser = LaserWatch(); var zone = ZoneWatch(0.833f, 0.323f, 0.677f)
        var record = RecordWatch(80); var parry = ParryWatch(0); var inReel = false
        val n = HashMap<String, Int>().withDefault { 0 }
        var wasLaser = false; var wasZone = false; var wasRecord = false; var wasParry = false
        var lastReel = Long.MIN_VALUE / 2; var reelFrames = 0; var zoneTargets = 0
        val buf = ByteArray(1212 * 540 * 3)
        p.inputStream.buffered(1 shl 20).use { inp ->
            var t = 0L
            while (true) {
                var off = 0
                while (off < buf.size) { val r = inp.read(buf, off, buf.size - off); if (r < 0) break; off += r }
                if (off < buf.size) break
                val px = Half(buf); val ns = t * 50_000_000L; t++
                if (ReelReader.read(px) != null) lastReel = ns
                if (ns - lastReel > 1_000_000_000L) { inReel = false; continue }
                if (!inReel) {   // a new reel: fresh watchers, like MacroService.reel()
                    inReel = true; laser = LaserWatch(); zone = ZoneWatch(0.833f, 0.323f, 0.677f); record = RecordWatch(80); parry = ParryWatch(0)
                    wasLaser = false; wasZone = false; wasRecord = false; wasParry = false
                }
                reelFrames++
                val l = laser.update(px, ns) != LaserWatch.Phase.NONE
                zone.update(px, ns)
                if (record.update(px, ns)) n["record tap"] = n.getValue("record tap") + 1
                if (parry.update(px, ns)) n["parry tap"] = n.getValue("parry tap") + 1
                if (l && !wasLaser) { n["laser warning"] = n.getValue("laser warning") + 1; println("$video laser at %.2f".format(ns / 1e9)) }
                if (zone.active && !wasZone) { n["zone warning"] = n.getValue("zone warning") + 1; println("$video zone ${zone.kind} at %.2f".format(ns / 1e9)) }
                if (record.showing && !wasRecord) { n["record showing"] = n.getValue("record showing") + 1; println("$video record at %.2f".format(ns / 1e9)) }
                if (parry.active && !wasParry) { n["parry box"] = n.getValue("parry box") + 1; println("$video parry box at %.2f".format(ns / 1e9)) }
                if (zone.target != null) { zoneTargets++; n["zone target frames"] = zoneTargets }
                wasLaser = l; wasZone = zone.active; wasRecord = record.showing; wasParry = parry.active
            }
            println("$video: ${t} frames, $reelFrames in reels, $n")
        }
        p.waitFor()
        return n
    }

    private fun harmful(n: Map<String, Int>) = n.filterKeys { it.startsWith("laser") || it.startsWith("record") || it == "zone target frames" }
    @Test fun defaultSkin() = assertEquals(emptyMap<String, Int>(), harmful(run("tune/masterline/ml1.mp4")))
    @Test fun lucisSkin() = assertEquals(emptyMap<String, Int>(), harmful(run("calib/video/masterline1.mp4")))
}
