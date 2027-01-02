package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.http.SslError
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.LocalAppStrings
import com.example.core.WebViewCookieBridge
import com.example.core.WebViewDiagnostics
import com.example.core.WebViewRequestFilter
import kotlinx.coroutines.delay

enum class WebViewVerificationState {
    LOADING,
    SUCCESS,
    CHALLENGE_REQUIRED,
    NETWORK_ERROR,
    HTTP_ERROR,
    SSL_ERROR,
    TIMEOUT,
    RENDER_PROCESS_GONE
}

data class WebViewVerificationUiSnapshot(
    val state: WebViewVerificationState = WebViewVerificationState.LOADING,
    val mainFrameUrl: String = "",
    val httpStatus: Int? = null,
    val errorCode: Int? = null,
    val message: String = "",
    val loadGeneration: Int = 0,
    val hasCookie: Boolean = false,
    val didCrash: Boolean? = null,
    val rendererPriorityAtExit: Int? = null,
    val challengeDetected: Boolean = false,
    val providerPackage: String = "",
    val providerVersion: String = "",
    val initialHost: String = "",
    val finalHost: String = "",
    val durationMs: Long = 0L
) {
    val isErrorState: Boolean
        get() = state == WebViewVerificationState.NETWORK_ERROR ||
            state == WebViewVerificationState.HTTP_ERROR ||
            state == WebViewVerificationState.SSL_ERROR ||
            state == WebViewVerificationState.TIMEOUT ||
            state == WebViewVerificationState.RENDER_PROCESS_GONE
}

internal fun reduceWebViewPageFinished(
    current: WebViewVerificationUiSnapshot,
    url: String?,
    hasCookie: Boolean,
    challengeDetected: Boolean,
    durationMs: Long = 0L
): WebViewVerificationUiSnapshot {
    val nextUrl = url?.takeIf { it.isNotBlank() } ?: current.mainFrameUrl
    val nextHost = WebViewDiagnostics.hostOf(nextUrl).ifBlank { current.finalHost }
    if (current.isErrorState) {
        return current.copy(
            hasCookie = hasCookie,
            finalHost = nextHost,
            durationMs = durationMs.coerceAtLeast(current.durationMs)
        )
    }
    // Cloudflare cookie alone NEVER proves verification succeeded while challenge page is still shown
    val nextState = if (challengeDetected) {
        WebViewVerificationState.CHALLENGE_REQUIRED
    } else {
        WebViewVerificationState.SUCCESS
    }
    return current.copy(
        state = nextState,
        mainFrameUrl = nextUrl,
        hasCookie = hasCookie,
        challengeDetected = challengeDetected,
        finalHost = nextHost,
        durationMs = durationMs.coerceAtLeast(0L)
    )
}

internal fun reduceWebViewRenderProcessGone(
    current: WebViewVerificationUiSnapshot,
    didCrash: Boolean?,
    rendererPriorityAtExit: Int?,
    durationMs: Long = 0L,
    isEn: Boolean = false
): WebViewVerificationUiSnapshot = current.copy(
    state = WebViewVerificationState.RENDER_PROCESS_GONE,
    didCrash = didCrash,
    rendererPriorityAtExit = rendererPriorityAtExit,
    durationMs = durationMs.coerceAtLeast(0L),
    message = WebViewDiagnostics.formatRendererGoneMessage(
        didCrash = didCrash,
        priority = rendererPriorityAtExit,
        isEn = isEn
    )
)

internal fun sanitizeExternalBrowserUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isBlank()) return null
    val normalized = when {
        trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed
        trimmed.startsWith("javascript:", ignoreCase = true) ||
            trimmed.startsWith("file:", ignoreCase = true) ||
            trimmed.startsWith("content:", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true) -> return null
        else -> "https://$trimmed"
    }
    val uri = runCatching { java.net.URI(normalized) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme != "https" && scheme != "http") return null
    if (uri.host.isNullOrBlank()) return null
    return normalized
}

