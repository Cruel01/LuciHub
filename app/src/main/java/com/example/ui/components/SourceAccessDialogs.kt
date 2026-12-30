package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Link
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.NetworkImageLoader
import com.example.core.WebViewCookieBridge
import com.example.core.WebViewRequestFilter

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourceVerificationWebViewDialog(
    sourceName: String,
    targetUrl: String,
    onDismiss: () -> Unit,
    onVerifiedAndRetry: () -> Unit
) {
    val safeUrl = remember(targetUrl) {
        val trimmed = targetUrl.trim()
        when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            else -> "https://$trimmed"
        }
    }
    var loadProgress by remember(safeUrl) { mutableIntStateOf(0) }
    var hasCfCookie by remember(safeUrl) {
        mutableStateOf(WebViewCookieBridge.hasCloudflareCookie(safeUrl))
    }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var renderProcessGone by remember(safeUrl) { mutableStateOf(false) }
    var reloadNonce by remember(safeUrl) { mutableIntStateOf(0) }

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
                            contentDescription = "Tutup WebView"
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
                            if (hasCfCookie) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Text(
                                text = if (hasCfCookie) {
                                    "Sesi aktif — ketuk Selesai"
                                } else {
                                    "Selesaikan verifikasi, lalu Selesai"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasCfCookie) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (renderProcessGone || webViewRef == null) {
                                renderProcessGone = false
                                reloadNonce++
                            } else {
                                webViewRef?.reload()
                            }
                        },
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

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (renderProcessGone) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Halaman verifikasi dihentikan sistem untuk menghemat memori.",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            renderProcessGone = false
                            reloadNonce++
                        },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("source_webview_recover_button")
                    ) {
                        Text("Muat Ulang Halaman")
                    }
                }
            } else {
                key(reloadNonce) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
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
                                        loadProgress = newProgress
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        loadProgress = 10
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        loadProgress = 100
                                        WebViewCookieBridge.flushCookies()
                                        hasCfCookie = WebViewCookieBridge.hasCloudflareCookie(url ?: safeUrl)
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
                                        val deadView = view ?: webViewRef
                                        webViewRef = null
                                        WebViewRequestFilter.disposeDeadWebView(deadView)
                                        loadProgress = 0
                                        renderProcessGone = true
                                        return true
                                    }
                                }
                                loadUrl(safeUrl)
                                webViewRef = this
                            }
                        },
                        update = { webView ->
                            if (!renderProcessGone) {
                                webViewRef = webView
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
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
                text = "Tambah dari Link Seri",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Tempel tautan halaman judul dari Valirscan, Luacomic, MangaDex, atau situs lainnya saat pencarian API sedang bermasalah.",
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
                    label = { Text("URL Halaman Seri") },
                    placeholder = { Text("https://valirscans.org/series/...") },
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
                                    Text("Verifikasi WebView")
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
