package com.example.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume
import kotlin.random.Random

data class InterceptedJsonPayload(
    val url: String,
    val body: String
)

data class WebViewPageSnapshot(
    val finalUrl: String = "",
    val renderedHtml: String = "",
    val interceptedJson: List<InterceptedJsonPayload> = emptyList(),
    val isCloudflareChallenge: Boolean = false
)

enum class HeadlessCaptureOutcome {
    SUCCESS,
    SKIPPED_LOW_PERFORMANCE,
    STOP_BLOCKED,
    NO_DATA,
    FAILED
}

data class HeadlessBatchResult(
    val outcome: HeadlessCaptureOutcome,
    val snapshots: List<WebViewPageSnapshot> = emptyList(),
    val didCrash: Boolean? = null,
    val rendererPriorityAtExit: Int? = null,
    val durationMs: Long = 0L,
    val detail: String = ""
)

data class WebViewEnvSnapshot(
    val deviceModel: String = "",
    val sdkInt: Int = 0,
    val miuiVersion: String = "",
    val providerPackage: String = "",
    val providerVersion: String = "",
    val defaultUserAgent: String = ""
)

/**
 * Sanitized WebView environment & lifecycle diagnostics helper.
 * Strictly never logs cookies, tokens, HTML bodies, or authentication headers.
 */
