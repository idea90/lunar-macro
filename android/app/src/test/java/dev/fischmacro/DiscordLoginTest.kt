package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiscordLoginTest {
    @Test fun readsTheRedirect() {
        val p = DiscordLogin.params("lunarmacro://discord#token_type=Bearer&access_token=abc%2Bd&expires_in=604800&scope=identify&state=s1")
        assertEquals("abc+d", p["access_token"]); assertEquals("s1", p["state"])
        val e = DiscordLogin.params("lunarmacro://discord?error=access_denied&error_description=The+user+denied&state=s1")
        assertEquals("access_denied", e["error"]); assertNull(e["access_token"])
        assertEquals(emptyMap<String, String>(), DiscordLogin.params("lunarmacro://discord"))
        val c = DiscordLogin.params("discord-1580547758194958398:/authorize/callback?code=xyz&state=s2")
        assertEquals("xyz", c["code"]); assertEquals("s2", c["state"])
        // RFC 7636 appendix B example
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", DiscordLogin.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }
}
