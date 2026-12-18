package com.ta3.downloader

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import org.json.JSONObject

/**
 * Google's own sign-in page. What is typed stays between the user and Google: the app only takes youtube.com's cookies
 * once the sign-in has led there ([YouTubeAccount]), and then clears them from its browser, so that nothing else uses them.
 */
class YouTubeLoginActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)   // a password is typed here
        web = WebView(this)
        val frame = FrameLayout(this).apply { addView(web) }
        ViewCompat.setOnApplyWindowInsetsListener(frame) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(frame)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (web.canGoBack()) web.goBack() else finish() }
        })
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Google turns away a browser that says it is inside an app
            userAgentString = userAgentString.replace("; wv)", ")").replace(Regex("""Version/\S+ """), "")
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.url.scheme != "https"
            override fun onPageFinished(view: WebView, url: String) { if (isYouTube(url)) take() }
        }
        web.loadUrl(START)
    }

    private fun isYouTube(url: String) = android.net.Uri.parse(url).run { scheme == "https" && host in setOf("www.youtube.com", "m.youtube.com") }

    /** On youtube.com: signed in, the cookies and which of the account's channels it is are kept. */
    private fun take() {
        val cookies = CookieManager.getInstance().getCookie(YOUTUBE)
        if (done || !YouTubeAccount.complete(cookies)) return
        done = true
        web.evaluateJavascript("(function(){var c=window.ytcfg&&ytcfg.get?ytcfg:null;return {user:c?c.get('SESSION_INDEX'):null,page:c?c.get('DELEGATED_SESSION_ID'):null}})()") { said ->
            val about = runCatching { JSONObject(said) }.getOrNull()
            fun of(name: String) = about?.opt(name)?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            YouTubeAccount.signIn(YouTubeAccount.Session(cookies, of("user") ?: "0", of("page")))
            AppLogger.i("YouTubeLogin", "Signed in (one of several channels: ${of("page") != null})")
            forget()
            Toast.makeText(this, "Ste prihlásený do YouTube", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    /** The browser's own copy: only Google's, other sites' cookies there (Markíza's) are still needed. */
    private fun forget() {
        val jar = CookieManager.getInstance()
        for (site in listOf(YOUTUBE, "https://accounts.google.com", "https://www.google.com")) {
            val host = site.removePrefix("https://")
            for (name in jar.getCookie(site).orEmpty().split(';').map { it.trim().substringBefore('=') }.filter { it.isNotEmpty() }) {
                val end = "$name=; Max-Age=0; Path=/; Secure"
                jar.setCookie(site, end)
                if (!name.startsWith("__Host-")) {
                    jar.setCookie(site, "$end; Domain=$host")
                    jar.setCookie(site, "$end; Domain=.${host.substringAfter('.')}")
                }
            }
        }
        jar.flush()
        web.clearCache(true)
        web.clearFormData()
        android.webkit.WebStorage.getInstance().run { deleteOrigin(YOUTUBE); deleteOrigin("https://m.youtube.com"); deleteOrigin("https://accounts.google.com") }
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    private companion object {
        const val YOUTUBE = "https://www.youtube.com"
        const val START = "https://accounts.google.com/ServiceLogin?service=youtube&passive=true&hl=sk&continue=" +
            "https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Ddesktop%26next%3D%252F"
    }
}
