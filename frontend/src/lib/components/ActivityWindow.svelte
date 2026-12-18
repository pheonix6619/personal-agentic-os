<script>
  let { msg, activityItems = [], expanded = false, onToggle = () => {} } = $props();
</script>

{#if msg.status === 'streaming' && activityItems.length > 0}
  <div
    class="mb-2.5 rounded-xl border border-[var(--aos-accent)]/35 bg-[var(--aos-elevated)] p-2.5 max-h-36 overflow-y-auto space-y-1.5"
    aria-live="polite"
  >
    {#each activityItems as act (act.key)}
      <div class="flex items-start gap-2 text-xs">
        {#if act.active}
          <span class="mt-1 h-2 w-2 rounded-full bg-[var(--aos-accent)] animate-pulse shrink-0"></span>
        {:else}
          <span class="mt-1 h-2 w-2 rounded-full bg-[var(--aos-signal)] shrink-0"></span>
        {/if}
        <div class="min-w-0 flex-1">
          <span class="font-semibold text-[var(--aos-text)]">{act.phase}</span>
          <span class="ml-1.5 text-[11px] text-[var(--aos-muted)] break-words">{act.detail}</span>
        </div>
      </div>
    {/each}
    {#if msg.thinking_text}
      <div class="rounded-lg aos-surface border aos-border px-2 py-1 text-[11px] text-[var(--aos-muted)] whitespace-pre-wrap break-words max-h-20 overflow-y-auto aos-mono">
        {msg.thinking_text}
      </div>
    {/if}
  </div>
{:else if msg.status !== 'streaming' && (msg.thinking_text || (msg.tool_runs && msg.tool_runs.length > 0))}
  <div class="mb-2">
    <button
      type="button"
      onclick={onToggle}
      class="inline-flex items-center gap-1.5 rounded-full border aos-border aos-elevated px-2.5 py-0.5 text-[11px] font-medium text-[var(--aos-muted)] hover:text-[var(--aos-text)] hover:border-[var(--aos-accent)] transition-colors aos-tabular"
    >
      <span>
        {msg.thinking_text ? 'Thought' : ''}{msg.thinking_text && msg.tool_runs?.length ? ' & ' : ''}{msg.tool_runs?.length ? `${msg.tool_runs.length} tool${msg.tool_runs.length > 1 ? 's' : ''}` : ''} · tap to review
      </span>
    </button>
    {#if expanded}
      <div class="mt-1.5 max-h-40 overflow-y-auto space-y-1.5 rounded-xl border aos-border aos-elevated p-2.5">
        {#if msg.thinking_text}
          <div class="text-[11px] text-[var(--aos-muted)] whitespace-pre-wrap break-words aos-mono border-b aos-border pb-2">
            {msg.thinking_text}
          </div>
        {/if}
        {#each msg.tool_runs || [] as tr (tr.step_no)}
          <div class="rounded-lg aos-surface border aos-border p-2 text-[11px] aos-mono">
            <div class="flex items-center justify-between gap-2 text-[var(--aos-accent)] aos-tabular">
              <span>#{tr.step_no} {tr.tool_name}</span>
              <span>{tr.status}{tr.duration_ms ? ` (${tr.duration_ms} ms)` : ''}</span>
            </div>
            {#if tr.output_preview}
              <div class="mt-1 text-[var(--aos-muted)] whitespace-pre-wrap break-words max-h-24 overflow-y-auto">
                {tr.output_preview}
              </div>
            {/if}
          </div>
        {/each}
      </div>
    {/if}
  </div>
{/if}
