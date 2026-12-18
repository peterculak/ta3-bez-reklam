package com.ta3.downloader

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * The user's YouTube sign-in, used only to read their own lists ([YouTubeLists]: Odporúčané, Odbery, the channels they
 * follow). Videos are looked up, played and downloaded signed out, as without it. It is kept in a file Android's backup
 * leaves out, and never written to a log.
 */
object YouTubeAccount {
    /** What youtube.com knows the user by. [pageId]: the channel picked, for an account with several. */
    class Session(val cookies: String, val authUser: String, val pageId: String?)

    private const val ORIGIN = "https://www.youtube.com"
    private var file: File? = null
    @Volatile private var session: Session? = null
    private val signedIn = MutableStateFlow(false)
    val isSignedIn: StateFlow<Boolean> = signedIn

    /** Google ended the last sign-in by itself (the user didn't sign out). */
    @Volatile var ended = false
        private set

    fun init(context: Context) {
        val f = File(context.noBackupFilesDir, "youtube_session.json")
        file = f
        session = runCatching {
            JSONObject(f.readText()).let { Session(it.getString("cookies"), it.optString("authUser", "0"), it.optString("pageId").ifBlank { null }) }
        }.getOrNull()?.takeIf { sapisid(it.cookies) != null }
        signedIn.value = session != null
    }

    /** Whether a page's cookies are those of somebody signed in. */
    fun complete(cookies: String?): Boolean = cookies != null && sapisid(cookies) != null && cookie(cookies, "LOGIN_INFO") != null

    fun signIn(new: Session) {
        file?.writeText(JSONObject().put("cookies", new.cookies).put("authUser", new.authUser).put("pageId", new.pageId ?: "").toString())
        session = new
        ended = false
        signedIn.value = true
    }

    /** Forgets the sign-in on this phone. [byGoogle]: it stopped working. */
    fun signOut(byGoogle: Boolean = false) {
        file?.delete()
        session = null
        ended = byGoogle
        signedIn.value = false
    }

    /** The headers that make a request to youtube.com the user's own; null when signed out. */
    internal fun headers(nowSeconds: Long = System.currentTimeMillis() / 1000): Map<String, String>? {
        val s = session ?: return null
        val key = sapisid(s.cookies) ?: return null
        return buildMap {
            put("Cookie", s.cookies)
            put("Authorization", authorization(key, nowSeconds))
            put("X-Origin", ORIGIN)
            put("X-Goog-AuthUser", s.authUser)
            s.pageId?.let { put("X-Goog-PageId", it) }
        }
    }

    internal fun authorization(sapisid: String, nowSeconds: Long): String {
        val hash = MessageDigest.getInstance("SHA-1").digest("$nowSeconds $sapisid $ORIGIN".toByteArray()).joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${nowSeconds}_$hash"
    }

    internal fun cookie(cookies: String, name: String): String? =
        cookies.split(';').map { it.trim() }.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.takeIf { it.isNotBlank() }

    private fun sapisid(cookies: String) = cookie(cookies, "SAPISID") ?: cookie(cookies, "__Secure-3PAPISID")
}
