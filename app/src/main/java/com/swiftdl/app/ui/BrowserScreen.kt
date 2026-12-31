package com.swiftdl.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.swiftdl.app.R
import com.swiftdl.app.model.DetectedMedia
import com.swiftdl.app.util.Formatters

private val MEDIA_EXTENSIONS = listOf(
    ".mp4", ".mkv", ".webm", ".avi", ".mov", ".m4v", ".flv", ".3gp",
    ".mp3", ".m4a", ".aac", ".flac", ".zip", ".rar", ".apk"
)

private val AD_HOST_KEYWORDS = listOf(
    "doubleclick.net", "googlesyndication.com", "googleadservices.com",
    "popads.net", "popcash.net", "propellerads", "adsterra", "adsco.re",
    "exoclick", "juicyads", "trafficjunky", "onclickalgo", "mgid.com",
    "taboola.com", "outbrain.com", "histats.com", "1xbet", "bet365",
    "melbet", "mostbet", "linebet", "adnxs.com", "pubmatic.com",
    "rubiconproject.com", "criteo.com", "bidswitch.net", "tapad.com",
    "tsyndicate.com", "realsrv.com", "acint.net", "richpush", "pushame",
    "monetag", "a-ads.com", "coinzilla", "hilltopads"
)

private fun isAdUrl(url: String): Boolean {
    val host = runCatching { android.net.Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
    if (host.isBlank()) return false
    return AD_HOST_KEYWORDS.any { host.contains(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    onDownloadDetected: (DetectedMedia) -> Unit
) {
    var addressText by remember { mutableStateOf("https://www.google.com") }
    var currentPageUrl by remember { mutableStateOf("https://www.google.com") }
    var currentPageTitle by remember { mutableStateOf("") }
    var loadProgress by remember { mutableIntStateOf(0) }
    var desktopMode by remember { mutableStateOf(false) }
    var adBlockEnabled by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val detectedMediaList = remember { mutableStateListOf<DetectedMedia>() }
    var showMediaSheet by remember { mutableStateOf(false) }

    fun addDetected(media: DetectedMedia) {
        if (detectedMediaList.none { it.url == media.url }) {
            detectedMediaList.add(0, media)
        }
    }

    fun navigateTo(input: String) {
        val trimmed = input.trim()
        val url = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${android.net.Uri.encode(trimmed)}"
        }
        addressText = url
        webViewRef?.loadUrl(url)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top URL bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { webViewRef?.goBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                IconButton(onClick = { webViewRef?.goForward() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Forward")
                }
                OutlinedTextField(
                    value = addressText,
                    onValueChange = { addressText = it },
                    singleLine = true,
                    placeholder = { Text("Search or enter URL") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigateTo(addressText) }),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { webViewRef?.reload() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reload")
                }
                TextButton(
                    onClick = { adBlockEnabled = !adBlockEnabled }
                ) {
                    Text(if (adBlockEnabled) "AdOff" else "AdOn")
                }
                TextButton(
                    onClick = {
                        desktopMode = !desktopMode
                        webViewRef?.let { wv ->
                            wv.settings.userAgentString = if (desktopMode) {
                                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                            } else {
                                WebSettings.getDefaultUserAgent(wv.context)
                            }
                            wv.settings.useWideViewPort = true
                            wv.settings.loadWithOverviewMode = true
                            wv.reload()
                        }
                    }
                ) {
                    Text(if (desktopMode) "PC" else "Mob")
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.allowContentAccess = true
                        settings.allowFileAccess = true
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(false)
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) {
                                    currentPageTitle = title
                                }
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val reqUrl = request?.url?.toString() ?: return false
                                if (!(reqUrl.startsWith("http://") || reqUrl.startsWith("https://"))) {
                                    return true
                                }
                                if (adBlockEnabled && isAdUrl(reqUrl)) {
                                    return true
                                }
                                val lower = reqUrl.lowercase().substringBefore('?')
                                if (MEDIA_EXTENSIONS.any { lower.endsWith(it) }) {
                                    val cookie = runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
                                    val ua = view?.settings?.userAgentString ?: WebSettings.getDefaultUserAgent(ctx)
                                    val rawName = Formatters.extractFileName(reqUrl, null, null)
                                    val resolvedName = Formatters.resolvePreferredFileName(rawName, currentPageTitle)
                                    onDownloadDetected(
                                        DetectedMedia(
                                            url = reqUrl,
                                            fileName = resolvedName,
                                            mimeType = "application/octet-stream",
                                            referer = currentPageUrl,
                                            userAgent = ua,
                                            cookie = cookie
                                        )
                                    )
                                    return true
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (!url.isNullOrBlank()) {
                                    currentPageUrl = url
                                    addressText = url
                                    detectedMediaList.clear()
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                view?.title?.takeIf { it.isNotBlank() }?.let {
                                    currentPageTitle = it
                                }
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString() ?: return null
                                if (adBlockEnabled && isAdUrl(reqUrl)) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                val lower = reqUrl.lowercase().substringBefore('?')
                                if (MEDIA_EXTENSIONS.any { lower.endsWith(it) }) {
                                    val cookie = runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
                                    val ua = view?.settings?.userAgentString ?: WebSettings.getDefaultUserAgent(ctx)
                                    val rawName = Formatters.extractFileName(reqUrl, null, null)
                                    val resolvedName = Formatters.resolvePreferredFileName(rawName, currentPageTitle)
                                    val media = DetectedMedia(
                                        url = reqUrl,
                                        fileName = resolvedName,
                                        mimeType = "video/*",
                                        referer = currentPageUrl,
                                        userAgent = ua,
                                        cookie = cookie
                                    )
                                    view?.post { addDetected(media) }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
                            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                            val guessed = URLUtil.guessFileName(url, contentDisposition, mimetype)
                            val resolvedName = Formatters.resolvePreferredFileName(guessed, currentPageTitle)
                            val media = DetectedMedia(
                                url = url,
                                fileName = resolvedName,
                                mimeType = mimetype ?: "application/octet-stream",
                                sizeBytes = contentLength,
                                referer = currentPageUrl,
                                userAgent = userAgent,
                                cookie = cookie
                            )
                            onDownloadDetected(media)
                        }

                        loadUrl(currentPageUrl)
                        webViewRef = this
                    }
                }
            )
        }

        if (detectedMediaList.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { showMediaSheet = true },
                icon = { Icon(painterResource(R.drawable.ic_video_file), contentDescription = null) },
                text = { Text("Media Found (${detectedMediaList.size})") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            )
        }
    }

    if (showMediaSheet) {
        ModalBottomSheet(onDismissRequest = { showMediaSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Detected Media Links",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(detectedMediaList, key = { it.url }) { media ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = media.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = media.url,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = {
                                        onDownloadDetected(media)
                                        showMediaSheet = false
                                    }
                                ) {
                                    Icon(painterResource(R.drawable.ic_download), contentDescription = null)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Get")
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}
