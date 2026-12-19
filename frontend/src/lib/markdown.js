import { Marked, Renderer } from 'marked';
import DOMPurify from 'dompurify';
import hljs from 'highlight.js/lib/core';
import python from 'highlight.js/lib/languages/python';
import javascript from 'highlight.js/lib/languages/javascript';
import typescript from 'highlight.js/lib/languages/typescript';
import bash from 'highlight.js/lib/languages/bash';
import json from 'highlight.js/lib/languages/json';
import sql from 'highlight.js/lib/languages/sql';
import xml from 'highlight.js/lib/languages/xml';
import css from 'highlight.js/lib/languages/css';
import markdownLang from 'highlight.js/lib/languages/markdown';
import katex from 'katex';

hljs.registerLanguage('python', python);
hljs.registerLanguage('py', python);
hljs.registerLanguage('javascript', javascript);
hljs.registerLanguage('js', javascript);
hljs.registerLanguage('typescript', typescript);
hljs.registerLanguage('ts', typescript);
hljs.registerLanguage('bash', bash);
hljs.registerLanguage('sh', bash);
hljs.registerLanguage('json', json);
hljs.registerLanguage('sql', sql);
hljs.registerLanguage('html', xml);
hljs.registerLanguage('xml', xml);
hljs.registerLanguage('css', css);
hljs.registerLanguage('markdown', markdownLang);

const baseRenderer = new Renderer();