object WebViewDiagnostics {
    fun captureEnvSnapshot(context: Context?): WebViewEnvSnapshot {
        val model = runCatching { android.os.Build.MODEL.orEmpty() }.getOrDefault("")
        val sdk = runCatching { android.os.Build.VERSION.SDK_INT }.getOrDefault(0)
        val miui = readMiuiVersion()
        var pkgName = ""
        var pkgVersion = ""
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()?.let { pkg ->
                pkgName = pkg.packageName.orEmpty()
                pkgVersion = pkg.versionName.orEmpty()
            }
        }
        val defaultUa = if (context != null) {
            runCatching { WebSettings.getDefaultUserAgent(context).orEmpty() }.getOrDefault("")
        } else {
            ""
        }
        return WebViewEnvSnapshot(
            deviceModel = model,
            sdkInt = sdk,
            miuiVersion = miui,
            providerPackage = pkgName,
            providerVersion = pkgVersion,
            defaultUserAgent = defaultUa
        )
    }

    private fun readMiuiVersion(): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, "ro.miui.ui.version.name", "") as? String).orEmpty().trim()
    }.getOrDefault("")

    fun hostOf(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return ""
        return runCatching { java.net.URI(trimmed).host?.lowercase().orEmpty() }.getOrDefault("")
    }

    fun isChallengePage(
        url: String,
        title: String = "",
        textSample: String = "",
        htmlHead: String = ""
    ): Boolean {
        val lowerUrl = url.lowercase()
        val lowerTitle = title.lowercase()
        val lowerText = textSample.lowercase()
        val lowerHtml = htmlHead.take(4000).lowercase()
        return lowerUrl.contains("/edge/challenge") ||
            lowerUrl.contains("/cdn-cgi/challenge-platform") ||
            lowerTitle.contains("just a moment") ||
            lowerTitle.contains("attention required") ||
            lowerTitle.contains("browser verification") ||
            lowerText.contains("checking your browser") ||
            lowerText.contains("verify you are human") ||
            lowerText.contains("enable javascript and cookies") ||
            lowerHtml.contains("cf-browser-verification") ||
            lowerHtml.contains("id=\"challenge-form\"")
    }

    fun rendererPriorityLabel(priority: Int?): String = when (priority) {
        WebView.RENDERER_PRIORITY_IMPORTANT -> "IMPORTANT"
        WebView.RENDERER_PRIORITY_BOUND -> "BOUND"
        WebView.RENDERER_PRIORITY_WAIVED -> "WAIVED"
        null -> "UNKNOWN"
        else -> "PRIORITY_$priority"
    }

    fun formatRendererGoneMessage(
        didCrash: Boolean?,
        priority: Int?,
        isEn: Boolean = false
    ): String {
        val prio = rendererPriorityLabel(priority)
        return when (didCrash) {
            true -> if (isEn) {
                "Site view renderer crashed ($prio). Tap Reload to open a fresh view."
            } else {
                "Proses tampilan situs mengalami crash ($prio). Ketuk Muat Ulang untuk membuat tampilan baru."
            }
            false -> if (isEn) {
                "System stopped the site view to save memory ($prio). Tap Reload to continue."
            } else {
                "Halaman dihentikan oleh sistem untuk menghemat memori ($prio). Ketuk Muat Ulang untuk melanjutkan."
            }
            null -> if (isEn) {
                "Site view stopped unexpectedly ($prio). Tap Reload to continue."
            } else {
                "Halaman berhenti secara tidak terduga ($prio). Ketuk Muat Ulang untuk melanjutkan."
            }
        }
    }

    fun formatSanitizedLog(
        surface: String,
        event: String,
        env: WebViewEnvSnapshot? = null,
        initialUrl: String = "",
        finalUrl: String = "",
        durationMs: Long = 0L,
        httpStatus: Int? = null,
        errorCode: Int? = null,
        sslError: Boolean = false,
        challengeDetected: Boolean = false,
        didCrash: Boolean? = null,
        rendererPriorityAtExit: Int? = null,
        outcome: String = ""
    ): String = buildString {
        append("surface=").append(surface)
        append(" event=").append(event)
        if (outcome.isNotBlank()) append(" outcome=").append(outcome)
        val initHost = hostOf(initialUrl)
        val endHost = hostOf(finalUrl)
        if (initHost.isNotBlank()) append(" initHost=").append(initHost)
        if (endHost.isNotBlank()) append(" finalHost=").append(endHost)
        if (durationMs > 0L) append(" durationMs=").append(durationMs)
        if (httpStatus != null) append(" http=").append(httpStatus)
        if (errorCode != null) append(" errCode=").append(errorCode)
        if (sslError) append(" sslError=true")
        if (challengeDetected) append(" challenge=true")
        if (didCrash != null) append(" didCrash=").append(didCrash)
        if (rendererPriorityAtExit != null) append(" priority=").append(rendererPriorityLabel(rendererPriorityAtExit))
        if (env != null) {
            if (env.deviceModel.isNotBlank()) append(" model=").append(env.deviceModel)
            if (env.sdkInt > 0) append(" sdk=").append(env.sdkInt)
            if (env.miuiVersion.isNotBlank()) append(" miui=").append(env.miuiVersion)
            if (env.providerPackage.isNotBlank()) {
                append(" provider=").append(env.providerPackage)
                if (env.providerVersion.isNotBlank()) append("@").append(env.providerVersion)
            }
            if (env.defaultUserAgent.isNotBlank()) append(" ua=\"").append(env.defaultUserAgent.take(180)).append("\"")
        }
    }
}

fun interface WebViewSnapshotProvider {
    suspend fun capturePage(url: String, timeoutMs: Long): WebViewPageSnapshot?

    /**
     * Reusable sequential queue execution.
     * Subclasses backed by Android WebView keep ONE off-screen WebView alive for the whole queue,
     * reset to about:blank between URLs, trip a circuit breaker on repeated Cloudflare challenges,
     * and call destroy() when finished.
     */
    suspend fun captureBatch(
        urls: List<String>,
        timeoutPerUrlMs: Long = 8_500L,
        delayBetweenMs: Long = 1_100L,
        onItemCaptured: suspend (String, WebViewPageSnapshot) -> Unit = { _, _ -> }
    ): List<WebViewPageSnapshot> {
        val results = mutableListOf<WebViewPageSnapshot>()
        var consecutiveCf = 0
        for ((index, url) in urls.withIndex()) {
            if (index > 0 && delayBetweenMs > 0L) delay(delayBetweenMs)
            val snap = capturePage(url, timeoutPerUrlMs) ?: continue
            results.add(snap)
            onItemCaptured(url, snap)
            if (snap.isCloudflareChallenge) {
                consecutiveCf++
                if (consecutiveCf >= 2) break // Circuit breaker
            } else {
                consecutiveCf = 0
            }
        }
        return results
    }

    suspend fun captureBatchWithOutcome(
        urls: List<String>,
        timeoutPerUrlMs: Long = 8_500L,
        delayBetweenMs: Long = 1_100L,
        onItemCaptured: suspend (String, WebViewPageSnapshot) -> Unit = { _, _ -> }
    ): HeadlessBatchResult {
        val startNs = System.nanoTime()
        val snaps = captureBatch(urls, timeoutPerUrlMs, delayBetweenMs, onItemCaptured)
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        val outcome = when {
            snaps.isEmpty() -> HeadlessCaptureOutcome.NO_DATA
            snaps.all { it.isCloudflareChallenge } -> HeadlessCaptureOutcome.STOP_BLOCKED
            else -> HeadlessCaptureOutcome.SUCCESS
        }
        return HeadlessBatchResult(
            outcome = outcome,
            snapshots = snaps,
            durationMs = elapsedMs
        )
    }
}

