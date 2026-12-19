<script>
  let {
    promptText = $bindable(''),
    composerEl = $bindable(null),
    galleryInputEl = $bindable(null),
    cameraInputEl = $bindable(null),
    pendingAttachments = [],
    uploadingAttachment = false,
    streaming = false,
    thinkingEnabled = true,
    toolsEnabled = true,
    modelSupportsVision = true,
    modelSupportsTools = true,
    attachMenuOpen = $bindable(false),
    activePersonaLabel = 'J.A.R.V.I.S.',
    blockedPendingImages = false,
    rateLimitCountdownSec = 0,
    rateLimitMessage = '',
    nimQuota = null,
    voiceRecording = false,
    voiceInterimText = '',
    voiceSupported = false,
    voiceError = '',
    voiceLang = $bindable('en-IN'),
    autoSpeak = false,
    onToggleVoiceRecord = () => {},
    onCancelVoiceRecord = () => {},
    onToggleAutoSpeak = () => {},
    onToggleThinking = () => {},
    onToggleTools = () => {},
    onOpenPersonas = () => {},
    onNewChat = () => {},
    onUploadFiles = () => {},
    onRemoveAttachment = () => {},
    onAutoResize = () => {},
    onPaste = () => {},
    onKeyDown = () => {},
    onSend = () => {},
    onStop = () => {},
  } = $props();

  let docInputEl = $state(null);
</script>

