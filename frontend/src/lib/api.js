let csrfToken = '';

export function setCsrfToken(token) {
  csrfToken = token || '';
}

export async function apiFetch(path, options = {}) {
  const headers = new Headers(options.headers || {});
  const method = (options.method || 'GET').toUpperCase();
  if (['POST', 'PUT', 'PATCH', 'DELETE'].includes(method) && csrfToken) {
    headers.set('X-CSRF-Token', csrfToken);
  }
  if (options.json !== undefined) {
    headers.set('Content-Type', 'application/json');
  }

  const resp = await fetch(path, {
    ...options,
    method,
    headers,
    credentials: 'same-origin',
    body: options.json !== undefined ? JSON.stringify(options.json) : options.body,
  });

  if (!resp.ok) {
    let detail = `HTTP ${resp.status}`;
    try {
      const errData = await resp.json();
      detail = errData.detail || errData.error?.message || detail;
    } catch {
      // ignore non-JSON error body
    }
    const err = new Error(detail);
    err.status = resp.status;
    throw err;
  }

  const ct = resp.headers.get('content-type') || '';
  if (ct.includes('application/json')) {
    return resp.json();
  }
  return resp;
}

export async function streamSsePost(path, payload, { signal, onEvent }) {
  const headers = new Headers({
    'Content-Type': 'application/json',
    Accept: 'text/event-stream',
  });
  if (csrfToken) {
    headers.set('X-CSRF-Token', csrfToken);
  }

  const resp = await fetch(path, {
    method: 'POST',
    headers,
    credentials: 'same-origin',
    body: JSON.stringify(payload),
    signal,
  });

  if (!resp.ok || !resp.body) {
    let detail = `HTTP ${resp.status}`;
    try {
      const errData = await resp.json();
      detail = errData.detail || detail;
    } catch {
      // ignore
    }
    throw new Error(detail);
  }

  const reader = resp.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let currentEvent = 'message';
  let dataLines = [];

  const dispatchFrame = () => {
    if (dataLines.length === 0) {
      currentEvent = 'message';
      return;
    }
    const rawData = dataLines.join('\n');
    dataLines = [];
    const evName = currentEvent;
    currentEvent = 'message';
    try {
      onEvent(evName, JSON.parse(rawData));
    } catch {
      onEvent(evName, { raw: rawData });
    }
  };

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;

    buffer += decoder.decode(value, { stream: true });
    const lines = buffer.split(/\r?\n/);
    buffer = lines.pop() ?? '';

    for (const line of lines) {
      if (line === '') {
        dispatchFrame();
      } else if (line.startsWith(':')) {
        // Keepalive comment (: ping)
      } else if (line.startsWith('event:')) {
        currentEvent = line.slice(6).trim();
      } else if (line.startsWith('data:')) {
        dataLines.push(line.slice(5).trimStart());
      }
    }
  }
  dispatchFrame();
}

export function streamConversationMessage(convId, payload, handlers) {
  return streamSsePost(`/api/conversations/${convId}/messages/stream`, payload, handlers);
}