/**
 * Shared request blocker & CSS/JS cleaner used by both:
 * 1) Headless Background WebView Queue (blocks images, fonts, video, CSS, ads, trackers)
 * 2) Visible Mode WebView Reader (blocks ads, trackers, fonts, video; hides headers/footers/widgets via CSS/JS)
 */
object WebViewRequestFilter {

    private val adOrTrackerHostRx = Regex(
        """(?:doubleclick\.net|googlesyndication\.com|googleadservices\.com|google-analytics\.com|googletagmanager\.com|facebook\.net|connect\.facebook|adservice\.|adnxs\.com|popads\.|popcash\.|propellerads\.|exoclick\.|juicyads\.|tsyndicate\.|taboola\.|outbrain\.|mgid\.com|disqus\.com|disquscdn\.com|onesignal\.com|hotjar\.com|clarity\.ms|mc\.yandex\.ru|histats\.com|statcounter\.com|criteo\.|rubiconproject\.|pubmatic\.|amazon-adsystem\.)""",
        RegexOption.IGNORE_CASE
    )
    private val heavyMediaExtRx = Regex(
        """\.(?:woff2?|ttf|otf|eot|mp4|webm|m3u8|mp3|ogg|wav|avi|mov)(?:$|\?)""",
        RegexOption.IGNORE_CASE
    )
    private val imageExtRx = Regex(
        """\.(?:jpg|jpeg|png|webp|avif|gif|bmp|ico|svg)(?:$|\?)""",
        RegexOption.IGNORE_CASE
    )
    private val stylesheetExtRx = Regex("""\.css(?:$|\?)""", RegexOption.IGNORE_CASE)
    private val widgetImagePathRx = Regex(
        """(?:/ads?/|/promo/|/banners?/|/avatars?/|/logos?/|/favicon|goldengacha|gacha[-_]?banner|discord)""",
        RegexOption.IGNORE_CASE
    )

    fun emptyBlockedResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    fun disposeDeadWebView(view: WebView?) {
        if (view == null) return
        runCatching {
            view.stopLoading()
        }
        runCatching {
            view.webChromeClient = null
            view.webViewClient = WebViewClient()
        }
        runCatching {
            (view.parent as? ViewGroup)?.removeView(view)
        }
        runCatching { view.onPause() }
        runCatching { view.removeAllViews() }
        runCatching { view.destroy() }
    }

