package com.serhat.xtreamplayer

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private val ioExecutor = Executors.newFixedThreadPool(4)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        webView = WebView(this).apply {
            setBackgroundColor(0xFF0B0B14.toInt())
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = true
                allowContentAccess = true
                allowFileAccessFromFileURLs = true
                allowUniversalAccessFromFileURLs = true
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = "XtreamProAndroid/2.3 (Android ${Build.VERSION.RELEASE})"
            }
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (customView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customView = view
                    customViewCallback = callback
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    val decor = window.decorView as FrameLayout
                    decor.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }

                override fun onHideCustomView() {
                    val decor = window.decorView as FrameLayout
                    customView?.let { decor.removeView(it) }
                    customView = null
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> webView.webChromeClient?.onHideCustomView()
                    webView.canGoBack() -> webView.goBack()
                    else -> finish()
                }
            }
        })
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }

    private fun executeGet(url: String): String {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "IPTVSmartersPro/1.0")
                .header("Accept", "application/json, text/plain, */*")
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    """{"ok":true,"status":${response.code},"body":${JSONObject.quote(body)}}"""
                } else {
                    """{"ok":false,"status":${response.code},"error":"HTTP ${response.code}"}"""
                }
            }
        } catch (e: Exception) {
            """{"ok":false,"status":0,"error":${JSONObject.quote(e.message ?: "Network error")}}"""
        }
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun fetchUrl(url: String): String = executeGet(url)

        @JavascriptInterface
        fun fetchUrlAsync(requestId: String, url: String, callbackJs: String) {
            ioExecutor.execute {
                val payload = executeGet(url)
                val safeCallback = callbackJs.replace(Regex("[^a-zA-Z0-9_.]"), "")
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && safeCallback.isNotEmpty()) {
                        webView.evaluateJavascript(
                            "$safeCallback(${JSONObject.quote(requestId)}, ${JSONObject.quote(payload)})",
                            null
                        )
                    }
                }
            }
        }

        @JavascriptInterface
        fun openExternalPlayer(url: String, title: String) {
            runOnUiThread {
                try {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.parse(url), "video/*")
                        putExtra("title", title)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(Intent.createChooser(intent, "Oynatıcı Seç"))
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Harici oynatıcı bulunamadı.", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun setLandscape(enabled: Boolean) {
            runOnUiThread {
                requestedOrientation = if (enabled) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }

        @JavascriptInterface
        fun enterPip() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runOnUiThread {
                    try {
                        enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().build())
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        webView.destroy()
        super.onDestroy()
    }
}