function escapeHtml(raw) {
  return String(raw || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function encodeUtf8Base64(str) {
  const bytes = new TextEncoder().encode(str || '');
  let bin = '';
  for (let i = 0; i < bytes.length; i += 1) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

export function decodeUtf8Base64(b64) {
  try {
    const bin = atob(b64 || '');
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i += 1) bytes[i] = bin.charCodeAt(i);
    return new TextDecoder().decode(bytes);
  } catch {
    return '';
  }
}

function generateCspNonce() {
  if (globalThis.crypto?.getRandomValues) {
    const buf = new Uint8Array(16);
    globalThis.crypto.getRandomValues(buf);
    return Array.from(buf, (b) => b.toString(16).padStart(2, '0')).join('');
  }
  return `${Date.now().toString(16)}${Math.random().toString(16).slice(2, 10)}`;
}

export function buildSandboxedSrcdoc(rawSource, isDark, frameId, parentOrigin = '') {
  const safeId = JSON.stringify(String(frameId || ''));
  const nonce = generateCspNonce();
  const safeTargetOrigin =
    /^https?:\/\/[^/\s'"]+$/i.test(String(parentOrigin || '').trim())
      ? String(parentOrigin).trim()
      : 'null';
  const cspMeta = `<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'nonce-${nonce}'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:;">`;
  const themeStyle = `<style>
    :root {
      color-scheme: ${isDark ? 'dark' : 'light'};
      --bg: ${isDark ? '#0e131b' : '#f9f9f6'};
      --surface: ${isDark ? '#151c27' : '#ffffff'};
      --text: ${isDark ? '#edf1f7' : '#14181f'};
      --muted: ${isDark ? '#93a0b4' : '#5c6573'};
      --border: ${isDark ? '#253042' : '#dcdfd6'};
      --accent: ${isDark ? '#10b981' : '#0d9468'};
      --signal: ${isDark ? '#38bdf8' : '#0284c7'};
    }
    * { box-sizing: border-box; }
    html, body {
      margin: 0;
      padding: 12px;
      background: var(--bg);
      color: var(--text);
      font-family: ui-sans-serif, system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
      font-size: 14px;
      line-height: 1.5;
      overflow-x: auto;
    }
    button, input, select {
      font: inherit;
      color: inherit;
    }
    button {
      cursor: pointer;
      border-radius: 8px;
      border: 1px solid var(--border);
      background: var(--surface);
      padding: 6px 12px;
    }
    button:hover { border-color: var(--accent); }
  </style>`;
  const bridgeScript = `<script nonce="${nonce}">
    (function () {
      var fid = ${safeId};
      var targetOrigin = ${JSON.stringify(safeTargetOrigin)};
      function send(type, payload) {
        try {
          if (targetOrigin !== 'null') {
            window.parent.postMessage(Object.assign({ type: type, frameId: fid }, payload), targetOrigin);
          }
        } catch (e) {}
      }
      ['log', 'info', 'warn', 'error'].forEach(function (lvl) {
        var orig = console[lvl];
        console[lvl] = function () {
          try {
            var msg = Array.prototype.slice.call(arguments).map(function (a) {
              if (typeof a === 'string') return a;
              try { return JSON.stringify(a); } catch (e) { return String(a); }
            }).join(' ');
            send('aos_viz_log', { level: lvl, text: msg.slice(0, 400) });
          } catch (e) {}
          if (orig) return orig.apply(console, arguments);
        };
      });
      window.addEventListener('error', function (ev) {
        send('aos_viz_log', { level: 'error', text: String(ev.message || 'Script error') });
      });
      function reportHeight() {
        var h = Math.max(document.documentElement.scrollHeight || 0, document.body ? document.body.scrollHeight : 0);
        send('aos_viz_height', { height: h });
      }
      var readySent = false;
      function sendReady() {
        reportHeight();
        if (!readySent) {
          readySent = true;
          send('aos_viz_ready', {});
        }
      }
      if (window.ResizeObserver) {
        new ResizeObserver(reportHeight).observe(document.documentElement);
      }
      function ensureReadableContrast() {
        try {
          function lum(rgb) {
            var m = String(rgb || '').match(/rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?/i);
            if (!m) return null;
            if (m[4] !== undefined && parseFloat(m[4]) < 0.25) return null;
            return (0.299 * +m[1] + 0.587 * +m[2] + 0.114 * +m[3]) / 255;
          }
          var bStyle = getComputedStyle(document.body);
          var bgL = lum(bStyle.backgroundColor);
          var fgL = lum(bStyle.color);
          if (bgL !== null && fgL !== null) {
            if (bgL > 0.65 && fgL > 0.65) document.body.style.color = '#1e293b';
            else if (bgL < 0.3 && fgL < 0.3) document.body.style.color = '#edf1f7';
          }
        } catch (e) {}
      }
      document.addEventListener('DOMContentLoaded', ensureReadableContrast);
      window.addEventListener('load', function () {
        ensureReadableContrast();
        requestAnimationFrame(sendReady);
      });
      setTimeout(function () {
        ensureReadableContrast();
        sendReady();
      }, 120);
    })();
  </script>`;

  const trimmed = String(rawSource || '').trim();
  const isTruncatedScript = /<script\b/i.test(trimmed) && !/<\/script>/i.test(trimmed);
  const truncBanner = isTruncatedScript
    ? `<div style="margin-bottom:12px;padding:10px 12px;border-radius:10px;border:1px solid #f59e0b;background:rgba(245,158,11,0.14);color:#fbbf24;font-size:12px;">⚠ This HTML script was cut off before completion — tap <strong>Resend</strong> or increase compactness to regenerate cleanly.</div>`
    : '';
  const patchedSource = isTruncatedScript ? `${trimmed}\n</script>` : trimmed;
  const hasHtmlShell = /<html[\s>]/i.test(patchedSource);
  if (hasHtmlShell) {
    let out = patchedSource;
    if (/<head[\s>]/i.test(out)) {
      out = out.replace(/<head([^>]*)>/i, `<head$1>${cspMeta}${themeStyle}${bridgeScript}`);
    } else {
      out = out.replace(/<html([^>]*)>/i, `<html$1><head>${cspMeta}${themeStyle}${bridgeScript}</head>`);
    }
    if (truncBanner && /<body[\s>]/i.test(out)) {
      out = out.replace(/<body([^>]*)>/i, `<body$1>${truncBanner}`);
    }
    return out;
  }
  return `<!doctype html><html><head>${cspMeta}${themeStyle}${bridgeScript}</head><body>${truncBanner}${patchedSource}</body></html>`;
}

const CALLOUT_LABELS = {
  NOTE: { cls: 'aos-callout-note', label: 'Note' },
  TIP: { cls: 'aos-callout-tip', label: 'Tip' },
  IMPORTANT: { cls: 'aos-callout-important', label: 'Important' },
  WARNING: { cls: 'aos-callout-warning', label: 'Warning' },
  CAUTION: { cls: 'aos-callout-caution', label: 'Caution' },
};

const renderer = {
  code({ text, lang }) {
    const cleanLang = (lang || '').trim().toLowerCase();
    let vizText = text;
    let vizLang = cleanLang;
    let vizTitle = '';

    // Support structured aos-viz JSON envelope safely without executing model JS
    if (cleanLang === 'aos-viz' || cleanLang === 'viz' || cleanLang === 'diagram' || cleanLang === 'json') {
      try {
        const parsed = JSON.parse(String(text || '').trim());
        const fmt = String(parsed?.format || parsed?.type || '').toLowerCase();
        if (parsed && typeof parsed === 'object' && (fmt === 'html' || fmt === 'svg' || fmt === 'mermaid') && typeof parsed.content === 'string' && parsed.content.trim()) {
          vizLang = fmt;
          vizText = parsed.content;
          vizTitle = String(parsed.title || '').trim();
        }
      } catch {
        // Fallback cleanly to ordinary code card on malformed JSON
      }
    }

    const isHtmlViz = vizLang === 'html' || vizLang === 'htm' || vizLang === 'svg';
    let highlighted = '';
    if (lang && hljs.getLanguage(lang)) {
      highlighted = hljs.highlight(vizText, { language: lang }).value;
    } else if (isHtmlViz && hljs.getLanguage('xml')) {
      highlighted = hljs.highlight(vizText, { language: 'xml' }).value;
    } else {
      highlighted = escapeHtml(vizText);
    }
    const labelText = escapeHtml(vizTitle || (lang ? lang.trim() : 'code'));
    if (isHtmlViz) {
      const b64 = encodeUtf8Base64(vizText);
      return `<div class="aos-code-card aos-viz-card my-2.5 overflow-hidden rounded-xl border border-slate-700/60 bg-[#0d1117]" data-html-b64="${b64}" data-viz-mode="preview"><div class="flex flex-wrap items-center justify-between gap-1.5 border-b border-slate-800 px-3 py-1.5"><div class="flex items-center gap-2"><span class="text-[11px] font-mono text-slate-300">${labelText}</span><span class="aos-viz-pill">Live Console</span></div><div class="flex flex-wrap items-center gap-1"><button type="button" class="aos-md-copy is-active" data-html-action="preview">Preview</button><button type="button" class="aos-md-copy" data-html-action="code">Code</button><button type="button" class="aos-md-copy" data-html-action="reload">Restart</button><button type="button" class="aos-md-copy" data-html-action="console">Console</button><button type="button" class="aos-md-copy" data-html-action="fullscreen">Fullscreen</button><button type="button" class="aos-md-copy" data-copy-kind="code">Copy</button></div></div><div class="aos-viz-stage" data-viz-stage="1"></div><div class="aos-viz-console hidden" data-viz-console="1"></div><pre class="!m-0 !rounded-none" data-viz-code="1"><code>${highlighted}</code></pre></div>`;
    }
    return `<div class="aos-code-card my-2.5 overflow-hidden rounded-xl border border-slate-700/60 bg-[#0d1117]"><div class="flex items-center justify-between border-b border-slate-800 px-3 py-1.5"><span class="text-[11px] font-mono text-slate-400">${labelText}</span><button type="button" class="aos-md-copy" data-copy-kind="code">Copy</button></div><pre class="!m-0 !rounded-none"><code>${highlighted}</code></pre></div>`;
  },
  blockquote(token) {
    let inner = baseRenderer.blockquote.call(this, token);
    const calloutMatch = inner.match(/^<blockquote>\s*<p>\s*\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*(?:<br\s*\/?>|\n)?([\s\S]*)/i);
    if (calloutMatch) {
      const kind = calloutMatch[1].toUpperCase();
      const meta = CALLOUT_LABELS[kind] || CALLOUT_LABELS.NOTE;
      const bodyHtml = `<blockquote><p>${calloutMatch[2]}`;
      return `<div class="aos-quote-card aos-callout ${meta.cls} my-2.5 rounded-xl border aos-border overflow-hidden"><div class="flex items-center justify-between border-b aos-border px-3 py-1"><span class="text-[11px] font-mono font-semibold aos-callout-badge">${meta.label}</span><button type="button" class="aos-md-copy" data-copy-kind="quote">Copy</button></div><div class="aos-quote-body px-3 py-2">${bodyHtml}</div></div>`;
    }
    return `<div class="aos-quote-card my-2.5 rounded-xl border aos-border aos-elevated overflow-hidden"><div class="flex items-center justify-between border-b aos-border px-3 py-1"><span class="text-[11px] font-mono text-[var(--aos-muted)]">Quote</span><button type="button" class="aos-md-copy" data-copy-kind="quote">Copy quote</button></div><div class="aos-quote-body px-3 py-2">${inner}</div></div>`;
  },
  table(token) {
    const inner = baseRenderer.table.call(this, token);
    return `<div class="aos-table-card my-2.5 rounded-xl border aos-border overflow-hidden"><div class="flex items-center justify-between border-b aos-border aos-elevated px-3 py-1"><span class="text-[11px] font-mono text-[var(--aos-muted)]">Table</span><button type="button" class="aos-md-copy" data-copy-kind="table">Copy table</button></div><div class="overflow-x-auto px-2 py-1">${inner}</div></div>`;
  },
  heading(token) {
    const headingHtml = baseRenderer.heading.call(this, token);
    if (token.depth > 3) return headingHtml;
    return `<div class="aos-sec-head" data-heading-depth="${token.depth}">${headingHtml}<button type="button" class="aos-md-copy aos-sec-copy" data-copy-kind="section" data-heading-depth="${token.depth}">Copy</button></div>`;
  },
  listitem(token) {
    if (!token.task) {
      return baseRenderer.listitem.call(this, token);
    }
    const checked = Boolean(token.checked);
    const bodyHtml = this.parser.parse(token.tokens).replace(/^<p>([\s\S]*)<\/p>\s*$/i, '$1');
    return `<li class="aos-task-item"><button type="button" class="aos-tick-box${checked ? ' is-checked' : ''}" data-tick-toggle="1" aria-label="${checked ? 'Completed item' : 'Pending item'}">${checked ? '✓' : ''}</button><span class="aos-task-label${checked ? ' is-checked' : ''}">${bodyHtml}</span></li>\n`;
  },
  link(token) {
    const html = baseRenderer.link.call(this, token);
    return html.replace('<a ', '<a target="_blank" rel="noopener noreferrer" ');
  },
};

const marked = new Marked({ gfm: true, breaks: true, renderer });

function renderDisplayMathCard(expr) {
  const clean = expr.trim();
  const katexHtml = katex.renderToString(clean, { displayMode: true, throwOnError: false });
  return `<div class="aos-math-card my-2.5 rounded-xl border aos-border aos-elevated overflow-hidden"><div class="flex items-center justify-between border-b aos-border px-3 py-1"><span class="text-[11px] font-mono text-[var(--aos-muted)]">Math</span><button type="button" class="aos-md-copy" data-copy-kind="math" data-latex="${escapeHtml(clean)}">Copy TeX</button></div><div class="aos-math-body px-3 py-2.5 overflow-x-auto">${katexHtml}</div></div>`;
}

function convertLatexTabularToMarkdown(body, colSpec = '') {
  const cleaned = body
    .replace(/\\(hline|toprule|midrule|bottomrule|cline\{[^}]*\})/g, '')
    .trim();
  const rawRows = cleaned
    .split(/\\\\(?:\s*\[[^\]]*\])?/)
    .map((r) => r.trim())
    .filter(Boolean);
  if (rawRows.length === 0) return body;

  const parseRow = (row) =>
    row
      .split(/(?<!\\)&/)
      .map((cell) =>
        cell
          .trim()
          .replace(/\\textbf\{([^}]*)\}/g, '**$1**')
          .replace(/\\(?:emph|textit)\{([^}]*)\}/g, '*$1*')
          .replace(/\\texttt\{([^}]*)\}/g, '`$1`')
          .replace(/\\text\{([^}]*)\}/g, '$1')
          .replace(/\\&/g, '&')
          .replace(/\\_/g, '_')
          .replace(/\\%/g, '%')
          .replace(/\|/g, '\\|')
      );

  const parsedRows = rawRows.map(parseRow);
  const colCount = Math.max(1, ...parsedRows.map((r) => r.length));
  const alignTokens = [];
  const specChars = colSpec.replace(/[^lcr]/gi, '');
  for (let i = 0; i < colCount; i += 1) {
    const ch = (specChars[i] || 'l').toLowerCase();
    alignTokens.push(ch === 'c' ? ':---:' : ch === 'r' ? '---:' : ':---');
  }
  const pad = (r) => {
    const out = [...r];
    while (out.length < colCount) out.push('');
    return `| ${out.join(' | ')} |`;
  };
  const header = pad(parsedRows[0]);
  const sep = `| ${alignTokens.join(' | ')} |`;
  const data = parsedRows.slice(1).map(pad);
  return `\n\n${[header, sep, ...data].join('\n')}\n\n`;
}

