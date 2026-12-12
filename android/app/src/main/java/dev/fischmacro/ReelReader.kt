package dev.fischmacro

import kotlin.math.abs

/** True when each RGB channel of [c] is within [tol] of [target]'s. */
internal fun matches(c: Int, target: Int, tol: Int): Boolean =
    abs((c shr 16 and 0xFF) - (target shr 16 and 0xFF)) <= tol &&
    abs((c shr 8 and 0xFF) - (target shr 8 and 0xFF)) <= tol &&
    abs((c and 0xFF) - (target and 0xFF)) <= tol

/**
 * Reads the reel minigame from one screen frame: where the fish and the player's bar are, using the
 * active config (Settings). Plain Kotlin on [Pixels], so ReelReaderTest runs it on saved screenshots.
 */
object ReelReader {
    class Reel(val fish: Float, val bar: Float, val barWidth: Float)

    /** Fish and bar positions as screen fractions on the reel line; null if the reel isn't showing. */
    fun read(f: Pixels, xs: Float = Settings.reelXStart, xe: Float = Settings.reelXEnd): Reel? {
        if (Settings.fishByContrast) return readContrast(f)?.takeIf { it.barWidth < Config.REEL_FULL_TRACK * (xe - xs) }
        // The bar row, then the second row if the config has one (a rod skin drawn differently, e.g.
        // Masterline Rod's Sanctuarium Lucis skin is only readable on its bar's bottom outline).
        val alt = Settings.reelYAlt
        return readAt(f, xs, xe, Settings.reelY) ?: if (alt > 0f) readAt(f, xs, xe, alt) else null
    }

    /** Last fish per track (keyed by the track's left end, so the two-bar minigame keeps two). */
    private val lastFish = HashMap<Int, Float>()

    /** Forget the last fish (call at the start of every reel). */
    fun resetFish() = lastFish.clear()

    /**
     * The progress bar under the track (standard UI; Dreambreaker video 2026-12-09, full res): rows ~962-968, white fill
     * (R+G+B ~760) from x 0.4026, empty part dark (~50-130), right end 0.5982. Progress = the first dark pixel after
     * which >= 90% of the bar stays dark: a sliding "/" shine and the night slashes cross the fill as dark stretches
     * of 10-20 px, so "first dark stretch" read 0.75 as 0.16 (live run 2026-12-09) and flipped the controls back for
     * 0.2-0.9 s at a time. The grey head at the fill's end counts as fill. null = no progress bar (left end not white).
     */
    fun progress(f: Pixels): Float? {
        val y = (PROG_Y * f.h).toInt().coerceIn(0, f.h - 1)
        val x0 = (PROG_X0 * f.w).toInt(); val x1 = (PROG_X1 * f.w).toInt()
        fun lum(x: Int) = f.pixel(x, y).let { (it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF) }
        val head = (0.005f * f.w).toInt().coerceAtLeast(2)
        var sum = 0; for (x in x0 + head until x0 + 3 * head) sum += lum(x)
        if (sum < 500 * 2 * head) return null
        val n = x1 - x0
        val dark = BooleanArray(n) { lum(x0 + it) < 300 }
        val suffix = IntArray(n + 1); for (i in n - 1 downTo 0) suffix[i] = suffix[i + 1] + if (dark[i]) 1 else 0
        for (i in 0 until n) if (dark[i] && suffix[i] >= 0.9f * (n - i)) return i.toFloat() / n
        return 1f
    }
    const val PROG_Y = 0.8935f; const val PROG_X0 = 0.4026f; const val PROG_X1 = 0.5982f

