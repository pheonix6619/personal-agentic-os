<script>
  import { onMount, tick } from 'svelte';
  import { apiFetch, setCsrfToken, streamConversationMessage, streamSsePost } from './lib/api.js';
  import { compressImageForUpload } from './lib/imagePrep.js';
  import { buildSandboxedSrcdoc, decodeUtf8Base64, renderSafeMarkdown } from './lib/markdown.js';
  import { buildActivityItems, extractDomain, isAutonomousTaskPrompt } from './lib/promptTree.js';
  import ActivityWindow from './lib/components/ActivityWindow.svelte';
  import ComposerDock from './lib/components/ComposerDock.svelte';
  import ExtensionsModal from './lib/components/ExtensionsModal.svelte';
  import PersonasModal from './lib/components/PersonasModal.svelte';
  import PromptTreeModal from './lib/components/PromptTreeModal.svelte';
  import SourcesModal from './lib/components/SourcesModal.svelte';
  import { createSpeechRecognizer, isWebSttSupported, isWebTtsSupported, speakText, stopSpeaking } from './lib/voice.js';

  // Theme state (Adaptive Dark/Light Slate default)
  let darkMode = $state(true);

  // Auth & credentials state
  let authChecked = $state(false);
  let initialized = $state(true);
  let allowRegistration = $state(true);
  let authTab = $state('login'); // 'login' | 'register' | 'reset'
  let user = $state(null);
  let username = $state('');
  let password = $state('');
  let confirmPassword = $state('');
  let showPassword = $state(false);
  let recoveryInput = $state('');
  let freshRecoveryCode = $state('');
  let authError = $state('');
  let authBusy = $state(false);

  // Account & credential management modal
  let accountModalOpen = $state(false);
  let currentPassword = $state('');
  let newUsername = $state('');
  let newPassword = $state('');
  let accountStatus = $state('');
  let accountErr = $state('');
  let expandedMemoryGroups = $state({});

  // App state
  let drawerOpen = $state(false);
  let conversations = $state([]);
  let searchQuery = $state('');
  let activeConv = $state(null);
  let messages = $state([]);
  let models = $state([]);
  let nimQuota = $state(null);
  let rateLimitCountdownSec = $state(0);
  let rateLimitMessage = $state('');
  let rateLimitTimer = null;
  let selectedModel = $state('auto');
  let modelsModalOpen = $state(false);
  let probingModel = $state(false);
  let probeStatus = $state('');

  // Structured persistent memory state
  let memoryModalOpen = $state(false);
  let memories = $state([]);
  let memorySearch = $state('');
  let newMemCategory = $state('profile');
  let newMemKey = $state('');
  let newMemValue = $state('');
  let newMemPinned = $state(true);

  // Agent controls, personas, activity & branch/modal states (v1.9.0 modular parity)
  let thinkingEnabled = $state(true);
  let toolsEnabled = $state(true);
  let attachMenuOpen = $state(false);
  let sourcesModalItems = $state(null);
  let promptTreeModal = $state(null);
  let personasModalOpen = $state(false);
  let personas = $state([]);
  let evolutionLog = $state([]);
  let activePersonaId = $state('jarvis');
  let personasBusy = $state(false);
  let editingMessageId = $state('');
  let editingDraftText = $state('');
  let pendingApproval = $state(null);
  let artifacts = $state([]);
  let artifactsModalOpen = $state(false);
  let expandedToolGroups = $state({});
  let expandedThinkGroups = $state({});
  let expandedRefGroups = $state({});
  let copiedMessageId = $state('');
  let selectionDraft = $state({ msgId: '', text: '' });

  // Plugins & MCP Ecosystem state (v2.0.0)
  let extensionsModalOpen = $state(false);
  let extensionsBusy = $state(false);
  let extensionsStatus = $state('');
  let extensionsError = $state('');
  let extDefaultMode = $state('agent');
  let extQuizEnabled = $state(true);
  let extCanUseStdioMcp = $state(false);
  let extPlugins = $state([]);
  let extMcpServers = $state([]);
  let discoveredToolsByServer = $state({});

  // Web Speech API (STT + TTS) state (v2.0.0)
  let voiceSupported = $state(false);
  let ttsSupported = $state(false);
  let voiceRecording = $state(false);
  let voiceInterimText = $state('');
  let voiceError = $state('');
  let voiceLang = $state('en-IN');
  let autoSpeak = $state(false);
  let speakingMsgId = $state('');
  let speechRecognizer = null;
  let convSearchTimer = null;
  let memSearchTimer = null;
  let pendingTokenText = '';
  let pendingTokenMsgId = '';
  let tokenFlushTimer = null;

  function toggleThinking() {
    thinkingEnabled = !thinkingEnabled;
    localStorage.setItem('aos_thinking_enabled', String(thinkingEnabled));
  }

  function toggleTools() {
    toolsEnabled = !toolsEnabled;
    localStorage.setItem('aos_tools_enabled', String(toolsEnabled));
  }

  function selectPersona(pid) {
    if (!pid) return;
    activePersonaId = pid;
    localStorage.setItem('aos_active_persona_id', pid);
  }

  // Composer & upload state
  let promptText = $state('');
  let pendingImages = $state([]); // [{ id, url, filename, nimBytes, previewUrl }]
  let uploadingImage = $state(false);
  let streaming = $state(false);
  let streamError = $state('');
  let errorPopup = $state(null); // { title, message, retryMsgIdx }
  let fullscreenViz = $state(null); // { rawHtml, frameId, showCode, showConsole, logs, reloadNonce, loading }
  let abortController = null;
  let chatScrollEl = $state(null);
  let chatEndEl = $state(null);
  let autoScrollRaf = 0;
  let autoScrollActive = false;
  let vizSeq = 0;
  const vizCardMap = new Map();

  function showErrorPopup(title, message, retryMsgIdx = null) {
    streamError = message || 'An unexpected error occurred.';
    errorPopup = { title: title || 'Error', message: streamError, retryMsgIdx };
  }

  function dismissErrorPopup() {
    errorPopup = null;
    streamError = '';
  }

  let galleryInputEl = $state(null);
  let cameraInputEl = $state(null);
  let composerEl = $state(null);

  function autoResizeComposer() {
    if (!composerEl) return;
    composerEl.style.height = 'auto';
    composerEl.style.height = `${Math.min(144, Math.max(42, composerEl.scrollHeight))}px`;
  }

  function applyTheme(isDark) {
    darkMode = isDark;
    document.documentElement.classList.toggle('dark', isDark);
    localStorage.setItem('aos_theme', isDark ? 'dark' : 'light');
  }

  onMount(() => {
    const savedTheme = localStorage.getItem('aos_theme');
    if (savedTheme) {
      applyTheme(savedTheme === 'dark');
    } else {
      applyTheme(window.matchMedia('(prefers-color-scheme: dark)').matches);
    }
    const savedThinking = localStorage.getItem('aos_thinking_enabled');
    if (savedThinking !== null) thinkingEnabled = savedThinking !== 'false';
    const savedTools = localStorage.getItem('aos_tools_enabled');
    if (savedTools !== null) toolsEnabled = savedTools !== 'false';
    const savedPersona = localStorage.getItem('aos_active_persona_id');
    if (savedPersona) activePersonaId = savedPersona;
    voiceSupported = isWebSttSupported();
    ttsSupported = isWebTtsSupported();
    autoSpeak = localStorage.getItem('aos_auto_speak') === 'true';
    voiceLang = localStorage.getItem('aos_voice_lang') || 'en-IN';

    const onMessage = (e) => {
      if (e.origin !== 'null') return;
      const d = e.data;
      if (!d || typeof d !== 'object' || !d.frameId) return;

      if (fullscreenViz && d.frameId === fullscreenViz.frameId) {
        if (d.type === 'aos_viz_ready') {
          fullscreenViz = { ...fullscreenViz, loading: false };
          return;
        }
        if (d.type === 'aos_viz_log') {
          fullscreenViz = {
            ...fullscreenViz,
            logs: [...fullscreenViz.logs.slice(-49), { level: d.level || 'log', text: String(d.text || '') }],
          };
          return;
        }
      }

      const card = vizCardMap.get(d.frameId);
      if (!card || !card.isConnected) return;

      if (d.type === 'aos_viz_ready') {
        dismissStageLoader(card.querySelector('[data-viz-stage]'));
      } else if (d.type === 'aos_viz_height') {
        const iframe = card.querySelector('[data-viz-stage] iframe');
        if (iframe) {
          const h = Math.max(200, Math.min(520, Number(d.height || 300) + 16));
          iframe.style.height = `${h}px`;
        }
        dismissStageLoader(card.querySelector('[data-viz-stage]'));
      } else if (d.type === 'aos_viz_log') {
        const con = card.querySelector('[data-viz-console]');
        const btn = card.querySelector('button[data-html-action="console"]');
        if (con) {
          const line = document.createElement('div');
          line.className = d.level === 'error' ? 'aos-viz-log-err' : d.level === 'warn' ? 'aos-viz-log-warn' : '';
          line.textContent = `[${d.level || 'log'}] ${String(d.text || '')}`;
          con.appendChild(line);
          con.scrollTop = con.scrollHeight;
          const cnt = con.children.length;
          if (btn) btn.textContent = `Console (${cnt})`;
          if (d.level === 'error') con.classList.remove('hidden');
        }
      }
    };

    const onKey = (e) => {
      if (e.key === 'Escape') {
        if (fullscreenViz) fullscreenViz = null;
        else if (extensionsModalOpen) extensionsModalOpen = false;
        else if (personasModalOpen) personasModalOpen = false;
        else if (sourcesModalItems) sourcesModalItems = null;
        else if (promptTreeModal) promptTreeModal = null;
        else if (attachMenuOpen) attachMenuOpen = false;
        else if (editingMessageId) cancelEditingMessage();
        else if (modelsModalOpen) modelsModalOpen = false;
      }
    };

    window.addEventListener('message', onMessage);
    window.addEventListener('keydown', onKey);
    checkAuthAndLoad();

    return () => {
      window.removeEventListener('message', onMessage);
      window.removeEventListener('keydown', onKey);
    };
  });

  async function checkAuthAndLoad() {
    authChecked = false;
    try {
      const status = await apiFetch('/api/auth/status');
      initialized = status.initialized;
      allowRegistration = status.allow_registration !== false;
      if (!initialized) authTab = 'register';
      if (initialized) {
        try {
          const me = await apiFetch('/api/auth/me');
          user = me.user;
          setCsrfToken(me.csrf_token);
          await loadInitialData();
        } catch {
          user = null;
        }
      }
    } catch (e) {
      authError = e.message;
    } finally {
      authChecked = true;
    }
  }

  function switchAuthMode(mode) {
    authTab = mode;
    authError = '';
    confirmPassword = '';
    showPassword = false;
  }

  async function switchAccount(mode = 'login') {
    accountModalOpen = false;
    await logout();
    switchAuthMode(mode);
  }

  async function submitAuth(e) {
    e.preventDefault();
    authError = '';
    const isCreatingOrReset = !initialized || authTab === 'register' || authTab === 'reset';
    if (isCreatingOrReset && password !== confirmPassword) {
      authError = 'Passwords do not match. Please re-enter them carefully.';
      return;
    }
    authBusy = true;
    try {
      let endpoint = '/api/auth/login';
      let body = { username: username.trim(), password };
      if (!initialized) {
        endpoint = '/api/auth/bootstrap';
      } else if (authTab === 'register') {
        endpoint = '/api/auth/register';
      } else if (authTab === 'reset') {
        endpoint = '/api/auth/reset-password';
        body = {
          username: username.trim(),
          recovery_code: recoveryInput.trim(),
          new_password: password,
        };
      }

      const data = await apiFetch(endpoint, { method: 'POST', json: body });
      user = data.user;
      setCsrfToken(data.csrf_token);
      if (data.recovery_code) {
        freshRecoveryCode = data.recovery_code;
      }
      password = '';
      confirmPassword = '';
      showPassword = false;
      recoveryInput = '';
      initialized = true;
      await loadInitialData();
    } catch (err) {
      authError = err.message || 'Authentication failed';
    } finally {
      authBusy = false;
    }
  }

  async function submitChangeCredentials(e) {
    e.preventDefault();
    accountErr = '';
    accountStatus = '';
    try {
      const payload = { current_password: currentPassword };
      if (newUsername.trim()) payload.new_username = newUsername.trim();
      if (newPassword) payload.new_password = newPassword;
      const res = await apiFetch('/api/auth/change-password', { method: 'POST', json: payload });
      user = { ...user, ...res.user };
      currentPassword = '';
      newPassword = '';
      newUsername = '';
      accountStatus = 'Credentials updated cleanly.';
    } catch (err) {
      accountErr = err.message || 'Failed to update credentials';
    }
  }

  async function rotateRecoveryCode() {
    accountErr = '';
    accountStatus = '';
    try {
      const res = await apiFetch('/api/auth/recovery-code/regenerate', { method: 'POST' });
      freshRecoveryCode = res.recovery_code;
      user = { ...user, has_recovery_code: true };
      accountStatus = 'New recovery code generated — save it now.';
    } catch (err) {
      accountErr = err.message || 'Failed to rotate recovery code';
    }
  }

  function startStarterPrompt(text, useTools = true) {
    if (useTools && !toolsEnabled) {
      toolsEnabled = true;
      localStorage.setItem('aos_tools_enabled', 'true');
    }
    promptText = text;
    if (!useTools && text === '') {
      attachMenuOpen = true;
      return;
    }
    sendMessage();
  }

  async function logout() {
    try {
      await apiFetch('/api/auth/logout', { method: 'POST' });
    } catch {
      // ignore
    }
    user = null;
    setCsrfToken('');
    conversations = [];
    activeConv = null;
    messages = [];
  }

  async function loadPersonas() {
    try {
      const res = await apiFetch('/api/personas');
      personas = res.personas || [];
      evolutionLog = res.evolution_log || [];
      if (personas.length > 0 && !personas.some((p) => p.id === activePersonaId)) {
        selectPersona(personas[0].id);
      }
    } catch {
      // keep existing personas list
    }
  }

  async function resolvePersonaEvolution(personaId, logId, approve) {
    personasBusy = true;
    try {
      await apiFetch(`/api/personas/${personaId}/evolve/resolve`, {
        method: 'POST',
        json: { log_id: logId, approve },
      });
      await loadPersonas();
    } catch (err) {
      showErrorPopup('Evolution Error', err.message || 'Could not update persona evolution.');
    } finally {
      personasBusy = false;
    }
  }

  async function rollbackPersonaDrift(personaId) {
    personasBusy = true;
    try {
      await apiFetch(`/api/personas/${personaId}/rollback`, { method: 'POST', json: {} });
      await loadPersonas();
    } catch (err) {
      showErrorPopup('Rollback Note', err.message || 'No applied evolution drift to revert.');
    } finally {
      personasBusy = false;
    }
  }

  async function loadInitialData() {
    await Promise.all([loadModels(), loadConversations(), loadMemories(), loadArtifacts(), loadPersonas(), loadExtensions()]);
  }

  async function loadExtensions() {
    try {
      const res = await apiFetch('/api/extensions');
      extDefaultMode = res.default_mode || 'agent';
      extQuizEnabled = res.quiz_enabled !== false;
      extCanUseStdioMcp = Boolean(res.can_use_stdio_mcp);
      extPlugins = res.plugins || [];
      extMcpServers = res.mcp_servers || [];
    } catch {
      // keep existing
    }
  }

  async function saveExtensionsConfig() {
    extensionsBusy = true;
    extensionsError = '';
    extensionsStatus = '';
    try {
      const res = await apiFetch('/api/extensions', {
        method: 'PUT',
        json: {
          default_mode: extDefaultMode,
          quiz_enabled: extQuizEnabled,
          mcp_servers: extMcpServers.map((m) => ({
            id: m.id,
            name: m.name,
            url: m.url,
            transport: m.transport || 'http',
            enabled: m.enabled !== false,
            read_only: Boolean(m.read_only),
            auth_header_name: m.auth_header_name || 'Authorization',
            auth_token: m.auth_token || '',
          })),
          plugins: extPlugins.map((p) => ({
            id: p.id,
            name: p.name,
            enabled: p.enabled !== false,
            config: p.config || {},
          })),
        },
      });
      extPlugins = res.plugins || extPlugins;
      extMcpServers = res.mcp_servers || extMcpServers;
      extensionsStatus = 'Plugins & MCP settings saved.';
    } catch (err) {
      extensionsError = err.message || 'Failed to save extensions.';
    } finally {
      extensionsBusy = false;
    }
  }

  async function installDeclarativePlugin(payload) {
    extensionsBusy = true;
    extensionsError = '';
    extensionsStatus = '';
    try {
      const res = await apiFetch('/api/extensions/plugins/install', { method: 'POST', json: payload });
      extPlugins = res.plugins || extPlugins;
      extMcpServers = res.mcp_servers || extMcpServers;
      extensionsStatus = `Installed plugin '${payload.name}'.`;
    } catch (err) {
      extensionsError = err.message || 'Plugin install failed.';
    } finally {
      extensionsBusy = false;
    }
  }

  async function uninstallCustomPlugin(pluginId) {
    extensionsBusy = true;
    extensionsError = '';
    try {
      await apiFetch(`/api/extensions/plugins/${encodeURIComponent(pluginId)}`, { method: 'DELETE' });
      await loadExtensions();
      extensionsStatus = `Removed plugin '${pluginId}'.`;
    } catch (err) {
      extensionsError = err.message || 'Failed to uninstall plugin.';
    } finally {
      extensionsBusy = false;
    }
  }

  async function discoverMcpServer(serverId) {
    extensionsError = '';
    try {
      await saveExtensionsConfig();
      const res = await apiFetch(`/api/extensions/mcp/${encodeURIComponent(serverId)}/discover`, { method: 'POST' });
      discoveredToolsByServer = { ...discoveredToolsByServer, [serverId]: res };
    } catch (err) {
      extensionsError = err.message || 'MCP discovery failed.';
    }
  }

  function debouncedLoadConversations() {
    clearTimeout(convSearchTimer);
    convSearchTimer = setTimeout(() => loadConversations(), 220);
  }

  function debouncedLoadMemories() {
    clearTimeout(memSearchTimer);
    memSearchTimer = setTimeout(() => loadMemories(), 220);
  }

  function pruneDisconnectedVizCards() {
    for (const [fid, card] of vizCardMap.entries()) {
      if (!card || !card.isConnected) vizCardMap.delete(fid);
    }
  }

  function toggleAutoSpeak() {
    autoSpeak = !autoSpeak;
    localStorage.setItem('aos_auto_speak', String(autoSpeak));
    if (!autoSpeak) {
      stopSpeaking();
      speakingMsgId = '';
    }
  }

  function toggleVoiceRecording() {
    if (voiceRecording) {
      speechRecognizer?.stop();
      voiceRecording = false;
      voiceInterimText = '';
      return;
    }
    stopSpeaking();
    speakingMsgId = '';
    voiceError = '';
    const rec = createSpeechRecognizer({
      lang: voiceLang,
      onInterim: (txt) => {
        voiceInterimText = txt;
      },
      onFinal: (txt) => {
        if (!txt) return;
        promptText = promptText.trim() ? `${promptText.trim()} ${txt}` : txt;
        tick().then(autoResizeComposer);
      },
      onError: (errCode) => {
        voiceError = errCode === 'not-allowed' ? 'Microphone permission denied.' : `Speech recognition error (${errCode}).`;
        voiceRecording = false;
        voiceInterimText = '';
      },
      onEnd: () => {
        voiceRecording = false;
        voiceInterimText = '';
      },
    });
    if (!rec) {
      voiceError = 'Browser speech recognition is unavailable on this device.';
      return;
    }
    speechRecognizer = rec;
    try {
      rec.start();
      voiceRecording = true;
    } catch (err) {
      voiceError = err?.message || 'Could not start microphone.';
      voiceRecording = false;
    }
  }

  function cancelVoiceRecording() {
    speechRecognizer?.abort?.();
    speechRecognizer?.stop?.();
    voiceRecording = false;
    voiceInterimText = '';
  }

  function toggleSpeakMessage(msg) {
    if (speakingMsgId === msg.id) {
      stopSpeaking();
      speakingMsgId = '';
      return;
    }
    speakText(msg.content_text || '', {
      lang: voiceLang,
      onStart: () => (speakingMsgId = msg.id),
      onEnd: () => {
        if (speakingMsgId === msg.id) speakingMsgId = '';
      },
      onError: (err) => {
        speakingMsgId = '';
        showErrorPopup('Speech Error', err);
      },
    });
  }

  async function loadArtifacts() {
    try {
      const res = await apiFetch('/api/artifacts');
      artifacts = res.artifacts || [];
    } catch {
      // keep existing
    }
  }

  async function loadMemories() {
    try {
      const q = memorySearch.trim();
      const path = q ? `/api/memory?q=${encodeURIComponent(q)}` : '/api/memory';
      const res = await apiFetch(path);
      memories = res.memories || [];
    } catch {
      // keep existing
    }
  }

  async function saveMemoryItem(e) {
    e.preventDefault();
    if (!newMemKey.trim() || !newMemValue.trim()) return;
    await apiFetch('/api/memory', {
      method: 'POST',
      json: {
        category: newMemCategory,
        key: newMemKey.trim(),
        value_text: newMemValue.trim(),
        pinned: newMemPinned,
      },
    });
    newMemKey = '';
    newMemValue = '';
    await loadMemories();
  }

  async function togglePinMemory(item) {
    await apiFetch(`/api/memory/${item.id}`, {
      method: 'PATCH',
      json: { pinned: !item.pinned },
    });
    await loadMemories();
  }

  async function removeMemoryItem(id) {
    await apiFetch(`/api/memory/${id}`, { method: 'DELETE' });
    await loadMemories();
  }

  function startRateLimitCooldown(seconds, message) {
    const cleanSec = Math.max(1, Math.min(120, Math.ceil(Number(seconds) || 2)));
    if (rateLimitTimer) {
      clearInterval(rateLimitTimer);
      rateLimitTimer = null;
    }
    rateLimitCountdownSec = cleanSec;
    rateLimitMessage = message || `Cooling down to stay under NVIDIA NIM limits.`;
    rateLimitTimer = setInterval(() => {
      if (rateLimitCountdownSec <= 1) {
        rateLimitCountdownSec = 0;
        rateLimitMessage = '';
        clearInterval(rateLimitTimer);
        rateLimitTimer = null;
      } else {
        rateLimitCountdownSec -= 1;
      }
    }, 1000);
  }

  async function loadModels() {
    try {
      const res = await apiFetch('/api/models/health');
      models = res.models || [];
      nimQuota = res.quota || null;
    } catch {
      // keep existing
    }
  }

  async function runSingleProbe() {
    probingModel = true;
    probeStatus = '';
    try {
      const res = await apiFetch('/api/models/probe', { method: 'POST' });
      const p = res?.probe;
      if (p?.model_id) {
        const shortName = p.model_id.split('/').pop();
        probeStatus = p.latency_ms ? `Pinged ${shortName}: ${p.latency_ms} ms` : `Pinged ${shortName}: ${p.status}`;
      } else if (p?.skipped) {
        probeStatus = `Skipped (${p.skipped})`;
      }
      await loadModels();
    } catch (err) {
      showErrorPopup('Model Probe Failed', err.message);
    } finally {
      probingModel = false;
    }
  }

  async function loadConversations() {
    const q = searchQuery.trim();
    const path = q ? `/api/conversations?q=${encodeURIComponent(q)}` : '/api/conversations';
    const res = await apiFetch(path);
    conversations = res.conversations || [];
    if (!activeConv && conversations.length > 0) {
      await openConversation(conversations[0].id);
    }
  }

  async function createNewConversation() {
    const res = await apiFetch('/api/conversations', {
      method: 'POST',
      json: { title: 'New Conversation', selected_model: selectedModel },
    });
    activeConv = res.conversation;
    messages = [];
    streamError = '';
    drawerOpen = false;
    pruneDisconnectedVizCards();
    await loadConversations();
  }

  async function openConversation(id) {
    const res = await apiFetch(`/api/conversations/${id}`);
    activeConv = res.conversation;
    selectedModel = res.conversation.selected_model || 'auto';
    messages = res.messages || [];
    streamError = '';
    drawerOpen = false;
    pruneDisconnectedVizCards();
    await tick();
    scrollToBottomImmediate();
  }

  async function removeConversation(id, e) {
    e.stopPropagation();
    await apiFetch(`/api/conversations/${id}`, { method: 'DELETE' });
    if (activeConv?.id === id) {
      activeConv = null;
      messages = [];
    }
    await loadConversations();
  }

  async function onModelSelectChange(newVal, resetPin = false) {
    selectedModel = newVal;
    modelsModalOpen = false;
    if (activeConv) {
      const res = await apiFetch(`/api/conversations/${activeConv.id}`, {
        method: 'PATCH',
        json: { selected_model: newVal, reset_pin: resetPin },
      });
      activeConv = res.conversation;
    }
  }

  async function copyTextSafely(text) {
    if (!text) return false;
    try {
      if (navigator.clipboard && window.isSecureContext) {
        await navigator.clipboard.writeText(text);
        return true;
      }
    } catch {
      // fall through to textarea copy fallback
    }
    try {
      const ta = document.createElement('textarea');
      ta.value = text;
      ta.setAttribute('readonly', '');
      ta.style.position = 'fixed';
      ta.style.opacity = '0';
      ta.style.left = '-9999px';
      document.body.appendChild(ta);
      ta.select();
      ta.setSelectionRange(0, text.length);
      const ok = document.execCommand('copy');
      document.body.removeChild(ta);
      return ok;
    } catch {
      return false;
    }
  }

  async function copyFullMessage(msg) {
    const ok = await copyTextSafely(msg.content_text || '');
    if (ok) {
      copiedMessageId = msg.id;
      setTimeout(() => {
        if (copiedMessageId === msg.id) copiedMessageId = '';
      }, 1800);
    } else {
      streamError = 'Clipboard copy unavailable in this browser context.';
    }
  }

  function captureSelectionForMessage(msgId) {
    const sel = window.getSelection?.()?.toString().trim() || '';
    if (sel) {
      selectionDraft = { msgId, text: sel };
    } else if (selectionDraft.msgId === msgId) {
      selectionDraft = { msgId: '', text: '' };
    }
  }

  async function copySelectedSnippet() {
    if (!selectionDraft.text) return;
    const key = `sel:${selectionDraft.msgId}`;
    const ok = await copyTextSafely(selectionDraft.text);
    if (ok) {
      copiedMessageId = key;
      setTimeout(() => {
        if (copiedMessageId === key) copiedMessageId = '';
      }, 1800);
    }
  }

  function applyVizCardMode(card, mode) {
    card.dataset.vizMode = mode;
    const stage = card.querySelector('[data-viz-stage]');
    const codeEl = card.querySelector('[data-viz-code]');
    const pBtn = card.querySelector('button[data-html-action="preview"]');
    const cBtn = card.querySelector('button[data-html-action="code"]');
    const showPreview = mode !== 'code';
    if (stage) stage.classList.toggle('hidden', !showPreview);
    if (codeEl) codeEl.classList.toggle('hidden', showPreview);
    if (pBtn) pBtn.classList.toggle('is-active', showPreview);
    if (cBtn) cBtn.classList.toggle('is-active', !showPreview);
  }

  function dismissStageLoader(stage) {
    if (!stage) return;
    const loader = stage.querySelector('[data-viz-loader]');
    if (!loader) return;
    loader.classList.add('is-done');
    setTimeout(() => {
      if (loader.classList.contains('is-done')) loader.remove();
    }, 240);
  }

  function showStageLoader(stage, label = 'Running visualizer code…') {
    if (!stage) return;
    let loader = stage.querySelector('[data-viz-loader]');
    if (!loader) {
      loader = document.createElement('div');
      loader.className = 'aos-viz-loader';
      loader.setAttribute('data-viz-loader', '1');
      loader.innerHTML = '<div class="aos-viz-spinner" aria-hidden="true"></div><span data-loader-text></span>';
      stage.appendChild(loader);
    }
    const textEl = loader.querySelector('[data-loader-text]');
    if (textEl) textEl.textContent = label;
    loader.classList.remove('is-done');
    const token = String(Date.now() + Math.random());
    loader.dataset.loadToken = token;
    setTimeout(() => {
      if (loader.isConnected && loader.dataset.loadToken === token) {
        dismissStageLoader(stage);
      }
    }, 2500);
  }

  function mountStageIframe(stage, rawHtml, isDark, fid) {
    if (!stage) return;
    showStageLoader(stage, 'Executing visualizer code…');
    let iframe = stage.querySelector('iframe');
    if (!iframe) {
      iframe = document.createElement('iframe');
      iframe.setAttribute('sandbox', 'allow-scripts');
      iframe.setAttribute('title', 'Interactive HTML Console');
      stage.appendChild(iframe);
    }
    iframe.onload = () => dismissStageLoader(stage);
    iframe.srcdoc = buildSandboxedSrcdoc(rawHtml, isDark, fid, window.location.origin);
  }

  function syncVizCards(node, opts) {
    const cards = node.querySelectorAll('.aos-viz-card[data-html-b64]');
    for (const card of cards) {
      const stage = card.querySelector('[data-viz-stage]');
      const codeEl = card.querySelector('[data-viz-code]');
      const pill = card.querySelector('.aos-viz-pill');
      if (!opts.ready) {
        if (pill) pill.textContent = 'Building Code…';
        if (stage) stage.classList.add('hidden');
        if (codeEl) codeEl.classList.remove('hidden');
        continue;
      }
      if (pill) pill.textContent = 'Live Console';
      const b64 = card.getAttribute('data-html-b64') || '';
      const mountSig = `${b64}:${opts.dark ? 1 : 0}`;
      if (card.dataset.mountedSig !== mountSig) {
        card.dataset.mountedSig = mountSig;
        const fid = card.dataset.frameId || `viz-${++vizSeq}`;
        card.dataset.frameId = fid;
        vizCardMap.set(fid, card);
        const rawHtml = decodeUtf8Base64(b64);
        mountStageIframe(stage, rawHtml, opts.dark, fid);
      }
      applyVizCardMode(card, card.dataset.vizMode || 'preview');
    }
  }

  function mountHtmlVisuals(node, opts) {
    syncVizCards(node, opts);
    return {
      update(nextOpts) {
        syncVizCards(node, nextOpts);
      },
    };
  }

  async function handleProseClick(e) {
    const vizBtn = e.target?.closest?.('button[data-html-action]');
    if (vizBtn) {
      e.preventDefault();
      const action = vizBtn.getAttribute('data-html-action');
      const card = vizBtn.closest('.aos-viz-card[data-html-b64]');
      if (!card) return;
      const b64 = card.getAttribute('data-html-b64') || '';
      const rawHtml = decodeUtf8Base64(b64);

      if (action === 'preview' || action === 'code') {
        applyVizCardMode(card, action);
      } else if (action === 'reload') {
        const fid = card.dataset.frameId || `viz-${++vizSeq}`;
        card.dataset.frameId = fid;
        vizCardMap.set(fid, card);
        const con = card.querySelector('[data-viz-console]');
        const cBtn = card.querySelector('button[data-html-action="console"]');
        if (con) con.innerHTML = '';
        if (cBtn) cBtn.textContent = 'Console';
        mountStageIframe(card.querySelector('[data-viz-stage]'), rawHtml, darkMode, fid);
        applyVizCardMode(card, 'preview');
      } else if (action === 'console') {
        const con = card.querySelector('[data-viz-console]');
        if (con) {
          const nowHidden = con.classList.toggle('hidden');
          vizBtn.classList.toggle('is-active', !nowHidden);
        }
      } else if (action === 'fullscreen') {
        const fid = `fs-${++vizSeq}`;
        fullscreenViz = {
          rawHtml,
          frameId: fid,
          showCode: false,
          showConsole: false,
          logs: [],
          reloadNonce: 0,
          loading: true,
        };
        setTimeout(() => {
          if (fullscreenViz && fullscreenViz.frameId === fid && fullscreenViz.loading) {
            fullscreenViz = { ...fullscreenViz, loading: false };
          }
        }, 2500);
      }
      return;
    }

    const tickBtn = e.target?.closest?.('button[data-tick-toggle]');
    if (tickBtn) {
      e.preventDefault();
      const checked = tickBtn.classList.toggle('is-checked');
      tickBtn.textContent = checked ? '✓' : '';
      tickBtn.setAttribute('aria-label', checked ? 'Completed item' : 'Pending item');
      tickBtn.closest('.aos-task-item')?.querySelector('.aos-task-label')?.classList.toggle('is-checked', checked);
      return;
    }

    const btn = e.target?.closest?.('button[data-copy-kind]');
    if (!btn) return;
    e.preventDefault();
    const kind = btn.getAttribute('data-copy-kind');
    let text = '';

    if (kind === 'code') {
      text = btn.closest('.aos-code-card')?.querySelector('pre code')?.innerText || '';
    } else if (kind === 'math') {
      text = btn.getAttribute('data-latex') || '';
    } else if (kind === 'quote') {
      text = btn.closest('.aos-quote-card')?.querySelector('.aos-quote-body')?.innerText || '';
    } else if (kind === 'table') {
      const rows = Array.from(btn.closest('.aos-table-card')?.querySelectorAll('tr') || []);
      text = rows
        .map((tr) =>
          Array.from(tr.querySelectorAll('th, td'))
            .map((cell) => cell.innerText.trim())
            .join('\t')
        )
        .join('\n');
    } else if (kind === 'section') {
      const head = btn.closest('.aos-sec-head');
      const depth = Number(btn.getAttribute('data-heading-depth') || '2');
      if (head) {
        const parts = [head.querySelector('h1, h2, h3')?.innerText?.trim() || ''];
        let cur = head.nextElementSibling;
        while (cur) {
          if (cur.classList?.contains('aos-sec-head')) {
            const nextDepth = Number(cur.getAttribute('data-heading-depth') || '2');
            if (nextDepth <= depth) break;
          }
          const t = cur.innerText?.trim();
          if (t) parts.push(t);
          cur = cur.nextElementSibling;
        }
        text = parts.filter(Boolean).join('\n\n');
      }
    }

    if (!text) return;
    const ok = await copyTextSafely(text);
    if (ok) {
      const orig = btn.textContent;
      btn.textContent = 'Copied';
      setTimeout(() => {
        btn.textContent = orig;
      }, 1600);
    }
  }

  function startEditingMessage(msg) {
    if (streaming) return;
    editingMessageId = msg.id;
    editingDraftText = msg.content_text || '';
  }

  function cancelEditingMessage() {
    editingMessageId = '';
    editingDraftText = '';
  }

  async function selectMessageBranch(branchMessageId) {
    if (streaming || !activeConv || !branchMessageId) return;
    try {
      const res = await apiFetch(`/api/conversations/${activeConv.id}/branches/select`, {
        method: 'POST',
        json: { message_id: branchMessageId },
      });
      activeConv = res.conversation || activeConv;
      messages = res.messages || messages;
    } catch (err) {
      showErrorPopup('Branch Switch Failed', err.message || 'Could not switch prompt branch.');
    }
  }

  async function submitEditedMessage(userMsg) {
    if (streaming || !activeConv || !userMsg?.id) return;
    const updatedText = editingDraftText.trim();
    if (!updatedText) return;
    editingMessageId = '';
    editingDraftText = '';
    dismissErrorPopup();

    const tempAsstId = `a-edit-${Date.now()}`;
    const msgIndex = messages.findIndex((m) => m.id === userMsg.id);
    const preservedPrefix = msgIndex >= 0 ? messages.slice(0, msgIndex) : [];
    messages = [
      ...preservedPrefix,
      {
        ...userMsg,
        content_text: updatedText,
      },
      {
        id: tempAsstId,
        role: 'assistant',
        content_text: '',
        thinking_text: '',
        references: [],
        status: 'streaming',
        model_id: '',
        tool_runs: [],
        artifacts: [],
      },
    ];

    streaming = true;
    abortController = new AbortController();
    await tick();
    scrollToBottomImmediate();

    try {
      await streamConversationMessage(
        activeConv.id,
        {
          content: updatedText,
          selected_model: selectedModel,
          persona_id: activePersonaId,
          enable_tools: toolsEnabled && modelSupportsTools,
          enable_thinking: thinkingEnabled,
          edit_message_id: userMsg.id,
        },
        {
          signal: abortController.signal,
          onEvent: (eventName, data) => handleAgentEvent(tempAsstId, eventName, data),
        }
      );
      await Promise.all([loadConversations(), loadModels(), loadMemories(), loadArtifacts()]);
      if (!pendingApproval) {
        const refreshed = await apiFetch(`/api/conversations/${activeConv.id}`);
        activeConv = refreshed.conversation;
        const prevAsst = messages.find((m) => m.id === tempAsstId);
        const lastRecalled = prevAsst?.recalled_items || [];
        const lastThinking = prevAsst?.thinking_text || '';
        const lastRefs = prevAsst?.references || [];
        messages = refreshed.messages.map((rm, idx) =>
          idx === refreshed.messages.length - 1 && rm.role === 'assistant'
            ? {
                ...rm,
                recalled_items: lastRecalled,
                thinking_text: lastThinking || rm.thinking_text || '',
                references: lastRefs.length > 0 ? lastRefs : (rm.references || []),
              }
            : rm
        );
      }
    } catch (err) {
      if (!pendingApproval) {
        try {
          const refreshed = await apiFetch(`/api/conversations/${activeConv.id}`);
          messages = refreshed.messages;
        } catch {
          // ignore
        }
        showErrorPopup('Edit Resend Failed', err.message || 'Could not regenerate edited prompt.');
      }
    } finally {
      streaming = false;
      abortController = null;
      await tick();
      startAutoScrollBottom();
    }
  }

  function rerunPromptInAgent(msgIndex) {
    if (streaming) return;
    for (let i = msgIndex - 1; i >= 0; i -= 1) {
      if (messages[i]?.role === 'user' && messages[i]?.content_text?.trim()) {
        if (!toolsEnabled) {
          toolsEnabled = true;
          localStorage.setItem('aos_tools_enabled', 'true');
        }
        promptText = messages[i].content_text;
        sendMessage();
        return;
      }
    }
  }

  async function resendAssistantTurn(msgIdx) {
    if (streaming || !activeConv) return;
    const targetAsst = messages[msgIdx];
    if (!targetAsst || targetAsst.role !== 'assistant') return;

    let prevUser = null;
    for (let i = msgIdx - 1; i >= 0; i -= 1) {
      if (messages[i]?.role === 'user') {
        prevUser = messages[i];
        break;
      }
    }
    if (!prevUser) return;

    dismissErrorPopup();

    // Auto-route multi-step or prior tool runs via /api/tasks/stream when tools are enabled.
    const shouldUseAgentTask =
      toolsEnabled &&
      modelSupportsTools &&
      !(prevUser.attachments?.length > 0) &&
      ((targetAsst.tool_runs && targetAsst.tool_runs.length > 0) || isAutonomousTaskPrompt(prevUser.content_text));
    if (shouldUseAgentTask) {
      rerunPromptInAgent(msgIdx);
      return;
    }

    const targetId = targetAsst.id;
    messages = messages.map((m) =>
      m.id === targetId
        ? {
            ...m,
            content_text: '',
            thinking_text: '',
            error_detail: '',
            error_code: '',
            references: [],
            recalled_items: [],
            status: 'streaming',
            thinking: false,
          }
        : m
    );

    streaming = true;
    abortController = new AbortController();
    await tick();
    scrollToBottomImmediate();

    try {
      await streamConversationMessage(
        activeConv.id,
        {
          content: prevUser.content_text || '',
          selected_model: selectedModel,
          persona_id: activePersonaId,
          replace_assistant_id: targetId,
          enable_tools: toolsEnabled && modelSupportsTools,
          enable_thinking: thinkingEnabled,
        },
        {
          signal: abortController.signal,
          onEvent: (eventName, data) => handleAgentEvent(targetId, eventName, data),
        }
      );
      await Promise.all([loadConversations(), loadModels(), loadMemories(), loadArtifacts()]);
      if (!pendingApproval) {
        const refreshed = await apiFetch(`/api/conversations/${activeConv.id}`);
        activeConv = refreshed.conversation;
        const prevAsst = messages.find((m) => m.id === targetId);
        const lastRecalled = prevAsst?.recalled_items || [];
        const lastThinking = prevAsst?.thinking_text || '';
        const lastRefs = prevAsst?.references || [];
        messages = refreshed.messages.map((rm) =>
          rm.id === targetId
            ? {
                ...rm,
                recalled_items: lastRecalled,
                thinking_text: lastThinking || rm.thinking_text || '',
                references: lastRefs.length > 0 ? lastRefs : (rm.references || []),
              }
            : rm
        );
        const updated = messages.find((m) => m.id === targetId);
        if (updated && (updated.status === 'failed' || updated.status === 'partial_interrupted')) {
          const idx = messages.findIndex((m) => m.id === targetId);
          showErrorPopup('Resend Interrupted', updated.error_detail || 'Response stopped mid-way.', idx >= 0 ? idx : null);
        }
      }
    } catch (err) {
      if (!pendingApproval) {
        try {
          const refreshed = await apiFetch(`/api/conversations/${activeConv.id}`);
          messages = refreshed.messages;
        } catch {
          // ignore if offline
        }
      }
      const idx = messages.findIndex((m) => m.id === targetId);
      const retryIndex = idx >= 0 ? idx : (messages.length > 0 ? messages.length - 1 : null);
      if (err.name === 'AbortError') {
        showErrorPopup('Generation Stopped', 'Stopped mid-way. Tap Resend to try again.', retryIndex);
      } else {
        showErrorPopup('Connection Interrupted', err.message || 'Response failed mid-way.', retryIndex);
      }
    } finally {
      streaming = false;
      abortController = null;
      await tick();
      startAutoScrollBottom();
    }
  }

  function cancelAutoScroll() {
    if (autoScrollRaf) {
      cancelAnimationFrame(autoScrollRaf);
      autoScrollRaf = 0;
    }
    autoScrollActive = false;
  }

  function scrollToBottomImmediate() {
    cancelAutoScroll();
    if (chatScrollEl) {
      chatScrollEl.scrollTop = chatScrollEl.scrollHeight;
    } else if (chatEndEl) {
      chatEndEl.scrollIntoView({ behavior: 'auto' });
    }
  }

  function startAutoScrollBottom() {
    cancelAutoScroll();
    if (!chatScrollEl) {
      if (chatEndEl) chatEndEl.scrollIntoView({ behavior: 'smooth' });
      return;
    }
    autoScrollActive = true;
    const stepScroll = () => {
      if (!autoScrollActive || !chatScrollEl) {
        autoScrollRaf = 0;
        return;
      }
      const maxTop = Math.max(0, chatScrollEl.scrollHeight - chatScrollEl.clientHeight);
      const diff = maxTop - chatScrollEl.scrollTop;
      if (diff <= 1.5) {
        chatScrollEl.scrollTop = maxTop;
        autoScrollActive = false;
        autoScrollRaf = 0;
        return;
      }
      chatScrollEl.scrollTop += Math.max(2, diff * 0.14);
      autoScrollRaf = requestAnimationFrame(stepScroll);
    };
    autoScrollRaf = requestAnimationFrame(stepScroll);
  }

  async function handleImageFiles(fileList) {
    attachMenuOpen = false;
    if (!fileList || fileList.length === 0) return;
    if (pendingImages.length >= 4) {
      showErrorPopup('Upload Limit', 'Maximum 4 attachments per message.');
      return;
    }
    uploadingImage = true;
    dismissErrorPopup();
    try {
      for (const rawFile of Array.from(fileList).slice(0, 4 - pendingImages.length)) {
        const isPdf = rawFile.type === 'application/pdf' || (rawFile.name || '').toLowerCase().endsWith('.pdf');
        if (!isPdf && !canAttachImages) {
          showErrorPopup(
            'Image Unavailable',
            'Selected model does not support images. Switch to Auto / a Vision model, or upload a PDF instead.'
          );
          continue;
        }
        const uploadPayload = isPdf ? rawFile : await compressImageForUpload(rawFile);
        const form = new FormData();
        form.append('file', uploadPayload);
        const uploaded = await apiFetch('/api/files/upload', {
          method: 'POST',
          body: form,
        });
        pendingImages = [
          ...pendingImages,
          {
            id: uploaded.id,
            url: uploaded.url,
            filename: uploaded.filename,
            nimBytes: uploaded.nim_bytes || 0,
            isPdf,
            pageCount: uploaded.page_count || 1,
            previewUrl: isPdf ? '' : URL.createObjectURL(uploadPayload),
          },
        ];
      }
    } catch (err) {
      showErrorPopup('Attachment Upload Failed', err.message);
    } finally {
      uploadingImage = false;
    }
  }

  function removePendingImage(id) {
    const target = pendingImages.find((p) => p.id === id);
    if (target?.previewUrl) URL.revokeObjectURL(target.previewUrl);
    pendingImages = pendingImages.filter((p) => p.id !== id);
  }

  async function handlePaste(e) {
    const items = e.clipboardData?.items;
    if (!items) return;
    const files = [];
    for (const item of items) {
      if (item.type.startsWith('image/')) {
        const f = item.getAsFile();
        if (f) files.push(f);
      }
    }
    if (files.length > 0) {
      e.preventDefault();
      await handleImageFiles(files);
    }
  }

  function stopStreaming() {
    if (abortController) {
      abortController.abort();
      abortController = null;
    }
  }

  function flushBufferedTokens() {
    if (tokenFlushTimer) {
      clearTimeout(tokenFlushTimer);
      tokenFlushTimer = null;
    }
    if (!pendingTokenText || !pendingTokenMsgId) return;
    const chunk = pendingTokenText;
    const targetId = pendingTokenMsgId;
    pendingTokenText = '';
    messages = messages.map((m) =>
      m.id === targetId ? { ...m, thinking: false, content_text: m.content_text + chunk } : m
    );
  }

  function handleAgentEvent(tempAsstId, eventName, data) {
    if (eventName !== 'token' && pendingTokenText) {
      flushBufferedTokens();
    }
    if (eventName === 'user_saved') {
      messages = messages.map((m) =>
        m.id === tempAsstId
          ? {
              ...m,
              ...(data.recalled_items?.length > 0 ? { recalled_items: data.recalled_items } : {}),
              ...(data.prompt_tree ? { prompt_tree: data.prompt_tree } : {}),
            }
          : m
      );
    } else if (eventName === 'meta') {
      messages = messages.map((m) =>
        m.id === tempAsstId ? { ...m, model_id: data.model_id } : m
      );
      if (activeConv && selectedModel === 'auto') {
        activeConv = { ...activeConv, pinned_model_id: data.model_id };
      }
    } else if (eventName === 'thinking') {
      const piece = data.text || '';
      messages = messages.map((m) =>
        m.id === tempAsstId
          ? {
              ...m,
              thinking: !m.content_text,
              thinking_text: (m.thinking_text || '') + piece,
            }
          : m
      );
    } else if (eventName === 'references') {
      messages = messages.map((m) =>
        m.id === tempAsstId ? { ...m, references: data.items || [] } : m
      );
    } else if (eventName === 'tool_start') {
      messages = messages.map((m) => {
        if (m.id !== tempAsstId) return m;
        const tools = [...(m.tool_runs || []), { ...data, status: 'running' }];
        return { ...m, tool_runs: tools };
      });
    } else if (eventName === 'tool_result') {
      messages = messages.map((m) => {
        if (m.id !== tempAsstId) return m;
        const tools = (m.tool_runs || []).map((t) =>
          (t.step_no === data.step_no && (!t.tool_name || !data.tool_name || t.tool_name === data.tool_name))
            ? { ...t, ...data }
            : t
        );
        return { ...m, tool_runs: tools };
      });
    } else if (eventName === 'task_progress') {
      // Structured task telemetry received; lifecycle updates cleanly via tool/token events
    } else if (eventName === 'artifact_created') {
      messages = messages.map((m) =>
        m.id === tempAsstId ? { ...m, artifacts: [...(m.artifacts || []), data] } : m
      );
      loadArtifacts();
    } else if (eventName === 'approval_required') {
      pendingApproval = { ...data, tempAsstId };
      messages = messages.map((m) =>
        m.id === tempAsstId ? { ...m, status: 'waiting_approval' } : m
      );
    } else if (eventName === 'token') {
      pendingTokenMsgId = tempAsstId;
      pendingTokenText += data.text || '';
      if (!tokenFlushTimer) {
        tokenFlushTimer = setTimeout(flushBufferedTokens, 45);
      }
    } else if (eventName === 'error') {
      const errMsg = data.message || 'Upstream model error occurred.';
      messages = messages.map((m) =>
        m.id === tempAsstId
          ? { ...m, status: data.partial_saved ? 'partial_interrupted' : 'failed', error_detail: errMsg }
          : m
      );
      const errIdx = messages.findIndex((m) => m.id === tempAsstId);
      showErrorPopup('Model Response Error', errMsg, errIdx >= 0 ? errIdx : null);
    } else if (eventName === 'done') {
      messages = messages.map((m) =>
        m.id === tempAsstId ? { ...m, status: 'completed' } : m
      );
    }
  }

  async function submitApproval(approve) {
    if (!pendingApproval || streaming) return;
    const req = pendingApproval;
    pendingApproval = null;
    streaming = true;
    abortController = new AbortController();
    streamError = '';

    try {
      await streamSsePost(
        `/api/tasks/${req.task_id}/approve`,
        {
          approval_id: req.approval_id,
          approval_token: req.approval_token,
          approve,
        },
        {
          signal: abortController.signal,
          onEvent: (ev, data) => handleAgentEvent(req.tempAsstId, ev, data),
        }
      );
      await Promise.all([loadConversations(), loadModels(), loadMemories(), loadArtifacts()]);
    } catch (err) {
      showErrorPopup('Approval Error', err.message || 'Approval resume interrupted.');
    } finally {
      streaming = false;
      abortController = null;
      await tick();
      startAutoScrollBottom();
    }
  }

  async function sendMessage() {
    if (streaming || uploadingImage || rateLimitCountdownSec > 0) return;
    const text = promptText.trim();
    const atts = [...pendingImages];
    if (!text && atts.length === 0) return;

    dismissErrorPopup();
    if (!activeConv) {
      const created = await apiFetch('/api/conversations', {
        method: 'POST',
        json: { title: 'New Conversation', selected_model: selectedModel },
      });
      activeConv = created.conversation;
    }

    const tempUserId = `u-${Date.now()}`;
    const tempAsstId = `a-${Date.now()}`;
    messages = [
      ...messages,
      {
        id: tempUserId,
        role: 'user',
        content_text: text,
        status: 'completed',
        attachments: atts.map((a) => ({ id: a.id, url: a.url, filename: a.filename })),
      },
      {
        id: tempAsstId,
        role: 'assistant',
        content_text: '',
        thinking_text: '',
        references: [],
        status: 'streaming',
        model_id: '',
        tool_runs: [],
        artifacts: [],
      },
    ];

    promptText = '';
    if (composerEl) composerEl.style.height = 'auto';
    pendingImages = [];
    streaming = true;
    abortController = new AbortController();
    await tick();
    scrollToBottomImmediate();

    try {
      const routeToAgentTask =
        toolsEnabled && modelSupportsTools && atts.length === 0 && isAutonomousTaskPrompt(text);
      if (routeToAgentTask) {
        await streamSsePost(
          '/api/tasks/stream',
          {
            conversation_id: activeConv.id,
            goal: text,
            selected_model: selectedModel,
            persona_id: activePersonaId,
            enable_tools: true,
            enable_thinking: thinkingEnabled,
          },
          {
            signal: abortController.signal,
            onEvent: (eventName, data) => handleAgentEvent(tempAsstId, eventName, data),
          }
        );
      } else {
        await streamConversationMessage(
          activeConv.id,
          {
            content: text,
            attachment_ids: atts.map((a) => a.id),
            selected_model: selectedModel,
            persona_id: activePersonaId,
            enable_tools: toolsEnabled && modelSupportsTools,
            enable_thinking: thinkingEnabled,
          },
          {
            signal: abortController.signal,
            onEvent: (eventName, data) => handleAgentEvent(tempAsstId, eventName, data),
          }
        );
      }
      await Promise.all([loadConversations(), loadModels(), loadMemories(), loadArtifacts()]);
      if (!pendingApproval) {
        const refreshed = await apiFetch(`/api/conversations/${activeConv.id}`);
        activeConv = refreshed.conversation;
        // Preserve inline tool pills, thinking, references & recalled memory phrases for the latest turn
        const prevAsst = messages.find((m) => m.id === tempAsstId);
        const lastTools = prevAsst?.tool_runs || [];
        const lastArts = prevAsst?.artifacts || [];
        const lastRecalled = prevAsst?.recalled_items || [];
        const lastThinking = prevAsst?.thinking_text || '';
        const lastRefs = prevAsst?.references || [];
        messages = refreshed.messages;
        if (messages.length > 0) {
          const lastIdx = messages.length - 1;
          messages[lastIdx] = {
            ...messages[lastIdx],
            tool_runs: lastTools.length > 0 ? lastTools : (messages[lastIdx].tool_runs || []),
            artifacts: lastArts.length > 0 ? lastArts : (messages[lastIdx].artifacts || []),
            recalled_items: lastRecalled,
            thinking_text: lastThinking || messages[lastIdx].thinking_text || '',
            references: lastRefs.length > 0 ? lastRefs : (messages[lastIdx].references || []),
          };
          const finished = messages[lastIdx];
          if (autoSpeak && finished?.status === 'completed' && finished?.content_text) {
            toggleSpeakMessage(finished);
          }
          if (finished && (finished.status === 'failed' || finished.status === 'partial_interrupted' || finished.status === 'cancelled')) {
            showErrorPopup(
              'Response Terminated Mid-Way',
              finished.error_detail || 'The response ended before finishing. Tap Resend to try again.',
              lastIdx
            );
          }
        }
      }
    } catch (err) {
      if (!pendingApproval) {
        try {
          const refreshed = await apiFetch(`/api/conversations/${activeConv.id}`);
          messages = refreshed.messages;
        } catch {
          // ignore if offline
        }
      }
      const lastIdx = messages.length > 0 ? messages.length - 1 : null;
      if (err.name === 'AbortError') {
        showErrorPopup('Generation Stopped', 'Partial response saved. Tap Resend to regenerate.', lastIdx);
      } else if (err.status === 429) {
        if (!promptText.trim() && text) {
          promptText = text;
        }
        startRateLimitCooldown(err.retryAfterSeconds || 2, err.message);
        showErrorPopup(
          'Rate Limit Protection Active',
          err.message || `Slow down briefly to protect NVIDIA NIM rate limits. Retry in ${err.retryAfterSeconds || 2}s.`,
          lastIdx
        );
      } else {
        showErrorPopup('Stream Interrupted', err.message || 'Connection interrupted. Conversation preserved.', lastIdx);
      }
    } finally {
      streaming = false;
      abortController = null;
      atts.forEach((a) => a.previewUrl && URL.revokeObjectURL(a.previewUrl));
      await tick();
      startAutoScrollBottom();
    }
  }

  function handleKeyDown(e) {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      sendMessage();
    }
  }

  let topModel = $derived(models.find((m) => m.status === 'active' && m.circuit_state === 'CLOSED'));
  let pinnedModelEntry = $derived(
    activeConv?.pinned_model_id ? models.find((m) => m.model_id === activeConv.pinned_model_id) : null
  );
  let activeModelEntry = $derived.by(() => {
    if (selectedModel === 'auto') {
      return pinnedModelEntry || topModel || null;
    }
    return models.find((m) => m.model_id === selectedModel) || null;
  });
  let modelSupportsVision = $derived(
    selectedModel === 'auto'
      ? models.length === 0 || models.some((m) => m.supports_vision && m.status === 'active')
      : Boolean(activeModelEntry?.supports_vision)
  );
  let modelSupportsTools = $derived(
    selectedModel === 'auto'
      ? models.length === 0 || models.some((m) => m.supports_tool_calling && m.status === 'active')
      : Boolean(activeModelEntry?.supports_tool_calling)
  );
  let canAttachImages = $derived(modelSupportsVision);
  let canUseAgentMode = $derived(modelSupportsTools && toolsEnabled && pendingImages.every((p) => p.isPdf));
  let blockedPendingImages = $derived(pendingImages.some((p) => !p.isPdf) && !modelSupportsVision);
  let activePersonaEntry = $derived(personas.find((p) => p.id === activePersonaId) || personas[0] || null);
  let activeModelLabel = $derived.by(() => {
    if (selectedModel === 'auto') {
      const m = pinnedModelEntry || topModel;
      if (m) {
        const shortName = m.display_name.split(' (')[0];
        const ms = m.ewma_ttft_ms ? ` (${m.ewma_ttft_ms} ms)` : '';
        return `Auto: ${shortName}${ms}`;
      }
      return 'Auto Fastest';
    }
    const chosen = models.find((m) => m.model_id === selectedModel);
    if (chosen) {
      const shortName = chosen.display_name.split(' (')[0];
      const ms = chosen.ewma_ttft_ms ? ` (${chosen.ewma_ttft_ms} ms)` : '';
      return `${shortName}${ms}`;
    }
    return selectedModel;
  });
