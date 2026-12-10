package dev.fischmacro

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * "Sign in with Discord" to show the account in the app (2026-12-10; nothing is locked behind it). OAuth2 code grant
 * with PKCE, scope `identify` only (Discord rejects custom-scheme redirects for the implicit grant: "Redirect URI
 * 'lunarmacro://discord' is not supported by client"; mobile apps must use PKCE and discord-<id>:/authorize/callback).
 * The browser (or the Discord app) sends us back with ?code=…, we swap it for a token (public client: no secret), read
 * /users/@me once, keep the name and avatar on the phone, and drop the token. Discord app "Lunar Macro", created on the
 * user's developer account, Public Client on; the client ID is public.
 */
object DiscordLogin {
    const val CLIENT_ID = "1580547758194958398"
    const val REDIRECT = "discord-$CLIENT_ID:/authorize/callback"

    class User(val id: String, val username: String, val name: String)

    private fun userFile(ctx: Context) = File(ctx.getExternalFilesDir(null), "discord_user.txt")
    fun avatarFile(ctx: Context) = File(ctx.getExternalFilesDir(null), "discord_avatar.png")
    private fun stateFile(ctx: Context) = File(ctx.filesDir, "discord_state.txt")   // state \n PKCE verifier

    fun user(ctx: Context): User? = runCatching {
        val l = userFile(ctx).readLines(); User(l[0], l[1], l[2])
    }.getOrNull()

    fun signOut(ctx: Context) { userFile(ctx).delete(); avatarFile(ctx).delete() }

    /** Opens Discord's "authorize" page. */
    fun start(a: Activity) {
        val state = java.util.UUID.randomUUID().toString()
        val verifier = b64(ByteArray(48).also { java.security.SecureRandom().nextBytes(it) })
        stateFile(a).writeText("$state\n$verifier")
        val url = "https://discord.com/oauth2/authorize?client_id=$CLIENT_ID&response_type=code&scope=identify" +
            "&redirect_uri=" + Uri.encode(REDIRECT) + "&state=$state&code_challenge=${challenge(verifier)}&code_challenge_method=S256"
        a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun b64(b: ByteArray) = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    /** PKCE S256: base64url(sha256(verifier)). */
    fun challenge(verifier: String) = b64(java.security.MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

    /** The key=value pairs after '#' or '?' of the redirect. */
    fun params(redirect: String): Map<String, String> =
        redirect.substringAfter('#', redirect.substringAfter('?', "")).split('&').filter { '=' in it }
            .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    /** Finishes the sign-in from the redirect (network: call off the main thread). Null = ok, else the problem. */
    fun complete(ctx: Context, redirect: String): String? {
        val p = params(redirect)
        val saved = runCatching { stateFile(ctx).readLines() }.getOrNull()
        stateFile(ctx).delete()
        p["error"]?.let { return "Discord sign-in cancelled" }
        val code = p["code"] ?: return "Discord sign-in failed"
        if (saved == null || saved.size < 2 || p["state"] != saved[0]) return "Discord sign-in expired, try again"
        return runCatching {
            val t = URL("https://discord.com/api/v10/oauth2/token").openConnection() as HttpURLConnection
            t.requestMethod = "POST"; t.doOutput = true; t.connectTimeout = 10_000; t.readTimeout = 10_000
            t.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val form = mapOf("client_id" to CLIENT_ID, "grant_type" to "authorization_code", "code" to code,
                "redirect_uri" to REDIRECT, "code_verifier" to saved[1])
                .entries.joinToString("&") { (k, v) -> k + "=" + java.net.URLEncoder.encode(v, "UTF-8") }
            t.outputStream.use { it.write(form.toByteArray()) }
            if (t.responseCode != 200) error("token ${t.responseCode} ${t.errorStream?.bufferedReader()?.use { it.readText() }?.take(120)}")
            val token = org.json.JSONObject(t.inputStream.bufferedReader().use { it.readText() }).getString("access_token")
            val c = URL("https://discord.com/api/v10/users/@me").openConnection() as HttpURLConnection
            c.setRequestProperty("Authorization", "Bearer $token")
            c.connectTimeout = 10_000; c.readTimeout = 10_000
            val j = org.json.JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val id = j.getString("id"); val username = j.getString("username")
            val name = j.optString("global_name").takeIf { it.isNotEmpty() && it != "null" } ?: username
            userFile(ctx).writeText("$id\n$username\n$name\n")
            avatarFile(ctx).delete()
            j.optString("avatar").takeIf { it.isNotEmpty() && it != "null" }?.let { hash ->
                URL("https://cdn.discordapp.com/avatars/$id/$hash.png?size=128").openStream().use { i ->
                    avatarFile(ctx).outputStream().use { i.copyTo(it) }
                }
            }
            null
        }.getOrElse {
            // No DNS at all for the app = Android blocks its network (app info → Mobile data & Wi-Fi), seen 2026-12-10.
            if (it is java.net.UnknownHostException) "No internet for Lunar Macro: allow Wi-Fi / mobile data in its app info"
            else "Couldn't reach Discord: ${it.message}"
        }
    }
}

/** Catches discord-<id>:/authorize/callback, finishes the sign-in, and goes back to the main screen. */
class DiscordLoginActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent?.data?.toString() ?: run { finish(); return }
        Thread {
            val err = DiscordLogin.complete(this, data)
            runOnUiThread {
                Toast.makeText(this, err ?: "Signed in as ${DiscordLogin.user(this)?.name}", Toast.LENGTH_LONG).show()
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        }.start()
    }
}
