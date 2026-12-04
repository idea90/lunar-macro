package dev.fischmacro

import kotlin.math.abs

/**
 * Rhythm minigame (Tranquility rod): tracks every falling note in each lane and says when to tap,
 * ONE tap per note, at the moment its centre reaches the target ring (+ offsetMs).
 *
 * Why (recording analysis 2026-12-02, tune/rhythm/): the old "tap while the ring centre is bright"
 * rule tapped each note 2-3 times. The 1st tap (~100-200 ms early) was ignored, the 2nd was judged,
 * and every Good/Bad followed a 3rd tap made while the note was leaving the ring.
 *
 * How: on each lane's centre line above the target ring, lane-coloured runs are note outlines (or a
 * whole note in the yellow lane, whose fill matches too). A note = a run's lower end (bottom edge)
 * with a run's upper end one note-diameter above it (top edge). Notes are followed by predicted
 * position (they fall at a steady speed), so each predicted arrival is tapped once - also after the
 * note has slid behind the target ring (~265 ms before it arrives), and in dense runs where notes
 * overlap. New notes only start high up (real notes fall in from the top), so hit flashes and glows
 * near the ring can't make extra taps.
 *
 * Plain Kotlin (no Android): the laptop test RhythmReplayTest replays a screen recording through it.
 */