    /**
     * The fish's x from its candidate pixels [xs] on row [y]. One spot = its centre (as before). Several
     * spots used to be AVERAGED, which put the "fish" between the real line and e.g. dark rock seen through
     * Blade Of Glorp's see-through track (log 2026-12-04: readings 0.42-0.53 with the real fish still at
     * 0.608 and rock at 0.346). Now: the spot within [Config.FISH_NEAR] of the last fish, else the one most
     * like a fish line - tall (it sticks out above and below the bar) and thin.
     */
    internal fun pickFish(f: Pixels, y: Int, xs: List<Int>, key: Int): Float? {
        if (xs.isEmpty()) return null
        val gap = maxOf(2, Math.round(f.w / 2424f * 6))
        val runs = ArrayList<IntRange>()
        var a = xs[0]; var b = xs[0]
        for (k in 1 until xs.size) { if (xs[k] - b <= gap) b = xs[k] else { runs += a..b; a = xs[k]; b = xs[k] } }
        runs += a..b
        fun centre(r: IntRange) = xs.filter { it in r }.let { it.sum().toFloat() / it.size / f.w }
        val pick = if (runs.size == 1) runs[0] else {
            val last = lastFish[key]
            val near = last?.let { l -> runs.minByOrNull { abs(centre(it) - l) }?.takeIf { abs(centre(it) - l) <= Config.FISH_NEAR } }
            near ?: runs.maxByOrNull { r -> lineHeight(f, (r.first + r.last) / 2, y) - (r.last - r.first + 1) }!!
        }
        return centre(pick).also { lastFish[key] = it }
    }

    /** How many rows the fish colours run up and down from ([x], [y]) (gaps of 2 px allowed, capped). */
    private fun lineHeight(f: Pixels, x: Int, y: Int): Int {
        val fishColors = Settings.fishColors
        fun isFish(yy: Int) = yy in 0 until f.h && fishColors.any { (col, tol) -> matches(f.pixel(x, yy), col, tol) }
        val cap = (0.06f * f.h).toInt()
        fun reach(dir: Int): Int { var d = 0; var miss = 0; var k = 1
            while (k <= cap) { if (isFish(y + dir * k)) { d = k; miss = 0 } else if (++miss > 2) break; k++ }
            return d }
        return reach(-1) + reach(1) + 1
    }

    /** The row (screen fraction) the last successful [read] used. BarTracker scores boxes on it. */
    @Volatile var lastRowY = 0f; private set

    private fun readAt(f: Pixels, xs: Float, xe: Float, rowY: Float): Reel? {
        // A "bar" as wide as the whole track isn't a reel (seen after catches: something bright
        // across the reel row, with the "fish" stuck at the track end).
        val r = readRaw(f, xs, xe, rowY)?.takeIf { it.barWidth < Config.REEL_FULL_TRACK * (xe - xs) }
        if (r != null) lastRowY = rowY
        return r
    }

