package com.example.core

import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.request.ImageRequest
import okhttp3.OkHttpClient
import java.net.URI
import java.util.concurrent.TimeUnit

object NetworkImageLoader {
    const val CHROME_MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private const val IMAGE_ACCEPT =
        "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"

    @Volatile
    private var installed = false

    fun isInstalled(): Boolean = installed

    fun ensureInstalled(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            Coil.setImageLoader(buildImageLoader(context.applicationContext))
            installed = true
        }
    }

    fun buildImageLoader(context: Context): ImageLoader {
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val builder = req.newBuilder()
                if (req.header("User-Agent").isNullOrBlank()) {
                    builder.header("User-Agent", CHROME_MOBILE_UA)
                }
                if (req.header("Accept").isNullOrBlank()) {
                    builder.header("Accept", IMAGE_ACCEPT)
                }
                if (req.header("Accept-Language").isNullOrBlank()) {
                    builder.header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                }

                val explicitReferer = req.header("Referer").orEmpty().trim()
                val effectiveReferer = explicitReferer.ifBlank {
                    inferRefererFromUrl(req.url.toString())
                }
                if (effectiveReferer.isNotBlank()) {
                    if (explicitReferer.isBlank()) {
                        builder.header("Referer", effectiveReferer)
                    }
                    if (req.header("Origin").isNullOrBlank()) {
                        extractOrigin(effectiveReferer)?.let { origin ->
                            builder.header("Origin", origin)
                        }
                    }
                }
                if (req.header("Cookie").isNullOrBlank()) {
                    val cookie = WebViewCookieBridge.cookieHeaderForUrl(req.url.toString())
                    if (cookie.isNotBlank()) {
                        builder.header("Cookie", cookie)
                    }
                }
                chain.proceed(builder.build())
            }
            .build()

        return ImageLoader.Builder(context.applicationContext)
            .okHttpClient(okHttpClient)
            .memoryCache {
                coil.memory.MemoryCache.Builder(context.applicationContext)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(context.applicationContext.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(50L * 1024 * 1024)
                    .build()
            }
            .respectCacheHeaders(false)
            .allowHardware(false)
            .crossfade(false)
            .build()
    }

    fun inferRefererFromUrl(url: String): String {
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return ""
        return inferRefererForHost(host)
    }

    fun inferRefererForHost(host: String): String {
        val cleanHost = host.trim().lowercase()
        if (cleanHost.isBlank()) return ""
        val rootDomain = when {
            cleanHost.startsWith("uploads.mangadex.") -> "mangadex.org"
            cleanHost.startsWith("media.") -> cleanHost.removePrefix("media.")
            cleanHost.startsWith("cdn.") -> cleanHost.removePrefix("cdn.")
            cleanHost.startsWith("img.") -> cleanHost.removePrefix("img.")
            cleanHost.startsWith("images.") -> cleanHost.removePrefix("images.")
            cleanHost.startsWith("static.") -> cleanHost.removePrefix("static.")
            cleanHost.startsWith("storage.") -> cleanHost.removePrefix("storage.")
            cleanHost.startsWith("assets.") -> cleanHost.removePrefix("assets.")
            cleanHost.startsWith("gg.") -> cleanHost.removePrefix("gg.")
            else -> cleanHost
        }
        return "https://$rootDomain/"
    }

    fun extractOrigin(url: String): String? {
        if (!url.startsWith("http", ignoreCase = true)) return null
        return runCatching {
            val uri = URI(url)
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return@runCatching null
            "$scheme://$host"
        }.getOrNull()
    }

    fun normalizeOriginReferer(sourceOrChapterUrl: String): String {
        val origin = extractOrigin(sourceOrChapterUrl) ?: return ""
        return "$origin/"
    }

    fun buildImageRequest(
        context: Context,
        imageUrl: String,
        sourceOrChapterUrl: String = "",
        preferCompactRgb565: Boolean = false
    ): ImageRequest {
        val builder = ImageRequest.Builder(context)
            .data(imageUrl)
            .setHeader("User-Agent", CHROME_MOBILE_UA)
            .setHeader("Accept", IMAGE_ACCEPT)
            .allowRgb565(preferCompactRgb565)
        val referer = normalizeOriginReferer(sourceOrChapterUrl).ifBlank {
            inferRefererFromUrl(imageUrl)
        }
        if (referer.isNotBlank()) {
            builder.setHeader("Referer", referer)
            extractOrigin(referer)?.let { origin ->
                builder.setHeader("Origin", origin)
            }
        }
        return builder.build()
    }

    fun buildImageRequest(
        context: Context,
        cover: com.example.data.model.CoverSource
    ): ImageRequest = buildImageRequest(
        context = context,
        imageUrl = cover.imageUrl,
        sourceOrChapterUrl = cover.refererUrl
    )
}
