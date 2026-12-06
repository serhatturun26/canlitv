package com.serhat.iptv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object ImageLoaderHelper {

    private val memoryCache = object : LruCache<String, Bitmap>(
        ((Runtime.getRuntime().maxMemory() / 1024) / 8).toInt().coerceAtLeast(1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.byteCount / 1024
        }
    }

    fun loadInto(scope: CoroutineScope, imageView: ImageView, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) {
            imageView.setImageBitmap(null)
            return
        }

        memoryCache.get(cleanUrl)?.let { cached ->
            imageView.setImageBitmap(cached)
            return
        }

        imageView.tag = cleanUrl
        imageView.setImageBitmap(null)

        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    val conn = URL(cleanUrl).openConnection() as HttpURLConnection
                    conn.connectTimeout = 5000
                    conn.readTimeout = 8000
                    conn.setRequestProperty("User-Agent", "FastIPTV/1.0")
                    conn.inputStream.use { input ->
                        BitmapFactory.decodeStream(input)
                    }
                } catch (_: Exception) {
                    null
                }
            }
            if (bitmap != null && imageView.tag == cleanUrl) {
                memoryCache.put(cleanUrl, bitmap)
                imageView.setImageBitmap(bitmap)
            }
        }
    }
}
