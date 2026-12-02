package dev.fischmacro

import kotlin.math.abs

/** A screen image: pixel(x, y) = 0xRRGGBB. The phone's capture and the laptop tests both provide one. */
interface Pixels {
    val w: Int
    val h: Int
    fun pixel(x: Int, y: Int): Int
}

/**
 * Finds Fisch's SHAKE button. Plain Kotlin (no Android), so the exact same code runs in the
 * laptop simulation test (app/src/test/.../ShakeSimTest.kt) and on the phone.
 */
class ShakeDetector {
    /** An area to ignore, in frame pixels. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun contains(x: Int, y: Int) = x >= left && x < right && y >= top && y < bottom
    }
    /** Settings the ring test needs: brightness limits, rod-button position, our own overlay areas. */
    data class Params(val ringMin: Int = 120, val insideMax: Int = 95, val ringHits: Int = 12,
                      val castX: Float = 0.809f, val castY: Float = 0.699f, val own: List<Box> = emptyList())

    /** Set by [findShakeHidden] when it finds something (for the log). */
    var lastHidden: String? = null

    /** Light, neutral grey/white (the ring is ~171,171,173). */
    // Cached from Settings once per frame search (they're read per pixel).
    private var ringMin = 120; private var insideMax = 95; private var ringHits = 12

    private fun bright(c: Int): Boolean {
        val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
        val lo = minOf(r, g, b)
        return lo >= ringMin && maxOf(r, g, b) - lo <= 30
    }

    private fun dark(c: Int) = (c shr 16 and 0xFF) <= insideMax &&
        (c shr 8 and 0xFF) <= insideMax && (c and 0xFF) <= insideMax

    // 16 points around a circle (includes 45° so square hotbar slots don't pass as rings).
    private val ringN = 16
    private val ringCos = FloatArray(ringN) { kotlin.math.cos(it * 2 * Math.PI / ringN).toFloat() }
    private val ringSin = FloatArray(ringN) { kotlin.math.sin(it * 2 * Math.PI / ringN).toFloat() }

    /** Is there a white ring of radius ~r around (cx, cy)? Checks a small band to allow size error. */
    private fun ringAt(f: Pixels, cx: Int, cy: Int, r: Int, band: Int): Boolean {
        var hits = 0
        for (i in 0 until ringN) {
            var found = false
            var d = r - band
            while (d <= r + band && !found) {
                val x = cx + (ringCos[i] * d).toInt(); val y = cy + (ringSin[i] * d).toInt()
                if (bright(f.pixel(x, y))) found = true
                d++
            }
            if (found) hits++ else if (i + 1 - hits > ringN - ringHits) return false  // fail fast
        }
        return hits >= ringHits
    }

    /** Inside of a SHAKE button (dark fill) around (cx, cy): at least 4 of 6 points, failing fast. */
    private fun insideDark(f: Pixels, cx: Int, cy: Int, inner: Int, diag: Int): Boolean {
        var miss = 0
        if (!dark(f.pixel(cx, cy - inner))) miss++
        if (!dark(f.pixel(cx, cy + inner))) miss++
        if (miss > 2) return false
        if (!dark(f.pixel(cx - diag, cy - diag))) miss++
        if (!dark(f.pixel(cx + diag, cy + diag))) miss++
        if (miss > 2) return false
        if (!dark(f.pixel(cx + diag, cy - diag))) miss++
        if (!dark(f.pixel(cx - diag, cy + diag))) miss++
        return 6 - miss >= Config.SHAKE_INSIDE_HITS
    }

    /**
     * A real SHAKE button has a dark band just inside its white ring (between ring and the word SHAKE).
     * Text that happens to form a rough ring ("Touch To Open", bait info) has bright letters there.
     */
    private fun darkBand(f: Pixels, cx: Int, cy: Int, r: Int): Boolean {
        val rr = r * 0.8f
        var n = 0
        for (i in 0 until ringN) if (dark(f.pixel(cx + (ringCos[i] * rr).toInt(), cy + (ringSin[i] * rr).toInt()))) n++
        return n >= Config.SHAKE_BAND_DARK
    }

    /** Quick ring test: a bright ring pixel at 3 of the 4 points top/bottom/left/right. */
    private fun ringCross(f: Pixels, cx: Int, cy: Int, r: Int, band: Int): Boolean {
        var miss = 0
        for (k in 0 until 4) {
            val dx = if (k == 2) -1 else if (k == 3) 1 else 0
            val dy = if (k == 0) -1 else if (k == 1) 1 else 0
            var found = false
            var d = r - band
            while (d <= r + band && !found) { if (bright(f.pixel(cx + dx * d, cy + dy * d))) found = true; d++ }
            if (!found && ++miss > 1) return false
        }
        return true
    }