    /** One reel bar between track ends [xs]..[xe] (screen fractions; the two-bar minigame has two). */
    private fun readRaw(f: Pixels, xs: Float, xe: Float, rowY: Float): Reel? {
        val y = (rowY * f.h).toInt().coerceIn(0, f.h - 1)
        val x0 = (xs * f.w).toInt()
        val x1 = (xe * f.w).toInt().coerceAtMost(f.w - 1)
        val barBright = Settings.barBrightness
        val barRed = Settings.barRedness
        val byEdges = Settings.barByEdges
        val byDark = Settings.barByDark
        val byPale = Settings.barByPale
        val byWarm = Settings.barByWarm
        val byLavender = Settings.barByLavender
        val edgeColors = Settings.barEdgeColor
        var edgeMin = Int.MAX_VALUE; var edgeMax = -1; var edgeN = 0
        var fishN = 0; var barSum = 0L; var barN = 0
        val runGap = ((if (byPale) Config.REEL_RUN_GAP_PALE else Config.REEL_RUN_GAP) * f.w).toInt()
        val fishRim = Settings.fishRim
        val fishXs = ArrayList<Int>()
        var runStart = -1; var runLast = -1; var runN = 0
        var bestLen = 0; var bestStart = 0; var bestEnd = 0; var bestN = 0; var lumSum = 0L
        val tall = tallFish(f, y, x0, x1)
        for (x in x0..x1) {
            val c = f.pixel(x, y)
            if (tall[x - x0]) {
                fishN++; fishXs += x
                // A fish inside the bar is part of the bar's run (a wide fish, like Castbound's sword,
                // would otherwise split the bar in two).
                if (runStart >= 0 && x - runLast <= runGap) {
                    runLast = x; runN++
                    if (runLast - runStart > bestLen) { bestLen = runLast - runStart; bestStart = runStart; bestEnd = runLast; bestN = runN }
                }
            } else if (byEdges) {
                if (edgeColors.any { (col, tol) -> matches(c, col, tol) }) {
                    if (x < edgeMin) edgeMin = x
                    if (x > edgeMax) edgeMax = x
                    edgeN++
                }
            } else if (barPixel(c, barBright, barRed, byDark, byPale, byWarm, byLavender)) {
                barSum += x; barN++
                // Longest run of bar pixels (gaps up to RUN_GAP for the fish line and the arrows).
                if (runStart < 0 || x - runLast > runGap) { runStart = x; runN = 0 }
                runLast = x; runN++
                if (runLast - runStart > bestLen) { bestLen = runLast - runStart; bestStart = runStart; bestEnd = runLast; bestN = runN }
                lumSum += (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)
            }
        }
        if (byEdges) {
            // Bar = between its two glowing edges (works even when the bar's inside goes dark).
            if (fishN == 0 || edgeN < 4 || edgeMax - edgeMin < Config.BAR_MIN_WIDTH * f.w) return null
            return Reel(pickFish(f, y, fishXs, x0)!!, (edgeMin + edgeMax) / 2f / f.w,
                (edgeMax - edgeMin).toFloat() / f.w)
        }
        // fishRim only runs in brightness mode: the edges-mode return above comes first. So Glorp (edges
        // mode) never used it. Running it there too dropped the real fish in ~9% of glorp1.mp4 frames
        // (2026-12-02, compressed half-res video), so it stays off until checked on full-res recordings.
        var fishPx: List<Int> = fishXs
        if (fishRim > 0 && fishXs.isNotEmpty()) {
            fishPx = rimKeep(f, y, fishXs, fishRim)
            fishN = fishPx.size
        }
        if (fishN == 0 || barN < Config.BAR_MIN_WIDTH * f.w) return null
        // The real bar is ONE solid light run with the dark track around it. Scattered bright
        // pixels (text like "Touch To Open", hotbar names, scenery) are not a reel.
        if (bestLen < Config.BAR_MIN_WIDTH * f.w) return null
        if (bestN.toFloat() / (bestLen + 1) < Config.REEL_BAR_FILL) return null
        val barLum = lumSum.toFloat() / barN
        var rest = 0; var restDark = 0
        for (x in x0..x1) {
            if (x in bestStart..bestEnd) continue
            rest++
            val c = f.pixel(x, y)
            if ((c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF) < Config.REEL_TRACK_DARK * barLum) restDark++
        }
        val darkShare = Settings.trackDarkShare                  // per config; 0 = off (light tracks)
        if (rest > 0 && darkShare > 0f && restDark.toFloat() / rest < darkShare) return null
        return Reel(pickFish(f, y, fishPx, x0)!!, (bestStart + bestEnd) / 2f / f.w, (bestEnd - bestStart).toFloat() / f.w)
    }

