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
import androidx.compose.foundation.background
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
import com.example.core.NetworkImageLoader
import com.example.core.WebViewCookieBridge
import com.example.core.WebViewRequestFilter
import kotlinx.coroutines.delay

enum class WebViewVerificationState {
    LOADING,
    SUCCESS,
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
    val hasCookie: Boolean = false
) {
    val isErrorState: Boolean
        get() = state == WebViewVerificationState.NETWORK_ERROR ||
            state == WebViewVerificationState.HTTP_ERROR ||
            state == WebViewVerificationState.SSL_ERROR ||
            state == WebViewVerificationState.TIMEOUT ||
            state == WebViewVerificationState.RENDER_PROCESS_GONE
}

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
    val titleText = when (snapshot.state) {
        WebViewVerificationState.NETWORK_ERROR -> "Gagal Terhubung ke Situs"
        WebViewVerificationState.HTTP_ERROR -> "Halaman Tidak Dapat Dimuat"
        WebViewVerificationState.SSL_ERROR -> "Koneksi Aman Bermasalah"
        WebViewVerificationState.TIMEOUT -> "Waktu Muat Habis"
        WebViewVerificationState.RENDER_PROCESS_GONE -> "Halaman Dihentikan Sistem"
        else -> "Halaman Belum Siap"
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
                    Text("Muat Ulang")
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
                    Text("Buka di Browser")
                }
                TextButton(
                    onClick = onClose,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("source_webview_error_close_button")
                ) {
                    Text("Tutup")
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
    val uriHandler = LocalUriHandler.current
    val surfaceBgArgb = MaterialTheme.colorScheme.surface.toArgb()
    val safeUrl = remember(targetUrl) {
        sanitizeExternalBrowserUrl(targetUrl) ?: "https://example.com"
    }
    var loadProgress by remember(safeUrl) { mutableIntStateOf(0) }
    var reloadNonce by remember(safeUrl) { mutableIntStateOf(0) }
    var browserLaunchError by remember(safeUrl) { mutableStateOf<String?>(null) }
    var snapshot by remember(safeUrl) {
        mutableStateOf(
            WebViewVerificationUiSnapshot(
                state = WebViewVerificationState.LOADING,
                mainFrameUrl = safeUrl,
                loadGeneration = 0,
                hasCookie = WebViewCookieBridge.hasCloudflareCookie(safeUrl)
            )
        )
    }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun restartNavigation() {
        val nextGen = snapshot.loadGeneration + 1
        browserLaunchError = null
        loadProgress = 10
        snapshot = WebViewVerificationUiSnapshot(
            state = WebViewVerificationState.LOADING,
            mainFrameUrl = safeUrl,
            loadGeneration = nextGen,
            hasCookie = WebViewCookieBridge.hasCloudflareCookie(safeUrl)
        )
        reloadNonce++
    }

    fun openInExternalBrowser() {
        val validUrl = sanitizeExternalBrowserUrl(snapshot.mainFrameUrl.ifBlank { safeUrl })
        if (validUrl == null) {
            browserLaunchError = "URL situs tidak valid untuk dibuka di browser."
            return
        }
        runCatching {
            uriHandler.openUri(validUrl)
            browserLaunchError = null
        }.onFailure {
            browserLaunchError = "Tidak dapat membuka aplikasi browser eksternal."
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
                message = "Situs tidak selesai dimuat dalam 15 detik. Periksa koneksi atau buka di browser."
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
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("source_webview_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Tutup halaman"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = sourceName.ifBlank { "Verifikasi Situs" },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (snapshot.hasCookie) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Text(
                                text = when {
                                    snapshot.hasCookie -> "Sesi aktif — ketuk Selesai"
                                    snapshot.state == WebViewVerificationState.LOADING -> "Memuat halaman..."
                                    snapshot.isErrorState -> "Gagal dimuat — coba muat ulang"
                                    else -> "Selesaikan verifikasi, lalu Selesai"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    snapshot.hasCookie -> MaterialTheme.colorScheme.tertiary
                                    snapshot.isErrorState -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = { restartNavigation() },
                        modifier = Modifier.testTag("source_webview_reload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Muat ulang halaman"
                        )
                    }
                    Button(
                        onClick = {
                            WebViewCookieBridge.flushCookies()
                            onVerifiedAndRetry()
                        },
                        shape = RoundedCornerShape(50.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("source_webview_done_button")
                    ) {
                        Text("Selesai", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (snapshot.state == WebViewVerificationState.LOADING) {
                LinearProgressIndicator(
                    progress = { (loadProgress.coerceIn(5, 95)) / 100f },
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
                                    settings.userAgentString = NetworkImageLoader.CHROME_MOBILE_UA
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
                                            val hasCookie = WebViewCookieBridge.hasCloudflareCookie(url ?: safeUrl)
                                            // Never overwrite a main-frame error state with SUCCESS
                                            if (!snapshot.isErrorState) {
                                                snapshot = snapshot.copy(
                                                    state = WebViewVerificationState.SUCCESS,
                                                    mainFrameUrl = url ?: snapshot.mainFrameUrl,
                                                    hasCookie = hasCookie
                                                )
                                            } else {
                                                snapshot = snapshot.copy(hasCookie = hasCookie)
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
                                            loadProgress = 0
                                            snapshot = snapshot.copy(
                                                state = WebViewVerificationState.NETWORK_ERROR,
                                                mainFrameUrl = request.url?.toString() ?: snapshot.mainFrameUrl,
                                                errorCode = error?.errorCode,
                                                message = error?.description?.toString()?.takeIf { it.isNotBlank() }
                                                    ?: "Koneksi jaringan atau DNS gagal saat memuat halaman."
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
                                            loadProgress = 0
                                            snapshot = snapshot.copy(
                                                state = WebViewVerificationState.HTTP_ERROR,
                                                mainFrameUrl = request.url?.toString() ?: snapshot.mainFrameUrl,
                                                httpStatus = statusCode,
                                                message = "Halaman tidak dapat diakses saat ini."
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
                                            loadProgress = 0
                                            snapshot = snapshot.copy(
                                                state = WebViewVerificationState.SSL_ERROR,
                                                errorCode = error?.primaryError,
                                                message = "Koneksi aman situs tidak dapat diverifikasi."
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
                                            android.util.Log.w(
                                                "SourceVerifyWebView",
                                                "Renderer process gone (didCrash=${detail?.didCrash()}, priority=${detail?.rendererPriorityAtExit()})"
                                            )
                                            val deadView = view ?: webViewRef
                                            webViewRef = null
                                            WebViewRequestFilter.disposeDeadWebView(deadView)
                                            loadProgress = 0
                                            snapshot = snapshot.copy(
                                                state = WebViewVerificationState.RENDER_PROCESS_GONE,
                                                message = "Halaman dihentikan sementara oleh sistem untuk menghemat memori."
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
                    if (snapshot.state == WebViewVerificationState.LOADING && loadProgress < 80) {
                        Box(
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
                                        text = "Memuat ${sourceName.ifBlank { "situs" }}...",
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
}

@Composable
fun ImportSeriesByUrlDialog(
    initialUrl: String = "",
    onDismiss: () -> Unit,
    onImport: (url: String, onComplete: (Result<String>) -> Unit) -> Unit,
    onOpenWebView: (url: String) -> Unit
) {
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
                text = "Tambah dari Tautan",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Tempel tautan halaman judul dari sumber bacaan untuk menambahkannya langsung ke pustakamu.",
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
                    label = { Text("Tautan Halaman Seri") },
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
                                    contentDescription = "Hapus tautan"
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_url_input")
                )
                if (errorMessage != null) {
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
                                OutlinedButton(
                                    onClick = { onOpenWebView(urlText.trim()) },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("import_url_verify_webview_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Buka Halaman Situs")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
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
                            errorMessage = err.localizedMessage ?: "Gagal mengimpor tautan seri."
                        }
                    }
                },
                enabled = urlText.isNotBlank() && !isImporting,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("import_url_submit_button")
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text("Impor")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isImporting,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text("Batal")
            }
        }
    )
}
