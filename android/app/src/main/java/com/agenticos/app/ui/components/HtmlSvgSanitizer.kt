package com.agenticos.app.ui.components

/**
 * Sanitizes HTML/CSS/SVG snippets before sandboxed WebView rendering:
 * - Strips scripts, iframes, embeds, objects, meta redirects, and base tags.
 * - Strips all inline event handlers (onclick=, onload=, onerror=, etc.).
 * - Neutralizes javascript:, vbscript:, and data:text/html schemes.
 * - Injects strict Content-Security-Policy blocking scripts, fonts, and remote network calls.
 */
object HtmlSvgSanitizer {

    private val scriptTagRegex = Regex("<script\\b[^>]*>(?:(?!</?script\\b)[\\s\\S])*?</script\\s*>", RegexOption.IGNORE_CASE)
    private val unclosedScriptTagRegex = Regex("<script\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val activeEmbedTagRegex = Regex(
        "<\\/?(?:iframe|frame|frameset|object|embed|applet|base|link|meta)\\b[^>]*>",
        RegexOption.IGNORE_CASE,
    )
    private val srcdocAttrRegex = Regex("\\s+srcdoc\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+)", RegexOption.IGNORE_CASE)
    private val inlineEventDoubleRegex = Regex("\\s+on[a-zA-Z0-9_-]+\\s*=\\s*\"[^\"]*\"", RegexOption.IGNORE_CASE)
    private val inlineEventSingleRegex = Regex("\\s+on[a-zA-Z0-9_-]+\\s*=\\s*'[^']*'", RegexOption.IGNORE_CASE)
    private val inlineEventUnquotedRegex = Regex("\\s+on[a-zA-Z0-9_-]+\\s*=\\s*[^\\s>]+", RegexOption.IGNORE_CASE)
    private val dangerousUrlRegex = Regex(
        "((?:href|xlink:href|src|action|formaction)\\s*=\\s*[\"']?\\s*)(?:javascript\\s*:|vbscript\\s*:|data\\s*:\\s*(?:text/html|image/svg\\+xml)\\s*[:,;])[^\"'>]*",
        RegexOption.IGNORE_CASE,
    )
    private val entityAttrRegex = Regex(
        "((?:href|xlink:href|src|action|formaction)\\s*=\\s*)(\"[^\"]*\"|'[^']*'|[^\\s>]+)",
        RegexOption.IGNORE_CASE,
    )
    private val decEntityRegex = Regex("&#(\\d{1,7});?")
    private val hexEntityRegex = Regex("&#[xX]([0-9a-fA-F]{1,6});?")
    private val cssExpressionRegex = Regex("expression\\s*\\([^)]*\\)", RegexOption.IGNORE_CASE)
    private val cssRemoteUrlRegex = Regex("url\\s*\\(\\s*[\"']?\\s*(?:https?:|//|javascript:)[^)]*\\)", RegexOption.IGNORE_CASE)

    fun sanitizeBody(rawSource: String): String {
        var cleaned = rawSource
        cleaned = scriptTagRegex.replace(cleaned, "")
        cleaned = unclosedScriptTagRegex.replace(cleaned, "")
        cleaned = activeEmbedTagRegex.replace(cleaned, "")
        cleaned = srcdocAttrRegex.replace(cleaned, "")
        cleaned = inlineEventDoubleRegex.replace(cleaned, "")
        cleaned = inlineEventSingleRegex.replace(cleaned, "")
        cleaned = inlineEventUnquotedRegex.replace(cleaned, "")
        cleaned = entityAttrRegex.replace(cleaned) { match ->
            val prefix = match.groupValues[1]
            val rawVal = match.groupValues[2]
            val unquoted = rawVal.trim('"', '\'').trim()
            val normalized = normalizeUrlScheme(unquoted)
            if (normalized.startsWith("javascript:") ||
                normalized.startsWith("vbscript:") ||
                normalized.startsWith("data:text/html") ||
                normalized.startsWith("data:image/svg+xml")
            ) {
                "$prefix\"#blocked\""
            } else {
                match.value
            }
        }
        cleaned = dangerousUrlRegex.replace(cleaned, "$1#blocked")
        cleaned = cssExpressionRegex.replace(cleaned, "none")
        cleaned = cssRemoteUrlRegex.replace(cleaned, "none")
        return cleaned.trim()
    }

    private fun normalizeUrlScheme(rawVal: String): String {
        var decoded = decEntityRegex.replace(rawVal) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else ""
        }
        decoded = hexEntityRegex.replace(decoded) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && cp in 1..0x10FFFF) String(Character.toChars(cp)) else ""
        }
        return decoded.replace(Regex("[\\u0000-\\u0020]+"), "").lowercase()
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

    private fun quoteJsString(raw: String): String = buildString(raw.length + 8) {
        append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\'' -> append("\\u0027")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '<' -> append("\\u003C")
                '>' -> append("\\u003E")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> append(ch)
            }
        }
        append('"')
    }

    /**
     * Strict offline-only Mermaid wrapper:
     * - Allows ONLY the single nonce-tagged offline `vendor/mermaid.min.js` asset served from `sandbox.local`.
     * - Escapes arbitrary `</script` and JS-quotes the diagram text (`securityLevel: 'strict'`) so
     *   untrusted diagram syntax can never inject HTML or scripts.
     */
    fun wrapMermaidDocument(diagramSource: String, darkSurface: Boolean, nonce: String): String {
        val bg = if (darkSurface) "#080807" else "#F7F5F0"
        val fg = if (darkSurface) "#F4F1EA" else "#161614"
        val muted = if (darkSurface) "#B4AFA5" else "#5C5852"
        val themeName = if (darkSurface) "dark" else "default"
        val quotedDiagram = quoteJsString(diagramSource.trim())
        val csp = "default-src 'none'; script-src 'self' 'nonce-$nonce'; style-src 'unsafe-inline'; img-src data:;"
        return buildString {
            append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            append("<meta http-equiv=\"Content-Security-Policy\" content=\"$csp\">")
            append(
                "<style>" +
                    "html,body{margin:0;padding:10px;background:$bg;color:$fg;font-family:sans-serif;box-sizing:border-box;}" +
                    "#mermaid_root{display:flex;justify-content:center;align-items:center;min-height:120px;}" +
                    "#mermaid_root svg{max-width:100%;height:auto;}" +
                    "#mermaid_err{color:#EF4444;font-family:monospace;font-size:12px;white-space:pre-wrap;}" +
                    ".hint{color:$muted;font-size:12px;}" +
                    "</style>"
            )
            append("</head><body>")
            append("<div id=\"mermaid_root\"><span class=\"hint\">Rendering diagram…</span></div>")
            append("<div id=\"mermaid_err\"></div>")
            append("<script nonce=\"$nonce\" src=\"https://sandbox.local/vendor/mermaid.min.js\"></script>")
            append("<script nonce=\"$nonce\">")
            append(
                "(async function(){" +
                    "try{" +
                    "if(!window.mermaid){throw new Error('Offline mermaid bundle missing');}" +
                    "mermaid.initialize({startOnLoad:false,securityLevel:'strict',theme:'$themeName'});" +
                    "var src=$quotedDiagram;" +
                    "var out=await mermaid.render('aos_mmd_'+Date.now(),src);" +
                    "document.getElementById('mermaid_root').innerHTML=out.svg;" +
                    "}catch(e){" +
                    "document.getElementById('mermaid_root').textContent='';" +
                    "document.getElementById('mermaid_err').textContent='Diagram error: '+(e&&e.message?e.message:String(e));" +
                    "}" +
                    "})();"
            )
            append("</script></body></html>")
        }
    }
}