    /**
     * Stellarwave-style reel bar: the bar is found by its edge colour, and the fish is a see-through
     * marker, so it's found as the spot that breaks the bar's smooth colour gradient (largest cluster).
     * Only counts when the track's two end arrows are visible, so HUD rows can't be mistaken for it.
     */
    private fun readContrast(f: Pixels): Reel? {
        val y = (Settings.reelY * f.h).toInt().coerceIn(0, f.h - 1)
        val x0 = (Settings.reelXStart * f.w).toInt()
        val x1 = (Settings.reelXEnd * f.w).toInt().coerceAtMost(f.w - 1)
        val search = (Config.TRACK_MARKER_SEARCH * f.w).toInt()
        fun marker(from: Int, to: Int) = (from.coerceIn(0, f.w - 1)..to.coerceIn(0, f.w - 1))
            .any { matches(f.pixel(it, y), Config.TRACK_MARKER, Config.TRACK_MARKER_TOL) }
        if (!marker(x0 - search, x0) || !marker(x1, x1 + search)) return null

        val edgeColors = Settings.barEdgeColor
        var edgeMin = Int.MAX_VALUE; var edgeMax = -1; var edgeN = 0
        for (x in x0..x1) if (edgeColors.any { (col, tol) -> matches(f.pixel(x, y), col, tol) }) {
            if (x < edgeMin) edgeMin = x
            if (x > edgeMax) edgeMax = x
            edgeN++
        }
        if (edgeN < 4 || edgeMax - edgeMin < Config.BAR_MIN_WIDTH * f.w) return null

        val off = (0.0083f * f.w).toInt()      // compare with the colour ~20px either side
        val margin = (0.0165f * f.w).toInt()   // ignore the bar's own borders and the track ends
        val gap = (0.0083f * f.w).toInt()
        val minD = Settings.fishContrast
        fun ch(c: Int, s: Int) = c shr s and 0xFF
        var bestStart = -1; var bestEnd = -1; var bestN = 0
        var curStart = -1; var curEnd = -1; var curN = 0
        for (x in (x0 + margin) until (x1 - margin)) {
            if (abs(x - edgeMin) < margin || abs(x - edgeMax) < margin) continue
            val c = f.pixel(x, y); val l = f.pixel(x - off, y); val r = f.pixel(x + off, y)
            var d = 0
            for (s in intArrayOf(16, 8, 0)) d += abs(ch(c, s) - (ch(l, s) + ch(r, s)) / 2)
            if (d < minD) continue
            if (curN > 0 && x - curEnd <= gap) { curEnd = x; curN++ }
            else { curStart = x; curEnd = x; curN = 1 }
            if (curN > bestN) { bestN = curN; bestStart = curStart; bestEnd = curEnd }
        }
        if (bestN < 6) return null
        return Reel((bestStart + bestEnd) / 2f / f.w, (edgeMin + edgeMax) / 2f / f.w,
            (edgeMax - edgeMin).toFloat() / f.w)
    }

    /**
     * Fish-line pixels on row [y] between x0..x1 (index x - x0). The fish line is tall: the pixel here,
     * and the ones fishCheckUp/Down above and below, must each match one of the fish colours (not
     * necessarily the same one - e.g. Pinion Aria's line is a gradient).
     */
    internal fun tallFish(f: Pixels, y: Int, x0: Int, x1: Int): BooleanArray {
        if (Settings.fishByBlade) return bladeFish(f, x0, x1)
        val yUp = (y - Settings.fishCheckUp * f.h).toInt().coerceIn(0, f.h - 1)
        val yDown = (y + Settings.fishCheckDown * f.h).toInt().coerceIn(0, f.h - 1)
        val fishColors = Settings.fishColors
        fun isFish(px: Int) = fishColors.any { (col, tol) -> matches(px, col, tol) }
        return BooleanArray(x1 - x0 + 1) { i -> val x = x0 + i; isFish(f.pixel(x, y)) && isFish(f.pixel(x, yUp)) && isFish(f.pixel(x, yDown)) }
    }

    /**
     * Blade mode (Oppressor): the fish is a silver dagger as grey as the bar inside it, between frets that are
     * greyer still. What only the dagger has: it runs unbroken through a tall band (rows BLADE_TOP..BLADE_BOTTOM,
     * from above the guitar neck to below it) in its blue-grey (R+G+B 250-720, blue 5-75 over red, blue >= green;
     * the teal water around is green > blue). A column counts if >= BLADE_SHARE of the band's rows are that colour.
     * 12 full-res frames (2026-12-04): the dagger in all 12, one slash arc once as well (continuity picks the fish).
     */
    private fun bladeFish(f: Pixels, x0: Int, x1: Int): BooleanArray {
        val top = (Config.BLADE_TOP * f.h).toInt().coerceIn(0, f.h - 1)
        val bottom = (Config.BLADE_BOTTOM * f.h).toInt().coerceIn(0, f.h - 1)
        return BooleanArray(x1 - x0 + 1) { i ->
            val x = x0 + i
            var n = 0; var ok = 0; var y = top
            while (y <= bottom) {
                val c = f.pixel(x, y)
                val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
                val lum = r + g + b
                if (lum in 250..720 && b - r in 5..75 && b >= g) ok++
                n++; y += 2
            }
            ok >= Config.BLADE_SHARE * n
        }
    }

