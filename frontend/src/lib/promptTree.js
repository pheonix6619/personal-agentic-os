/**
 * Prompt tree parsing, domain attribution extraction, autonomous task detection,
 * and unified activity-window phase derivation (shared with Vitest tests).
 */

export function extractDomain(rawUrl) {
  if (!rawUrl) return 'source';
  try {
    const host = new URL(rawUrl).hostname || '';
    return host.replace(/^www\./i, '') || 'source';
  } catch {
    return String(rawUrl).replace(/^https?:\/\/(www\.)?/i, '').split('/')[0] || 'source';
  }
}

export function isAutonomousTaskPrompt(text) {
  const clean = (text || '').trim().toLowerCase();
  if (!clean) return false;
  const markers = [
    'search ',
    'research ',
    'compare ',
    'analyze ',
    'analyse ',
    'create pdf',
    'generate pdf',
    'spreadsheet',
    'excel',
    'xlsx',
    'docx',
    'run python',
    'execute ',
    'chart ',
    'graph ',
    'slide ',
    'step by step',
    'multi-step',
    'verify ',
    'scrape ',
    'browse ',
  ];
  if (markers.some((m) => clean.includes(m))) return true;
  const clauseCount = clean
    .split(/[;\n]+|,\s+(?:and|then)\s+/i)
    .filter((s) => s.trim().length > 6).length;
  return clean.length > 260 && clauseCount >= 2;
}

export function parseClientPromptTree(prompt, toolRuns = []) {
  const raw = String(prompt || '').trim();
  if (!raw) {
    return { root_label: '', intent: 'general', execution_mode: 'direct', branches: [] };
  }
  const clauses = raw
    .split(/[;\n]+|,\s+(?:and|then)\s+/i)
    .map((s) => s.trim())
    .filter((s) => s.length >= 4);

  const branches = clauses.slice(0, 6).map((label, idx) => {
    const lower = label.toLowerCase();
    const kind = /(search|browse|web|look up)/.test(lower)
      ? 'search'
      : /(pdf|doc|file|compare|digest)/.test(lower)
        ? 'document'
        : /(python|code|script|chart|graph|build|generate)/.test(lower)
          ? 'compute'
          : 'subtask';
    return { id: `b-${idx + 1}`, kind, label };
  });

  for (const tr of toolRuns || []) {
    branches.push({
      id: `tool-${tr.step_no}`,
      kind: 'tool',
      label: `#${tr.step_no} ${tr.tool_name}`,
    });
  }

  return {
    root_label: raw.slice(0, 180),
    intent: branches[0]?.kind || 'general',
    execution_mode: branches.length > 1 ? 'parallel' : 'direct',
    branches,
  };
}

export function buildActivityItems(msg) {
  const items = [];
  if (msg.thinking || msg.thinking_text) {
    items.push({
      key: 'thinking',
      phase: 'Thinking',
      active: Boolean(msg.thinking && msg.status === 'streaming' && !msg.content_text),
      detail: msg.thinking_text ? `${msg.thinking_text.slice(-140)}` : 'Reasoning step by step…',
    });
  }
  for (const tr of msg.tool_runs || []) {
    const nameLower = (tr.tool_name || '').toLowerCase();
    const phase =
      nameLower.includes('search') || nameLower.includes('web') || nameLower.includes('fetch')
        ? 'Searching'
        : nameLower.includes('pdf') ||
            nameLower.includes('doc') ||
            nameLower.includes('xlsx') ||
            nameLower.includes('viz')
          ? 'Processing information'
          : 'Executing tools';
    items.push({
      key: `tool-${tr.step_no}`,
      phase,
      active: tr.status === 'running' && msg.status === 'streaming',
      detail: `#${tr.step_no} ${tr.tool_name}${tr.duration_ms ? ` (${tr.duration_ms} ms)` : ''}`,
    });
  }
  if (msg.status === 'streaming' && !msg.content_text && items.length === 0) {
    items.push({
      key: 'prepare',
      phase: 'Processing information',
      active: true,
      detail: 'Preparing context & model route…',
    });
  }
  return items;
}