    /**
     * Centre of the SHAKE button as screen fractions, or null.
     * Coarse pass every 8px with cheap tests (dark inside + ring at 4 points), then a fine search
     * around a hit for the exact centre with the full 16-point ring test. [skip] = recently tapped spot.
     */
    /** SHAKE button: first by its pure-white "SHAKE" letters, then by the ring (fallback). */
    fun find(f: Pixels, skip: Pair<Float, Float>?, p: Params): Pair<Float, Float>? =
        findShakeWord(f, skip) ?: findShakeRing(f, skip, p)

    /**
     * Last resort for a SHAKE drawn UNDER Fisch's bait text (letters and dark inside hidden, only the
     * thin grey ring partly visible). Only searches the bait-text area. A ring point counts when it's
     * light grey and the pixel ~12 px further in is clearly darker; needs SHAKE_HIDDEN_HITS of 32.
     * Returns a tap point inside the button that ISN'T on the text (the darkest of 8 inner points),
     * so the tap doesn't land on the "Touch To Open" bait panel.
     */
    fun findShakeHidden(f: Pixels, skip: Pair<Float, Float>?): Pair<Float, Float>? {
        val r = (Config.SHAKE_RADIUS * f.h).toInt(); val band = Config.SHAKE_RADIUS_BAND; val inset = 12
        val n = 32
        val cs = FloatArray(n) { kotlin.math.cos(it * 2 * Math.PI / n).toFloat() }
        val sn = FloatArray(n) { kotlin.math.sin(it * 2 * Math.PI / n).toFloat() }
        fun lum(c: Int) = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)
        fun greyLight(c: Int): Boolean {
            val a = c shr 16 and 0xFF; val b = c shr 8 and 0xFF; val d = c and 0xFF
            val lo = minOf(a, b, d); return lo >= 120 && maxOf(a, b, d) - lo <= 30
        }
        fun hits(cx: Int, cy: Int, need: Int): Int {
            var h = 0; var miss = 0
            for (k in 0 until n) {
                var ok = false; var d = r - band
                while (d <= r + band && !ok) {
                    val c = f.pixel(cx + (cs[k] * d).toInt(), cy + (sn[k] * d).toInt())
                    if (greyLight(c) && lum(f.pixel(cx + (cs[k] * (d - inset)).toInt(), cy + (sn[k] * (d - inset)).toInt())) < lum(c) - 150) ok = true
                    d++
                }
                if (ok) h++ else if (++miss > n - need) return h   // fail fast
            }
            return h
        }
        val need = Config.SHAKE_HIDDEN_HITS
        val y0 = (Config.SHAKE_HIDDEN_Y0 * f.h).toInt(); val y1 = (Config.SHAKE_HIDDEN_Y1 * f.h).toInt()
        val x0 = (Config.SHAKE_HIDDEN_X0 * f.w).toInt(); val x1 = (Config.SHAKE_HIDDEN_X1 * f.w).toInt()
        var best = 0; var bx = 0; var by = 0
        for (cy in y0..y1 step 8) for (cx in x0..x1 step 8) {
            if (cy - r - band - inset < 0 || cy + r + band >= f.h) continue
            val h = hits(cx, cy, need); if (h > best) { best = h; bx = cx; by = cy }
        }
        if (best < need) return null
        for (cy in by - 6..by + 6 step 2) for (cx in bx - 6..bx + 6 step 2) {   // refine
            val h = hits(cx, cy, need); if (h > best) { best = h; bx = cx; by = cy }
        }
        if (skip != null) {
            val dx = bx - skip.first * f.w; val dy = by - skip.second * f.h
            if (dx * dx + dy * dy < r.toFloat() * r) return null
        }
        // Tap the inside spot with no text on it: of 8 spots at 0.6 r, the one whose 13x13 patch has
        // the dimmest brightest pixel (= only the button's dark fill, no letters).
        var tx = bx; var ty = by; var dark = Int.MAX_VALUE
        for (k in 0 until 8) {
            val t = k * Math.PI / 4
            val px = bx + (kotlin.math.cos(t) * r * 0.6).toInt(); val py = by + (kotlin.math.sin(t) * r * 0.6).toInt()
            var m = 0
            for (yy in py - 6..py + 6 step 2) for (xx in px - 6..px + 6 step 2) m = maxOf(m, lum(f.pixel(xx, yy)))
            if (m < dark) { dark = m; tx = px; ty = py }
        }
        lastHidden = "hidden SHAKE ring $best/32 at $bx,$by -> tap $tx,$ty"
        return tx.toFloat() / f.w to ty.toFloat() / f.h
    }

    // ---- SHAKE by its letters. The letters are pure white over the button's dark fill on any
    // background (the ring is only light grey and fades on bright scenes). Steps:
    //  1. count pure-white pixels in 4x3 px cells (every 3rd row, every 2nd pixel),
    //  2. slide a word-sized box: enough white inside, almost none just around it,
    //  3. check the best few spots against the letter stencil (ShakeTemplate), +-5 px.
    private val tplOn: IntArray by lazy {
        val pts = ArrayList<Int>()
        for (y in 0 until ShakeTemplate.H) for (x in 0 until ShakeTemplate.W)
            if (ShakeTemplate.ROWS[y][x] == '#') pts += (y shl 16) or x
        pts.toIntArray()
    }
    /** Template points well away from any letter stroke (the dark fill): must NOT be white. */
    private val tplOff: IntArray by lazy {
        val r = ShakeTemplate.ROWS
        fun near(x: Int, y: Int) = (-2..2).any { dy -> (-2..2).any { dx ->
            val yy = y + dy; val xx = x + dx
            yy in 0 until ShakeTemplate.H && xx in 0 until ShakeTemplate.W && r[yy][xx] == '#' } }
        val pts = ArrayList<Int>()
        for (y in 0 until ShakeTemplate.H step 2) for (x in 0 until ShakeTemplate.W step 2) if (!near(x, y)) pts += (y shl 16) or x
        pts.toIntArray()
    }
    private fun pureWhite(c: Int) = (c shr 16 and 0xFF) >= Config.SHAKE_WORD_WHITE &&
        (c shr 8 and 0xFF) >= Config.SHAKE_WORD_WHITE && (c and 0xFF) >= Config.SHAKE_WORD_WHITE
    private var wordGrid = IntArray(0)
    private var wordIntegral = IntArray(0)

    fun findShakeWord(f: Pixels, skip: Pair<Float, Float>?): Pair<Float, Float>? {
        if (f.h != ShakeTemplate.SOURCE_HEIGHT) return null   // stencil is for this screen size only
        val tw = ShakeTemplate.W; val th = ShakeTemplate.H
        val cx = 4; val cy = 3
        val y0 = (Config.SHAKE_WORD_MIN_Y * f.h).toInt(); val y1 = (Config.SHAKE_WORD_MAX_Y * f.h).toInt()
        val gw = f.w / cx; val gh = (y1 - y0) / cy
        if (wordGrid.size != gw * gh) { wordGrid = IntArray(gw * gh); wordIntegral = IntArray((gw + 1) * (gh + 1)) }
        val g = wordGrid; java.util.Arrays.fill(g, 0)
        for (gy in 0 until gh) {
            val y = y0 + gy * cy
            var x = 0
            while (x < gw * cx) { if (pureWhite(f.pixel(x, y))) g[gy * gw + x / cx]++; x += 2 }
        }
        val ii = wordIntegral; val iw = gw + 1
        for (gy in 0 until gh) {
            var acc = 0
            for (gx in 0 until gw) { acc += g[gy * gw + gx]; ii[(gy + 1) * iw + gx + 1] = ii[gy * iw + gx + 1] + acc }
        }
        fun box(a0: Int, b0: Int, c0: Int, d0: Int): Int {
            val a = maxOf(a0, 0); val b = maxOf(b0, 0); val c = minOf(c0, gw); val d = minOf(d0, gh)
            if (a >= c || b >= d) return 0
            return ii[d * iw + c] - ii[b * iw + c] - ii[d * iw + a] + ii[b * iw + a]
        }
        val bw = (tw + cx - 1) / cx; val bh = (th + cy - 1) / cy; val pad = 4
        val expect = tplOn.size / cy / 2f
        // Candidate boxes, strongest first, at most a few distinct spots.
        val cands = ArrayList<IntArray>()   // [frame*1000/count, |count-expect|, gx, gy]
        for (gy in 0 until gh - bh) for (gx in 0 until gw - bw) {
            val sIn = box(gx, gy, gx + bw, gy + bh)
            if (sIn < 0.6f * expect) continue
            val frame = box(gx - pad, gy - pad, gx + bw + pad, gy + bh + pad) - sIn
            if (frame > 0.25f * sIn) continue
            cands += intArrayOf(frame * 1000 / sIn, abs(sIn - expect).toInt(), gx, gy)
        }
        // Best-isolated box first (nothing white just around it = sits exactly on the word), then the
        // one closest to the word's own amount of white. Overlapping boxes of the same word are then
        // skipped, so the first one must be the well-aligned one.
        cands.sortWith(compareBy<IntArray>({ it[0] }, { it[1] }))
        val used = ArrayList<Int>()
        val quickN = (tplOn.size + 3) / 4
        for (c in cands) {
            val gx = c[2]; val gy = c[3]
            val ox0 = gx * cx; val oy0 = y0 + gy * cy
            if (used.any { val ux = it and 0xFFFF; val uy = it shr 16; abs(ox0 - ux) < tw && abs(oy0 - uy) < th }) continue
            used += (oy0 shl 16) or ox0
            if (used.size > Config.SHAKE_WORD_CANDIDATES) break
            var bestScore = -9f; var bestX = 0; var bestY = 0; var bestHit = 0f; var bestBad = 1f
            for (oy in oy0 - 4..oy0 + 4) for (ox in ox0 - 5..ox0 + 5) {
                if (ox < 0 || oy < 0 || ox + tw >= f.w || oy + th >= f.h) continue
                var q = 0; var i = 0
                while (i < tplOn.size) { val p = tplOn[i]; if (pureWhite(f.pixel(ox + (p and 0xFFFF), oy + (p shr 16)))) q++; i += 4 }
                if (q < 0.6f * quickN) continue
                var hit = 0; for (p in tplOn) if (pureWhite(f.pixel(ox + (p and 0xFFFF), oy + (p shr 16)))) hit++
                var bad = 0; for (p in tplOff) if (pureWhite(f.pixel(ox + (p and 0xFFFF), oy + (p shr 16)))) bad++
                val h = hit.toFloat() / tplOn.size; val b = bad.toFloat() / tplOff.size
                if (h - 2 * b > bestScore) { bestScore = h - 2 * b; bestX = ox + tw / 2; bestY = oy + th / 2; bestHit = h; bestBad = b }
            }
            if (bestHit >= Config.SHAKE_WORD_HIT && bestBad <= Config.SHAKE_WORD_BAD) {
                val fx = bestX.toFloat() / f.w; val fy = bestY.toFloat() / f.h
                if (skip != null) {
                    val dx = (fx - skip.first) * f.w; val dy = (fy - skip.second) * f.h
                    if (dx * dx + dy * dy < (Config.SHAKE_RADIUS * f.h).let { it * it }) continue
                }
                return fx to fy
            }
        }
        return null
    }

    fun findShakeRing(f: Pixels, skip: Pair<Float, Float>?, p: Params): Pair<Float, Float>? {
        ringMin = p.ringMin; insideMax = p.insideMax; ringHits = p.ringHits

        val r = (Config.SHAKE_RADIUS * f.h).toInt()
        val band = Config.SHAKE_RADIUS_BAND
        val inner = (r * 0.55f).toInt()
        val diag = (r * 0.85f * 0.707f).toInt()
        val margin = r + band + 6
        val coarse = 8
        val maxY = minOf(f.h - margin, (Config.SHAKE_MAX_Y * f.h).toInt())
        val own = p.own   // our overlay areas in frame pixels (floating bar with margin, status strip)
        fun allowed(fx: Float, fy: Float): Boolean {
            val near = { ix: Float, iy: Float, dist: Float ->
                val dx = (fx - ix) * f.w; val dy = (fy - iy) * f.h; dx * dx + dy * dy < dist * dist }
            if (Config.SHAKE_IGNORE.any { (ix, iy) -> near(ix, iy, Config.SHAKE_IGNORE_DIST * f.w) }) return false
            // The rod button's ring looks like SHAKE, but SHAKE often lands on top of it: only skip a
            // ring centred right on the button.
            if (near(p.castX, p.castY, Config.SHAKE_ROD_BTN_DIST * f.w)) return false
            if (skip != null && near(skip.first, skip.second, r.toFloat())) return false
            return true
        }
        for (cy in maxOf(margin, (Config.SHAKE_MIN_Y * f.h).toInt()) until maxY step coarse) {
            for (cx in margin until f.w - margin step coarse) {
                if (!insideDark(f, cx, cy, inner, diag)) continue
                if (own.any { it.contains(cx, cy) }) continue
                if (!ringCross(f, cx, cy, r, band)) continue
                // Fine search: the best-centred spot nearby that passes the full ring test.
                var best: Pair<Int, Int>? = null
                var dy = -coarse
                while (dy <= coarse && best == null) {
                    var dx = -coarse
                    while (dx <= coarse) {
                        val x = cx + dx; val y = cy + dy
                        if (insideDark(f, x, y, inner, diag) && ringAt(f, x, y, r, band)) { best = x to y; break }
                        dx += 2
                    }
                    dy += 2
                }
                val (bx, by) = best ?: continue
                // Centre of the passing area along x (the first hit is its left edge).
                var right = bx
                while (right + 2 <= cx + coarse && ringAt(f, right + 2, by, r, band)) right += 2
                val mx = (bx + right) / 2
                if (!darkBand(f, mx, by, r)) continue
                val fx = mx.toFloat() / f.w; val fy = by.toFloat() / f.h
                if (allowed(fx, fy)) return fx to fy
            }
        }
        return null
    }

}
