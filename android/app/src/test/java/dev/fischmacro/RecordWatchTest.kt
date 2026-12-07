package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Record Breaker's check on drawn records shaped like the hand-played video (tune/record_breaker/rb_hand_rec.mp4,
 * 2026-12-07): marker from ~310° clockwise at ~360°/s, a 64° pink arc with a 14° yellow middle. The arc positions
 * are the video's four checks (yellow 207/45/35/51°) plus one right after the marker's start.
 */
class RecordWatchTest {
    private val w = 2424; private val h = 1080
    private class Img(override val w: Int, override val h: Int, val c: (Int, Int) -> Int) : Pixels {
        override fun pixel(x: Int, y: Int) = c(x, y)
    }

    /** A frame with the record (or plain scenery if [show] is false). */
    private fun frame(show: Boolean, yellowAt: Float, marker: Float) = Img(w, h) { x, y ->
        if (!show) return@Img 0x2A3A30
        val dx = x - RecordWatch.CX * w; val dy = y - RecordWatch.CY * h
        val r = hypot(dx, dy) / h
        if (r > 0.160f) return@Img 0x2A3A30
        val a = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 360.0) % 360.0).toFloat()
        fun near(c: Float, half: Float) = ((a - c + 540f) % 360f - 180f).let { it in -half..half }
        if (r in 0.128f..0.155f && near(marker, 2.5f)) return@Img 0xF0F0F0
        if (r in 0.137f..0.152f) {
            if (near(yellowAt, 7f)) return@Img 0xFFE65A
            if (near(yellowAt, 32f)) return@Img 0xFF3CAC
        }
        0x10141F
    }

    /** Runs one check; returns the marker angle when the tap reaches the game (tap time + lead), or null. */
    private fun check(yellowAt: Float, fps: Double, lead: Long = 100): Float? {
        val rw = RecordWatch(lead)
        var t = 0.0
        while (t < 3.0) {
            val show = t < 2.5
            val marker = ((310.0 + 360.0 * t) % 360.0).toFloat()
            if (rw.update(frame(show, yellowAt, marker), (t * 1e9).toLong()))
                return ((310.0 + 360.0 * (t + lead / 1000.0)) % 360.0).toFloat()
            t += 1.0 / fps
        }
        return null
    }

    private fun off(a: Float, b: Float) = kotlin.math.abs((a - b + 540f) % 360f - 180f)

    @Test fun tapsLandOnTheYellow() {
        for (fps in listOf(60.0, 30.0)) for (y in listOf(207f, 45f, 35f, 51f, 330f, 120f)) {
            val land = check(y, fps)
            println("fps $fps yellow $y -> lands $land")
            assertTrue("fps $fps yellow $y: no tap", land != null)
            // yellow is +-7°; one frame at 30 fps is 12° of spin
            assertTrue("fps $fps yellow $y: landed $land", off(land!!, y) <= if (fps >= 60) 7f else 13f)
        }
    }

    @Test fun noRecordNoTap() {
        val rw = RecordWatch(100)
        var t = 0.0
        while (t < 3.0) { assertEquals(false, rw.update(frame(false, 0f, 0f), (t * 1e9).toLong())); t += 1 / 60.0 }
        assertEquals(false, rw.showing)
    }

    @Test fun ringReading() {
        val s = RecordWatch(100).sample(frame(true, 45f, 300f))!!
        assertEquals(45f, s.yellow, 2f)
        assertEquals(300f, s.marker, 2f)
        assertEquals(13f, s.pinkFrom, 3f); assertEquals(77f, s.pinkTo, 3f)
    }

    @Test fun oneTapPerRecord() {
        val rw = RecordWatch(100); var taps = 0; var t = 0.0
        while (t < 6.0) {
            val show = t < 2.5 || t in 3.5..5.9
            val marker = ((310.0 + 360.0 * t) % 360.0).toFloat()
            if (rw.update(frame(show, 200f, marker), (t * 1e9).toLong())) taps++
            t += 1 / 60.0
        }
        assertEquals(2, taps)
    }
}
