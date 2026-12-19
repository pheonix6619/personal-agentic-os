package com.agenticos.app.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayInputStream

object MathTextFormatter {
    private val inlineDollarRegex = Regex("(?<!\\\\)\\$([^$\\n]+?)(?<!\\\\)\\$")
    private val inlineParenRegex = Regex("\\\\\\((.+?)\\\\\\)")

    private val symbolMap = linkedMapOf(
        "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ", "\\delta" to "δ",
        "\\epsilon" to "ε", "\\theta" to "θ", "\\lambda" to "λ", "\\mu" to "μ",
        "\\pi" to "π", "\\sigma" to "σ", "\\phi" to "φ", "\\omega" to "ω",
        "\\Sigma" to "Σ", "\\Delta" to "Δ", "\\Omega" to "Ω", "\\Pi" to "Π",
        "\\sum" to "∑", "\\prod" to "∏", "\\int" to "∫", "\\infty" to "∞",
        "\\sqrt" to "√", "\\pm" to "±", "\\mp" to "∓", "\\times" to "×",
        "\\div" to "÷", "\\cdot" to "·", "\\leq" to "≤", "\\le" to "≤",
        "\\geq" to "≥", "\\ge" to "≥", "\\neq" to "≠", "\\ne" to "≠",
        "\\approx" to "≈", "\\equiv" to "≡", "\\to" to "→", "\\rightarrow" to "→",
        "\\leftarrow" to "←", "\\Rightarrow" to "⇒", "\\in" to "∈", "\\notin" to "∉",
        "\\subset" to "⊂", "\\subseteq" to "⊆", "\\cup" to "∪", "\\cap" to "∩",
        "\\forall" to "∀", "\\exists" to "∃", "\\partial" to "∂", "\\nabla" to "∇",
    )

    private val superscripts = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', 'n' to 'ⁿ', 'i' to 'ⁱ',
    )

    private val subscripts = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', 'i' to 'ᵢ', 'j' to 'ⱼ', 'n' to 'ₙ',
    )

    /** Converts inline $...$ and \(...\) expressions into readable Unicode math without disturbing currency like $10. */
    fun formatInlineLatex(raw: String): String {
        var out = inlineParenRegex.replace(raw) { m -> prettifyExpression(m.groupValues[1]) }
        out = inlineDollarRegex.replace(out) { m ->
            val inner = m.groupValues[1]
            // Avoid rewriting currency spans like "$10 to $20"
            if (inner.trim().firstOrNull()?.isDigit() == true && inner.contains(" to ")) m.value
            else prettifyExpression(inner)
        }
        return out.replace("\\$", "$")
    }

    fun prettifyExpression(latex: String): String {
        var expr = latex.trim()
        expr = Regex("\\\\frac\\{([^{}]+)\\}\\{([^{}]+)\\}").replace(expr) { "(${it.groupValues[1]})/(${it.groupValues[2]})" }
        expr = Regex("\\\\sqrt\\{([^{}]+)\\}").replace(expr) { "√(${it.groupValues[1]})" }
        symbolMap.forEach { (k, v) -> expr = expr.replace(k, v) }
        expr = Regex("\\^\\{([^{}]+)\\}|\\^([A-Za-z0-9+-])").replace(expr) { m ->
            val target = m.groupValues[1].ifEmpty { m.groupValues[2] }
            target.map { superscripts[it] ?: "^$it" }.joinToString("")
        }
        expr = Regex("_\\{([^{}]+)\\}|_([A-Za-z0-9+-])").replace(expr) { m ->
            val target = m.groupValues[1].ifEmpty { m.groupValues[2] }
            target.map { subscripts[it] ?: "_$it" }.joinToString("")
        }
        return expr.replace("{", "").replace("}", "")
    }

    fun isObviouslyMalformed(latex: String): Boolean {
        var braces = 0
        for (ch in latex) {
            if (ch == '{') braces++
            else if (ch == '}') braces--
            if (braces < 0) return true
        }
        return braces != 0
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AosKaTeXMathBlock(
    latex: String,
    closed: Boolean,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalAtelierColors.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fgHex = if (isDark) "#F4F1EA" else "#161614"
    val bgHex = if (isDark) "#080807" else "#F2EFE8"
    val borderHex = if (isDark) "#272724" else "#DCD8CF"
    var contentHeightDp by remember(latex) { mutableIntStateOf(64) }
    val density = LocalDensity.current

    if (!closed || MathTextFormatter.isObviouslyMalformed(latex)) {
        Surface(
            color = semantic.codeWell,
            shape = RoundedCornerShape(12.dp),
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (!closed) "Formatting equation…" else MathTextFormatter.prettifyExpression(latex),
                    style = MonoTelemetryStyle,
                    color = semantic.codeText,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                )
            }
        }
        return
    }

    val escapedFormula = remember(latex) { JsonPrimitive(latex).toString() }
    val htmlDoc = remember(escapedFormula, fgHex, bgHex, borderHex) {
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0">
          <link rel="stylesheet" href="https://katex.local/assets/katex/katex.min.css">
          <script src="https://katex.local/assets/katex/katex.min.js"></script>
          <style>
            html, body {
              margin: 0;
              padding: 8px 10px;
              background: $bgHex;
              color: $fgHex;
              overflow-x: auto;
              overflow-y: hidden;
            }
            #math-root {
              font-size: 16px;
              line-height: 1.45;
              border-left: 2px solid $borderHex;
              padding-left: 10px;
            }
          </style>
        </head>
        <body>
          <div id="math-root"></div>
          <script>
            (function() {
              try {
                var root = document.getElementById('math-root');
                katex.render($escapedFormula, root, { displayMode: true, throwOnError: false, strict: false });
              } catch (e) {
                document.getElementById('math-root').textContent = $escapedFormula;
              }
            })();
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(semantic.codeWell),
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp, max = contentHeightDp.dp.coerceIn(52.dp, 220.dp)),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    setBackgroundColor(android.graphics.Color.parseColor(bgHex))
                    settings.apply {
                        javaScriptEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        domStorageEnabled = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse? {
                            val url = request?.url ?: return emptyBlockedResponse()
                            if (url.host == "katex.local") {
                                val relPath = url.path.orEmpty().removePrefix("/assets/")
                                if (relPath.startsWith("katex/") && !relPath.contains("..")) {
                                    return runCatching {
                                        val mime = when {
                                            relPath.endsWith(".css") -> "text/css"
                                            relPath.endsWith(".js") -> "application/javascript"
                                            relPath.endsWith(".woff2") -> "font/woff2"
                                            else -> "application/octet-stream"
                                        }
                                        WebResourceResponse(mime, "UTF-8", context.assets.open(relPath))
                                    }.getOrElse { emptyBlockedResponse() }
                                }
                            }
                            return emptyBlockedResponse()
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            view?.evaluateJavascript("document.body.scrollHeight") { rawH ->
                                val parsedPx = rawH?.toIntOrNull()
                                if (parsedPx != null && parsedPx > 0) {
                                    contentHeightDp = (parsedPx / density.density).toInt().coerceIn(52, 220)
                                }
                            }
                        }
                    }
                }
            },
            update = { webView ->
                val tagHash = htmlDoc.hashCode()
                if (webView.tag != tagHash) {
                    webView.tag = tagHash
                    webView.loadDataWithBaseURL("https://katex.local/", htmlDoc, "text/html", "UTF-8", null)
                }
            },
            onRelease = { webView ->
                webView.stopLoading()
                webView.destroy()
            },
        )
    }
}

private fun emptyBlockedResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