<footer class="shrink-0 border-t aos-border aos-surface p-2.5 sm:p-3 aos-safe-bottom">
  <div class="max-w-3xl mx-auto space-y-2">
    {#if pendingAttachments.length > 0}
      <div class="flex flex-wrap gap-2">
        {#each pendingAttachments as att (att.id)}
          <button
          type="button"
          disabled={streaming}
          onclick={onToggleAutoSpeak}
          aria-pressed={autoSpeak}
          title="Auto-speak completed replies"
          class="h-8 rounded-lg border px-2 text-xs font-medium transition-colors flex items-center gap-1 {autoSpeak
            ? 'border-[var(--aos-signal)] bg-[var(--aos-signal-soft)] text-[var(--aos-signal)]'
            : 'aos-border aos-elevated text-[var(--aos-muted)]'}"
        >
          <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/>
          </svg>
          <span class="hidden sm:inline">Speak</span>
        </button>

        <button
          type="button"
          disabled={streaming || !voiceSupported}
          onclick={onToggleVoiceRecord}
          aria-pressed={voiceRecording}
          title={voiceSupported ? 'Voice input (on-device / browser speech)' : 'Voice input not supported in this browser'}
          class="h-8 w-8 rounded-lg border flex items-center justify-center transition-colors {voiceRecording
            ? 'border-[var(--aos-danger)] bg-[var(--aos-danger)]/15 text-[var(--aos-danger)]'
            : 'aos-border hover:bg-[var(--aos-elevated)]'} {voiceSupported ? '' : 'opacity-45'}"
        >
          <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><line x1="12" y1="19" x2="12" y2="22"/>
          </svg>
        </button>

        <div class="relative">
            {#if att.isPdf}
              <div class="h-16 px-3 rounded-xl border aos-border aos-elevated flex items-center gap-2 text-xs max-w-[180px]">
                <span class="rounded px-1.5 py-0.5 text-[10px] font-bold bg-[var(--aos-accent-soft)] text-[var(--aos-accent)]">PDF</span>
                <div class="min-w-0">
                  <div class="truncate font-medium">{att.filename}</div>
                  <div class="text-[10px] text-[var(--aos-muted)]">{att.pageCount || 1} p</div>
                </div>
              </div>
            {:else}
              <img
                src={att.previewUrl}
                alt={att.filename}
                width="64"
                height="64"
                class="h-16 w-16 rounded-xl object-cover border aos-border"
              />
              <span class="absolute bottom-0.5 left-0.5 rounded bg-black/75 px-1 text-[10px] text-white aos-tabular">
                {Math.round((att.nimBytes || 0) / 1024)}KB
              </span>
            {/if}
            <button
              type="button"
              aria-label={`Remove ${att.filename}`}
              onclick={() => onRemoveAttachment(att.id)}
              class="absolute -top-1.5 -right-1.5 h-5 w-5 rounded-full bg-[var(--aos-danger)] text-white flex items-center justify-center"
            >
              <svg class="w-3 h-3" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true">
                <path d="M18 6 6 18M6 6l12 12"/>
              </svg>
            </button>
          </div>
        {/each}
      </div>
    {/if}

    <div class="flex items-center justify-between gap-2 relative flex-wrap">
      <div class="flex items-center gap-1.5 flex-wrap">
        <button
          type="button"
          disabled={streaming}
          aria-pressed={thinkingEnabled}
          onclick={onToggleThinking}
          class="h-8 rounded-lg border px-2.5 text-xs font-medium transition-colors flex items-center gap-1.5 {thinkingEnabled
            ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)] text-[var(--aos-accent)]'
            : 'aos-border aos-elevated text-[var(--aos-muted)]'}"
        >
          <span>Think</span>
        </button>
        <button
          type="button"
          disabled={streaming || !modelSupportsTools}
          aria-pressed={toolsEnabled && modelSupportsTools}
          title={!modelSupportsTools ? 'Selected model does not support Tools' : 'Toggle agent tool execution'}
          onclick={onToggleTools}
          class="h-8 rounded-lg border px-2.5 text-xs font-medium transition-colors flex items-center gap-1.5 {toolsEnabled && modelSupportsTools
            ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)] text-[var(--aos-accent)]'
            : 'aos-border aos-elevated text-[var(--aos-muted)]'} {modelSupportsTools ? '' : 'aos-cap-disabled'}"
        >
          <span>Tools</span>
        </button>
        <button
          type="button"
          disabled={streaming}
          onclick={onOpenPersonas}
          class="h-8 rounded-lg border aos-border aos-elevated px-2.5 text-xs font-medium hover:border-[var(--aos-accent)] transition-colors flex items-center gap-1.5 max-w-[140px]"
          title="Select persistent active persona"
        >
          <span class="truncate">{activePersonaLabel}</span>
        </button>
      </div>

      <div class="flex items-center gap-1.5">
        <button
          type="button"
          disabled={streaming}
          onclick={onNewChat}
          aria-label="Start new chat"
          class="h-8 rounded-lg border aos-border px-2.5 text-xs font-medium hover:border-[var(--aos-accent)] hover:text-[var(--aos-accent)] disabled:opacity-50 transition-colors flex items-center gap-1"
        >
          <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true">
            <path d="M12 5v14M5 12h14"/>
          </svg>
          <span>New Chat</span>
        </button>

        <input
          bind:this={galleryInputEl}
          type="file"
          accept="image/*"
          multiple
          class="hidden"
          onchange={(e) => onUploadFiles(e.target.files)}
        />
        <input
          bind:this={cameraInputEl}
          type="file"
          accept="image/*"
          capture="environment"
          class="hidden"
          onchange={(e) => onUploadFiles(e.target.files)}
        />
        <input
          bind:this={docInputEl}
          type="file"
          accept="application/pdf,.pdf"
          class="hidden"
          onchange={(e) => onUploadFiles(e.target.files)}
        />

        <button
          type="button"
          disabled={streaming}
          onclick={onToggleAutoSpeak}
          aria-pressed={autoSpeak}
          title="Auto-speak completed replies"
          class="h-8 rounded-lg border px-2 text-xs font-medium transition-colors flex items-center gap-1 {autoSpeak
            ? 'border-[var(--aos-signal)] bg-[var(--aos-signal-soft)] text-[var(--aos-signal)]'
            : 'aos-border aos-elevated text-[var(--aos-muted)]'}"
        >
          <svg class="w-3.5 h-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/>
          </svg>
          <span class="hidden sm:inline">Speak</span>
        </button>

        <button
          type="button"
          disabled={streaming || !voiceSupported}
          onclick={onToggleVoiceRecord}
          aria-pressed={voiceRecording}
          title={voiceSupported ? 'Voice input (on-device / browser speech)' : 'Voice input not supported in this browser'}
          class="h-8 w-8 rounded-lg border flex items-center justify-center transition-colors {voiceRecording
            ? 'border-[var(--aos-danger)] bg-[var(--aos-danger)]/15 text-[var(--aos-danger)]'
            : 'aos-border hover:bg-[var(--aos-elevated)]'} {voiceSupported ? '' : 'opacity-45'}"
        >
          <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><line x1="12" y1="19" x2="12" y2="22"/>
          </svg>
        </button>

        <div class="relative">
          <button
            type="button"
            aria-label="Attach photo, camera, or PDF"
            aria-expanded={attachMenuOpen}
            disabled={uploadingAttachment || streaming}
            onclick={() => (attachMenuOpen = !attachMenuOpen)}
            class="h-8 w-8 rounded-lg border aos-border flex items-center justify-center hover:bg-[var(--aos-elevated)] transition-colors"
          >
            <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="m21.44 11.05-9.19 9.19a6 6 0 0 1-8.49-8.49l8.57-8.57A4 4 0 1 1 18 8.84l-8.59 8.57a2 2 0 0 1-2.83-2.83l8.49-8.48"/>
            </svg>
          </button>
          {#if attachMenuOpen}
            <div class="absolute right-0 bottom-10 z-30 w-48 rounded-xl border aos-border aos-surface shadow-xl p-1.5 space-y-1 text-xs">
              <button
                type="button"
                disabled={!modelSupportsVision}
                onclick={() => {
                  attachMenuOpen = false;
                  galleryInputEl?.click();
                }}
                class="w-full rounded-lg px-2.5 py-2 text-left hover:bg-[var(--aos-elevated)] flex items-center justify-between gap-2 disabled:opacity-45"
              >
                <span>Photo Gallery</span>
                {#if !modelSupportsVision}
                  <span class="text-[10px] text-[var(--aos-muted)]">vision only</span>
                {/if}
              </button>
              <button
                type="button"
                disabled={!modelSupportsVision}
                onclick={() => {
                  attachMenuOpen = false;
                  cameraInputEl?.click();
                }}
                class="w-full rounded-lg px-2.5 py-2 text-left hover:bg-[var(--aos-elevated)] flex items-center justify-between gap-2 disabled:opacity-45"
              >
                <span>Camera</span>
              </button>
              <button
                type="button"
                onclick={() => {
                  attachMenuOpen = false;
                  docInputEl?.click();
                }}
                class="w-full rounded-lg px-2.5 py-2 text-left hover:bg-[var(--aos-elevated)] flex items-center gap-2"
              >
                <span>PDF / Document</span>
              </button>
            </div>
          {/if}
        </div>
      </div>
    </div>

    {#if rateLimitCountdownSec > 0}
      <div class="rounded-xl border border-[var(--aos-warn)]/40 bg-[var(--aos-warn-soft)] px-3 py-1.5 text-[11px] text-[var(--aos-warn)] flex items-center justify-between gap-2">
        <span>{rateLimitMessage || 'NVIDIA NIM rate-limit guard active.'}</span>
        <span class="font-semibold aos-tabular shrink-0">Retry in {rateLimitCountdownSec}s</span>
      </div>
    {:else if nimQuota && nimQuota.rpm_used > 0}
      <div class="flex justify-end">
        <span class="text-[10px] text-[var(--aos-muted)] aos-tabular">
          NIM quota {nimQuota.rpm_used}/{nimQuota.rpm_limit} rpm
        </span>
      </div>
    {/if}

    {#if voiceRecording}
      <div class="rounded-xl border border-[var(--aos-danger)]/40 bg-[var(--aos-danger)]/10 px-3 py-2 text-xs flex items-center justify-between gap-2">
        <div class="min-w-0 flex items-center gap-2">
          <span class="h-2.5 w-2.5 rounded-full bg-[var(--aos-danger)] animate-pulse shrink-0"></span>
          <span class="font-medium shrink-0">Listening ({voiceLang})</span>
          {#if voiceInterimText}
            <span class="text-[var(--aos-muted)] truncate italic">{voiceInterimText}</span>
          {/if}
        </div>
        <div class="flex items-center gap-1.5 shrink-0">
          <select bind:value={voiceLang} aria-label="Voice language" class="rounded-lg border aos-border aos-surface px-1.5 py-0.5 text-[11px]">
            <option value="en-IN">en-IN</option>
            <option value="en-US">en-US</option>
            <option value="te-IN">te-IN</option>
          </select>
          <button type="button" onclick={onCancelVoiceRecord} class="rounded-lg border aos-border px-2 py-0.5 text-[11px]">Cancel</button>
          <button type="button" onclick={onToggleVoiceRecord} class="rounded-lg bg-[var(--aos-accent)] text-[var(--aos-accent-contrast)] px-2 py-0.5 text-[11px] font-medium">Done</button>
        </div>
      </div>
    {:else if voiceError}
      <div class="rounded-xl border border-[var(--aos-warn)]/40 bg-[var(--aos-warn-soft)] px-3 py-1.5 text-[11px] text-[var(--aos-warn)]">
        {voiceError}
      </div>
    {/if}

    {#if blockedPendingImages}
      <div class="rounded-xl border border-[var(--aos-warn)]/40 bg-[var(--aos-warn-soft)] px-3 py-1.5 text-[11px] text-[var(--aos-warn)]">
        Selected model does not support images. Switch to Auto / a Vision model or remove attached image(s).
      </div>
    {/if}

    <div class="flex items-end gap-2">
      <label for="chat-composer" class="sr-only">Message input</label>
      <textarea
        id="chat-composer"
        bind:this={composerEl}
        rows="1"
        autocomplete="off"
        bind:value={promptText}
        oninput={onAutoResize}
        onpaste={onPaste}
        onkeydown={onKeyDown}
        placeholder={uploadingAttachment
          ? 'Processing & uploading attachment…'
          : 'Ask anything, enable Tools, or attach…'}
        class="flex-1 min-w-0 min-h-[42px] resize-none rounded-xl border aos-border aos-elevated px-3 py-2 text-sm leading-snug max-h-36 overflow-y-auto"
      ></textarea>

      {#if streaming}
        <button
          type="button"
          onclick={onStop}
          class="shrink-0 h-10 rounded-xl bg-[var(--aos-danger)] text-white px-3.5 text-xs font-medium"
        >
          Stop
        </button>
      {:else}
        <button
          type="button"
          disabled={uploadingAttachment || blockedPendingImages || rateLimitCountdownSec > 0}
          onclick={onSend}
          class="shrink-0 h-10 rounded-xl bg-[var(--aos-accent)] hover:bg-[var(--aos-accent-hover)] disabled:opacity-50 text-[var(--aos-accent-contrast)] px-4 text-xs font-medium transition-colors aos-tabular"
        >
          {rateLimitCountdownSec > 0 ? `Wait ${rateLimitCountdownSec}s` : 'Send'}
        </button>
      {/if}
    </div>
  </div>
</footer>