class RhythmTracker(
    private val lanesX: List<Float>,       // lane centres, fractions of width
    private val ringY: Float,              // target ring centre, fraction of height
    private val colors: List<Int>,         // each lane's colour 0xRRGGBB
    private val offsetMs: Long,            // tap this long after the predicted arrival (negative = before)
) {
    // Fractions of screen height (2424x1080: note radius 88 px; scan from 95 px above the ring centre).
    private val noteR = 0.0815f
    private val scanStart = 0.088f         // just above the target ring's top edge
    private val scanTop = 0.06f            // top of the lanes
    private val pairTol = 0.014f           // top edge must be 2R above the bottom edge, +- this
    private val matchTol = 0.03f           // a detection belongs to a tracked note if within this of its prediction
    private val newNoteAbove = 0.30f       // a new note must first be seen at least this far above the ring
    private val colorTol = 60

    private class Note(var bottomY: Float, var lastNs: Long, var arrivalNs: Long,
                       var tapped: Boolean = false, var seen: Int = 1)

    private val notes = List(lanesX.size) { ArrayList<Note>() }
    /** Falling speed in screen heights per second. All notes fall at the same speed, so one value
     * learned from every lane (a fast song is learned within a few frames). */
    private var speed = DEFAULT_SPEED

    /** For the log: the learned speed at the last tap. */
    var lastInfo = ""

    private fun near(c: Int, t: Int) = abs((c shr 16 and 0xFF) - (t shr 16 and 0xFF)) < colorTol &&
        abs((c shr 8 and 0xFF) - (t shr 8 and 0xFF)) < colorTol && abs((c and 0xFF) - (t and 0xFF)) < colorTol

    /** Lane [i]'s note colour; lanes beyond the known colours (extra lanes in the settings) just need
     * to be bright, like rhythmShowing() treats them. */
    private fun laneColour(c: Int, i: Int): Boolean {
        val t = colors.getOrNull(i) ?: return (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF) >= 400
        return near(c, t)
    }

    /** Bottom edges (fractions of height) of the notes visible above the target ring in lane [i]. */
    private fun bottomEdges(f: Pixels, i: Int): List<Float> {
        val x = (lanesX[i] * f.w).toInt().coerceIn(2, f.w - 3)
        val y0 = ((ringY - scanStart) * f.h).toInt(); val y1 = (scanTop * f.h).toInt()
        fun on(y: Int) = laneColour(f.pixel(x, y), i) || laneColour(f.pixel(x - 2, y), i) || laneColour(f.pixel(x + 2, y), i)
        // Runs of lane colour, from y0 up to y1: lower ends (bottom edges) and upper ends, in pixels.
        val lows = ArrayList<Int>(); val highs = ArrayList<Int>()
        var y = y0; var inRun = false; var low = 0
        while (y >= y1) {
            val c = on(y)
            if (c && !inRun) { inRun = true; low = y }
            if (!c && inRun) { inRun = false; if (low < y0) lows += low; highs += y + 1 }   // a run touching y0 straddles it: its bottom is hidden
            y--
        }
        val d = 2 * noteR * f.h; val tol = pairTol * f.h
        // A lower end is a note's bottom edge if some run's upper end sits one diameter above it.
        return lows.filter { lo -> highs.any { hi -> abs((lo - hi) - d) <= tol } }.map { it.toFloat() / f.h }
    }

    /**
     * Feed one frame (taken at [nowNs]). Returns the lanes to tap now: notes whose predicted
     * arrival + offset has come. Call every frame while the rhythm game shows.
     */
    fun update(f: Pixels, nowNs: Long): List<Int> {
        for (i in lanesX.indices) {
            val list = notes[i]
            val seenNow = bottomEdges(f, i)
            val used = BooleanArray(seenNow.size)
            // Match tracked notes to detections by predicted position.
            for (n in list) {
                if (n.tapped) continue
                val dt = (nowNs - n.lastNs) / 1e9f
                val pred = n.bottomY + speed * dt
                // Tolerance grows with the distance it should have moved (fast songs, dropped frames).
                var best = -1; var bestD = matchTol + 0.35f * speed * dt
                for ((k, yb) in seenNow.withIndex()) if (!used[k] && abs(yb - pred) < bestD) { bestD = abs(yb - pred); best = k }
                if (best >= 0) {
                    used[best] = true
                    val yb = seenNow[best]
                    if (yb > n.bottomY && nowNs > n.lastNs) {
                        val v = (yb - n.bottomY) / ((nowNs - n.lastNs) / 1e9f)
                        if (v in 0.2f..5.0f) speed += 0.25f * (v - speed)
                    }
                    n.bottomY = yb; n.lastNs = nowNs; n.seen++
                    n.arrivalNs = nowNs + ((ringY - (yb - noteR)) / speed * 1e9f).toLong()
                }
                // not seen: it's sliding behind the target ring (or a frame glitch) - keep its prediction
            }
            // Unmatched detections high up are new notes.
            for ((k, yb) in seenNow.withIndex()) if (!used[k] && yb < ringY - newNoteAbove)
                list += Note(yb, nowNs, nowNs + ((ringY - (yb - noteR)) / speed * 1e9f).toLong())
            list.removeAll { (!it.tapped && it.seen < 3 && nowNs - it.lastNs > 150_000_000L) ||
                (it.tapped && nowNs - it.arrivalNs > 400_000_000L) }
        }
        return dueNow(nowNs)
    }

    /** Lanes whose next note is due by [nowNs] (each note returned once). Also usable between frames. */
    fun dueNow(nowNs: Long): List<Int> {
        val out = ArrayList<Int>()
        // Seen in >= 3 frames: a one-frame speck isn't a note.
        for (i in lanesX.indices) for (n in notes[i])
            if (!n.tapped && n.seen >= 3 && nowNs >= n.arrivalNs + offsetMs * 1_000_000L) { n.tapped = true; if (i !in out) out += i }
        if (out.isNotEmpty()) lastInfo = "v=%.2f".format(speed)
        return out
    }

    /** The earliest time any untapped note is due (for sleeping until then), or null. */
    fun nextDueNs(): Long? = notes.flatten().filter { !it.tapped && it.seen >= 3 }.minOfOrNull { it.arrivalNs + offsetMs * 1_000_000L }

    companion object {
        /** Measured falling speed: ~692 px/s on 1080 px tall = 0.64 screen heights per second. */
        const val DEFAULT_SPEED = 0.64f
    }
}
