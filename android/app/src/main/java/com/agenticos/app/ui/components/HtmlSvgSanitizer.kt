package com.agenticos.app.ui.components

/**
 * Sanitizes HTML/CSS/SVG snippets before sandboxed WebView rendering:
 * - Strips scripts, iframes, embeds, objects, meta redirects, and base tags.
 * - Strips all inline event handlers (onclick=, onload=, onerror=, etc.).
 * - Neutralizes javascript:, vbscript:, and data:text/html schemes.
 * - Injects strict Content-Security-Policy blocking scripts, fonts, and remote network calls.
 */
object HtmlSvgSanitizer {

    private val scriptTagRegex = Regex("<script\\b[^>]*>[\\s\\S]*?</script\\s*>", RegexOption.IGNORE_CASE)
    private val activeEmbedTagRegex = Regex(
        "<\\/?(?:iframe|frame|frameset|object|embed|applet|base|link|meta)\\b[^>]*>",
        RegexOption.IGNORE_CASE,
    )
    private val inlineEventDoubleRegex = Regex("\\s+on[a-zA-Z0-9_-]+\\s*=\\s*\"[^\"]*\"", RegexOption.IGNORE_CASE)
    private val inlineEventSingleRegex = Regex("\\s+on[a-zA-Z0-9_-]+\\s*=\\s*'[^']*'", RegexOption.IGNORE_CASE)
    private val inlineEventUnquotedRegex = Regex("\\s+on[a-zA-Z0-9_-]+\\s*=\\s*[^\\s>]+", RegexOption.IGNORE_CASE)
    private val dangerousUrlRegex = Regex(
        "((?:href|xlink:href|src|action|formaction)\\s*=\\s*[\"']?\\s*)(?:javascript|vbscript|data:text/html)\\s*:[^\"'\\s>]*",
        RegexOption.IGNORE_CASE,
    )
    private val cssExpressionRegex = Regex("expression\\s*\\([^)]*\\)", RegexOption.IGNORE_CASE)
    private val cssRemoteUrlRegex = Regex("url\\s*\\(\\s*[\"']?\\s*(?:https?:|//|javascript:)[^)]*\\)", RegexOption.IGNORE_CASE)

    fun sanitizeBody(rawSource: String): String {
        var cleaned = rawSource
        cleaned = scriptTagRegex.replace(cleaned, "")
        cleaned = activeEmbedTagRegex.replace(cleaned, "")
        cleaned = inlineEventDoubleRegex.replace(cleaned, "")
        cleaned = inlineEventSingleRegex.replace(cleaned, "")
        cleaned = inlineEventUnquotedRegex.replace(cleaned, "")
        cleaned = dangerousUrlRegex.replace(cleaned, "$1#blocked")
        cleaned = cssExpressionRegex.replace(cleaned, "none")
        cleaned = cssRemoteUrlRegex.replace(cleaned, "none")
        return cleaned.trim()
    }

    fun wrapSanitizedDocument(rawSource: String, darkSurface: Boolean = true): String {
        val safeContent = sanitizeBody(rawSource)
        val bg = if (darkSurface) "#080807" else "#F7F5F0"
        val surface = if (darkSurface) "#141412" else "#FFFFFF"
        val fg = if (darkSurface) "#F4F1EA" else "#161614"
        val muted = if (darkSurface) "#B4AFA5" else "#5C5852"
        val border = if (darkSurface) "#2A2A25" else "#DDD8CE"
        val isSvg = safeContent.startsWith("<svg", ignoreCase = true)
        val csp = "default-src 'none'; style-src 'unsafe-inline'; img-src data:; script-src 'none';"
        return buildString {
            append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            append("<meta http-equiv=\"Content-Security-Policy\" content=\"$csp\">")
            append(
                "<style>" +
                    ":root{--bg:$bg;--surface:$surface;--text:$fg;--muted:$muted;--accent:#34D399;--border:$border;}" +
                    "html,body{margin:0;padding:10px;background:var(--bg);color:var(--text);font-family:sans-serif;box-sizing:border-box;overflow-wrap:anywhere;}" +
                    "svg{display:block;max-width:100%;height:auto;margin:0 auto;}" +
                    "</style>"
            )
            append("</head><body")
            if (isSvg) {
                append(" style=\"display:flex;align-items:center;justify-content:center;min-height:90vh;\"")
            }
            append(">")
            append(safeContent)
            append("</body></html>")
        }
    }
}