    /**
     * fishRim (Blade Of Glorp): keep only narrow fish candidates with a bright edge just outside both
     * sides. Dark scenery seen through the see-through track matches the fish's dark core, but has no rim.
     */
    internal fun rimKeep(f: Pixels, y: Int, fishXs: List<Int>, fishRim: Int): List<Int> {
        val out = ArrayList<Int>()
        val reach = maxOf(1, Math.round(f.w / 2424f * 4))
        fun lum(px: Int) = (px shr 16 and 0xFF) + (px shr 8 and 0xFF) + (px and 0xFF)
        var i = 0
        while (i < fishXs.size) {
            var j = i
            while (j + 1 < fishXs.size && fishXs[j + 1] - fishXs[j] <= 2) j++
            val a = fishXs[i]; val b = fishXs[j]
            val left = (1..reach + 1).maxOf { lum(f.pixel((a - it).coerceAtLeast(0), y)) }
            val right = (1..reach + 1).maxOf { lum(f.pixel((b + it).coerceAtMost(f.w - 1), y)) }
            if (left >= fishRim && right >= fishRim && b - a + 1 <= Config.FISH_RIM_MAX_WIDTH * f.w)
                for (k in i..j) out += fishXs[k]
            i = j + 1
        }
        return out
    }

    /** The fish's x (screen fraction) on the reel row, or null (colour fish mode). */
    fun findFish(f: Pixels, xs: Float = Settings.reelXStart, xe: Float = Settings.reelXEnd): Float? {
        val y = ((if (lastRowY > 0f) lastRowY else Settings.reelY) * f.h).toInt().coerceIn(0, f.h - 1)
        val x0 = (xs * f.w).toInt(); val x1 = (xe * f.w).toInt().coerceAtMost(f.w - 1)
        val tall = tallFish(f, y, x0, x1)
        var xsList: List<Int> = (x0..x1).filter { tall[it - x0] }
        if (Settings.fishRim > 0 && !Settings.barByEdges) xsList = rimKeep(f, y, xsList, Settings.fishRim)   // same as classic
        return pickFish(f, y, xsList, x0)
    }

    /** Bright bars (white, blue...) by brightness; red bars (Tryhard) by how red they are. */
    /** A bar pixel by the config's rule: darkness mode = at most [bright] R+G+B, else [isBar]. */
    internal fun barPixel(c: Int, bright: Int, red: Int, dark: Boolean, pale: Boolean = false, warm: Boolean = false,
                          lavender: Boolean = false): Boolean =
        if (lavender) isLavender(c)
        else if (warm) isWarm(c)
        else if (dark) (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF) <= bright
        else if (pale) isPale(c, bright) || (red > 0 && isBar(c, Int.MAX_VALUE, red))
        else isBar(c, bright, red)

    /** Maelstrom's see-through lavender bar (150,156,255 -> 217,230,251, arrows ~126,122,178): bright and clearly
     *  blue, or darker but very blue. Bright water/sand behind it (e.g. 145,201,223) is neither, so it works where
     *  the track behind the bar is as bright as the bar (hand video 2026-12-11). */
    internal fun isLavender(c: Int): Boolean {
        val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
        return (b >= 235 && b - r >= 25) || (b - g >= 45 && b >= 165)
    }

    /** MiguRod's tan/orange bread bar on a red track as bright as it: green clearly above blue (the red track has
     *  them about equal: 232,92,97), not dark. */
    internal fun isWarm(c: Int): Boolean {
        val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
        return r >= 190 && g >= 110 && g - b >= 25
    }

    /** Masterline's default bar (cream -> cyan): one channel near 255 and none below [Config.PALE_MIN]. Its light-grey
     *  track peaks at ~233, and Lucis's gold beads have a low blue channel, so neither counts. */
    internal fun isPale(c: Int, peak: Int): Boolean {
        val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
        return maxOf(r, g, b) >= peak && minOf(r, g, b) >= Config.PALE_MIN
    }

    internal fun isBar(c: Int, minBright: Int, minRed: Int): Boolean {
        val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
        return r + g + b >= minBright || (minRed > 0 && r - (g + b) / 2 >= minRed)
    }
}