@Composable
internal fun WebViewVerificationErrorCard(
    snapshot: WebViewVerificationUiSnapshot,
    browserLaunchError: String?,
    onRetry: () -> Unit,
    onOpenBrowser: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isEn = LocalAppStrings.current.langCode == "en"
    val titleText = when (snapshot.state) {
        WebViewVerificationState.NETWORK_ERROR -> if (isEn) "Could Not Connect to Site" else "Gagal Terhubung ke Situs"
        WebViewVerificationState.HTTP_ERROR -> if (isEn) "Page Could Not Be Loaded" else "Halaman Tidak Dapat Dimuat"
        WebViewVerificationState.SSL_ERROR -> if (isEn) "Secure Connection Issue" else "Koneksi Aman Bermasalah"
        WebViewVerificationState.TIMEOUT -> if (isEn) "Loading Timed Out" else "Waktu Muat Habis"
        WebViewVerificationState.RENDER_PROCESS_GONE -> when (snapshot.didCrash) {
            true -> if (isEn) "Site View Crashed" else "Proses Tampilan Crash"
            else -> if (isEn) "Page Stopped by System" else "Halaman Dihentikan Sistem"
        }
        else -> if (isEn) "Page Not Ready Yet" else "Halaman Belum Siap"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("source_webview_error_card")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = titleText,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(32.dp)
                )
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                if (snapshot.message.isNotBlank()) {
                    Text(
                        text = snapshot.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                if (!browserLaunchError.isNullOrBlank()) {
                    Text(
                        text = browserLaunchError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onRetry,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("source_webview_recover_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEn) "Reload" else "Muat Ulang")
                }
                OutlinedButton(
                    onClick = onOpenBrowser,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("source_webview_open_browser_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isEn) "Open in Browser" else "Buka di Browser")
                }
                TextButton(
                    onClick = onClose,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("source_webview_error_close_button")
                ) {
                    Text(if (isEn) "Close" else "Tutup")
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourceVerificationWebViewDialog(
    sourceName: String,
    targetUrl: String,
    onDismiss: () -> Unit,
    onVerifiedAndRetry: () -> Unit
) {
    val isEn = LocalAppStrings.current.langCode == "en"
    val uriHandler = LocalUriHandler.current
    val surfaceBgArgb = MaterialTheme.colorScheme.surface.toArgb()
    val safeUrl = remember(targetUrl) {
        sanitizeExternalBrowserUrl(targetUrl) ?: "https://example.com"
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val envSnapshot = remember(context) { WebViewDiagnostics.captureEnvSnapshot(context) }
    val initialHost = remember(safeUrl) { WebViewDiagnostics.hostOf(safeUrl) }
    var loadStartNs by remember(safeUrl) { mutableStateOf(System.nanoTime()) }
    var loadProgress by remember(safeUrl) { mutableIntStateOf(0) }
    var reloadNonce by remember(safeUrl) { mutableIntStateOf(0) }
    var browserLaunchError by remember(safeUrl) { mutableStateOf<String?>(null) }
    var snapshot by remember(safeUrl) {
        mutableStateOf(
            WebViewVerificationUiSnapshot(
                state = WebViewVerificationState.LOADING,
                mainFrameUrl = safeUrl,
                loadGeneration = 0,
                hasCookie = WebViewCookieBridge.hasCloudflareCookie(safeUrl),
                providerPackage = envSnapshot.providerPackage,
                providerVersion = envSnapshot.providerVersion,
                initialHost = initialHost,
                finalHost = initialHost
            )
        )
    }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun elapsedLoadMs(): Long = ((System.nanoTime() - loadStartNs) / 1_000_000L).coerceAtLeast(0L)

    fun restartNavigation() {
        val nextGen = snapshot.loadGeneration + 1
        loadStartNs = System.nanoTime()
        browserLaunchError = null
        loadProgress = 10
        snapshot = WebViewVerificationUiSnapshot(
            state = WebViewVerificationState.LOADING,
            mainFrameUrl = safeUrl,
            loadGeneration = nextGen,
            hasCookie = WebViewCookieBridge.hasCloudflareCookie(safeUrl),
            providerPackage = envSnapshot.providerPackage,
            providerVersion = envSnapshot.providerVersion,
            initialHost = initialHost,
            finalHost = initialHost
        )
        // One manual retry always mounts exactly one fresh WebView instance (no auto-reload())
        reloadNonce++
    }

    fun openInExternalBrowser() {
        val validUrl = sanitizeExternalBrowserUrl(snapshot.mainFrameUrl.ifBlank { safeUrl })
        if (validUrl == null) {
            browserLaunchError = if (isEn) {
                "Site URL is invalid to open in browser."
            } else {
                "URL situs tidak valid untuk dibuka di browser."
            }
            return
        }
        runCatching {
            uriHandler.openUri(validUrl)
            browserLaunchError = null
        }.onFailure {
            browserLaunchError = if (isEn) {
                "Could not open external browser app."
            } else {
                "Tidak dapat membuka aplikasi browser eksternal."
            }
        }
    }

    // Generation-scoped 15-second main-frame timeout. Cancelled on success, error, or reload.
    LaunchedEffect(snapshot.loadGeneration, snapshot.state) {
        if (snapshot.state != WebViewVerificationState.LOADING) return@LaunchedEffect
        val activeGen = snapshot.loadGeneration
        delay(15_000L)
        if (snapshot.loadGeneration == activeGen && snapshot.state == WebViewVerificationState.LOADING) {
            loadProgress = 0
            webViewRef?.stopLoading()
            snapshot = snapshot.copy(
                state = WebViewVerificationState.TIMEOUT,
                message = if (isEn) {
                    "Site did not finish loading within 15 seconds. Check your connection or open in browser."
                } else {
                    "Situs tidak selesai dimuat dalam 15 detik. Periksa koneksi atau buka di browser."
                }
            )
        }
    }

    DisposableEffect(reloadNonce) {
        onDispose {
            WebViewCookieBridge.flushCookies()
            val ref = webViewRef
            webViewRef = null
            WebViewRequestFilter.disposeDeadWebView(ref)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .testTag("source_webview_dialog")
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val reduceMotion = LocalReduceMotion.current
                    val closeInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = onDismiss,
                        interactionSource = closeInteraction,
                        modifier = Modifier
                            .pressScale(closeInteraction, pressedScale = 0.90f)
                            .testTag("source_webview_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = if (isEn) "Close page" else "Tutup halaman"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = sourceName.ifBlank { if (isEn) "Site Verification" else "Verifikasi Situs" },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val statusText = when {
                            snapshot.state == WebViewVerificationState.CHALLENGE_REQUIRED ->
                                if (isEn) "Verification required — complete it on page" else "Verifikasi diperlukan — selesaikan di halaman"
                            snapshot.hasCookie && snapshot.state == WebViewVerificationState.SUCCESS ->
                                if (isEn) "Session active — tap Done" else "Sesi aktif — ketuk Selesai"
                            snapshot.state == WebViewVerificationState.LOADING ->
                                if (isEn) "Loading page..." else "Memuat halaman..."
                            snapshot.isErrorState ->
                                if (isEn) "Failed to load — try reloading" else "Gagal dimuat — coba muat ulang"
                            else ->
                                if (isEn) "Complete verification, then tap Done" else "Selesaikan verifikasi, lalu Selesai"
                        }
                        val statusColor = when {
                            snapshot.state == WebViewVerificationState.CHALLENGE_REQUIRED ->
                                MaterialTheme.colorScheme.primary
                            snapshot.hasCookie && snapshot.state == WebViewVerificationState.SUCCESS ->
                                MaterialTheme.colorScheme.tertiary
                            snapshot.isErrorState ->
                                MaterialTheme.colorScheme.error
                            else ->
                                MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        AnimatedContent(
                            targetState = statusText to (snapshot.hasCookie && snapshot.state != WebViewVerificationState.CHALLENGE_REQUIRED),
                            transitionSpec = { MotionTokens.statusFadeTransition(reduceMotion) },
                            label = "webview_status_line"
                        ) { (text, showCheck) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (showCheck) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                Text(
                                    text = text,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    val reloadInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = { restartNavigation() },
                        interactionSource = reloadInteraction,
                        modifier = Modifier
                            .pressScale(reloadInteraction, pressedScale = 0.90f)
                            .testTag("source_webview_reload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = if (isEn) "Reload page" else "Muat ulang halaman"
                        )
                    }
                    val doneInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = {
                            WebViewCookieBridge.flushCookies()
                            onVerifiedAndRetry()
                        },
                        interactionSource = doneInteraction,
                        shape = RoundedCornerShape(50.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .pressScale(doneInteraction, pressedScale = 0.95f)
                            .testTag("source_webview_done_button")
                    ) {
                        Text(if (isEn) "Done" else "Selesai", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            val topReduceMotion = LocalReduceMotion.current
            val animatedLoadProgress by animateFloatAsState(
                targetValue = (loadProgress.coerceIn(5, 95)) / 100f,
                animationSpec = MotionTokens.progressAnimationSpec(topReduceMotion),
                label = "source_webview_load_progress"
            )
            AnimatedVisibility(
                visible = snapshot.state == WebViewVerificationState.LOADING,
                enter = fadeIn(tween(if (topReduceMotion) MotionTokens.REDUCED_MS else MotionTokens.INSTANT_MS)),
                exit = fadeOut(tween(if (topReduceMotion) MotionTokens.REDUCED_MS else MotionTokens.INSTANT_MS))
            ) {
                LinearProgressIndicator(
                    progress = { animatedLoadProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("source_webview_progress")
                )
            }

            if (snapshot.isErrorState) {
                WebViewVerificationErrorCard(
                    snapshot = snapshot,
                    browserLaunchError = browserLaunchError,
                    onRetry = { restartNavigation() },
                    onOpenBrowser = { openInExternalBrowser() },
                    onClose = onDismiss
                )
            } else {
                val activeGen = snapshot.loadGeneration
                Box(modifier = Modifier.fillMaxSize()) {
                    key(reloadNonce) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    setBackgroundColor(surfaceBgArgb)
                                    onResume()
                                    resumeTimers()
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    settings.builtInZoomControls = true
                                    settings.displayZoomControls = false
                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    // Use Android System WebView default User-Agent without spoofing a fixed device/Chrome version
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            if (snapshot.loadGeneration == activeGen && !snapshot.isErrorState) {
                                                loadProgress = newProgress
                                            }
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                            if (snapshot.loadGeneration != activeGen || snapshot.isErrorState) return
                                            loadProgress = 10
                                            snapshot = snapshot.copy(
                                                state = WebViewVerificationState.LOADING,
                                                mainFrameUrl = url ?: safeUrl
                                            )
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            if (snapshot.loadGeneration != activeGen) return
                                            loadProgress = 100
                                            WebViewCookieBridge.flushCookies()
                                            val pageUrl = url ?: snapshot.mainFrameUrl
                                            val hasCookie = WebViewCookieBridge.hasCloudflareCookie(pageUrl.ifBlank { safeUrl })
                                            val pageTitle = view?.title.orEmpty()
                                            val initialChallenge = WebViewDiagnostics.isChallengePage(
                                                url = pageUrl,
                                                title = pageTitle
                                            )
                                            val elapsed = elapsedLoadMs()
                                            snapshot = reduceWebViewPageFinished(
                                                current = snapshot,
                                                url = pageUrl,
                                                hasCookie = hasCookie,
                                                challengeDetected = initialChallenge,
                                                durationMs = elapsed
                                            )
                                            runCatching {
                                                android.util.Log.i(
                                                    "SourceVerifyWebView",
                                                    WebViewDiagnostics.formatSanitizedLog(
                                                        surface = "visible",
                                                        event = "page_finished",
                                                        env = envSnapshot,
                                                        initialUrl = safeUrl,
                                                        finalUrl = pageUrl,
                                                        durationMs = elapsed,
                                                        challengeDetected = initialChallenge,
                                                        outcome = snapshot.state.name
                                                    )
                                                )
                                            }
                                            // Probe brief visible challenge text without reading or logging full HTML
                                            if (!snapshot.isErrorState && !initialChallenge && view != null) {
                                                runCatching {
                                                    view.evaluateJavascript(
                                                        "(function(){try{return JSON.stringify({t:String(document.title||''),b:String((document.body&&document.body.innerText)?document.body.innerText.slice(0,500):'')});}catch(e){return '';}})();"
                                                    ) { raw ->
                                                        if (snapshot.loadGeneration != activeGen || snapshot.isErrorState) return@evaluateJavascript
                                                        val parsed = runCatching {
                                                            if (raw.isNullOrBlank() || raw == "null") null
                                                            else {
                                                                val lit = if (raw.startsWith("\"")) org.json.JSONArray("[$raw]").getString(0) else raw
                                                                org.json.JSONObject(lit)
                                                            }
                                                        }.getOrNull() ?: return@evaluateJavascript
                                                        val probedChallenge = WebViewDiagnostics.isChallengePage(
                                                            url = pageUrl,
                                                            title = parsed.optString("t", ""),
                                                            textSample = parsed.optString("b", "")
                                                        )
                                                        if (probedChallenge) {
                                                            snapshot = reduceWebViewPageFinished(
                                                                current = snapshot,
                                                                url = pageUrl,
                                                                hasCookie = WebViewCookieBridge.hasCloudflareCookie(pageUrl.ifBlank { safeUrl }),
                                                                challengeDetected = true,
                                                                durationMs = elapsedLoadMs()
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            // Ignore subresource failures (images, CSS, scripts)
                                            if (request?.isForMainFrame != true) return
                                            if (snapshot.loadGeneration != activeGen) return
                                            val elapsed = elapsedLoadMs()
                                            val failedUrl = request.url?.toString() ?: snapshot.mainFrameUrl
                                            val code = error?.errorCode
                                            runCatching {
                                                android.util.Log.w(
                                                    "SourceVerifyWebView",
                                                    WebViewDiagnostics.formatSanitizedLog(
                                                        surface = "visible",
                                                        event = "network_error",
                                                        env = envSnapshot,
                                                        initialUrl = safeUrl,
                                                        finalUrl = failedUrl,
                                                        durationMs = elapsed,
                                                        errorCode = code,
                                                        outcome = WebViewVerificationState.NETWORK_ERROR.name
                                                    )
                                                )
                                            }
                                            loadProgress = 0
                                            snapshot = snapshot.copy(
                                                state = WebViewVerificationState.NETWORK_ERROR,
                                                mainFrameUrl = failedUrl,
                                                finalHost = WebViewDiagnostics.hostOf(failedUrl),
                                                errorCode = code,
                                                durationMs = elapsed,
                                                message = when (code) {
                                                    android.webkit.WebViewClient.ERROR_TIMEOUT ->
                                                        if (isEn) "Connection timed out while loading the page."
                                                        else "Waktu koneksi habis saat memuat halaman."
                                                    android.webkit.WebViewClient.ERROR_HOST_LOOKUP ->
                                                        if (isEn) "Could not reach the site address. Check your DNS or connection."
                                                        else "Alamat situs tidak dapat dijangkau. Periksa DNS atau koneksi."
                                                    else ->
                                                        if (isEn) "Network or DNS connection failed while loading the page."
                                                        else "Koneksi jaringan atau DNS gagal saat memuat halaman."
                                                }
                                            )
                                        }

                                        override fun onReceivedHttpError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            errorResponse: WebResourceResponse?
                                        ) {
                                            // Ignore subresource HTTP errors
                                            if (request?.isForMainFrame != true) return
                                            if (snapshot.loadGeneration != activeGen) return
                                            val statusCode = errorResponse?.statusCode ?: return
                                            if (statusCode < 400) return
                                            val elapsed = elapsedLoadMs()
                                            val failedUrl = request.url?.toString() ?: snapshot.mainFrameUrl
                                            val cfMitigated = errorResponse.responseHeaders
                                                ?.entries
                                                ?.firstOrNull { it.key.equals("cf-mitigated", ignoreCase = true) }
                                                ?.value
                                                .orEmpty()
                                            val isChallenge = cfMitigated.equals("challenge", ignoreCase = true) ||
                                                WebViewDiagnostics.isChallengePage(failedUrl)
                                            runCatching {
                                                android.util.Log.w(
                                                    "SourceVerifyWebView",
                                                    WebViewDiagnostics.formatSanitizedLog(
                                                        surface = "visible",
                                                        event = if (isChallenge) "http_challenge" else "http_error",
                                                        env = envSnapshot,
                                                        initialUrl = safeUrl,
                                                        finalUrl = failedUrl,
                                                        durationMs = elapsed,
                                                        httpStatus = statusCode,
                                                        challengeDetected = isChallenge,
                                                        outcome = if (isChallenge) WebViewVerificationState.CHALLENGE_REQUIRED.name else WebViewVerificationState.HTTP_ERROR.name
                                                    )
                                                )
                                            }
                                            if (isChallenge) {
                                                // Keep WebView visible and interactive for manual verification
                                                snapshot = snapshot.copy(
                                                    state = WebViewVerificationState.CHALLENGE_REQUIRED,
                                                    mainFrameUrl = failedUrl,
                                                    finalHost = WebViewDiagnostics.hostOf(failedUrl),
                                                    httpStatus = statusCode,
                                                    challengeDetected = true,
                                                    durationMs = elapsed
                                                )
                                                return
                                            }
                                            loadProgress = 0
                                            snapshot = snapshot.copy(
                                                state = WebViewVerificationState.HTTP_ERROR,
                                                mainFrameUrl = failedUrl,
                                                finalHost = WebViewDiagnostics.hostOf(failedUrl),
                                                httpStatus = statusCode,
                                                durationMs = elapsed,
                                                message = if (isEn) {
                                                    "Page is currently unavailable."
                                                } else {
                                                    "Halaman tidak dapat diakses saat ini."
                                                }
                                            )
                                        }

                                        override fun onReceivedSslError(
                                            view: WebView?,
                                            handler: SslErrorHandler?,
                                            error: SslError?
                                        ) {
                                            // ALWAYS cancel SSL errors safely — never call handler.proceed()
                                            handler?.cancel()
                                            if (snapshot.loadGeneration != activeGen) return
                                            val elapsed = elapsedLoadMs()
                                            val failedUrl = error?.url ?: snapshot.mainFrameUrl
                                            runCatching {
                                                android.util.Log.w(
                                                    "SourceVerifyWebView",
                                                    WebViewDiagnostics.formatSanitizedLog(
                                                        surface = "visible",
                                                        event = "ssl_error",
                                                        env = envSnapshot,
                                                        initialUrl = safeUrl,
                                                        finalUrl = failedUrl,
                                                        durationMs = elapsed,
                                                        errorCode = error?.primaryError,
                                                        sslError = true,
                                                        outcome = WebViewVerificationState.SSL_ERROR.name
                                                    )
                                                )
                                            }
                                            loadProgress = 0
                                            snapshot = snapshot.copy(
                                                state = WebViewVerificationState.SSL_ERROR,
                                                errorCode = error?.primaryError,
                                                finalHost = WebViewDiagnostics.hostOf(failedUrl),
                                                durationMs = elapsed,
                                                message = if (isEn) {
                                                    "Site secure connection could not be verified."
                                                } else {
                                                    "Koneksi aman situs tidak dapat diverifikasi."
                                                }
                                            )
                                        }

                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val next = request?.url?.toString().orEmpty()
                                            return !next.startsWith("https://", ignoreCase = true) &&
                                                !next.startsWith("http://", ignoreCase = true)
                                        }

                                        override fun onRenderProcessGone(
                                            view: WebView?,
                                            detail: RenderProcessGoneDetail?
                                        ): Boolean {
                                            val didCrash = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) detail?.didCrash() else null
                                            val priority = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) detail?.rendererPriorityAtExit() else null
                                            val elapsed = elapsedLoadMs()
                                            runCatching {
                                                android.util.Log.w(
                                                    "SourceVerifyWebView",
                                                    WebViewDiagnostics.formatSanitizedLog(
                                                        surface = "visible",
                                                        event = "render_process_gone",
                                                        env = envSnapshot,
                                                        initialUrl = safeUrl,
                                                        finalUrl = snapshot.mainFrameUrl,
                                                        durationMs = elapsed,
                                                        didCrash = didCrash,
                                                        rendererPriorityAtExit = priority,
                                                        outcome = WebViewVerificationState.RENDER_PROCESS_GONE.name
                                                    )
                                                )
                                            }
                                            val deadView = view ?: webViewRef
                                            webViewRef = null
                                            WebViewRequestFilter.disposeDeadWebView(deadView)
                                            loadProgress = 0
                                            snapshot = reduceWebViewRenderProcessGone(
                                                current = snapshot,
                                                didCrash = didCrash,
                                                rendererPriorityAtExit = priority,
                                                durationMs = elapsed,
                                                isEn = isEn
                                            )
                                            return true
                                        }
                                    }
                                    loadUrl(safeUrl)
                                    webViewRef = this
                                }
                            },
                            update = { webView ->
                                if (snapshot.state != WebViewVerificationState.RENDER_PROCESS_GONE) {
                                    webViewRef = webView
                                }
                            },
                            onRelease = { webView ->
                                WebViewCookieBridge.flushCookies()
                                if (webViewRef === webView) {
                                    webViewRef = null
                                }
                                WebViewRequestFilter.disposeDeadWebView(webView)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    val pillReduceMotion = LocalReduceMotion.current
                    androidx.compose.animation.AnimatedVisibility(
                        visible = snapshot.state == WebViewVerificationState.LOADING && loadProgress < 80,
                        enter = fadeIn(tween(if (pillReduceMotion) MotionTokens.REDUCED_MS else MotionTokens.INSTANT_MS)),
                        exit = fadeOut(tween(if (pillReduceMotion) MotionTokens.REDUCED_MS else MotionTokens.INSTANT_MS)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(16.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            tonalElevation = 4.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = if (isEn) {
                                        "Loading ${sourceName.ifBlank { "site" }}..."
                                    } else {
                                        "Memuat ${sourceName.ifBlank { "situs" }}..."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ImportSeriesByUrlDialog(
    initialUrl: String = "",
    onDismiss: () -> Unit,
    onImport: (url: String, onComplete: (Result<String>) -> Unit) -> Unit,
    onOpenWebView: (url: String) -> Unit
) {
    val isEn = LocalAppStrings.current.langCode == "en"
    var urlText by remember(initialUrl) { mutableStateOf(initialUrl) }
    var isImporting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val canVerifyWithWebView = errorMessage?.contains("Cloudflare", ignoreCase = true) == true &&
        (urlText.trim().startsWith("https://", true) || urlText.trim().startsWith("http://", true))

    AlertDialog(
        onDismissRequest = { if (!isImporting) onDismiss() },
        shape = RoundedCornerShape(28.dp),
        icon = {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = if (isEn) "Add from Link" else "Tambah dari Tautan",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isEn) {
                        "Paste a title page link from a reading source to add it directly to your library."
                    } else {
                        "Tempel tautan halaman judul dari sumber bacaan untuk menambahkannya langsung ke pustakamu."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = urlText,
                    onValueChange = {
                        urlText = it
                        errorMessage = null
                    },
                    enabled = !isImporting,
                    label = { Text(if (isEn) "Series Page Link" else "Tautan Halaman Seri") },
                    placeholder = { Text("https://...") },
                    singleLine = true,
                    trailingIcon = {
                        if (urlText.isNotBlank() && !isImporting) {
                            IconButton(onClick = {
                                urlText = ""
                                errorMessage = null
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = if (isEn) "Clear link" else "Hapus tautan"
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_url_input")
                )
                val importReduceMotion = LocalReduceMotion.current
                AnimatedVisibility(
                    visible = errorMessage != null,
                    enter = if (importReduceMotion) fadeIn(tween(MotionTokens.REDUCED_MS)) else expandVertically(MotionTokens.iosSpring()) + fadeIn(tween(MotionTokens.INSTANT_MS)),
                    exit = if (importReduceMotion) fadeOut(tween(MotionTokens.REDUCED_MS)) else shrinkVertically(MotionTokens.iosSpring()) + fadeOut(tween(MotionTokens.INSTANT_MS))
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            if (canVerifyWithWebView) {
                                val verifyBtnInteraction = remember { MutableInteractionSource() }
                                OutlinedButton(
                                    onClick = { onOpenWebView(urlText.trim()) },
                                    interactionSource = verifyBtnInteraction,
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .pressScale(verifyBtnInteraction, pressedScale = 0.95f)
                                        .testTag("import_url_verify_webview_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isEn) "Open Site Page" else "Buka Halaman Situs")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val importSubmitInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = {
                    val trimmed = urlText.trim()
                    if (trimmed.isBlank()) return@Button
                    isImporting = true
                    errorMessage = null
                    onImport(trimmed) { result ->
                        isImporting = false
                        result.onSuccess {
                            onDismiss()
                        }.onFailure { err ->
                            errorMessage = err.localizedMessage ?: if (isEn) {
                                "Failed to import series link."
                            } else {
                                "Gagal mengimpor tautan seri."
                            }
                        }
                    }
                },
                enabled = urlText.isNotBlank() && !isImporting,
                interactionSource = importSubmitInteraction,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .height(48.dp)
                    .pressScale(importSubmitInteraction, pressedScale = 0.95f)
                    .testTag("import_url_submit_button")
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(if (isEn) "Import" else "Impor")
                }
            }
        },
        dismissButton = {
            val importCancelInteraction = remember { MutableInteractionSource() }
            TextButton(
                onClick = onDismiss,
                enabled = !isImporting,
                interactionSource = importCancelInteraction,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .height(48.dp)
                    .pressScale(importCancelInteraction, pressedScale = 0.95f)
            ) {
                Text(if (isEn) "Cancel" else "Batal")
            }
        }
    )
}
