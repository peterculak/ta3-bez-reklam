package com.ta3.downloader

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudflareFetcherTest {

    @Test
    fun testWebViewSolvesMarkizaChallenge() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        CloudflareFetcher.init(context)

        // Launch the main app activity to give WebView a window
        val device = UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation())
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)

        // Wait for app to launch and settle
        device.wait(Until.hasObject(By.pkg("com.ta3.downloader").depth(0)), 10_000)
        Thread.sleep(5000)

        // Use CloudflareFetcher with longer timeout (300s = 5 min)
        val html = withContext(Dispatchers.Main) {
            CloudflareFetcher.html("https://www.markiza.sk/videa/cele-epizody", 300_000)
        }

        println("SUCCESS: HTML length: ${html.length}")
        println("HTML preview: ${html.take(500)}")

        val cm = android.webkit.CookieManager.getInstance()
        val cookie = cm.getCookie("https://www.markiza.sk") ?: ""
        println("Cookie: $cookie")

        assert(html.length > 1000) { "Should get substantial HTML, got ${html.length}" }
        assert(cookie.contains("cf_clearance")) { "Should have cf_clearance cookie, got: $cookie" }
    }
}