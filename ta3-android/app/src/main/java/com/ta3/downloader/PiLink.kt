package com.ta3.downloader

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Films downloaded by the Raspberry Pi at home, onto its disk, for the TV. The phone only sends the Prehraj.to page.
 *
 * Pairing: the TV shows a QR code ([Code]) with the Pi's addresses and a one-time secret, the user allows the phone on
 * the TV, and both sides work out the phone's key from the secret. The key is never sent: every request is signed with
 * it, as another computer can have the Pi's home address on another Wi-Fi. Away from home the Pi is reached through
 * Tailscale. The Pi's side: prehrajto-lg/proxy/pairing.py.
 */
object PiLink {
    private const val TAG = "PiLink"
    private const val FILE = "raspberry.json"
    /** How long the address that answered last is used without looking again. */
    private const val ADDRESS_MS = 30_000L

    private const val HOME_FIRST_MS = 1_500L

    /** What the QR code says. */
    data class Code(val lan: String, val vpn: String?, val secret: String)
    data class Pairing(val phone: String, val key: String, val lan: String, val vpn: String?)
    data class Film(
        val id: String, val pageUrl: String, val title: String, val state: String, val size: Long, val received: Long, val error: String?,
        /** Enough of it is there to start watching while the rest comes. */
        val ready: Boolean = false, val item: TmdbItem? = null, val season: Int? = null, val episode: Int? = null
    ) {
        val plays get() = state == "done" || ready
        val progress get() = if (size > 0) (received.toFloat() / size).coerceIn(0f, 1f) else 0f
        val running get() = state == "downloading" || state == "queued"
    }
    /** [available] false: the disk is not connected. */
    data class Disk(val available: Boolean, val free: Long, val films: List<Film>)

    /** The message is for the user. [removed]: the TV no longer allows this phone. */
    class PiException(message: String, val removed: Boolean = false) : IOException(message)