function renderProtectedMarkdown(text) {
  const codeSlots = [];
  const mathSlots = [];

  // 1. Protect ALL fenced code blocks (closed OR truncated at EOF, 3+ backticks or tildes) and inline code spans before math scanning.
  let safe = text.replace(/^ {0,3}(`{3,}|~{3,})[^\n]*(?:\n[\s\S]*?(?:\n {0,3}\1[ \t]*(?=\n|$)|$))/gm, (m) => {
    const idx = codeSlots.length;
    codeSlots.push(m);
    return `\u0000AOSCODE_${idx}\u0000`;
  });
  safe = safe.replace(/```[\s\S]*?(?:```|$)/g, (m) => {
    const idx = codeSlots.length;
    codeSlots.push(m);
    return `\u0000AOSCODE_${idx}\u0000`;
  });
  safe = safe.replace(/`[^`\n]+`/g, (m) => {
    const idx = codeSlots.length;
    codeSlots.push(m);
    return `\u0000AOSCODE_${idx}\u0000`;
  });

  // 1a. Strip TTS prosody cues (`[pause 400ms]`, `[slow]...[/slow]`, `[stress]...[/stress]`) from visual chat text.
  safe = safe
    .replace(/\[pause(?:\s+\d+(?:\.\d+)?(?:ms|s)?)?\s*]/gi, ' ')
    .replace(/\[(slow|fast|low|high|stress)\]([\s\S]*?)\[\/\1\]/gi, '$2');

  // 1b. Convert any LaTeX \begin{tabular}...\end{tabular} into clean GFM tables.
  safe = safe.replace(
    /(?:\$\$|\\\[)?\s*\\begin\{tabular\}\{([^}]*)\}([\s\S]*?)\\end\{tabular\}\s*(?:\$\$|\\\])?/g,
    (_, spec, body) => convertLatexTabularToMarkdown(body, spec)
  );

  // 2. Render display math: $$...$$ and \[...\]
  safe = safe.replace(/\$\$([\s\S]+?)\$\$|\\\[([\s\S]+?)\\\]/g, (raw, d1, d2) => {
    const expr = d1 ?? d2;
    try {
      const idx = mathSlots.length;
      mathSlots.push({ block: true, html: renderDisplayMathCard(expr) });
      return `\n\nAOSMATHBLOCK_${idx}_TOKEN\n\n`;
    } catch {
      return raw;
    }
  });

  // 3. Render inline math: \(...\) and $...$ (never treat JS ${...} as LaTeX)
  safe = safe.replace(/\\\(([\s\S]+?)\\\)|(?<!\$)\$(?!\{)([^$\n]+?)(?<!\\)\$(?!\$)/g, (raw, i1, i2) => {
    const expr = i1 ?? i2;
    try {
      const idx = mathSlots.length;
      mathSlots.push({
        block: false,
        html: katex.renderToString(expr.trim(), { displayMode: false, throwOnError: false }),
      });
      return `AOSMATHINLINE_${idx}_TOKEN`;
    } catch {
      return raw;
    }
  });

  // 4. Restore code placeholders and run GFM markdown parser.
  safe = safe.replace(/\u0000AOSCODE_(\d+)\u0000/g, (_, idx) => codeSlots[Number(idx)] ?? '');
  let parsed = marked.parse(safe);

  // 5. Restore rendered KaTeX blocks (unwrapping <p> around block math cards).
  parsed = parsed.replace(/<p>\s*AOSMATHBLOCK_(\d+)_TOKEN\s*<\/p>|AOSMATHBLOCK_(\d+)_TOKEN/g, (_, a, b) => {
    const idx = Number(a ?? b);
    return mathSlots[idx]?.html ?? '';
  });
  parsed = parsed.replace(/AOSMATHINLINE_(\d+)_TOKEN/g, (_, idx) => mathSlots[Number(idx)]?.html ?? '');
  return parsed;
}

export function renderSafeMarkdown(text) {
  if (!text) return '';
  const rawHtml = renderProtectedMarkdown(text);
  return DOMPurify.sanitize(rawHtml, {
    USE_PROFILES: { html: true, mathMl: true, svg: false },
    ADD_ATTR: [
      'data-copy-kind',
      'data-heading-depth',
      'data-latex',
      'data-tick-toggle',
      'data-html-b64',
      'data-html-action',
      'data-viz-mode',
      'data-viz-stage',
      'data-viz-console',
      'data-viz-code',
      'aria-hidden',
      'encoding',
      'xmlns',
      'display',
      'notation',
      'scriptlevel',
      'displaystyle',
      'target',
      'rel',
    ],
  });
}
