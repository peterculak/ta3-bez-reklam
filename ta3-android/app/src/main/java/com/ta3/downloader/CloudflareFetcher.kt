package com.ta3.downloader

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import kotlin.coroutines.resume

/**
 * Reads a page through a real WebView (Chromium), so Cloudflare's "managed challenge" — which a plain HTTP client
 * cannot pass — is solved by the browser engine itself. This is how markiza.sk is read once its Cloudflare starts
 * answering OkHttp with HTTP 403. The `cf_clearance` cookie the solved challenge leaves behind stays in Android's
 * shared [CookieManager], and [cookieJar] lets OkHttp ride on it, so most pages are still fetched the fast way and
 * the WebView is only needed to win (or renew) the clearance.
 */
object CloudflareFetcher {
    private const val TAG = "CloudflareFetcher"

    /**
     * The WebView's own, unaltered User-Agent, which OkHttp then reuses so one clearance cookie fits both. We do not
     * invent a UA: a made-up one contradicts the Client-Hints the WebView still sends, and Cloudflare reads that
     * mismatch as a bot and puts up a challenge that never clears.
     */
    @Volatile var userAgent: String =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private set

    private lateinit var app: Context

    /** The activity on screen, if any, so the solving WebView can be attached to a real window and actually render. */
    private var foreground: java.lang.ref.WeakReference<Activity> = java.lang.ref.WeakReference(null)

    /** Returns the content ViewGroup of the foreground activity, or null if none. */
    fun getForegroundHost(): ViewGroup? {
        return foreground.get()?.takeIf { !it.isFinishing }?.findViewById<ViewGroup>(android.R.id.content)
    }

