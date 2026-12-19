package com.agenticos.app.ui.components

import android.content.ClipData
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.agenticos.app.R
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import java.io.ByteArrayInputStream
import java.util.UUID

data class ConsoleLogLine(
    val level: String,
    val message: String,
)

@Composable
fun AosInlineVisualizerCard(
    title: String,
    htmlSource: String,
    reducedMotion: Boolean,
    hapticsEnabled: Boolean,
    onExpandFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val view = LocalView.current
    var showCode by remember { mutableStateOf(false) }
    var showConsole by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var isReady by remember { mutableStateOf(false) }
    val logs = remember { mutableStateListOf<ConsoleLogLine>() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(semantic.codeWell),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled)
                        showCode = !showCode
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = if (showCode) Icons.Outlined.Visibility else Icons.Outlined.Code,
                        contentDescription = stringResource(if (showCode) R.string.tab_preview else R.string.tab_code),
                        tint = if (showCode) semantic.signal else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled)
                        logs.clear()
                        isReady = false
                        reloadNonce++
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.action_restart),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = { showConsole = !showConsole },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Terminal,
                        contentDescription = stringResource(R.string.label_console),
                        tint = if (showConsole || logs.any { it.level == "error" }) {
                            semantic.warningAmber
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled)
                        onExpandFullscreen()
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Fullscreen,
                        contentDescription = stringResource(R.string.cd_fullscreen),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        if (showCode) {
            Text(
                text = htmlSource,
                style = MonoTelemetryStyle,
                color = semantic.codeText,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp),
                contentAlignment = Alignment.Center,
            ) {
                SandboxedHtmlWebView(
                    htmlSource = htmlSource,
                    reloadNonce = reloadNonce,
                    onReady = { isReady = true },
                    onConsole = { line ->
                        if (logs.size < 60) logs.add(line)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (!isReady && !reducedMotion) {
                    CircularProgressIndicator(
                        color = semantic.signal,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }

        AnimatedVisibility(visible = showConsole) {
            ConsoleOutputPane(logs = logs, modifier = Modifier.height(110.dp))
        }
    }
}

@Composable
fun FullscreenVisualizerDialog(
    title: String,
    htmlSource: String,
    hapticsEnabled: Boolean,
    onDismiss: () -> Unit,
) {
    val semantic = LocalAtelierColors.current
    val clipboard = LocalClipboard.current
    val view = LocalView.current
    var showCode by remember { mutableStateOf(false) }
    var showConsole by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var isReady by remember { mutableStateOf(false) }
    val logs = remember { mutableStateListOf<ConsoleLogLine>() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_exit_fullscreen),
                                )
                            }
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { showCode = !showCode }) {
                                Text(stringResource(if (showCode) R.string.tab_preview else R.string.tab_code))
                            }
                            IconButton(
                                onClick = {
                                    view.triggerAosHaptic(hapticsEnabled)
                                    logs.clear()
                                    isReady = false
                                    reloadNonce++
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.action_restart))
                            }
                            TextButton(onClick = { showConsole = !showConsole }) {
                                Text("${stringResource(R.string.label_console)} (${logs.size})")
                            }
                            IconButton(
                                onClick = {
                                    view.triggerAosHaptic(hapticsEnabled)
                                    clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("html", htmlSource))
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.action_copy))
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(semantic.codeWell),
                    contentAlignment = Alignment.Center,
                ) {
                    if (showCode) {
                        Text(
                            text = htmlSource,
                            style = MonoTelemetryStyle,
                            color = semantic.codeText,
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalScroll(rememberScrollState())
                                .padding(16.dp),
                        )
                    } else {
                        SandboxedHtmlWebView(
                            htmlSource = htmlSource,
                            reloadNonce = reloadNonce,
                            onReady = { isReady = true },
                            onConsole = { if (logs.size < 100) logs.add(it) },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (!isReady) {
                            CircularProgressIndicator(color = semantic.signal)
                        }
                    }
                }

                AnimatedVisibility(visible = showConsole) {
                    ConsoleOutputPane(logs = logs, modifier = Modifier.height(150.dp))
                }
            }
        }
    }
}

