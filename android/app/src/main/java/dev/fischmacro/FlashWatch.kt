package dev.fischmacro

/**
 * Whole-screen flashes (Darkheart's slashes, 2026-12-05: a near-black frame, a bright one ~0.23 s later, then dim
 * frames fading back; ~0.5 s each, every few seconds; Oppressor has black-and-white flashes too). During and right
 * after one, the reel reading is garbage: dim frames gave a fake bar ~4x too wide that the tracker accepted and
 * steered by for ~0.45 s (tune/darkheart/dh1.log). [update] says whether to read "blind" (coast on the prediction).
 *
 * A flash = the frame's average brightness far from its recent level ([DELTA] of 0..255). Blind from then until
 * [BLIND_MS] after the last flash frame. If the brightness stays changed for [MAX_MS] it's a new scene, not a flash:
 * take it as the new level.
 */
class FlashWatch {
    private var base = -1f
    private var blindUntil = 0L
    private var flashSince = 0L

    /** Feed every frame; true = don't trust this frame's reading. */
    fun update(f: Pixels, nowNs: Long): Boolean = update(luma(f), nowNs)

    internal fun update(lum: Float, nowNs: Long): Boolean {
        if (base < 0f) { base = lum; return false }
        if (kotlin.math.abs(lum - base) > DELTA) {
            if (flashSince == 0L) flashSince = nowNs
            if (nowNs - flashSince > MAX_MS * 1_000_000L) { base = lum; flashSince = 0L; blindUntil = 0L; return false }
            blindUntil = nowNs + BLIND_MS * 1_000_000L
        } else {
            flashSince = 0L
            if (nowNs >= blindUntil) base += 0.05f * (lum - base)
        }
        return nowNs < blindUntil
    }

    /** Average of (R+G+B)/3 over a 16x9 grid. */
    fun luma(f: Pixels): Float {
        var s = 0L; var n = 0
        for (j in 0 until 9) for (i in 0 until 16) {
            val c = f.pixel(((i + 0.5f) / 16 * f.w).toInt(), ((j + 0.5f) / 9 * f.h).toInt())
            s += (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF); n++
        }
        return s / 3f / n
    }

    companion object {
        const val DELTA = 20f        // Darkheart video: black frame -57, bright +25, dim tail -10..-15 (covered by BLIND_MS)
        const val BLIND_MS = 450L
        const val MAX_MS = 1000L
    }
}
