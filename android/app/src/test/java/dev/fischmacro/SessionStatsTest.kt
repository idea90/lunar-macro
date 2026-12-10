package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionStatsTest {
    @Test fun ratesAndResets() {
        SessionStats.reset()
        SessionStats.round("MiguRod", 10_000, 8_000)
        SessionStats.round("MiguRod", 10_000, null)            // nothing bit: time counts, no catch
        SessionStats.round("MiguRod", 10_000, 200)             // ghost reel: not a catch
        SessionStats.round("MiguRod", 6_000, 4_000)
        assertEquals("200/h · 6.0 s", SessionStats.short())     // 2 catches in 36 s
        assertEquals("MiguRod: 2 catches in 0.6 min, 200/h, avg reel 6.0 s", SessionStats.line())
        SessionStats.round("Default", 9_000, 5_000)            // other rod: starts over
        assertEquals("400/h · 5.0 s", SessionStats.short())
        SessionStats.reset()
        assertNull(SessionStats.short())
    }
}