    fun shouldBlockRequest(url: String, headlessMode: Boolean): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (adOrTrackerHostRx.containsMatchIn(lower)) return true
        if (heavyMediaExtRx.containsMatchIn(lower)) return true
        if (headlessMode) {
            if (imageExtRx.containsMatchIn(lower) || stylesheetExtRx.containsMatchIn(lower)) return true
        } else {
            if (widgetImagePathRx.containsMatchIn(lower)) return true
        }
        return false
    }

    /**
     * Injected into visible Mode WebView reader to hide site chrome (header/nav/aside/footer/ads/comments)
     * so reading in WebView fallback feels almost as clean as the native panel viewer.
     */
    val READER_CLEANUP_CSS_JS: String = """
        (function() {
          try {
            if (!document.getElementById('__halaman_clean_css')) {
              var style = document.createElement('style');
              style.id = '__halaman_clean_css';
              style.textContent = [
                'header, nav, aside, footer, .sidebar, .comments, #comments, #disqus_thread,',
                '[class*="promo"], [class*="gacha"], [class*="trending"], [class*="recommend"],',
                '[class*="carousel"], [class*="chat-widget"], [class*="floating"], [class*="ad-"],',
                '[id*="ad-"], iframe[src*="ads"], iframe[src*="disqus"] {',
                '  display: none !important; visibility: hidden !important; height: 0 !important; overflow: hidden !important;',
                '}',
                'body, html { margin: 0 !important; padding: 0 !important; background: #101012 !important; overflow-x: hidden !important; }',
                'img { max-width: 100% !important; height: auto !important; display: block !important; margin: 0 auto !important; }'
              ].join('\n');
              (document.head || document.documentElement).appendChild(style);
            }
          } catch (_) {}
        })();
    """.trimIndent()
}

/**
 * Android's native on-device equivalent of a headless browser:
 * reuses ONE off-screen Chromium WebView (visibility = GONE) across queued URLs,
 * blocks images/fonts/video/CSS/ads/trackers via shouldInterceptRequest,
 * intercepts live fetch/XHR JSON payloads directly, trips a circuit breaker on repeated Cloudflare challenges,
 * resets to about:blank between URLs, and destroys the WebView once the queue completes.
 */