@Composable
private fun ConsoleOutputPane(
    logs: List<ConsoleLogLine>,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .background(semantic.codeWell)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (logs.isEmpty()) {
            item {
                Text(
                    text = "Console ready — zero logs.",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            itemsIndexed(logs) { _, line ->
                val color = when (line.level) {
                    "error" -> semantic.errorCoral
                    "warn" -> semantic.warningAmber
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                    text = "[${line.level}] ${line.message}",
                    style = MonoTelemetryStyle,
                    color = color,
                )
            }
        }
    }
}

@Composable
private fun SandboxedHtmlWebView(
    htmlSource: String,
    reloadNonce: Int,
    onReady: () -> Unit,
    onConsole: (ConsoleLogLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val wrappedHtml = remember(htmlSource, isDark) {
        HtmlSvgSanitizer.wrapSanitizedDocument(htmlSource, darkSurface = isDark)
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.parseColor(if (isDark) "#080807" else "#F7F5F0"))
                settings.apply {
                    // Strict sandbox: no arbitrary JS execution, no DOM storage, no file/content/network access.
                    javaScriptEnabled = false
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    setSupportZoom(false)
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val scheme = request?.url?.scheme?.lowercase()
                        return if (scheme == "data") null
                        else WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        onConsole(ConsoleLogLine("log", "Rendered in script-free HTML/CSS/SVG sandbox."))
                        onReady()
                    }
                }
            }
        },
        update = { webView ->
            val currentTag = webView.tag as? Pair<*, *>
            val targetTag = wrappedHtml.hashCode() to reloadNonce
            if (currentTag != targetTag) {
                webView.tag = targetTag
                webView.loadDataWithBaseURL("https://sandbox.local/", wrappedHtml, "text/html", "UTF-8", null)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.destroy()
        },
    )
}

@Composable
fun AosMermaidDiagramCard(
    diagram: String,
    hapticsEnabled: Boolean,
    modifier: Modifier = Modifier,
    title: String = "Mermaid Diagram",
) {
    val semantic = LocalAtelierColors.current
    val clipboard = LocalClipboard.current
    val view = LocalView.current
    var showCode by remember { mutableStateOf(false) }
    var copiedSource by remember { mutableStateOf(false) }
    LaunchedEffect(copiedSource) {
        if (copiedSource) {
            kotlinx.coroutines.delay(1800L)
            copiedSource = false
        }
    }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var isReady by remember { mutableStateOf(false) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(semantic.codeWell),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled)
                        runCatching {
                            clipboard.nativeClipboard.setPrimaryClip(ClipData.newPlainText("mermaid", diagram))
                        }.onSuccess { copiedSource = true }
                    },
                ) {
                    Icon(
                        imageVector = if (copiedSource) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = "Copy diagram source",
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (copiedSource) " Copied" else " Copy",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                IconButton(
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled)
                        showCode = !showCode
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = if (showCode) Icons.Outlined.Visibility else Icons.Outlined.Code,
                        contentDescription = stringResource(if (showCode) R.string.tab_preview else R.string.tab_code),
                        tint = if (showCode) semantic.signal else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = {
                        view.triggerAosHaptic(hapticsEnabled)
                        isReady = false
                        reloadNonce++
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.action_restart),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (showCode) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .horizontalScroll(rememberScrollState())
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(diagram, style = MonoTelemetryStyle, color = semantic.codeText)
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                SandboxedMermaidWebView(
                    diagramSource = diagram,
                    darkSurface = isDark,
                    reloadNonce = reloadNonce,
                    onReady = { isReady = true },
                    modifier = Modifier.fillMaxSize(),
                )
                if (!isReady) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = semantic.signal)
                    }
                }
            }
        }
    }
}

@Composable
private fun SandboxedMermaidWebView(
    diagramSource: String,
    darkSurface: Boolean,
    reloadNonce: Int,
    onReady: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val nonce = remember(diagramSource, reloadNonce) { UUID.randomUUID().toString().replace("-", "") }
    val wrappedHtml = remember(diagramSource, darkSurface, nonce) {
        HtmlSvgSanitizer.wrapMermaidDocument(diagramSource, darkSurface = darkSurface, nonce = nonce)
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val appCtx = context.applicationContext
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.parseColor(if (darkSurface) "#080807" else "#F7F5F0"))
                settings.apply {
                    javaScriptEnabled = true // Strictly gated by random nonce + local vendor/mermaid.min.js asset only
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    setSupportZoom(false)
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val reqUrl = request?.url?.toString()
                        if (reqUrl == "https://sandbox.local/vendor/mermaid.min.js") {
                            return runCatching {
                                WebResourceResponse(
                                    "application/javascript",
                                    "UTF-8",
                                    appCtx.assets.open("vendor/mermaid.min.js"),
                                )
                            }.getOrElse {
                                WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                            }
                        }
                        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        onReady()
                    }
                }
            }
        },
        update = { webView ->
            val currentTag = webView.tag as? Pair<*, *>
            val targetTag = wrappedHtml.hashCode() to reloadNonce
            if (currentTag != targetTag) {
                webView.tag = targetTag
                webView.loadDataWithBaseURL("https://sandbox.local/", wrappedHtml, "text/html", "UTF-8", null)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.destroy()
        },
    )
}
