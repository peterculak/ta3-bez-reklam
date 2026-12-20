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
    private const val PICTURE = "youtube_avatar_"
    /** Who is signed in, as last read. [picture] is on the phone, so it is there at once and without a network. */
    data class Profile(val name: String, val handle: String, val picture: File?)

    private var file: File? = null
    @Volatile private var session: Session? = null
    private val signedIn = MutableStateFlow(false)
    val isSignedIn: StateFlow<Boolean> = signedIn
    private val known = MutableStateFlow<Profile?>(null)
    val profile: StateFlow<Profile?> = known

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
        if (session == null) forgetProfile() else known.value = runCatching {
            JSONObject(profileFile!!.readText()).let { p -> Profile(p.getString("name"), p.optString("handle"), File(f.parentFile, p.optString("picture")).takeIf { it.isFile }) }
        }.getOrNull()
    }

    private val profileFile: File? get() = file?.let { File(it.parentFile, "youtube_profile.json") }
    private fun pictures(): List<File> = file?.parentFile?.listFiles { f -> f.name.startsWith(PICTURE) }.orEmpty().toList()

    /** Reads who is signed in again. Without an answer what was known stays. */
    suspend fun refreshProfile() {
        val of = session ?: return
        val dir = file?.parentFile ?: return
        try {
            val account = YouTubeLists.account()
            // named after its address: a changed picture is another file, so the old one isn't shown from memory
            val picture = account.avatar?.let { File(dir, PICTURE + "%08x".format(it.hashCode())) }
            if (picture != null && !picture.isFile) runCatching { YouTubeLists.picture(account.avatar) }.onSuccess { bytes ->
                val part = File(dir, "${picture.name}.part")
                part.writeBytes(bytes)
                part.renameTo(picture)
            }
            synchronized(this) {
                if (session !== of) return forgetOthers()   // signed out, or somebody else in, meanwhile
                val shown = picture?.takeIf { it.isFile } ?: known.value?.picture?.takeIf { account.avatar != null && it.isFile }
                profileFile?.writeText(JSONObject().put("name", account.name).put("handle", account.handle).put("picture", shown?.name ?: "").toString())
                known.value = Profile(account.name, account.handle, shown)
                forgetOthers()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { AppLogger.d("YouTubeAccount", "Who is signed in wasn't read: ${e.javaClass.simpleName}") }
    }

    /** Pictures other than the one shown. */
    private fun forgetOthers() = pictures().filter { it != known.value?.picture }.forEach { it.delete() }

    private fun forgetProfile() {
        known.value = null
        profileFile?.delete()
        forgetOthers()
    }

    /** Whether a page's cookies are those of somebody signed in. */
    fun complete(cookies: String?): Boolean = cookies != null && sapisid(cookies) != null && cookie(cookies, "LOGIN_INFO") != null

    @Synchronized fun signIn(new: Session) {
        forgetProfile()
        file?.writeText(JSONObject().put("cookies", new.cookies).put("authUser", new.authUser).put("pageId", new.pageId ?: "").toString())
        session = new
        ended = false
        signedIn.value = true
    }

    /** Forgets the sign-in on this phone. [byGoogle]: it stopped working. */
    @Synchronized fun signOut(byGoogle: Boolean = false) {
        file?.delete()
        session = null
        forgetProfile()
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