class AndroidHeadlessWebViewProvider(
    context: Context,
    private val isLowPerformanceEnabled: () -> Boolean = { false }
) : WebViewSnapshotProvider {
    private val appContext = context.applicationContext

    companion object {
        private val captureMutex = Mutex()

        private val SNIFFER_JS = """
            (function() {
              if (window.__halaman_hooked) return;
              window.__halaman_hooked = true;
              window.__halaman_intercepted = window.__halaman_intercepted || [];
              function pushPayload(url, text) {
                try {
                  if (!text || typeof text !== 'string') return;
                  var trimmed = text.trimStart();
                  if (!trimmed.startsWith('{') && !trimmed.startsWith('[')) return;
                  if (window.__halaman_intercepted.length >= 16) return;
                  window.__halaman_intercepted.push({
                    url: String(url || ''),
                    body: trimmed.slice(0, 180000)
                  });
                } catch (_) {}
              }
              if (typeof window.fetch === 'function') {
                var origFetch = window.fetch;
                window.fetch = function() {
                  var reqArg = arguments[0];
                  var reqUrl = (typeof reqArg === 'string') ? reqArg : (reqArg && reqArg.url ? reqArg.url : '');
                  return origFetch.apply(this, arguments).then(function(resp) {
                    try {
                      var clone = resp.clone();
                      clone.text().then(function(txt) { pushPayload(resp.url || reqUrl, txt); }).catch(function(){});
                    } catch (_) {}
                    return resp;
                  });
                };
              }
              if (typeof XMLHttpRequest !== 'undefined') {
                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(method, url) {
                  this.__halaman_url = url;
                  return origOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function() {
                  try {
                    this.addEventListener('load', function() {
                      try {
                        if (this.responseType === '' || this.responseType === 'text') {
                          pushPayload(this.responseURL || this.__halaman_url, this.responseText);
                        }
                      } catch (_) {}
                    });
                  } catch (_) {}
                  return origSend.apply(this, arguments);
                };
              }
            })();
        """.trimIndent()

        private val EXTRACT_SNAPSHOT_JS = """
            (function() {
              try {
                return JSON.stringify({
                  finalUrl: String(window.location.href || ''),
                  title: String(document.title || ''),
                  textSample: String((document.body && document.body.innerText) ? document.body.innerText.slice(0, 1200) : ''),
                  intercepted: Array.isArray(window.__halaman_intercepted) ? window.__halaman_intercepted : [],
                  html: (document.documentElement && document.documentElement.outerHTML) ? document.documentElement.outerHTML.slice(0, 500000) : ''
                });
              } catch (e) {
                return JSON.stringify({ finalUrl: '', title: '', textSample: '', intercepted: [], html: '' });
              }
            })();
        """.trimIndent()
    }

    override suspend fun capturePage(url: String, timeoutMs: Long): WebViewPageSnapshot? =
        captureBatch(
            urls = listOf(url),
            timeoutPerUrlMs = timeoutMs,
            delayBetweenMs = 0L
        ).firstOrNull()

    override suspend fun captureBatch(
        urls: List<String>,
        timeoutPerUrlMs: Long,
        delayBetweenMs: Long,
        onItemCaptured: suspend (String, WebViewPageSnapshot) -> Unit
    ): List<WebViewPageSnapshot> = captureBatchWithOutcome(
        urls = urls,
        timeoutPerUrlMs = timeoutPerUrlMs,
        delayBetweenMs = delayBetweenMs,
        onItemCaptured = onItemCaptured
    ).snapshots

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun captureBatchWithOutcome(
        urls: List<String>,
        timeoutPerUrlMs: Long,
        delayBetweenMs: Long,
        onItemCaptured: suspend (String, WebViewPageSnapshot) -> Unit
    ): HeadlessBatchResult {
        val validUrls = urls.filter {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }
        if (isLowPerformanceEnabled()) {
            val res = HeadlessBatchResult(
                outcome = HeadlessCaptureOutcome.SKIPPED_LOW_PERFORMANCE,
                detail = "Low Performance Mode enabled"
            )
            runCatching {
                android.util.Log.i(
                    "HeadlessWebView",
                    WebViewDiagnostics.formatSanitizedLog(
                        surface = "headless",
                        event = "skipped",
                        outcome = res.outcome.name,
                        initialUrl = validUrls.firstOrNull().orEmpty()
                    )
                )
            }
            return res
        }
        if (validUrls.isEmpty()) {
            return HeadlessBatchResult(outcome = HeadlessCaptureOutcome.NO_DATA)
        }

        val startNs = System.nanoTime()
        return captureMutex.withLock {
            withContext(Dispatchers.Main.immediate) {
                val env = WebViewDiagnostics.captureEnvSnapshot(appContext)
                val results = mutableListOf<WebViewPageSnapshot>()
                var webView: WebView? = null
                val handler = Handler(Looper.getMainLooper())
                var activeSignal: CompletableDeferred<Boolean>? = null
                var latestHttpStatus = 200
                var consecutiveCf = 0
                var rendererDead = false
                var lastDidCrash: Boolean? = null
                var lastPriority: Int? = null
                var sawException = false
                var sawChallenge = false
                var sawServerFailure = false

                try {
                    val created = WebView(appContext).apply {
                        visibility = View.GONE
                        layout(0, 0, 1, 1) // Lightweight 1x1 offscreen surface to avoid software framebuffer lag
                        onResume()
                        resumeTimers()
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadsImagesAutomatically = false
                        settings.blockNetworkImage = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        // Use Android System WebView default User-Agent without spoofing a fixed device/Chrome version
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                return if (WebViewRequestFilter.shouldBlockRequest(reqUrl, headlessMode = true)) {
                                    WebViewRequestFilter.emptyBlockedResponse()
                                } else {
                                    null
                                }
                            }

                            override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                                view?.evaluateJavascript(SNIFFER_JS, null)
                            }

                            override fun onPageCommitVisible(view: WebView?, pageUrl: String?) {
                                view?.evaluateJavascript(SNIFFER_JS, null)
                            }

                            override fun onPageFinished(view: WebView?, pageUrl: String?) {
                                view?.evaluateJavascript(SNIFFER_JS, null)
                                activeSignal?.let { sig ->
                                    if (!sig.isCompleted) sig.complete(true)
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                if (request?.isForMainFrame == true && errorResponse != null) {
                                    latestHttpStatus = errorResponse.statusCode
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    activeSignal?.let { sig ->
                                        if (!sig.isCompleted) sig.complete(false)
                                    }
                                }
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                val didCrash = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) detail?.didCrash() else null
                                val priority = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) detail?.rendererPriorityAtExit() else null
                                lastDidCrash = didCrash
                                lastPriority = priority
                                runCatching {
                                    android.util.Log.w(
                                        "HeadlessWebView",
                                        WebViewDiagnostics.formatSanitizedLog(
                                            surface = "headless",
                                            event = "render_process_gone",
                                            env = env,
                                            initialUrl = validUrls.firstOrNull().orEmpty(),
                                            didCrash = didCrash,
                                            rendererPriorityAtExit = priority
                                        )
                                    )
                                }
                                rendererDead = true
                                activeSignal?.let { sig ->
                                    if (!sig.isCompleted) sig.complete(false)
                                }
                                activeSignal = null
                                handler.removeCallbacksAndMessages(null)
                                val deadView = view ?: webView
                                webView = null
                                WebViewRequestFilter.disposeDeadWebView(deadView)
                                return true
                            }
                        }
                    }
                    webView = created

                    val safeTimeout = timeoutPerUrlMs.coerceIn(3_000L, 15_000L)
                    for ((index, targetUrl) in validUrls.withIndex()) {
                        if (rendererDead) break
                        if (index > 0 && delayBetweenMs > 0L) {
                            // Adaptive jittered delay (prevents burst rate-limits / Cloudflare flags)
                            val jitter = Random.nextLong(0L, 450L)
                            delay(delayBetweenMs + jitter)
                        }
                        val snap = withTimeoutOrNull(safeTimeout) {
                            latestHttpStatus = 200
                            val signal = CompletableDeferred<Boolean>()
                            activeSignal = signal
                            created.loadUrl(targetUrl)

                            val loaded = withTimeoutOrNull((safeTimeout - 1_500L).coerceAtLeast(2_000L)) {
                                signal.await()
                            } ?: false
                            if (!loaded && latestHttpStatus >= 500) {
                                sawServerFailure = true
                                return@withTimeoutOrNull null
                            }

                            delay(350L)
                            var snapshot = if (!rendererDead) evalSnapshot(created, handler) else null
                            var pollCount = 0
                            while (!rendererDead && pollCount < 3 &&
                                snapshot != null &&
                                !snapshot.isCloudflareChallenge &&
                                snapshot.interceptedJson.isEmpty() &&
                                !snapshot.renderedHtml.contains("/series/", ignoreCase = true) &&
                                !snapshot.renderedHtml.contains("/comics/", ignoreCase = true) &&
                                !snapshot.renderedHtml.contains("/manga/", ignoreCase = true)
                            ) {
                                delay(450L)
                                snapshot = if (!rendererDead) evalSnapshot(created, handler) ?: snapshot else null
                                pollCount++
                            }
                            snapshot
                        }

                        // Clear DOM, navigation history, and form buffers between queued items while keeping the single WebView warm
                        if (rendererDead || webView == null) break
                        runCatching {
                            created.stopLoading()
                            created.loadUrl("about:blank")
                            created.clearHistory()
                            created.clearFormData()
                            if ((index + 1) % 10 == 0) {
                                created.clearCache(false)
                            }
                        }

                        if (snap != null) {
                            results.add(snap)
                            onItemCaptured(targetUrl, snap)
                            if (snap.isCloudflareChallenge) {
                                sawChallenge = true
                                consecutiveCf++
                                if (consecutiveCf >= 2) break // Circuit breaker
                            } else {
                                consecutiveCf = 0
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    sawException = true
                    // Return whatever queued items succeeded so far
                } finally {
                    activeSignal = null
                    handler.removeCallbacksAndMessages(null)
                    val toDestroy = webView
                    webView = null
                    toDestroy?.apply {
                        runCatching { stopLoading() }
                        runCatching { clearHistory() }
                        runCatching { clearFormData() }
                        // Do NOT call loadUrl("about:blank") right before destroy() or global pauseTimers()
                        // (pauseTimers affects all WebViews process-wide; immediate loadUrl+destroy can trigger renderer SIGKILL -1)
                        WebViewRequestFilter.disposeDeadWebView(this)
                    }
                }
                val durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                val outcome = when {
                    sawChallenge && results.none { !it.isCloudflareChallenge } -> HeadlessCaptureOutcome.STOP_BLOCKED
                    results.isNotEmpty() -> HeadlessCaptureOutcome.SUCCESS
                    rendererDead || sawException || sawServerFailure -> HeadlessCaptureOutcome.FAILED
                    else -> HeadlessCaptureOutcome.NO_DATA
                }
                runCatching {
                    android.util.Log.i(
                        "HeadlessWebView",
                        WebViewDiagnostics.formatSanitizedLog(
                            surface = "headless",
                            event = "batch_done",
                            env = env,
                            initialUrl = validUrls.firstOrNull().orEmpty(),
                            finalUrl = results.lastOrNull()?.finalUrl.orEmpty(),
                            durationMs = durationMs,
                            httpStatus = latestHttpStatus.takeIf { it >= 400 },
                            challengeDetected = sawChallenge,
                            didCrash = lastDidCrash,
                            rendererPriorityAtExit = lastPriority,
                            outcome = outcome.name
                        )
                    )
                }
                HeadlessBatchResult(
                    outcome = outcome,
                    snapshots = results,
                    didCrash = lastDidCrash,
                    rendererPriorityAtExit = lastPriority,
                    durationMs = durationMs,
                    detail = if (outcome == HeadlessCaptureOutcome.FAILED) {
                        WebViewDiagnostics.formatRendererGoneMessage(lastDidCrash, lastPriority)
                    } else {
                        ""
                    }
                )
            }
        }
    }

    private suspend fun evalSnapshot(
        webView: WebView,
        handler: Handler
    ): WebViewPageSnapshot? = suspendCancellableCoroutine { cont: CancellableContinuation<WebViewPageSnapshot?> ->
        val timeoutRunnable = Runnable {
            if (cont.isActive) cont.resume(null)
        }
        handler.postDelayed(timeoutRunnable, 1_800L)
        try {
            webView.evaluateJavascript(EXTRACT_SNAPSHOT_JS) { rawJson ->
                handler.removeCallbacks(timeoutRunnable)
                if (!cont.isActive) return@evaluateJavascript
                val parsed = parseEvaluatedSnapshot(rawJson)
                cont.resume(parsed)
            }
        } catch (ce: CancellationException) {
            handler.removeCallbacks(timeoutRunnable)
            throw ce
        } catch (_: Throwable) {
            handler.removeCallbacks(timeoutRunnable)
            if (cont.isActive) cont.resume(null)
        }
    }

    internal fun parseEvaluatedSnapshot(rawJsString: String?): WebViewPageSnapshot? {
        if (rawJsString.isNullOrBlank() || rawJsString == "null") return null
        return try {
            val jsonLiteral = if (rawJsString.startsWith("\"")) {
                JSONArray("[$rawJsString]").getString(0)
            } else {
                rawJsString
            }
            val obj = JSONObject(jsonLiteral)
            val finalUrl = obj.optString("finalUrl", "").trim()
            val title = obj.optString("title", "").lowercase()
            val textSample = obj.optString("textSample", "").lowercase()
            val html = obj.optString("html", "")
            val lowerFinalUrl = finalUrl.lowercase()
            val lowerHtmlHead = html.take(4000).lowercase()
            val isCf = WebViewDiagnostics.isChallengePage(
                url = finalUrl,
                title = title,
                textSample = textSample,
                htmlHead = html
            )

            val intercepted = mutableListOf<InterceptedJsonPayload>()
            val arr = obj.optJSONArray("intercepted")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val entry = arr.optJSONObject(i) ?: continue
                    val u = entry.optString("url", "").trim()
                    val b = entry.optString("body", "").trim()
                    if (b.startsWith("{") || b.startsWith("[")) {
                        intercepted.add(InterceptedJsonPayload(url = u, body = b))
                    }
                }
            }
            WebViewPageSnapshot(
                finalUrl = finalUrl,
                renderedHtml = html,
                interceptedJson = intercepted,
                isCloudflareChallenge = isCf
            )
        } catch (_: Exception) {
            null
        }
    }
}