    fun init(context: Context) {
        app = context.applicationContext
        CookieManager.getInstance().setAcceptCookie(true)
        // Present as the real Chrome on this device (its own Chromium version, no "; wv"): Cloudflare challenges
        // anything that announces itself as an Android WebView, but lets Chrome through untouched.
        runCatching {
            val chromeVer = Regex("Chrome/([0-9.]+)").find(android.webkit.WebSettings.getDefaultUserAgent(app))?.groupValues?.get(1)
            if (chromeVer != null)
                userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVer Mobile Safari/537.36"
        }
        // after onCreate finishes (AppLogger.isEnabled is set by then): a logging-only header probe, off in production
        kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
            if (!AppLogger.isEnabled) return@launch
            WebView.setWebContentsDebuggingEnabled(true)
            runCatching {
                AppLogger.i(TAG, "WebView sends: " + html("https://httpbin.org/headers").replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").take(1600))
            }.onFailure { AppLogger.w(TAG, "header probe failed: ${it.message}") }
        }
        (app as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { foreground = java.lang.ref.WeakReference(a) }
            override fun onActivityPaused(a: Activity) { if (foreground.get() === a) foreground = java.lang.ref.WeakReference(null) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    /** Cloudflare's clearance is one page at a time; a second WebView while one is solving only competes for it. */
    private val gate = Mutex()

    /**
     * The final HTML of [url] after the browser has run the page's JavaScript (and so cleared any challenge).
     * Shows WebView on top for user to manually solve Turnstile, then returns HTML when cf_clearance appears.
     * Throws when the challenge is still up after [timeoutMs].
     */
    suspend fun html(url: String, timeoutMs: Long = 120_000L): String = gate.withLock {
        withContext(Dispatchers.Main) {
            val wv = newWebView()
            // Attach to the on-screen activity so the browser truly paints
            val host = foreground.get()?.takeIf { !it.isFinishing }?.findViewById<ViewGroup>(android.R.id.content)
            if (host != null) {
                // Add WebView ON TOP (index = childCount) so user can see and interact with it
                wv.alpha = 1f
                host.addView(wv, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            } else {
                // No window to attach to (e.g. a background refresh): give it a viewport so its JavaScript still runs.
                wv.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                )
                wv.layout(0, 0, 1080, 1920)
            }
            try {
                wv.loadUrl(url)
                var last = ""
                val startTime = System.currentTimeMillis()
                withTimeoutOrNull(timeoutMs) {
                    while (true) {
                        // Manual timeout check as fallback
                        if (System.currentTimeMillis() - startTime > timeoutMs) {
                            AppLogger.w(TAG, "Manual timeout check triggered for $url")
                            throw java.io.IOException("Cloudflare challenge timeout for $url")
                        }
                        delay(400)
                        val sig = eval(wv, SIGNAL_JS).split('\u0001')
                        val len = sig.getOrNull(0)?.toIntOrNull() ?: 0
                        val challenge = sig.getOrNull(1) == "1"
                        val complete = sig.getOrNull(2) == "1"
                        "len=$len cf=$challenge done=$complete".let { if (it != last) { AppLogger.d(TAG, "$url -> $it"); last = it } }

                        // Also check current URL - challenge page is on challenge-platform or cdn-cgi/challenge
                        val currentUrl = eval(wv, "window.location.href")

                        // Check for cf_clearance cookie
                        val cm = CookieManager.getInstance()
                        val cookie1 = cm.getCookie("https://www.markiza.sk") ?: ""
                        val cookie2 = cm.getCookie("https://markiza.sk") ?: ""
                        val hasClearance = cookie1.contains("cf_clearance") || cookie2.contains("cf_clearance")
                        val onChallengeUrl = currentUrl.contains("challenge-platform") || currentUrl.contains("cdn-cgi/challenge")

                        // Check if real page content exists (episode/show tiles, not challenge page).
                        // The programme page has no episode tiles: its JSON (in its scripts) names the playable
                        // episodes, which is what MarkizaProgramme.parse reads. A channel page's episode tiles sit
                        // outside its load-more list (which holds articles), and the /relacie index holds show
                        // tiles, so any episode or show tile counts as the real page.
                        val hasRealContent = eval(wv, """
                            (function() {
                                try {
                                    if (window.location.pathname.indexOf('/program') !== -1) {
                                        return document.documentElement.outerHTML.indexOf('playAVOD') !== -1;
                                    }
                                    return document.querySelectorAll('article[data-tracking-tile-asset="episode"], article[data-tracking-tile-asset="show"]').length > 0;
                                } catch(e) { return false; }
                            })()
                        """.trimIndent()) == "true"

                        // Success: on real markiza.sk URL, page loaded, has cookie, has real content
                        if (!onChallengeUrl && complete && len > 400 && hasClearance && hasRealContent) {
                            AppLogger.i(TAG, "Challenge solved! Real page loaded (len=$len, url=$currentUrl)")
                            val finalHtml = eval(wv, "document.documentElement.outerHTML")
                            if (url.contains("/program")) {
                                AppLogger.w(TAG, "=== PROGRAMME PAGE HTML DUMP ===")
                                AppLogger.w(TAG, finalHtml.take(50000))
                                AppLogger.w(TAG, "=== END PROGRAMME HTML DUMP ===")
                            }
                            CookieManager.getInstance().flush()
                            return@withTimeoutOrNull finalHtml
                        }

                        // If on real page with content but no cookie yet, wait for cookie
                        if (!onChallengeUrl && complete && len > 400 && hasRealContent && !hasClearance) {
                            AppLogger.d(TAG, "Real page loaded (len=$len) but no cf_clearance yet, waiting...")
                        }

                        // If we have cookie but still on challenge page, wait for redirect
                        if (hasClearance && onChallengeUrl) {
                            AppLogger.d(TAG, "Have cf_clearance but still on challenge URL ($currentUrl), waiting for redirect...")
                        }

                        // If we have cookie and content but challenge detection fires, wait
                        if (hasClearance && (challenge || len <= 400)) {
                            AppLogger.d(TAG, "Have cf_clearance but challenge=$challenge len=$len, waiting...")
                        }
                    }
                    @Suppress("UNREACHABLE_CODE") ""
                } ?: run {
                    val fullHtml = eval(wv, "document.documentElement.outerHTML")
                    AppLogger.w(TAG, "Not cleared ($last); title='${eval(wv, "document.title")}' fullHtmlLen=${fullHtml.length}")
                    AppLogger.w(TAG, "=== FULL HTML DUMP ===")
                    AppLogger.w(TAG, fullHtml)
                    AppLogger.w(TAG, "=== END HTML DUMP ===")
                    throw java.io.IOException("Cloudflare challenge not cleared for $url")
                }
            } finally {
                wv.stopLoading()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(): WebView = WebView(app).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.userAgentString = userAgent // the Chrome identity, matched on OkHttp too
        settings.loadsImagesAutomatically = true // enable images for better fingerprinting
        settings.blockNetworkImage = false
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        // keep every navigation (the challenge redirect included) inside this WebView, and log what the challenge does
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                if (AppLogger.isEnabled) AppLogger.d(TAG, "req ${req.method} ${req.url}")
                return null
            }
            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                AppLogger.w(TAG, "err ${req.url} -> ${err.errorCode} ${err.description}")
            }
            override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, resp: WebResourceResponse) {
                AppLogger.w(TAG, "httpErr ${req.url} -> ${resp.statusCode} ${resp.reasonPhrase}")
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                AppLogger.d(TAG, "console ${m.messageLevel()} ${m.sourceId()}:${m.lineNumber()} ${m.message()}")
                return true
            }
        }
    }

    /** Runs [js] and gives back its string value, with evaluateJavascript's own JSON-string wrapping peeled off. */
    private suspend fun eval(wv: WebView, js: String): String = suspendCancellableCoroutine { cont ->
        wv.evaluateJavascript(js) { raw ->
            val value = if (raw.isNullOrEmpty() || raw == "null") "" else try {
                org.json.JSONTokener(raw).nextValue().toString()
            } catch (_: Exception) { raw }
            if (cont.isActive) cont.resume(value)
        }
    }

    /**
     * Reports `<outerHTML length>\u0001<on a challenge?1:0>\u0001<loaded?1:0>` in one round-trip. The interstitial
     * is known by `window._cf_chl_opt` (set only there) or its title — not by the `challenge-platform` script, which
     * Cloudflare injects into ordinary pages too, so testing for that never reads as cleared.
     */
    private const val SIGNAL_JS =
        "(function(){try{var h=document.documentElement.outerHTML;" +
        "var cf=((typeof window._cf_chl_opt!=='undefined')||/just a moment|attention required|checking (if )?your browser|verifying you are human/i.test(document.title))?1:0;" +
        "var rc=document.readyState==='complete'?1:0;" +
        "return h.length+'\\u0001'+cf+'\\u0001'+rc;}catch(e){return '0\\u00011\\u00010';}})()"

    /**
     * Attempts to click the Turnstile checkbox if present.
     * Searches both main document and iframes (Turnstile often renders in an iframe).
     * Returns true if a checkbox was found and clicked.
     */
    private suspend fun clickTurnstileCheckbox(wv: WebView): Boolean {
        val js = """
            (function() {
                try {
                    function clickInDoc(doc) {
                        // The managed challenge page renders Turnstile inline (not in iframe).
                        // Find the widget container - it has a hidden input with id like "cf-chl-widget-XXX_response"
                        var responseInputs = doc.querySelectorAll('input[id^="cf-chl-widget-"][id$="_response"]');
                        for (var i = 0; i < responseInputs.length; i++) {
                            var container = responseInputs[i].closest('div[style*="display: grid"]') || responseInputs[i].parentElement;
                            if (!container) continue;

                            // The checkbox is rendered inside this container by Turnstile
                            // Try to find and click the checkbox element
                            var checkbox = container.querySelector('input[type="checkbox"], [role="checkbox"], .cf-turnstile-checkbox');
                            if (!checkbox) {
                                // Sometimes it's a div with click handler
                                checkbox = container.querySelector('[tabindex="0"], button, .checkbox');
                            }
                            if (checkbox) {
                                // Click it with multiple event types
                                ['touchstart', 'touchend', 'click', 'mousedown', 'mouseup'].forEach(function(type) {
                                    var evt = doc.createEvent('HTMLEvents');
                                    evt.initEvent(type, true, true);
                                    checkbox.dispatchEvent(evt);
                                });
                                return 'clicked_inline:' + responseInputs[i].id;
                            }

                            // If no checkbox found, click the center of the container
                            var rect = container.getBoundingClientRect();
                            var cx = rect.left + rect.width / 2;
                            var cy = rect.top + rect.height / 2;
                            ['touchstart', 'touchend', 'click', 'mousedown', 'mouseup'].forEach(function(type) {
                                var evt = doc.createEvent('HTMLEvents');
                                evt.initEvent(type, true, true);
                                evt.clientX = cx;
                                evt.clientY = cy;
                                container.dispatchEvent(evt);
                            });
                            return 'clicked_container:' + responseInputs[i].id;
                        }

                        // Fallback: look for any element with turnstile classes
                        var turnstileElements = doc.querySelectorAll('[class*="turnstile"], [class*="cf-chl"]');
                        for (var j = 0; j < turnstileElements.length; j++) {
                            var el = turnstileElements[j];
                            var rect = el.getBoundingClientRect();
                            if (rect.width > 0 && rect.height > 0) {
                                var cx = rect.left + rect.width / 2;
                                var cy = rect.top + rect.height / 2;
                                ['touchstart', 'touchend', 'click'].forEach(function(type) {
                                    var evt = doc.createEvent('HTMLEvents');
                                    evt.initEvent(type, true, true);
                                    evt.clientX = cx;
                                    evt.clientY = cy;
                                    el.dispatchEvent(evt);
                                });
                                return 'clicked_fallback:' + el.className;
                            }
                        }
                        return null;
                    }

                    // First try main document
                    var result = clickInDoc(document);
                    if (result) return result;

                    // Then try iframes (Turnstile often renders in an iframe)
                    var iframes = document.querySelectorAll('iframe');
                    for (var k = 0; k < iframes.length; k++) {
                        try {
                            var iframeDoc = iframes[k].contentDocument || iframes[k].contentWindow?.document;
                            if (iframeDoc) {
                                result = clickInDoc(iframeDoc);
                                if (result) return 'iframe:' + result;
                            }
                        } catch (e) {
                            // Cross-origin iframe, skip
                        }
                    }

                    return 'none';
                } catch (e) {
                    return 'error:' + e.message;
                }
            })()
        """.trimIndent()
        val result = eval(wv, js)
        AppLogger.d(TAG, "Turnstile click attempt: $result")
        return result.startsWith("clicked")
    }

    /**
     * Waits for Turnstile to complete by checking for cf_clearance cookie or redirect.
     */
    private suspend fun waitForTurnstileComplete(wv: WebView, timeoutMs: Long): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            delay(500)
            // Check if challenge is gone
            val sig = eval(wv, SIGNAL_JS).split('\u0001')
            val len = sig.getOrNull(0)?.toIntOrNull() ?: 0
            val challenge = sig.getOrNull(1) == "1"
            val complete = sig.getOrNull(2) == "1"

            if (!challenge && complete && len > 400) {
                return true
            }
            // Also check for cf_clearance cookie
            val cm = CookieManager.getInstance()
            val cookie = cm.getCookie("https://www.markiza.sk") ?: ""
            if (cookie.contains("cf_clearance")) {
                return true
            }
        }
        return false
    }

    /** Keeps OkHttp's cookies in the same jar the WebView fills, so clearance won in the browser carries over. */
    val cookieJar: CookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val cm = CookieManager.getInstance()
            val u = url.toString()
            cookies.forEach { cm.setCookie(u, it.toString()) }
            cm.flush()
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val header = CookieManager.getInstance().getCookie(url.toString()) ?: return emptyList()
            return header.split(';').mapNotNull { Cookie.parse(url, it.trim()) }
        }
    }
}
