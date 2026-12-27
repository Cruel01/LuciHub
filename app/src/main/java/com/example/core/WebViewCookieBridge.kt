package com.example.core

import android.webkit.CookieManager
import java.net.URI

/**
 * Safely bridges Android WebView cookies (such as Cloudflare cf_clearance tokens)
 * to OkHttp API requests and Coil image requests, including api.* and media.* subdomains.
 */
object WebViewCookieBridge {
    private val knownSubdomainPrefixes = listOf(
        "api.", "media.", "cdn.", "img.", "images.", "static.", "storage.", "assets.", "gg."
    )

    fun rootOriginForUrl(url: String): String {
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return ""
        val matchedPrefix = knownSubdomainPrefixes.firstOrNull { host.startsWith(it) }
        val rootHost = if (matchedPrefix != null) host.removePrefix(matchedPrefix) else host
        return if (rootHost.contains('.')) "https://$rootHost/" else ""
    }

    fun cookieHeaderForUrl(url: String): String {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) return ""
        return runCatching {
            val cm = CookieManager.getInstance()
            val direct = cm.getCookie(url).orEmpty().trim()
            if (direct.isNotBlank()) return@runCatching direct
            val rootUrl = rootOriginForUrl(url)
            if (rootUrl.isNotBlank() && rootUrl != url) {
                cm.getCookie(rootUrl).orEmpty().trim()
            } else {
                ""
            }
        }.getOrDefault("")
    }

    fun hasCloudflareCookie(url: String): Boolean {
        val header = cookieHeaderForUrl(url)
        return header.contains("cf_clearance=", ignoreCase = true) ||
            header.contains("__cf_bm=", ignoreCase = true)
    }

    fun flushCookies() {
        runCatching { CookieManager.getInstance().flush() }
    }
}
