import { describe, expect, it } from 'vitest';
import {
  buildActivityItems,
  extractDomain,
  isAutonomousTaskPrompt,
  parseClientPromptTree,
} from '../promptTree.js';
import { buildSandboxedSrcdoc, renderSafeMarkdown } from '../markdown.js';
import { isWebSttSupported, isWebTtsSupported, speakText } from '../voice.js';

describe('promptTree helpers', () => {
  it('extracts clean hostnames from URLs and handles invalid inputs', () => {
    expect(extractDomain('https://www.arxiv.org/abs/2501.00001')).toBe('arxiv.org');
    expect(extractDomain('http://docs.python.org/3/library/json.html')).toBe('docs.python.org');
    expect(extractDomain('not a url')).toBe('not a url');
    expect(extractDomain('')).toBe('source');
  });

  it('detects autonomous multi-step prompts while keeping plain Q&A direct', () => {
    expect(isAutonomousTaskPrompt('What is a binary tree?')).toBe(false);
    expect(isAutonomousTaskPrompt('Create PDF report comparing latency and memory usage')).toBe(true);
    expect(isAutonomousTaskPrompt('Research quantum LDPC codes and compare decoders')).toBe(true);
  });

  it('parses prompt branches and computes bounded activity phase states', () => {
    const tree = parseClientPromptTree(
      'Search recent benchmarks; compare Rust vs Go; generate PDF report',
      [{ step_no: 1, tool_name: 'web_search', status: 'completed' }]
    );
    expect(tree.execution_mode).toBe('parallel');
    expect(tree.branches.some((b) => b.kind === 'search')).toBe(true);
    expect(tree.branches.some((b) => b.kind === 'tool' && b.label.includes('web_search'))).toBe(true);

    const streamingItems = buildActivityItems({
      status: 'streaming',
      thinking: true,
      thinking_text: 'Checking steps',
      tool_runs: [
        { step_no: 1, tool_name: 'web_search', status: 'running' },
        { step_no: 2, tool_name: 'generate_pdf', status: 'completed', duration_ms: 45 },
      ],
    });
    expect(streamingItems.map((i) => i.phase)).toEqual([
      'Thinking',
      'Searching',
      'Processing information',
    ]);
  });
});

describe('markdown and sandbox security', () => {
  it('sanitizes XSS payloads while preserving safe markdown formatting and KaTeX', () => {
    const dirty = '# Hello\n\n<img src="x" onerror="alert(1)"><script>alert(2)</script>\n\nInline $x^2 + y^2 = z^2$.';
    const html = renderSafeMarkdown(dirty);
    expect(html).not.toContain('<script');
    expect(html).not.toContain('onerror');
    expect(html).toContain('<h1>Hello</h1>');
    expect(html).toContain('katex');

    const ttsClean = renderSafeMarkdown('Hold on [pause 350ms] [slow]stay focused[/slow] on `[pause]`');
    expect(ttsClean).toContain('stay focused');
    expect(ttsClean).not.toContain('[pause 350ms]');
    expect(ttsClean).not.toContain('[slow]');
    expect(ttsClean).toContain('<code>[pause]</code>');
  });

  it('enforces nonce-gated strict CSP on sandboxed HTML iframes without unsafe-inline scripts', () => {
    const doc = buildSandboxedSrcdoc(
      '<div>Demo</div><script>console.log("hi")',
      true,
      'frame-1',
      'https://app.example.com'
    );
    expect(doc).toContain("default-src 'none'");
    expect(doc).toContain("script-src 'nonce-");
    expect(doc).not.toContain("script-src 'unsafe-inline'");
    expect(doc).toContain('https://app.example.com');
    expect(doc).toContain('</script>');
    expect(doc).toContain('cut off before completion');
  });
});

describe('web voice capability guards', () => {
  it('safely detects unsupported Web Speech APIs in jsdom and reports clean fallback', () => {
    expect(isWebSttSupported()).toBe(false);
    expect(isWebTtsSupported()).toBe(false);
    let errMsg = '';
    const started = speakText('Hello from Agentic OS', { onError: (m) => (errMsg = m) });
    expect(started).toBe(false);
    expect(errMsg).toContain('not supported');
  });
});