</script>

<div class="h-dvh w-full flex flex-col aos-canvas">
  {#if !authChecked}
    <div class="flex-1 flex flex-col items-center justify-center gap-3 text-sm text-[var(--aos-muted)]" aria-live="polite">
      <svg class="w-10 h-10 text-[var(--aos-accent)] aos-breathe" viewBox="0 0 64 64" fill="none" aria-hidden="true">
        <circle cx="32" cy="32" r="25" stroke="currentColor" stroke-width="2" stroke-dasharray="6 4" opacity="0.45"/>
        <circle cx="32" cy="32" r="14" stroke="currentColor" stroke-width="2.5"/>
        <circle cx="32" cy="32" r="4.5" fill="currentColor"/>
      </svg>
      <span>Waking Personal Agentic OS…</span>
    </div>
  {:else if !user}
    <div class="flex-1 flex items-center justify-center p-4 sm:p-6 overflow-y-auto aos-scroll-contain">
      <div class="w-full max-w-4xl grid lg:grid-cols-12 rounded-3xl border aos-border aos-surface shadow-2xl overflow-hidden">
        <!-- Left Showcase Column -->
        <section class="lg:col-span-6 aos-hero-panel p-6 sm:p-8 flex flex-col justify-between gap-6 border-b lg:border-b-0 lg:border-r aos-border">
          <div class="flex items-start justify-between gap-3">
            <div class="flex items-center gap-3 min-w-0">
              <div class="h-11 w-11 rounded-2xl bg-[var(--aos-accent-soft)] border border-[var(--aos-accent)]/30 flex items-center justify-center shrink-0">
                <svg class="w-7 h-7 text-[var(--aos-accent)]" viewBox="0 0 64 64" fill="none" aria-hidden="true">
                  <circle cx="32" cy="32" r="24" stroke="currentColor" stroke-width="2.2" opacity="0.35"/>
                  <path d="M32 14L48 48H39.5L32 31.5L24.5 48H16L32 14Z" fill="currentColor"/>
                  <circle cx="32" cy="43" r="3.5" fill="var(--aos-signal)"/>
                </svg>
              </div>
              <div class="min-w-0">
                <h1 class="text-lg font-semibold tracking-tight text-balance">Personal Agentic OS</h1>
                <p class="text-xs text-[var(--aos-muted)]">
                  {!initialized ? 'Initial owner provisioning' : 'Self-hosted multimodal execution harness'}
                </p>
              </div>
            </div>
            <button
              type="button"
              aria-label={darkMode ? 'Switch to light theme' : 'Switch to dark theme'}
              onclick={() => applyTheme(!darkMode)}
              class="lg:hidden h-9 w-9 rounded-xl border aos-border flex items-center justify-center hover:bg-[var(--aos-elevated)] transition-colors shrink-0"
            >
              {#if darkMode}
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/>
                </svg>
              {:else}
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/>
                </svg>
              {/if}
            </button>
          </div>

          <!-- Subject-grounded Agentic OS topology illustration -->
          <div class="hidden sm:block rounded-2xl border aos-border aos-elevated p-4">
            <svg class="w-full h-36" viewBox="0 0 360 132" fill="none" aria-hidden="true">
              <defs>
                <linearGradient id="aos-flow" x1="0%" y1="0%" x2="100%" y2="0%">
                  <stop offset="0%" stop-color="var(--aos-accent)" stop-opacity="0.7"/>
                  <stop offset="50%" stop-color="var(--aos-signal)" stop-opacity="0.8"/>
                  <stop offset="100%" stop-color="var(--aos-accent)" stop-opacity="0.7"/>
                </linearGradient>
              </defs>
              <path d="M62 66 H146 M214 66 H298" stroke="url(#aos-flow)" stroke-width="2" stroke-dasharray="5 4"/>
              <path d="M180 34 V98" stroke="var(--aos-border)" stroke-width="1.5"/>

              <rect x="16" y="42" width="84" height="48" rx="12" fill="var(--aos-surface)" stroke="var(--aos-border)" stroke-width="1.5"/>
              <circle cx="34" cy="60" r="5" fill="var(--aos-accent)"/>
              <rect x="45" y="56" width="42" height="6" rx="3" fill="var(--aos-text)" opacity="0.75"/>
              <rect x="28" y="72" width="56" height="5" rx="2.5" fill="var(--aos-muted)" opacity="0.5"/>

              <circle cx="180" cy="66" r="34" fill="var(--aos-surface)" stroke="var(--aos-accent)" stroke-width="2"/>
              <circle cx="180" cy="66" r="26" stroke="var(--aos-signal)" stroke-width="1.2" stroke-dasharray="4 3" opacity="0.65"/>
              <path d="M180 51L192 78H186L180 64.5L174 78H168L180 51Z" fill="var(--aos-accent)"/>
              <circle cx="180" cy="73.5" r="2.5" fill="var(--aos-signal)"/>

              <rect x="260" y="20" width="84" height="38" rx="10" fill="var(--aos-surface)" stroke="var(--aos-border)" stroke-width="1.5"/>
              <circle cx="276" cy="39" r="4" fill="var(--aos-signal)"/>
              <rect x="286" y="35" width="44" height="6" rx="3" fill="var(--aos-text)" opacity="0.75"/>

              <rect x="260" y="74" width="84" height="38" rx="10" fill="var(--aos-surface)" stroke="var(--aos-border)" stroke-width="1.5"/>
              <circle cx="276" cy="93" r="4" fill="var(--aos-warn)"/>
              <rect x="286" y="89" width="44" height="6" rx="3" fill="var(--aos-text)" opacity="0.75"/>
            </svg>
          </div>

          <div class="space-y-3 text-xs">
            <div class="flex items-start gap-2.5">
              <span class="h-7 w-7 rounded-lg bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] flex items-center justify-center shrink-0">
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M22 12h-4l-3 9L9 3l-3 9H2"/>
                </svg>
              </span>
              <div>
                <div class="font-medium text-[var(--aos-text)]">Fastest-Model Pinning</div>
                <div class="text-[var(--aos-muted)]">Routes prompts to the lowest-latency healthy NIM model without silent mid-chat switching.</div>
              </div>
            </div>
            <div class="flex items-start gap-2.5">
              <span class="h-7 w-7 rounded-lg bg-[var(--aos-signal-soft)] text-[var(--aos-signal)] flex items-center justify-center shrink-0">
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M12 2a4 4 0 0 0-4 4v1a3 3 0 0 0-3 3v1a3 3 0 0 0 2 2.83V16a4 4 0 0 0 4 4h2a4 4 0 0 0 4-4v-2.17A3 3 0 0 0 19 11v-1a3 3 0 0 0-3-3V6a4 4 0 0 0-4-4Z"/>
                </svg>
              </span>
              <div>
                <div class="font-medium text-[var(--aos-text)]">Per-User Storage & Phrase Memory</div>
                <div class="text-[var(--aos-muted)]">Each account gets an isolated workspace, chat history, and weighted FTS5 phrase recall.</div>
              </div>
            </div>
            <div class="hidden sm:flex items-start gap-2.5">
              <span class="h-7 w-7 rounded-lg bg-[var(--aos-warn-soft)] text-[var(--aos-warn)] flex items-center justify-center shrink-0">
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10"/>
                </svg>
              </span>
              <div>
                <div class="font-medium text-[var(--aos-text)]">Sandboxed Tools & Export</div>
                <div class="text-[var(--aos-muted)]">Run bubblewrap Python, verify outputs, and download PDF, XLSX, or DOCX files.</div>
              </div>
            </div>
          </div>
        </section>

        <!-- Right Auth Form Column -->
        <form onsubmit={submitAuth} class="lg:col-span-6 p-6 sm:p-8 flex flex-col justify-center space-y-4">
          <div class="flex items-start justify-between gap-3">
            <div>
              <h2 class="text-lg font-semibold tracking-tight">
                {!initialized
                  ? 'Create owner account'
                  : authTab === 'register'
                    ? 'Create your account'
                    : authTab === 'reset'
                      ? 'Reset your password'
                      : 'Sign in to continue'}
              </h2>
              <p class="text-xs text-[var(--aos-muted)] mt-0.5">
                {!initialized
                  ? 'First user becomes node owner and receives a recovery code.'
                  : authTab === 'register'
                    ? 'Provision your isolated personal storage, memory, and workspace.'
                    : authTab === 'reset'
                      ? 'Use your one-time recovery code to set a fresh password.'
                      : 'Access your private conversations, memory phrases, and deliverables.'}
              </p>
            </div>
            <button
              type="button"
              aria-label={darkMode ? 'Switch to light theme' : 'Switch to dark theme'}
              onclick={() => applyTheme(!darkMode)}
              class="hidden lg:flex h-9 w-9 rounded-xl border aos-border items-center justify-center hover:bg-[var(--aos-elevated)] transition-colors shrink-0"
            >
              {#if darkMode}
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/>
                </svg>
              {:else}
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/>
                </svg>
              {/if}
            </button>
          </div>

          {#if initialized && authTab !== 'reset'}
            <div class="grid {allowRegistration ? 'grid-cols-2' : 'grid-cols-1'} gap-2" role="tablist" aria-label="Account authentication mode">
              <button
                type="button"
                role="tab"
                aria-selected={authTab === 'login'}
                onclick={() => switchAuthMode('login')}
                class="rounded-xl border px-3 py-2.5 text-xs font-semibold transition-colors flex items-center justify-center gap-2 {authTab === 'login'
                  ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] shadow-sm'
                  : 'aos-border aos-elevated text-[var(--aos-muted)] hover:text-[var(--aos-text)]'}"
              >
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4"/><polyline points="10 17 15 12 10 7"/><line x1="15" y1="12" x2="3" y2="12"/>
                </svg>
                <span>Sign In</span>
              </button>
              {#if allowRegistration}
                <button
                  type="button"
                  role="tab"
                  aria-selected={authTab === 'register'}
                  onclick={() => switchAuthMode('register')}
                  class="rounded-xl border px-3 py-2.5 text-xs font-semibold transition-colors flex items-center justify-center gap-2 {authTab === 'register'
                    ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] shadow-sm'
                    : 'aos-border aos-elevated text-[var(--aos-muted)] hover:text-[var(--aos-text)]'}"
                >
                  <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                    <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><line x1="19" y1="8" x2="19" y2="14"/><line x1="22" y1="11" x2="16" y2="11"/>
                  </svg>
                  <span>Sign Up</span>
                </button>
              {/if}
            </div>
          {:else if initialized && authTab === 'reset'}
            <div class="flex items-center justify-between rounded-xl border border-[var(--aos-warn)]/40 bg-[var(--aos-warn-soft)] px-3 py-2 text-xs">
              <span class="font-medium text-[var(--aos-warn)]">Recovery Code Reset</span>
              <button
                type="button"
                onclick={() => switchAuthMode('login')}
                class="font-medium text-[var(--aos-text)] hover:underline"
              >
                Back to Sign In
              </button>
            </div>
          {/if}

          {#if authError}
            <div class="rounded-xl bg-[var(--aos-danger-soft)] border border-[var(--aos-danger)]/30 px-3 py-2 text-xs text-[var(--aos-danger)]" role="alert" aria-live="polite">
              {authError}
            </div>
          {/if}

          <div class="space-y-1.5">
            <label class="block text-xs font-medium text-[var(--aos-muted)]" for="u">Username</label>
            <input
              id="u"
              name="username"
              bind:value={username}
              required
              spellcheck="false"
              autocomplete="username"
              placeholder="e.g. owner…"
              class="w-full rounded-xl border aos-border aos-elevated px-3.5 py-2.5 text-sm"
            />
          </div>

          {#if authTab === 'reset' && initialized}
            <div class="space-y-1.5">
              <label class="block text-xs font-medium text-[var(--aos-muted)]" for="rc">Recovery code</label>
              <input
                id="rc"
                name="recovery_code"
                bind:value={recoveryInput}
                required
                spellcheck="false"
                autocomplete="off"
                placeholder="AOS-XXXX-XXXX-XXXX…"
                class="w-full rounded-xl border aos-border aos-elevated px-3.5 py-2.5 aos-mono text-sm uppercase"
              />
            </div>
          {/if}

          <div class="space-y-1.5">
            <label class="block text-xs font-medium text-[var(--aos-muted)]" for="p">
              {authTab === 'reset'
                ? 'New password (10+ characters)'
                : authTab === 'register' || !initialized
                  ? 'Password (10+ characters)'
                  : 'Password'}
            </label>
            <div class="relative">
              <input
                id="p"
                name="password"
                type={showPassword ? 'text' : 'password'}
                bind:value={password}
                required
                minlength={authTab === 'login' && initialized ? undefined : 10}
                autocomplete={authTab === 'login' && initialized ? 'current-password' : 'new-password'}
                placeholder={authTab === 'login' && initialized ? 'Enter your password…' : 'At least 10 characters…'}
                class="w-full rounded-xl border aos-border aos-elevated pl-3.5 pr-10 py-2.5 text-sm"
              />
              <button
                type="button"
                aria-label={showPassword ? 'Hide password' : 'Show password'}
                onclick={() => (showPassword = !showPassword)}
                class="absolute inset-y-0 right-1.5 my-auto h-8 w-8 rounded-lg flex items-center justify-center text-[var(--aos-muted)] hover:text-[var(--aos-text)]"
              >
                {#if showPassword}
                  <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                    <path d="M9.88 9.88a3 3 0 1 0 4.24 4.24"/><path d="M10.73 5.08A10.43 10.43 0 0 1 12 5c7 0 10 7 10 7a13.16 13.16 0 0 1-1.67 2.68"/><path d="M6.61 6.61A13.526 13.526 0 0 0 2 12s3 7 10 7a9.74 9.74 0 0 0 5.39-1.61"/><line x1="2" y1="2" x2="22" y2="22"/>
                  </svg>
                {:else}
                  <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                    <path d="M2 12s3-7 10-7 10 7 10 7-3 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/>
                  </svg>
                {/if}
              </button>
            </div>
          </div>

          {#if !initialized || authTab === 'register' || authTab === 'reset'}
            <div class="space-y-1.5">
              <label class="block text-xs font-medium text-[var(--aos-muted)]" for="pc">Confirm password</label>
              <input
                id="pc"
                name="confirm_password"
                type={showPassword ? 'text' : 'password'}
                bind:value={confirmPassword}
                required
                minlength="10"
                autocomplete="new-password"
                placeholder="Re-enter password…"
                class="w-full rounded-xl border aos-border aos-elevated px-3.5 py-2.5 text-sm"
              />
            </div>
          {/if}

          <button
            type="submit"
            disabled={authBusy}
            class="w-full rounded-xl bg-[var(--aos-accent)] hover:bg-[var(--aos-accent-hover)] disabled:opacity-50 text-[var(--aos-accent-contrast)] font-semibold py-2.5 text-sm shadow-lg transition-colors flex items-center justify-center gap-2"
          >
            <span>
              {authBusy
                ? 'Authenticating…'
                : !initialized
                  ? 'Create Owner Account'
                  : authTab === 'register'
                    ? 'Create Account'
                    : authTab === 'reset'
                      ? 'Reset Password & Sign In'
                      : 'Sign In to Workspace'}
            </span>
            <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M5 12h14"/><path d="m12 5 7 7-7 7"/>
            </svg>
          </button>

          {#if initialized}
            <div class="pt-1 flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--aos-muted)]">
              {#if authTab === 'login'}
                {#if allowRegistration}
                  <button type="button" onclick={() => switchAuthMode('register')} class="hover:text-[var(--aos-accent)] hover:underline">
                    New here? Create an account
                  </button>
                {:else}
                  <span>Single-owner mode</span>
                {/if}
                <button type="button" onclick={() => switchAuthMode('reset')} class="hover:text-[var(--aos-warn)] hover:underline">
                  Forgot password?
                </button>
              {:else if authTab === 'register'}
                <button type="button" onclick={() => switchAuthMode('login')} class="hover:text-[var(--aos-accent)] hover:underline">
                  Already have an account? Sign In
                </button>
                <button type="button" onclick={() => switchAuthMode('reset')} class="hover:text-[var(--aos-warn)] hover:underline">
                  Reset password
                </button>
              {:else}
                <span>Lost both? Run <code class="aos-mono">reset_creds.py</code> via SSH.</span>
                <button type="button" onclick={() => switchAuthMode('login')} class="hover:text-[var(--aos-accent)] hover:underline">
                  Sign In
                </button>
              {/if}
            </div>
          {/if}
        </form>
      </div>
    </div>
  {:else}
    <div class="flex-1 flex min-h-0 relative">
      {#if drawerOpen}
        <button
          type="button"
          aria-label="Close navigation drawer"
          onclick={() => (drawerOpen = false)}
          class="fixed inset-0 bg-black/50 z-30 md:hidden"
        ></button>
      {/if}

      <!-- Sidebar / Slide-over Drawer -->
      <aside
        class="fixed md:static inset-y-0 left-0 z-40 w-72 shrink-0 flex flex-col border-r aos-surface aos-scroll-contain transition-transform duration-200 {drawerOpen
          ? 'translate-x-0'
          : '-translate-x-full md:translate-x-0'}"
      >
        <div class="p-3 border-b aos-border flex items-center gap-2">
          <button
            type="button"
            onclick={createNewConversation}
            class="flex-1 rounded-xl bg-[var(--aos-accent)] hover:bg-[var(--aos-accent-hover)] text-[var(--aos-accent-contrast)] text-xs font-medium py-2.5 px-3 transition-colors flex items-center justify-center gap-1.5"
          >
            <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true">
              <path d="M12 5v14M5 12h14"/>
            </svg>
            <span>New Chat</span>
          </button>
          <button
            type="button"
            aria-label={darkMode ? 'Switch to light theme' : 'Switch to dark theme'}
            onclick={() => applyTheme(!darkMode)}
            class="h-9 w-9 rounded-xl border aos-border flex items-center justify-center hover:bg-[var(--aos-elevated)] transition-colors"
          >
            {#if darkMode}
              <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/>
              </svg>
            {:else}
              <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <path d="M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z"/>
              </svg>
            {/if}
          </button>
        </div>

        <div class="p-2.5 border-b aos-border">
          <label for="conv-search" class="sr-only">Search conversations</label>
          <input
            id="conv-search"
            type="search"
            autocomplete="off"
            bind:value={searchQuery}
            oninput={debouncedLoadConversations}
            placeholder="Search conversations…"
            class="w-full rounded-xl border aos-border aos-elevated px-3 py-1.5 text-xs"
          />
        </div>

        <div class="flex-1 overflow-y-auto p-2 space-y-1">
          {#each conversations as c (c.id)}
            <div
              class="group flex items-center gap-1 rounded-xl px-1.5 py-1 transition-colors {activeConv?.id === c.id
                ? 'bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] font-medium'
                : 'hover:bg-[var(--aos-elevated)] text-[var(--aos-text)]'}"
            >
              <button
                type="button"
                onclick={() => openConversation(c.id)}
                class="flex-1 min-w-0 text-left px-1.5 py-1.5 text-xs truncate"
              >
                {c.title}
              </button>
              <button
                type="button"
                aria-label={`Delete conversation ${c.title}`}
                onclick={(e) => removeConversation(c.id, e)}
                class="h-7 w-7 shrink-0 rounded-lg flex items-center justify-center opacity-60 group-hover:opacity-100 text-[var(--aos-muted)] hover:text-[var(--aos-danger)] transition-opacity"
              >
                <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
                  <path d="M18 6 6 18M6 6l12 12"/>
                </svg>
              </button>
            </div>
          {/each}
          {#if conversations.length === 0}
            <p class="text-xs text-[var(--aos-muted)] px-2 py-6 text-center">No conversations yet.</p>
          {/if}
        </div>

        <div class="p-3 border-t aos-border flex items-center justify-between text-xs gap-2">
          <button
            type="button"
            onclick={() => { accountModalOpen = true; accountErr = ''; accountStatus = ''; drawerOpen = false; }}
            class="flex items-center gap-2 min-w-0 rounded-xl px-2 py-1.5 hover:bg-[var(--aos-elevated)] transition-colors"
            title="Account & Credential Settings"
          >
            <span class="h-6 w-6 rounded-full bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] font-semibold flex items-center justify-center shrink-0">
              {user.username.slice(0, 1).toUpperCase()}
            </span>
            <span class="truncate font-medium" translate="no">@{user.username}</span>
          </button>
          <button type="button" onclick={logout} class="text-[var(--aos-danger)] hover:underline px-2 py-1 shrink-0">Log Out</button>
        </div>
      </aside>

      <!-- Main Single-Column Chat Viewport -->
      <main class="flex-1 flex flex-col min-w-0 min-h-0">
        <!-- Top Bar -->
        <header class="h-14 shrink-0 px-2.5 sm:px-3 border-b aos-header backdrop-blur flex items-center justify-between gap-2">
          <div class="flex-1 min-w-0 flex items-center gap-1.5 sm:gap-2 overflow-hidden">
            <button
              type="button"
              aria-label="Open navigation drawer"
              onclick={() => (drawerOpen = true)}
              class="md:hidden h-9 w-9 rounded-xl border aos-border flex items-center justify-center shrink-0 hover:bg-[var(--aos-elevated)] transition-colors"
            >
              <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
                <path d="M4 7h16M4 12h16M4 17h16"/>
              </svg>
            </button>
            <button
              type="button"
              aria-haspopup="dialog"
              aria-expanded={modelsModalOpen}
              onclick={() => { modelsModalOpen = !modelsModalOpen; if (modelsModalOpen) { memoryModalOpen = false; artifactsModalOpen = false; } }}
              class="flex-1 min-w-0 max-w-[230px] sm:max-w-xs rounded-xl border aos-border aos-elevated px-2.5 py-1.5 text-xs font-medium text-[var(--aos-text)] hover:border-[var(--aos-accent)] transition-colors flex items-center justify-between gap-1.5"
            >
              <span class="flex items-center gap-1.5 min-w-0">
                <span class="h-2 w-2 rounded-full shrink-0 {topModel ? 'bg-[var(--aos-accent)]' : 'bg-[var(--aos-warn)]'}"></span>
                <span class="truncate aos-tabular">{activeModelLabel}</span>
              </span>
              <svg class="w-3.5 h-3.5 shrink-0 text-[var(--aos-muted)]" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <path d="m6 9 6 6 6-6"/>
              </svg>
            </button>
          </div>

          <div class="shrink-0 flex items-center gap-1 sm:gap-1.5">
            <button
              type="button"
              onclick={() => { extensionsModalOpen = true; extensionsStatus = ''; extensionsError = ''; loadExtensions(); }}
              title="Plugins & MCP Ecosystem"
              class="rounded-full px-2 sm:px-2.5 py-1.5 text-[11px] sm:text-xs font-medium border aos-border hover:bg-[var(--aos-elevated)] transition-colors flex items-center gap-1 sm:gap-1.5 aos-tabular"
            >
              <span>Plugins ({extPlugins.filter((p) => p.enabled).length})</span>
            </button>
            <button
              type="button"
              onclick={() => { artifactsModalOpen = !artifactsModalOpen; if (artifactsModalOpen) { memoryModalOpen = false; modelsModalOpen = false; loadArtifacts(); } }}
              title={modelSupportsTools ? 'Workspace Deliverables' : 'Selected model has no tool support'}
              class="rounded-full px-2 sm:px-2.5 py-1.5 text-[11px] sm:text-xs font-medium border aos-border hover:bg-[var(--aos-elevated)] transition-colors flex items-center gap-1 sm:gap-1.5 aos-tabular {modelSupportsTools ? '' : 'aos-cap-disabled'}"
            >
              <svg class="w-3.5 h-3.5 text-[var(--aos-signal)] shrink-0" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><path d="M14 2v6h6"/>
              </svg>
              <span>Files ({artifacts.length})</span>
            </button>
            <button
              type="button"
              onclick={() => { memoryModalOpen = !memoryModalOpen; if (memoryModalOpen) { modelsModalOpen = false; artifactsModalOpen = false; loadMemories(); } }}
              class="rounded-full px-2 sm:px-2.5 py-1.5 text-[11px] sm:text-xs font-medium border aos-border hover:bg-[var(--aos-elevated)] transition-colors flex items-center gap-1 sm:gap-1.5 aos-tabular"
            >
              <svg class="w-3.5 h-3.5 text-[var(--aos-accent)] shrink-0" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <path d="M12 2a4 4 0 0 0-4 4v1a3 3 0 0 0-3 3v1a3 3 0 0 0 2 2.83V16a4 4 0 0 0 4 4h2a4 4 0 0 0 4-4v-2.17A3 3 0 0 0 19 11v-1a3 3 0 0 0-3-3V6a4 4 0 0 0-4-4Z"/>
              </svg>
              <span>Memory ({memories.length})</span>
            </button>
          </div>
        </header>

        <!-- Downloadable Artifacts Drawer Panel -->
        {#if artifactsModalOpen}
          <div class="border-b aos-border aos-surface p-3.5 text-xs space-y-2.5 max-h-64 overflow-y-auto aos-scroll-contain">
            <div class="flex items-center justify-between">
              <span class="font-semibold">Workspace Deliverables (PDF, XLSX, DOCX)</span>
              <button type="button" onclick={() => loadArtifacts()} class="text-xs text-[var(--aos-accent)] hover:underline">Refresh</button>
            </div>
            <div class="grid gap-2 sm:grid-cols-2">
              {#each artifacts as art (art.id)}
                <a
                  href={art.download_url}
                  download={art.filename}
                  class="flex items-center justify-between gap-2 rounded-xl border aos-border aos-elevated px-3 py-2 hover:border-[var(--aos-accent)] transition-colors"
                >
                  <span class="truncate font-medium">{art.filename}</span>
                  <span class="shrink-0 aos-mono text-[11px] text-[var(--aos-accent)] aos-tabular">
                    {Math.max(1, Math.round(art.byte_size / 1024))}&nbsp;KB
                  </span>
                </a>
              {/each}
              {#if artifacts.length === 0}
                <p class="text-xs text-[var(--aos-muted)]">No deliverables yet. Switch to Agent mode to generate PDFs, spreadsheets, or docs.</p>
              {/if}
            </div>
          </div>
        {/if}

        <!-- Structured Persistent Memory Panel -->
        {#if memoryModalOpen}
          <div class="border-b aos-border aos-surface p-3.5 text-xs space-y-3 max-h-80 overflow-y-auto aos-scroll-contain">
            <div class="flex items-center justify-between gap-2">
              <span class="font-semibold">Personal Structured Memory (B-Tree + Weighted FTS5)</span>
              <label for="mem-search" class="sr-only">Search personal memory</label>
              <input
                id="mem-search"
                type="search"
                autocomplete="off"
                bind:value={memorySearch}
                oninput={debouncedLoadMemories}
                placeholder="Search memory phrases…"
                class="w-44 rounded-xl border aos-border aos-elevated px-2.5 py-1 text-xs"
              />
            </div>

            <form onsubmit={saveMemoryItem} class="flex flex-wrap items-center gap-1.5">
              <label for="mem-cat" class="sr-only">Memory category</label>
              <select
                id="mem-cat"
                bind:value={newMemCategory}
                class="rounded-xl border aos-border aos-elevated px-2.5 py-1.5 text-xs text-[var(--aos-text)]"
              >
                <option value="profile">profile</option>
                <option value="preference">preference</option>
                <option value="project">project</option>
                <option value="fact">fact</option>
                <option value="task_note">task_note</option>
              </select>
              <input
                aria-label="Memory key"
                bind:value={newMemKey}
                spellcheck="false"
                autocomplete="off"
                placeholder="key (e.g. birthday)…"
                required
                class="w-32 rounded-xl border aos-border aos-elevated px-2.5 py-1.5 text-xs"
              />
              <input
                aria-label="Memory fact value"
                bind:value={newMemValue}
                autocomplete="off"
                placeholder="concise personal fact…"
                required
                class="flex-1 min-w-36 rounded-xl border aos-border aos-elevated px-2.5 py-1.5 text-xs"
              />
              <label class="flex items-center gap-1.5 px-1.5 py-1 cursor-pointer select-none">
                <input type="checkbox" bind:checked={newMemPinned} />
                <span>Pin</span>
              </label>
              <button type="submit" class="rounded-xl bg-[var(--aos-accent)] hover:bg-[var(--aos-accent-hover)] text-[var(--aos-accent-contrast)] font-medium px-3 py-1.5 text-xs transition-colors">
                Save Memory
              </button>
            </form>

            <div class="grid gap-2 sm:grid-cols-2">
              {#each memories as mem (mem.id)}
                <div class="flex items-start justify-between gap-2 rounded-xl border aos-border aos-elevated px-3 py-2">
                  <div class="min-w-0 space-y-0.5">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <span class="rounded-md px-1.5 py-0.5 text-[10px] font-medium bg-[var(--aos-accent-soft)] text-[var(--aos-accent)]">
                        {mem.category}
                      </span>
                      <span class="aos-mono text-[11px] text-[var(--aos-muted)] truncate" translate="no">{mem.mem_key}</span>
                      {#if mem.pinned}
                        <span class="rounded-md px-1.5 py-0.5 text-[10px] bg-[var(--aos-warn-soft)] text-[var(--aos-warn)]">pinned</span>
                      {/if}
                    </div>
                    <div class="text-xs break-words">{mem.value_text}</div>
                  </div>
                  <div class="flex items-center gap-1 shrink-0">
                    <button
                      type="button"
                      onclick={() => togglePinMemory(mem)}
                      class="text-[11px] text-[var(--aos-muted)] hover:text-[var(--aos-accent)] px-1.5 py-0.5"
                    >
                      {mem.pinned ? 'Unpin' : 'Pin'}
                    </button>
                    <button
                      type="button"
                      aria-label={`Delete memory ${mem.mem_key}`}
                      onclick={() => removeMemoryItem(mem.id)}
                      class="text-xs text-[var(--aos-muted)] hover:text-[var(--aos-danger)] px-1.5 py-0.5"
                    >
                      <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
                        <path d="M18 6 6 18M6 6l12 12"/>
                      </svg>
                    </button>
                  </div>
                </div>
              {/each}
              {#if memories.length === 0}
                <p class="text-xs text-[var(--aos-muted)]">No structured memories yet.</p>
              {/if}
            </div>
          </div>
        {/if}

        <!-- Custom Styled Model Picker Modal / Mobile Sheet -->
        {#if modelsModalOpen}
          <div class="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/55 p-0 sm:p-4" role="dialog" aria-modal="true" aria-label="Select inference model">
            <button
              type="button"
              aria-label="Close model selector"
              onclick={() => (modelsModalOpen = false)}
              class="absolute inset-0 cursor-default"
            ></button>
            <div class="relative z-10 w-full sm:max-w-lg max-h-[82dvh] flex flex-col rounded-t-3xl sm:rounded-3xl border aos-border aos-surface shadow-2xl overflow-hidden">
              <div class="p-4 border-b aos-border flex items-center justify-between gap-2 shrink-0">
                <div class="min-w-0">
                  <h3 class="text-sm font-semibold">Inference Model</h3>
                  <p class="text-[11px] text-[var(--aos-muted)]">
                    {probeStatus || 'Ranked by live NVIDIA NIM TTFT latency'}
                  </p>
                </div>
                <div class="flex items-center gap-2 shrink-0">
                  <button
                    type="button"
                    disabled={probingModel}
                    onclick={runSingleProbe}
                    class="rounded-xl bg-[var(--aos-accent)] hover:bg-[var(--aos-accent-hover)] text-[var(--aos-accent-contrast)] font-medium px-3 py-1.5 text-xs disabled:opacity-50 transition-colors"
                  >
                    {probingModel ? 'Pinging…' : 'Ping Next'}
                  </button>
                  <button
                    type="button"
                    aria-label="Close model selector"
                    onclick={() => (modelsModalOpen = false)}
                    class="h-8 w-8 rounded-xl border aos-border flex items-center justify-center hover:bg-[var(--aos-elevated)]"
                  >
                    <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
                      <path d="M18 6 6 18M6 6l12 12"/>
                    </svg>
                  </button>
                </div>
              </div>

              <div class="p-3 overflow-y-auto aos-scroll-contain space-y-2 text-xs">
                <!-- Auto Fastest Card -->
                <div
                  class="rounded-2xl border p-3 transition-colors {selectedModel === 'auto'
                    ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)]'
                    : 'aos-border aos-elevated hover:border-[var(--aos-accent)]'}"
                >
                  <button
                    type="button"
                    onclick={() => onModelSelectChange('auto', true)}
                    class="w-full text-left flex items-center justify-between gap-2"
                  >
                    <div class="min-w-0">
                      <div class="flex items-center gap-2 flex-wrap">
                        <span class="font-semibold text-sm text-[var(--aos-text)]">Auto Fastest</span>
                        <span class="rounded-full px-2 py-0.5 text-[10px] font-medium bg-[var(--aos-surface)] border aos-border text-[var(--aos-accent)]">
                          Recommended
                        </span>
                      </div>
                      <p class="text-[11px] text-[var(--aos-muted)] mt-0.5 truncate">
                        {#if topModel}
                          Top healthy: {topModel.display_name.split(' (')[0]}
                        {:else}
                          Picks lowest-latency healthy endpoint automatically
                        {/if}
                      </p>
                    </div>
                    <span class="shrink-0 aos-mono text-xs font-semibold text-[var(--aos-accent)] aos-tabular">
                      {topModel?.ewma_ttft_ms ? `${topModel.ewma_ttft_ms} ms` : 'auto'}
                    </span>
                  </button>
                  {#if selectedModel === 'auto' && pinnedModelEntry && topModel && pinnedModelEntry.model_id !== topModel.model_id}
                    <div class="mt-2 pt-2 border-t aos-border flex items-center justify-between gap-2 text-[11px]">
                      <span class="text-[var(--aos-muted)] truncate">
                        This chat is pinned to {pinnedModelEntry.display_name.split(' (')[0]}
                      </span>
                      <button
                        type="button"
                        onclick={() => onModelSelectChange('auto', true)}
                        class="shrink-0 font-medium text-[var(--aos-accent)] hover:underline"
                      >
                        Switch to #{topModel.rank} fastest
                      </button>
                    </div>
                  {/if}
                </div>

                <!-- Ranked Model List -->
                {#each models as m (m.model_id)}
                  <button
                    type="button"
                    onclick={() => onModelSelectChange(m.model_id)}
                    class="w-full text-left flex items-center justify-between gap-2.5 rounded-2xl border px-3 py-2.5 transition-colors {selectedModel === m.model_id
                      ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)]'
                      : 'aos-border aos-elevated hover:border-[var(--aos-accent)]'}"
                  >
                    <div class="flex items-start gap-2.5 min-w-0">
                      <span class="mt-0.5 h-6 min-w-6 px-1.5 rounded-lg aos-surface border aos-border aos-mono text-[11px] font-semibold flex items-center justify-center shrink-0 aos-tabular">
                        #{m.rank}
                      </span>
                      <div class="min-w-0">
                        <div class="font-medium text-xs sm:text-sm truncate text-[var(--aos-text)]">
                          {m.display_name}
                        </div>
                        <div class="flex items-center gap-1.5 mt-1 flex-wrap text-[10px]">
                          {#if m.supports_vision}
                            <span class="rounded-md px-1.5 py-0.5 bg-[var(--aos-signal-soft)] text-[var(--aos-signal)] font-medium">Vision</span>
                          {:else}
                            <span class="rounded-md px-1.5 py-0.5 aos-surface border aos-border text-[var(--aos-muted)]">Text-only</span>
                          {/if}
                          {#if m.supports_tool_calling}
                            <span class="rounded-md px-1.5 py-0.5 bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] font-medium">Tools</span>
                          {:else}
                            <span class="rounded-md px-1.5 py-0.5 aos-surface border aos-border text-[var(--aos-muted)]">No tools</span>
                          {/if}
                          <span class="rounded-md px-1.5 py-0.5 aos-surface border aos-border text-[var(--aos-muted)]">
                            {m.circuit_state}
                          </span>
                        </div>
                      </div>
                    </div>
                    <div class="shrink-0 text-right">
                      <div class="aos-mono text-xs font-medium text-[var(--aos-accent)] aos-tabular">
                        {m.ewma_ttft_ms ? `${m.ewma_ttft_ms} ms` : m.status}
                      </div>
                      {#if selectedModel === m.model_id}
                        <div class="text-[10px] text-[var(--aos-accent)] font-medium">Selected</div>
                      {/if}
                    </div>
                  </button>
                {/each}
              </div>
            </div>
          </div>
        {/if}

        <!-- One-Time Recovery Code Banner -->
        {#if freshRecoveryCode}
          <div class="border-b border-[var(--aos-warn)]/40 bg-[var(--aos-warn-soft)] px-4 py-2.5 text-xs flex flex-wrap items-center justify-between gap-2" role="status" aria-live="polite">
            <div>
              <span class="font-semibold text-[var(--aos-warn)]">Save your one-time recovery code:</span>
              <code class="ml-1.5 rounded-lg aos-surface border aos-border px-2 py-0.5 aos-mono font-semibold select-all" translate="no">{freshRecoveryCode}</code>
            </div>
            <div class="flex items-center gap-2">
              <button
                type="button"
                onclick={() => copyTextSafely(freshRecoveryCode)}
                class="rounded-lg border border-[var(--aos-warn)]/40 px-2.5 py-1 text-xs hover:bg-[var(--aos-warn-soft)]"
              >
                Copy Code
              </button>
              <button
                type="button"
                onclick={() => (freshRecoveryCode = '')}
                class="rounded-lg bg-[var(--aos-accent)] text-[var(--aos-accent-contrast)] px-2.5 py-1 text-xs font-medium"
              >
                Saved
              </button>
            </div>
          </div>
        {/if}

        <!-- Account & Credential Settings Modal -->
        {#if accountModalOpen}
          <div class="border-b aos-border aos-surface p-4 text-xs space-y-3 aos-scroll-contain">
            <div class="flex items-center justify-between">
              <div>
                <h3 class="font-semibold text-sm">Account & Credentials (<span translate="no">@{user.username}</span>)</h3>
                <p class="text-xs text-[var(--aos-muted)]">
                  Role: {user.role} — Recovery code {user.has_recovery_code ? 'configured' : 'not generated yet'}
                </p>
              </div>
              <button
                type="button"
                aria-label="Close account settings"
                onclick={() => (accountModalOpen = false)}
                class="h-8 w-8 rounded-lg flex items-center justify-center hover:bg-[var(--aos-elevated)]"
              >
                <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
                  <path d="M18 6 6 18M6 6l12 12"/>
                </svg>
              </button>
            </div>
            {#if accountErr}
              <div class="rounded-xl bg-[var(--aos-danger-soft)] border border-[var(--aos-danger)]/30 px-3 py-2 text-[var(--aos-danger)]" role="alert">{accountErr}</div>
            {/if}
            {#if accountStatus}
              <div class="rounded-xl bg-[var(--aos-accent-soft)] border border-[var(--aos-accent)]/30 px-3 py-2 text-[var(--aos-accent)]" role="status">{accountStatus}</div>
            {/if}
            <form onsubmit={submitChangeCredentials} class="grid gap-2 sm:grid-cols-4">
              <input
                aria-label="Current password"
                type="password"
                autocomplete="current-password"
                bind:value={currentPassword}
                required
                placeholder="Current password…"
                class="rounded-xl border aos-border aos-elevated px-2.5 py-1.5"
              />
              <input
                aria-label="New username"
                spellcheck="false"
                autocomplete="username"
                bind:value={newUsername}
                placeholder="New username (optional)…"
                class="rounded-xl border aos-border aos-elevated px-2.5 py-1.5"
              />
              <input
                aria-label="New password"
                type="password"
                autocomplete="new-password"
                bind:value={newPassword}
                minlength="10"
                placeholder="New password (10+ chars)…"
                class="rounded-xl border aos-border aos-elevated px-2.5 py-1.5"
              />
              <button type="submit" class="rounded-xl bg-[var(--aos-accent)] hover:bg-[var(--aos-accent-hover)] text-[var(--aos-accent-contrast)] font-medium px-3 py-1.5 transition-colors">
                Update Credentials
              </button>
            </form>
            <div class="flex flex-wrap items-center justify-between gap-2 pt-2 border-t aos-border">
              <span class="text-[var(--aos-muted)]">Generate a one-time recovery code to reset your password from Sign In if locked out.</span>
              <div class="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onclick={rotateRecoveryCode}
                  class="rounded-xl border border-[var(--aos-warn)]/50 text-[var(--aos-warn)] px-3 py-1.5 hover:bg-[var(--aos-warn-soft)] transition-colors"
                >
                  {user.has_recovery_code ? 'Rotate Recovery Code' : 'Generate Recovery Code'}
                </button>
                <button
                  type="button"
                  onclick={() => switchAccount('login')}
                  class="rounded-xl border aos-border px-3 py-1.5 hover:bg-[var(--aos-elevated)] transition-colors"
                >
                  Switch User
                </button>
                {#if allowRegistration}
                  <button
                    type="button"
                    onclick={() => switchAccount('register')}
                    class="rounded-xl border border-[var(--aos-accent)]/40 text-[var(--aos-accent)] px-3 py-1.5 hover:bg-[var(--aos-accent-soft)] transition-colors"
                  >
                    New Account (Sign Up)
                  </button>
                {/if}
              </div>
            </div>
          </div>
        {/if}

        <!-- Chat Scroll Area -->
        <div
          bind:this={chatScrollEl}
          ontouchstart={cancelAutoScroll}
          ontouchmove={cancelAutoScroll}
          onwheel={cancelAutoScroll}
          onpointerdown={cancelAutoScroll}
          class="flex-1 overflow-y-auto px-3 sm:px-6 py-4 space-y-4"
        >
          {#if messages.length === 0}
            <div class="max-w-2xl mx-auto mt-6 sm:mt-12 space-y-6">
              <div class="flex flex-col sm:flex-row sm:items-center gap-4">
                <div class="h-16 w-16 rounded-3xl bg-[var(--aos-accent-soft)] border border-[var(--aos-accent)]/30 flex items-center justify-center shrink-0">
                  <svg class="w-10 h-10 text-[var(--aos-accent)] aos-breathe" viewBox="0 0 64 64" fill="none" aria-hidden="true">
                    <circle cx="32" cy="32" r="24" stroke="currentColor" stroke-width="1.8" stroke-dasharray="5 4" opacity="0.45"/>
                    <circle cx="32" cy="32" r="15" stroke="var(--aos-signal)" stroke-width="1.5" opacity="0.5"/>
                    <path d="M32 15L46 46H38.5L32 31L25.5 46H18L32 15Z" fill="currentColor"/>
                    <circle cx="32" cy="41.5" r="3" fill="var(--aos-signal)"/>
                  </svg>
                </div>
                <div class="space-y-1">
                  <h2 class="text-xl font-semibold tracking-tight text-balance">
                    Ready when you are, <span translate="no">@{user.username}</span>
                  </h2>
                  <p class="text-xs sm:text-sm text-[var(--aos-muted)] max-w-lg">
                    Fastest-model pinning, isolated personal memory, and sandboxed Linux tools running on your private Always Free node.
                  </p>
                </div>
              </div>

              <div class="grid grid-cols-1 sm:grid-cols-2 gap-2.5 text-left">
                <button
                  type="button"
                  disabled={!modelSupportsTools}
                  title={modelSupportsTools ? 'Run web research & export PDF' : 'Selected model does not support Agent Tools'}
                  onclick={() => startStarterPrompt('Research recent open-source AI agent harnesses and generate a clean PDF summary named harness_brief.', true)}
                  class="group rounded-2xl border aos-border aos-surface p-3.5 hover:border-[var(--aos-accent)] transition-colors flex items-start gap-3 {modelSupportsTools ? '' : 'aos-cap-disabled'}"
                >
                  <span class="h-9 w-9 rounded-xl bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] flex items-center justify-center shrink-0">
                    <svg class="w-4.5 h-4.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                      <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><path d="M14 2v6h6"/><path d="M8 13h8M8 17h6"/>
                    </svg>
                  </span>
                  <div class="min-w-0">
                    <div class="text-xs font-semibold group-hover:text-[var(--aos-accent)] transition-colors">Draft PDF Report</div>
                    <div class="text-xs text-[var(--aos-muted)]">Web research and Typst PDF export</div>
                  </div>
                </button>

                <button
                  type="button"
                  disabled={!modelSupportsVision}
                  title={modelSupportsVision ? 'Attach a photo for vision analysis' : 'Selected model is text-only (no vision)'}
                  onclick={() => { toolsEnabled = false; localStorage.setItem('aos_tools_enabled', 'false'); startStarterPrompt('', false); }}
                  class="group rounded-2xl border aos-border aos-surface p-3.5 hover:border-[var(--aos-signal)] transition-colors flex items-start gap-3 {modelSupportsVision ? '' : 'aos-cap-disabled'}"
                >
                  <span class="h-9 w-9 rounded-xl bg-[var(--aos-signal-soft)] text-[var(--aos-signal)] flex items-center justify-center shrink-0">
                    <svg class="w-4.5 h-4.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                      <rect x="3" y="5" width="18" height="14" rx="2"/><circle cx="9" cy="10" r="1.5"/><path d="m21 15-4.5-4.5L7 20"/>
                    </svg>
                  </span>
                  <div class="min-w-0">
                    <div class="text-xs font-semibold group-hover:text-[var(--aos-signal)] transition-colors">Inspect a Photograph</div>
                    <div class="text-xs text-[var(--aos-muted)]">Client-compressed vision analysis</div>
                  </div>
                </button>

                <button
                  type="button"
                  disabled={!modelSupportsTools}
                  title={modelSupportsTools ? 'Execute sandboxed Python' : 'Selected model does not support Agent Tools'}
                  onclick={() => startStarterPrompt('Use run_python to analyze the first 20 Fibonacci numbers and write a workspace summary file.', true)}
                  class="group rounded-2xl border aos-border aos-surface p-3.5 hover:border-[var(--aos-accent)] transition-colors flex items-start gap-3 {modelSupportsTools ? '' : 'aos-cap-disabled'}"
                >
                  <span class="h-9 w-9 rounded-xl bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] flex items-center justify-center shrink-0">
                    <svg class="w-4.5 h-4.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                      <polyline points="16 18 22 12 16 6"/><polyline points="8 6 2 12 8 18"/>
                    </svg>
                  </span>
                  <div class="min-w-0">
                    <div class="text-xs font-semibold group-hover:text-[var(--aos-accent)] transition-colors">Run Sandbox Code</div>
                    <div class="text-xs text-[var(--aos-muted)]">Isolated bubblewrap Python execution</div>
                  </div>
                </button>

                <button
                  type="button"
                  onclick={() => startStarterPrompt('What personal facts and preferences do you remember about me?', false)}
                  class="group rounded-2xl border aos-border aos-surface p-3.5 hover:border-[var(--aos-warn)] transition-colors flex items-start gap-3"
                >
                  <span class="h-9 w-9 rounded-xl bg-[var(--aos-warn-soft)] text-[var(--aos-warn)] flex items-center justify-center shrink-0">
                    <svg class="w-4.5 h-4.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                      <path d="M12 2a4 4 0 0 0-4 4v1a3 3 0 0 0-3 3v1a3 3 0 0 0 2 2.83V16a4 4 0 0 0 4 4h2a4 4 0 0 0 4-4v-2.17A3 3 0 0 0 19 11v-1a3 3 0 0 0-3-3V6a4 4 0 0 0-4-4Z"/>
                    </svg>
                  </span>
                  <div class="min-w-0">
                    <div class="text-xs font-semibold group-hover:text-[var(--aos-warn)] transition-colors">Recall Personal Memory</div>
                    <div class="text-xs text-[var(--aos-muted)]">Indexed and weighted FTS5 phrases</div>
                  </div>
                </button>
              </div>
            </div>
          {/if}

          <div class="max-w-3xl mx-auto space-y-4">
            {#each messages as msg, msgIdx (msg.id)}
              <div class="flex gap-2.5 aos-msg-enter {msg.role === 'user' ? 'justify-end' : 'justify-start'}">
                {#if msg.role !== 'user'}
                  <div class="h-7 w-7 mt-1 rounded-xl bg-[var(--aos-accent-soft)] border border-[var(--aos-accent)]/30 flex items-center justify-center shrink-0 {msg.status === 'streaming' ? 'aos-avatar-live' : ''}">
                    <svg class="w-4 h-4 text-[var(--aos-accent)]" viewBox="0 0 64 64" fill="none" aria-hidden="true">
                      <path d="M32 14L48 48H39.5L32 31.5L24.5 48H16L32 14Z" fill="currentColor"/>
                    </svg>
                  </div>
                {/if}
                <!-- svelte-ignore a11y_no_static_element_interactions -->
                <div
                  onmouseup={() => captureSelectionForMessage(msg.id)}
                  ontouchend={() => captureSelectionForMessage(msg.id)}
                  class="max-w-[92%] sm:max-w-[84%] rounded-2xl px-4 py-3 text-sm {msg.role === 'user'
                    ? 'bg-[var(--aos-accent)] text-[var(--aos-accent-contrast)]'
                    : `aos-surface border aos-border ${msg.status === 'streaming' ? 'aos-streaming-card' : ''}`}"
                >
                  {#if msg.attachments && msg.attachments.length > 0}
                    <div class="flex flex-wrap gap-2 mb-2">
                      {#each msg.attachments as att (att.id)}
                        <img
                          src={att.url}
                          alt={att.filename}
                          width="240"
                          height="176"
                          loading="lazy"
                          class="max-h-44 w-auto rounded-xl object-cover border border-white/20"
                        />
                      {/each}
                    </div>
                  {/if}

                  {#if msg.role === 'user'}
                    {#if editingMessageId === msg.id}
                      <div class="space-y-2 min-w-[220px]">
                        <textarea
                          rows="3"
                          bind:value={editingDraftText}
                          class="w-full rounded-xl bg-black/25 border border-white/25 px-3 py-2 text-sm text-[var(--aos-accent-contrast)] placeholder:text-white/60 focus:outline-none"
                          placeholder="Edit your prompt…"
                        ></textarea>
                        <div class="flex items-center justify-end gap-2 text-[11px]">
                          <button
                            type="button"
                            onclick={cancelEditingMessage}
                            class="rounded-lg bg-black/20 px-2.5 py-1 font-medium hover:bg-black/30"
                          >
                            Cancel
                          </button>
                          <button
                            type="button"
                            disabled={!editingDraftText.trim() || streaming}
                            onclick={() => submitEditedMessage(msg)}
                            class="rounded-lg bg-white text-black px-2.5 py-1 font-semibold hover:opacity-90 disabled:opacity-50"
                          >
                            Save & Regenerate
                          </button>
                        </div>
                      </div>
                    {:else}
                      <div class="whitespace-pre-wrap break-words">{msg.content_text}</div>
                      <div class="mt-2 flex flex-wrap items-center justify-end gap-2 text-[11px] opacity-90">
                        {#if msg.siblings && msg.siblings.length > 1}
                          {@const curBranchIdx = Math.max(0, msg.siblings.findIndex((s) => s.id === msg.id))}
                          <div class="inline-flex items-center gap-1 rounded-lg bg-black/20 px-1.5 py-0.5 aos-tabular">
                            <button
                              type="button"
                              aria-label="Previous prompt branch"
                              disabled={streaming}
                              onclick={() => selectMessageBranch(msg.siblings[(curBranchIdx - 1 + msg.siblings.length) % msg.siblings.length].id)}
                              class="px-1 hover:opacity-100 opacity-80"
                            >&lsaquo;</button>
                            <span class="font-medium">{curBranchIdx + 1}/{msg.siblings.length}</span>
                            <button
                              type="button"
                              aria-label="Next prompt branch"
                              disabled={streaming}
                              onclick={() => selectMessageBranch(msg.siblings[(curBranchIdx + 1) % msg.siblings.length].id)}
                              class="px-1 hover:opacity-100 opacity-80"
                            >&rsaquo;</button>
                          </div>
                        {/if}
                        {#if msg.content_text}
                          {#if selectionDraft.msgId === msg.id && selectionDraft.text}
                            <button
                              type="button"
                              onclick={copySelectedSnippet}
                              class="rounded-lg bg-black/20 px-2 py-0.5 font-medium hover:bg-black/30"
                            >
                              {copiedMessageId === `sel:${msg.id}` ? 'Selection copied' : 'Copy selection'}
                            </button>
                          {/if}
                          <button
                            type="button"
                            disabled={streaming}
                            onclick={() => startEditingMessage(msg)}
                            class="rounded-lg bg-black/15 px-2 py-0.5 font-medium hover:bg-black/25 flex items-center gap-1 disabled:opacity-50"
                            aria-label="Edit prompt"
                          >
                            <svg class="w-3 h-3" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                              <path d="M12 20h9"/><path d="M16.5 3.5a2.121 2.121 0 0 1 3 3L7 19l-4 1 1-4Z"/>
                            </svg>
                            <span>Edit</span>
                          </button>
                          <button
                            type="button"
                            onclick={() => copyFullMessage(msg)}
                            class="rounded-lg bg-black/15 px-2 py-0.5 font-medium hover:bg-black/25 flex items-center gap-1"
                          >
                            <svg class="w-3 h-3" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                              <rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>
                            </svg>
                            <span>{copiedMessageId === msg.id ? 'Copied' : 'Copy'}</span>
                          </button>
                        {/if}
                      </div>
                    {/if}
                  {:else}
                    {#if msg.model_id}
                      <div class="flex items-center justify-between gap-2 text-[11px] aos-mono text-[var(--aos-muted)] mb-1.5 flex-wrap">
                        <div class="flex items-center gap-2 min-w-0 flex-wrap">
                          <span class="truncate" translate="no">{msg.model_id}</span>
                          {#if msg.status === 'streaming'}
                            <span class="text-[var(--aos-accent)]">live</span>
                          {:else if msg.status === 'waiting_approval'}
                            <span class="text-[var(--aos-warn)]">awaiting approval</span>
                          {:else if msg.status === 'partial_interrupted'}
                            <span class="text-[var(--aos-warn)]">partial saved</span>
                          {/if}
                        </div>
                        {#if msg.prompt_tree}
                          <button
                            type="button"
                            onclick={() => (promptTreeModal = msg.prompt_tree)}
                            class="inline-flex items-center gap-1 rounded-full border aos-border aos-elevated px-2 py-0.5 text-[10px] font-sans font-medium text-[var(--aos-accent)] hover:border-[var(--aos-accent)] transition-colors"
                          >
                            <span>Tree</span>
                          </button>
                        {/if}
                      </div>
                    {/if}

                    {@const activityItems = buildActivityItems(msg)}
                    <ActivityWindow
                      {msg}
                      {activityItems}
                      expanded={Boolean(expandedToolGroups[msg.id])}
                      onToggle={() => (expandedToolGroups = { ...expandedToolGroups, [msg.id]: !expandedToolGroups[msg.id] })}
                    />

                    {#if msg.artifacts && msg.artifacts.length > 0}
                      <div class="flex flex-wrap gap-1.5 mb-2">
                        {#each msg.artifacts as art (art.artifact_id)}
                          <a
                            href={art.download_url}
                            download={art.filename}
                            class="inline-flex items-center gap-1.5 rounded-xl bg-[var(--aos-accent-soft)] border border-[var(--aos-accent)]/40 px-2.5 py-1 text-xs font-medium text-[var(--aos-accent)] aos-tabular"
                          >
                            <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                              <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/>
                            </svg>
                            <span>{art.filename} ({Math.max(1, Math.round(art.byte_size / 1024))}&nbsp;KB)</span>
                          </a>
                        {/each}
                      </div>
                    {/if}

                    {#if msg.recalled_items && msg.recalled_items.length > 0}
                      <div class="mb-2">
                        <button
                          type="button"
                          onclick={() => (expandedMemoryGroups = { ...expandedMemoryGroups, [msg.id]: !expandedMemoryGroups[msg.id] })}
                          class="inline-flex items-center gap-1.5 rounded-full border border-[var(--aos-accent)]/30 bg-[var(--aos-accent-soft)] px-2.5 py-0.5 text-[11px] font-medium text-[var(--aos-accent)]"
                        >
                          <span>Recalled {msg.recalled_items.length} memory phrase{msg.recalled_items.length > 1 ? 's' : ''}</span>
                        </button>
                        {#if expandedMemoryGroups[msg.id]}
                          <div class="mt-1 space-y-1 rounded-xl border aos-border aos-elevated p-2 text-xs">
                            {#each msg.recalled_items as rm}
                              <div class="truncate">
                                <span class="aos-mono text-[11px] text-[var(--aos-accent)]">[{rm.category}:{rm.mem_key}]</span>
                                <span class="ml-1">{rm.value_text}</span>
                              </div>
                            {/each}
                          </div>
                        {/if}
                      </div>
                    {/if}

                    {#if msg.content_text}
                      <!-- svelte-ignore a11y_click_events_have_key_events a11y_no_static_element_interactions -->
                      <div
                        class="prose-chat"
                        onclick={handleProseClick}
                        use:mountHtmlVisuals={{ ready: msg.status !== 'streaming', text: msg.content_text, dark: darkMode }}
                      >
                        {@html renderSafeMarkdown(msg.content_text || '')}
                        {#if msg.status === 'streaming'}
                          <span class="aos-streaming-dot" aria-hidden="true"></span>
                        {/if}
                      </div>
                    {/if}

                    {@const visibleRefs = (msg.references || []).filter((r) => !(msg.recalled_items && msg.recalled_items.length > 0 && r.type === 'memory'))}
                    {#if visibleRefs.length > 0}
                      <div class="mt-2.5">
                        <button
                          type="button"
                          onclick={() => (sourcesModalItems = visibleRefs)}
                          class="inline-flex items-center gap-2 rounded-full border aos-border aos-elevated px-2.5 py-1 text-[11px] font-medium text-[var(--aos-text)] hover:border-[var(--aos-signal)] transition-colors aos-tabular"
                        >
                          <span class="flex -space-x-1.5">
                            {#each visibleRefs.slice(0, 3) as ref, dIdx (dIdx)}
                              {@const dom = extractDomain(ref.url || ref.title)}
                              <span class="h-4 w-4 rounded-full border border-[var(--aos-surface)] bg-[var(--aos-signal-soft)] text-[var(--aos-signal)] text-[9px] font-bold flex items-center justify-center uppercase">
                                {dom.slice(0, 1)}
                              </span>
                            {/each}
                          </span>
                          <span>{visibleRefs.length} source{visibleRefs.length > 1 ? 's' : ''}</span>
                        </button>
                      </div>
                    {/if}

                    {#if msg.status === 'partial_interrupted' || msg.status === 'failed' || msg.status === 'cancelled'}
                      <div class="mt-2 rounded-xl border border-[var(--aos-warn)]/45 bg-[var(--aos-warn-soft)] px-3 py-2 text-xs text-[var(--aos-warn)] flex items-start gap-2" role="alert">
                        <svg class="w-4 h-4 shrink-0 mt-0.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                          <circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/>
                        </svg>
                        <div class="min-w-0">
                          <div class="font-semibold">
                            {msg.status === 'failed' ? 'Response failed' : msg.status === 'cancelled' ? 'Generation stopped' : 'Ended mid-way'}
                          </div>
                          <div class="text-[11px] opacity-90 break-words">
                            {msg.error_detail || 'Partial response preserved. Tap Resend to complete it.'}
                          </div>
                        </div>
                      </div>
                    {/if}

                    {#if msg.status !== 'streaming' && (msg.content_text || msg.status === 'failed' || msg.status === 'cancelled' || msg.status === 'partial_interrupted')}
                      <div class="mt-2.5 pt-2 border-t aos-border flex flex-wrap items-center justify-between gap-2 text-[11px]">
                        <div class="flex flex-wrap items-center gap-1.5">
                          {#if msg.content_text}
                            <button
                              type="button"
                              onclick={() => copyFullMessage(msg)}
                              class="inline-flex items-center gap-1 rounded-lg border aos-border aos-elevated px-2.5 py-1 text-[var(--aos-muted)] hover:text-[var(--aos-accent)] hover:border-[var(--aos-accent)] transition-colors"
                            >
                              <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                                <rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>
                              </svg>
                              <span>{copiedMessageId === msg.id ? 'Copied all' : 'Copy all'}</span>
                            </button>
                            {#if ttsSupported}
                              <button
                                type="button"
                                onclick={() => toggleSpeakMessage(msg)}
                                class="inline-flex items-center gap-1 rounded-lg border aos-border aos-elevated px-2.5 py-1 text-[var(--aos-muted)] hover:text-[var(--aos-signal)] hover:border-[var(--aos-signal)] transition-colors"
                              >
                                <span>{speakingMsgId === msg.id ? 'Stop voice' : 'Speak'}</span>
                              </button>
                            {/if}
                          {/if}
                          {#if selectionDraft.msgId === msg.id && selectionDraft.text}
                            <button
                              type="button"
                              onclick={copySelectedSnippet}
                              class="inline-flex items-center gap-1 rounded-lg border border-[var(--aos-signal)]/50 bg-[var(--aos-signal-soft)] px-2.5 py-1 font-medium text-[var(--aos-signal)] transition-colors"
                            >
                              <span>{copiedMessageId === `sel:${msg.id}` ? 'Selection copied' : 'Copy selection'}</span>
                            </button>
                          {/if}
                        </div>

                        <div class="ml-auto flex flex-wrap items-center gap-1.5">
                          {#if !streaming && msg.content_text && (!msg.tool_runs || msg.tool_runs.length === 0)}
                            <button
                              type="button"
                              disabled={!modelSupportsTools}
                              title={modelSupportsTools ? 'Re-run this prompt with Tools' : 'Selected model does not support Tools'}
                              onclick={() => rerunPromptInAgent(msgIdx)}
                              class="inline-flex items-center gap-1 rounded-lg border border-[var(--aos-accent)]/40 bg-[var(--aos-accent-soft)] px-2.5 py-1 font-medium text-[var(--aos-accent)] hover:border-[var(--aos-accent)] transition-colors {modelSupportsTools ? '' : 'aos-cap-disabled'}"
                            >
                              <span>Run with Tools</span>
                            </button>
                          {/if}
                          {#if msg.status === 'partial_interrupted' || msg.status === 'failed' || msg.status === 'cancelled'}
                            <button
                              type="button"
                              disabled={streaming}
                              onclick={() => resendAssistantTurn(msgIdx)}
                              class="inline-flex items-center gap-1 rounded-lg border border-[var(--aos-warn)]/60 bg-[var(--aos-warn-soft)] px-2.5 py-1 font-semibold text-[var(--aos-warn)] hover:border-[var(--aos-warn)] transition-colors"
                            >
                              <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                                <path d="M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16"/><path d="M8 16H3v5"/>
                              </svg>
                              <span>Resend</span>
                            </button>
                          {/if}
                        </div>
                      </div>
                    {/if}
                  {/if}
                </div>
              </div>
            {/each}
            <div bind:this={chatEndEl}></div>
          </div>
        </div>

        <!-- HITL Tier-3 Bottom-Sheet Approval Card -->
        {#if pendingApproval}
          <div class="mx-auto w-full max-w-3xl px-3 pb-2" role="dialog" aria-label="Tool execution approval required">
            <div class="rounded-2xl border-2 border-[var(--aos-warn)]/60 bg-[var(--aos-warn-soft)] p-3.5 text-xs space-y-2.5 shadow-lg">
              <div class="flex items-center justify-between gap-2">
                <span class="font-semibold text-[var(--aos-warn)] flex items-center gap-1.5">
                  <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                    <path d="m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3Z"/><path d="M12 9v4"/><path d="M12 17h.01"/>
                  </svg>
                  <span>Approval Required: <code class="aos-mono">{pendingApproval.tool_name}</code></span>
                </span>
                <span class="aos-mono text-[11px] text-[var(--aos-muted)] aos-tabular">Step #{pendingApproval.step_no}</span>
              </div>
              <pre class="rounded-xl aos-surface border aos-border p-2.5 aos-mono text-[11px] overflow-x-auto">{JSON.stringify(pendingApproval.args, null, 2)}</pre>
              <div class="flex items-center gap-2 justify-end">
                <button
                  type="button"
                  onclick={() => submitApproval(false)}
                  class="rounded-xl border border-[var(--aos-danger)]/50 text-[var(--aos-danger)] px-3 py-1.5 font-medium hover:bg-[var(--aos-danger-soft)] transition-colors"
                >
                  Deny Action
                </button>
                <button
                  type="button"
                  onclick={() => submitApproval(true)}
                  class="rounded-xl bg-[var(--aos-accent)] hover:bg-[var(--aos-accent-hover)] text-[var(--aos-accent-contrast)] px-3.5 py-1.5 font-medium transition-colors"
                >
                  Approve Once
                </button>
              </div>
            </div>
          </div>
        {/if}

        <!-- Floating Error Pop-Up Toast -->
        {#if errorPopup}
          <div class="fixed top-16 right-3 left-3 sm:left-auto sm:w-96 z-50 aos-msg-enter" role="alertdialog" aria-modal="false" aria-live="assertive">
            <div class="rounded-2xl border-2 border-[var(--aos-danger)]/50 aos-surface shadow-2xl p-3.5 text-xs space-y-2.5">
              <div class="flex items-start justify-between gap-2">
                <div class="flex items-start gap-2.5 min-w-0">
                  <span class="h-7 w-7 rounded-xl bg-[var(--aos-danger-soft)] text-[var(--aos-danger)] flex items-center justify-center shrink-0">
                    <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                      <circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/>
                    </svg>
                  </span>
                  <div class="min-w-0">
                    <div class="font-semibold text-[var(--aos-danger)]">{errorPopup.title}</div>
                    <p class="text-[var(--aos-text)] mt-0.5 break-words">{errorPopup.message}</p>
                  </div>
                </div>
                <button
                  type="button"
                  aria-label="Close error pop-up"
                  onclick={dismissErrorPopup}
                  class="h-7 w-7 rounded-lg flex items-center justify-center text-[var(--aos-muted)] hover:bg-[var(--aos-elevated)] shrink-0"
                >
                  <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
                    <path d="M18 6 6 18M6 6l12 12"/>
                  </svg>
                </button>
              </div>
              <div class="flex items-center justify-end gap-2">
                <button
                  type="button"
                  onclick={dismissErrorPopup}
                  class="rounded-xl border aos-border px-3 py-1 font-medium text-[var(--aos-muted)] hover:text-[var(--aos-text)]"
                >
                  Dismiss
                </button>
                {#if errorPopup.retryMsgIdx !== null && errorPopup.retryMsgIdx !== undefined && !streaming}
                  <button
                    type="button"
                    onclick={() => resendAssistantTurn(errorPopup.retryMsgIdx)}
                    class="rounded-xl bg-[var(--aos-accent)] hover:bg-[var(--aos-accent-hover)] text-[var(--aos-accent-contrast)] px-3 py-1 font-semibold flex items-center gap-1"
                  >
                    <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                      <path d="M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16"/><path d="M8 16H3v5"/>
                    </svg>
                    <span>Resend</span>
                  </button>
                {/if}
              </div>
            </div>
          </div>
        {/if}

        <ComposerDock
          bind:promptText
          bind:composerEl
          bind:galleryInputEl
          bind:cameraInputEl
          bind:attachMenuOpen
          pendingAttachments={pendingImages}
          uploadingAttachment={uploadingImage}
          {streaming}
          {thinkingEnabled}
          {toolsEnabled}
          {modelSupportsVision}
          {modelSupportsTools}
          activePersonaLabel={activePersonaEntry?.name || 'Persona'}
          {blockedPendingImages}
          {rateLimitCountdownSec}
          {rateLimitMessage}
          {nimQuota}
          {voiceRecording}
          {voiceInterimText}
          {voiceSupported}
          {voiceError}
          bind:voiceLang
          {autoSpeak}
          onToggleVoiceRecord={toggleVoiceRecording}
          onCancelVoiceRecord={cancelVoiceRecording}
          onToggleAutoSpeak={toggleAutoSpeak}
          onToggleThinking={toggleThinking}
          onToggleTools={toggleTools}
          onOpenPersonas={() => (personasModalOpen = true)}
          onNewChat={createNewConversation}
          onUploadFiles={handleImageFiles}
          onRemoveAttachment={removePendingImage}
          onAutoResize={autoResizeComposer}
          onPaste={handlePaste}
          onKeyDown={handleKeyDown}
          onSend={sendMessage}
          onStop={stopStreaming}
        />
      </main>
    </div>
  {/if}

  <!-- Fullscreen Interactive HTML/SVG Visualizer Console -->
  {#if fullscreenViz}
    <div class="fixed inset-0 z-50 flex flex-col aos-surface" role="dialog" aria-modal="true" aria-label="Fullscreen interactive visualizer">
      <header class="min-h-12 py-1.5 shrink-0 px-3 border-b aos-border aos-header flex flex-wrap items-center justify-between gap-2 text-xs">
        <div class="flex items-center gap-2 min-w-0">
          <span class="h-2.5 w-2.5 rounded-full bg-[var(--aos-accent)] shrink-0"></span>
          <span class="font-semibold">Visualizer</span>
          <span class="hidden sm:inline aos-mono text-[11px] text-[var(--aos-muted)]">Sandboxed Console</span>
        </div>
        <div class="flex items-center gap-1.5 flex-wrap shrink-0">
          <button
            type="button"
            onclick={() => (fullscreenViz = { ...fullscreenViz, showCode: !fullscreenViz.showCode })}
            class="rounded-lg border px-2.5 py-1 font-medium transition-colors {!fullscreenViz.showCode ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)] text-[var(--aos-accent)]' : 'aos-border aos-elevated'}"
          >
            {fullscreenViz.showCode ? 'Preview' : 'View Code'}
          </button>
          <button
            type="button"
            onclick={() => {
              const fid = fullscreenViz.frameId;
              fullscreenViz = { ...fullscreenViz, logs: [], reloadNonce: fullscreenViz.reloadNonce + 1, showCode: false, loading: true };
              setTimeout(() => {
                if (fullscreenViz && fullscreenViz.frameId === fid && fullscreenViz.loading) {
                  fullscreenViz = { ...fullscreenViz, loading: false };
                }
              }, 2500);
            }}
            class="rounded-lg border aos-border aos-elevated px-2.5 py-1 font-medium hover:border-[var(--aos-accent)]"
          >
            Restart
          </button>
          <button
            type="button"
            onclick={() => (fullscreenViz = { ...fullscreenViz, showConsole: !fullscreenViz.showConsole })}
            class="rounded-lg border px-2.5 py-1 font-medium aos-tabular {fullscreenViz.showConsole ? 'border-[var(--aos-signal)] text-[var(--aos-signal)] bg-[var(--aos-signal-soft)]' : 'aos-border aos-elevated'}"
          >
            Console ({fullscreenViz.logs.length})
          </button>
          <button
            type="button"
            onclick={() => copyTextSafely(fullscreenViz.rawHtml)}
            class="rounded-lg border aos-border aos-elevated px-2.5 py-1 font-medium hover:border-[var(--aos-accent)]"
          >
            Copy
          </button>
          <button
            type="button"
            onclick={() => (fullscreenViz = null)}
            class="rounded-lg bg-[var(--aos-accent)] text-[var(--aos-accent-contrast)] px-3 py-1 font-semibold"
          >
            Exit
          </button>
        </div>
      </header>

      <div class="flex-1 min-h-0 flex flex-col relative">
        {#if fullscreenViz.showCode}
          <pre class="flex-1 overflow-auto p-4 aos-mono text-xs bg-[var(--aos-code)] text-[var(--aos-code-text)] m-0">{fullscreenViz.rawHtml}</pre>
        {:else}
          {#if fullscreenViz.loading}
            <div class="aos-viz-loader">
              <div class="aos-viz-spinner" aria-hidden="true"></div>
              <span>Executing visualizer code…</span>
            </div>
          {/if}
          {#key fullscreenViz.reloadNonce}
            <iframe
              sandbox="allow-scripts"
              title="Fullscreen Interactive HTML Console"
              onload={() => {
                if (fullscreenViz) fullscreenViz = { ...fullscreenViz, loading: false };
              }}
              srcdoc={buildSandboxedSrcdoc(fullscreenViz.rawHtml, darkMode, fullscreenViz.frameId, window.location.origin)}
              class="flex-1 w-full h-full border-0 bg-transparent"
            ></iframe>
          {/key}
        {/if}

        {#if fullscreenViz.showConsole}
          <div class="h-36 shrink-0 border-t aos-border bg-[#090d13] text-[#9da7b3] p-3 aos-mono text-xs overflow-y-auto space-y-1">
            {#if fullscreenViz.logs.length === 0}
              <div class="text-[var(--aos-muted)]">No console output yet.</div>
            {:else}
              {#each fullscreenViz.logs as entry, lIdx (lIdx)}
                <div class={entry.level === 'error' ? 'aos-viz-log-err' : entry.level === 'warn' ? 'aos-viz-log-warn' : ''}>
                  [{entry.level}] {entry.text}
                </div>
              {/each}
            {/if}
          </div>
        {/if}
      </div>
    </div>
  {/if}

  <SourcesModal items={sourcesModalItems} onClose={() => (sourcesModalItems = null)} />
  <PromptTreeModal tree={promptTreeModal} onClose={() => (promptTreeModal = null)} />
  <PersonasModal
    open={personasModalOpen}
    {personas}
    {activePersonaId}
    {evolutionLog}
    busy={personasBusy}
    onSelect={(pid) => selectPersona(pid)}
    onResolveEvolution={resolvePersonaEvolution}
    onRollback={rollbackPersonaDrift}
    onClose={() => (personasModalOpen = false)}
  />
  <ExtensionsModal
    open={extensionsModalOpen}
    busy={extensionsBusy}
    statusMessage={extensionsStatus}
    errorMessage={extensionsError}
    bind:defaultMode={extDefaultMode}
    bind:quizEnabled={extQuizEnabled}
    canUseStdioMcp={extCanUseStdioMcp}
    bind:plugins={extPlugins}
    bind:mcpServers={extMcpServers}
    {discoveredToolsByServer}
    onSave={saveExtensionsConfig}
    onInstallPlugin={installDeclarativePlugin}
    onUninstallPlugin={uninstallCustomPlugin}
    onDiscoverMcp={discoverMcpServer}
    onClose={() => (extensionsModalOpen = false)}
  />
</div>