    private val gson = Gson()
    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false).build()
    private val quick = http.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()

    private val _paired = MutableStateFlow<Pairing?>(null)
    /** Null: no Pi. Filled by [load]. */
    val paired: StateFlow<Pairing?> = _paired
    private val _disk = MutableStateFlow<Disk?>(null)
    /** What the Pi said last. */
    val disk: StateFlow<Disk?> = _disk

    // ─── Pure parts ───────────────────────────────────────────────────────────

    internal fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    internal fun mac(key: String, vararg parts: String): String = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key.toByteArray(Charsets.US_ASCII), "HmacSHA256"))
        hex(doFinal(parts.joinToString("\n").toByteArray()))
    }
    internal fun requestSign(key: String, method: String, target: String, time: String, nonce: String, body: ByteArray) =
        mac(key, "request", method, target, time, nonce, hex(MessageDigest.getInstance("SHA-256").digest(body)))

    /** Null when it isn't the TV's code. Only addresses of a home network and of Tailscale are taken. */
    fun parseCode(text: String): Code? {
        if (!text.startsWith("prehraj-pi:1?")) return null
        val q = text.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val lan = q["lan"]?.takeIf { address(it) { a, b -> a == 192 && b == 168 || a == 10 || a == 172 && b in 16..31 } } ?: return null
        val vpn = q["vpn"]?.let { v -> if (address(v) { a, b -> a == 100 && b in 64..127 }) v else return null }
        val secret = q["code"]?.takeIf { Regex("[0-9a-f]{32}").matches(it) } ?: return null
        return Code(lan, vpn, secret)
    }

    private fun address(s: String, ok: (Int, Int) -> Boolean): Boolean {
        val m = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3}):(\d{1,5})""").matchEntire(s) ?: return false
        val n = m.groupValues.drop(1).map { it.toInt() }
        return n.take(4).all { it <= 255 } && n[4] in 1..65535 && ok(n[0], n[1])
    }

    internal fun parseDisk(json: String): Disk {
        val o = JsonParser.parseString(json).asJsonObject
        fun JsonObject.text(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString
        fun JsonObject.number(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
        return Disk(
            o.get("available")?.asBoolean == true, o.number("free"),
            o.getAsJsonArray("items")?.map { it.asJsonObject }?.mapNotNull { f ->
                val m = f.get("meta")?.takeIf { it.isJsonObject }?.asJsonObject
                Film(f.text("id") ?: return@mapNotNull null, f.text("pageUrl").orEmpty(), f.text("title").orEmpty(), f.text("state").orEmpty(),
                    f.number("size"), f.number("received"), f.text("error"), f.get("ready")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                    m?.get("item")?.takeIf { it.isJsonObject }?.asJsonObject?.let { t ->
                        TmdbItem(t.number("id").toInt(), t.text("mediaType") ?: "movie", t.text("title").orEmpty(), t.text("originalTitle").orEmpty(), t.text("year").orEmpty(),
                            t.text("posterPath"), t.text("backdropPath"), rating = t.text("rating")?.toDoubleOrNull() ?: 0.0)
                    }?.takeIf { it.id > 0 && it.title.isNotBlank() }, m?.number("season")?.toInt()?.takeIf { it > 0 }, m?.number("episode")?.toInt()?.takeIf { it > 0 })
            }.orEmpty()
        )
    }

    // ─── Pairing ──────────────────────────────────────────────────────────────

    // not in Android's backup: a copy of the key doesn't belong on another phone or in the cloud
    private fun file(context: Context) = File(context.noBackupFilesDir, FILE)

    /** Reads the saved pairing, once. */
    @Synchronized
    fun load(context: Context): Pairing? = _paired.value ?: try {
        file(context).takeIf { it.exists() }?.readText()?.let { gson.fromJson(JsonParser.parseString(it), JsonObject::class.java) }?.let { o ->
            Pairing(o["phone"].asString, o["key"].asString, o["lan"].asString, o["vpn"]?.takeIf { !it.isJsonNull }?.asString)
        }?.also { _paired.value = it }
    } catch (e: Exception) { AppLogger.w(TAG, "The saved Pi can't be read: ${e.javaClass.simpleName}"); null }

    @Synchronized
    private fun save(context: Context, p: Pairing) {
        val o = JsonObject().apply { addProperty("phone", p.phone); addProperty("key", p.key); addProperty("lan", p.lan); p.vpn?.let { addProperty("vpn", it) } }
        val tmp = File(context.noBackupFilesDir, "$FILE.new")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file(context))) throw IOException("not saved")
        _paired.value = p
    }

    /** Disconnects on both sides. False: the Pi didn't answer, so the TV still has this phone on its list. */
    suspend fun leave(context: Context): Boolean {
        val told = try { ask(context, "POST", "/phones/leave", JsonObject()); true } catch (e: PiException) { e.removed }
        forget(context)
        return told
    }

    /** Forgets the Pi, here only ([leave] tells it). */
    @Synchronized
    fun forget(context: Context) {
        file(context).delete()
        PiNews.forget(context)
        _paired.value = null; _disk.value = null; address = null
    }

    private fun randomHex(bytes: Int) = hex(ByteArray(bytes).also { SecureRandom().nextBytes(it) })

    /** Sends the scanned [code]: having read it is enough, and the TV shows it at the same moment. */
    suspend fun pair(context: Context, code: Code) {
        val phone = randomHex(8)
        val name = LanShare.name(context)
        val body = JsonObject().apply { addProperty("phone", phone); addProperty("name", name); addProperty("sign", mac(code.secret, "pair", phone, name)) }
            .toString().toByteArray()
        val key = mac(code.secret, "key", phone)
        val base = reach(code.lan, code.vpn) ?: throw PiException("Raspberry neodpovedá. Ste na domácej Wi-Fi alebo máte zapnutý Tailscale?")
        val until = System.currentTimeMillis() + 5 * 60_000
        while (System.currentTimeMillis() < until) {
            val (status, text) = try { send(Request.Builder().url("http://$base/pair").post(body.toRequestBody(TEXT)).build()) }
            catch (e: IOException) { delay(500); continue }
            if (status == 401) throw PiException("Kód už neplatí. Zobrazte na televízore nový.")
            if (status != 200) throw PiException("Raspberry odmietlo spojenie ($status).")
            when (JsonParser.parseString(text).asJsonObject["status"]?.asString) {
                "ok" -> { save(context, Pairing(phone, key, code.lan, code.vpn)); AppLogger.i(TAG, "paired"); return }
                "declined" -> throw PiException("Na televízore ste telefón odmietli.")
            }
            delay(500)   // a Raspberry from before this waits for an answer on the TV
        }
        throw PiException("Na televízore nikto neodpovedal.")
    }

    // ─── The Pi's films ───────────────────────────────────────────────────────

    suspend fun refresh(context: Context): Disk = parsed(context, ask(context, "GET", "/downloads", null))

    /** [item]: what it is on TMDB, for the TV's picture and "Pokračovať". */
    suspend fun add(context: Context, pageUrl: String, title: String, item: TmdbItem?, season: Int?, episode: Int?): Disk {
        val body = JsonObject().apply {
            addProperty("pageUrl", pageUrl); addProperty("title", title)
            add("meta", JsonObject().apply {
                addProperty("season", season); addProperty("episode", episode)
                if (item != null) add("item", JsonObject().apply {
                    addProperty("id", item.id); addProperty("title", item.title); addProperty("originalTitle", item.originalTitle)
                    addProperty("year", item.year); addProperty("rating", item.rating); addProperty("posterPath", item.posterPath); addProperty("backdropPath", item.backdropPath)
                    addProperty("mediaType", item.mediaType)
                })
            })
        }
        val text = ask(context, "POST", "/downloads", body)
        parseDisk(text).films.firstOrNull { it.pageUrl == pageUrl && it.running }?.let { PiNews.waitFor(context, it.id) }
        return parsed(context, text)
    }

    suspend fun delete(context: Context, id: String): Disk =
        parsed(context, ask(context, "POST", "/downloads/delete", JsonObject().apply { addProperty("id", id) }))

    /** Where the film plays from, by the address that answers now. */
    suspend fun address(context: Context, id: String): String {
        val p = load(context) ?: throw PiException("Raspberry nie je pripojené.", removed = true)
        return "http://${reach(p.lan, p.vpn) ?: throw PiException("Raspberry neodpovedá. Mimo domu zapnite Tailscale.")}/media/$id"
    }

    /** Where a TV at home gets the film from: it knows nothing of Tailscale. */
    fun homeAddress(context: Context, id: String): String =
        "http://${(load(context) ?: throw PiException("Raspberry nie je pripojené.", removed = true)).lan}/media/$id"

    /**
     * Whether [url] ([address]) goes straight over the home Wi-Fi: not to the Pi's Tailscale address, nor to its home
     * one through the tunnel, which shows in the phone's own end of the connection.
     */
    suspend fun isDirect(url: String): Boolean = runInterruptible(Dispatchers.IO) {
        val (host, port) = url.substringAfter("://").substringBefore('/').split(':')
        try {
            java.net.Socket().use { s -> s.connect(java.net.InetSocketAddress(host, port.toInt()), 3000); !tunnel(s.localAddress.address) }
        } catch (e: IOException) { false }
    }

    /** Tailscale's addresses: 100.64.0.0/10. */
    internal fun tunnel(a: ByteArray) = a.size == 4 && a[0].toInt() == 100 && (a[1].toInt() and 0xC0) == 64

    private fun parsed(context: Context, text: String) = parseDisk(text).also { if (_paired.value != null) { _disk.value = it; PiNews.look(context.applicationContext, it) } }

    private class Address(val base: String, val at: Long)
    @Volatile private var address: Address? = null
    private val TEXT = "text/plain; charset=utf-8".toMediaType()

    private suspend fun ask(context: Context, method: String, target: String, body: JsonObject?): String {
        val p = load(context) ?: throw PiException("Raspberry nie je pripojené.", removed = true)
        val bytes = body?.toString()?.toByteArray() ?: ByteArray(0)
        val known = address?.takeIf { System.currentTimeMillis() - it.at < ADDRESS_MS }?.base
        var failed: IOException? = null
        for (look in if (known != null) listOf(false, true) else listOf(true)) {
            val base = (if (look) reach(p.lan, p.vpn) else known)
                ?: throw PiException("Raspberry neodpovedá. Mimo domu zapnite Tailscale.")
            val time = (System.currentTimeMillis() / 1000).toString()
            val nonce = randomHex(16)
            val request = Request.Builder().url("http://$base$target").method(method, if (method == "POST") bytes.toRequestBody(TEXT) else null)
                .header("X-Phone", p.phone).header("X-Time", time).header("X-Nonce", nonce)
                .header("X-Sign", requestSign(p.key, method, target, time, nonce, bytes)).build()
            val (status, text) = try { send(request) } catch (e: IOException) { address = null; failed = e; continue }
            address = Address(base, System.currentTimeMillis())
            if (status == 200) return text
            val reason = try { JsonParser.parseString(text).asJsonObject["error"]?.asString } catch (e: Exception) { null }
            AppLogger.w(TAG, "$method $target: $status $reason")
            throw when {
                status == 401 && reason == "clock" -> PiException("Telefón a Raspberry majú rozdielny čas. Zapnite v telefóne automatický čas.")
                status == 401 -> {
                    // taken off on the TV: the key is of no use any more
                    if (reason == "pair" && load(context)?.key == p.key) forget(context)
                    PiException("Televízor už tento telefón nepozná. Pripojte ho znova v Nastaveniach.", removed = true)
                }
                else -> PiException(reason ?: "Raspberry odpovedalo chybou $status.")
            }
        }
        AppLogger.w(TAG, "$method $target: ${failed?.message}")
        throw PiException("Raspberry neodpovedá. Skúste to o chvíľu.")
    }

    /**
     * The Pi's address that answers. At home the Wi-Fi's, even if Tailscale's was quicker: Tailscale's encryption takes
     * half of the old Pi's processor, too much for a film (0.2 MB/s).
     * The Pi also shares the home network in Tailscale: unless the phone's Tailscale has "Use Tailscale subnets" off, the
     * home address goes through it too, and Android lets no app round it (tried 2026-12-28: EPERM). Elsewhere Tailscale's, after waiting [HOME_FIRST_MS] for the other.
     */
    private suspend fun reach(lan: String, vpn: String?): String? = coroutineScope {
        val home = async { answers(lan) }
        val away = async { vpn != null && answers(vpn) }
        val base = when {
            withTimeoutOrNull(HOME_FIRST_MS) { home.await() } == true -> lan
            away.await() -> vpn
            home.await() -> lan
            else -> null
        }
        home.cancel(); away.cancel()
        base
    }

    private suspend fun answers(base: String): Boolean = try {
        val (status, text) = send(Request.Builder().url("http://$base/health").build(), quick)
        status == 200 && JsonParser.parseString(text).asJsonObject["ok"]?.asBoolean == true
    } catch (e: CancellationException) { throw e } catch (e: Exception) { false }

    private suspend fun send(request: Request, client: OkHttpClient = http): Pair<Int, String> = runInterruptible(Dispatchers.IO) {
        client.newCall(request).execute().use { it.code to it.body?.string().orEmpty() }
    }
}
