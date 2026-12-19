<script>
  let {
    open = false,
    personas = [],
    activePersonaId = 'jarvis',
    evolutionLog = [],
    busy = false,
    onSelect = () => {},
    onResolveEvolution = () => {},
    onRollback = () => {},
    onClose = () => {},
  } = $props();

  let activePersona = $derived(personas.find((p) => p.id === activePersonaId) || personas[0] || null);
  let pendingLogs = $derived(evolutionLog.filter((l) => l.status === 'pending'));
</script>

{#if open}
  <div
    class="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/55 p-0 sm:p-4"
    role="dialog"
    aria-modal="true"
    aria-label="Select active persona"
  >
    <button
      type="button"
      aria-label="Close personas dialog"
      onclick={onClose}
      class="absolute inset-0 cursor-default"
    ></button>
    <div class="relative z-10 w-full sm:max-w-lg max-h-[82dvh] flex flex-col rounded-t-3xl sm:rounded-3xl border aos-border aos-surface shadow-2xl overflow-hidden">
      <div class="p-4 border-b aos-border flex items-center justify-between gap-2 shrink-0">
        <div>
          <h3 class="text-sm font-semibold">Active Persona</h3>
          <p class="text-[11px] text-[var(--aos-muted)]">Persists permanently across reloads and new conversations</p>
        </div>
        <button
          type="button"
          onclick={onClose}
          class="rounded-lg border aos-border px-2.5 py-1 text-xs"
        >
          Done
        </button>
      </div>

      <div class="overflow-y-auto p-4 space-y-3 text-xs">
        <div class="grid gap-2">
          {#each personas as persona (persona.id)}
            <button
              type="button"
              disabled={busy}
              onclick={() => onSelect(persona.id)}
              class="w-full text-left rounded-2xl border p-3 transition-colors space-y-1 {persona.id === activePersonaId
                ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)]'
                : 'aos-border aos-elevated hover:border-[var(--aos-accent)]/60'}"
            >
              <div class="flex items-center justify-between gap-2">
                <div class="flex items-center gap-2">
                  <span
                    class="h-2.5 w-2.5 rounded-full shrink-0"
                    style={`background:${persona.ui_accent || '#14B8A6'}`}
                  ></span>
                  <span class="font-semibold text-[var(--aos-text)]">{persona.name}</span>
                  {#if !persona.is_built_in}
                    <span class="rounded px-1.5 py-0.5 text-[10px] aos-surface border aos-border">custom</span>
                  {/if}
                </div>
                {#if persona.id === activePersonaId}
                  <span class="text-[11px] font-semibold text-[var(--aos-accent)]">Selected</span>
                {/if}
              </div>
              {#if persona.description}
                <p class="text-[11px] text-[var(--aos-muted)] line-clamp-2">{persona.description}</p>
              {/if}
            </button>
          {/each}
        </div>

        {#if pendingLogs.length > 0}
          <div class="rounded-2xl border border-[var(--aos-warn)]/45 bg-[var(--aos-warn-soft)] p-3 space-y-2">
            <div class="font-semibold text-[var(--aos-warn)]">Pending Persona Evolution ({pendingLogs.length})</div>
            {#each pendingLogs as entry (entry.id)}
              <div class="rounded-xl aos-surface border aos-border p-2.5 flex items-center justify-between gap-2">
                <div class="min-w-0">
                  <div class="font-medium truncate">{entry.persona_id}: {entry.slider_key || entry.slider_name}</div>
                  <div class="text-[11px] text-[var(--aos-muted)]">{entry.reason || ''}</div>
                </div>
                <div class="flex items-center gap-1.5 shrink-0">
                  <button
                    type="button"
                    onclick={() => onResolveEvolution(entry.persona_id, entry.id, false)}
                    class="rounded-lg border aos-border px-2 py-1 text-[11px]"
                  >
                    Reject
                  </button>
                  <button
                    type="button"
                    onclick={() => onResolveEvolution(entry.persona_id, entry.id, true)}
                    class="rounded-lg bg-[var(--aos-accent)] text-[var(--aos-accent-contrast)] px-2 py-1 text-[11px] font-medium"
                  >
                    Approve
                  </button>
                </div>
              </div>
            {/each}
          </div>
        {/if}

        {#if activePersona}
          <div class="rounded-2xl border aos-border aos-elevated p-3 flex items-center justify-between gap-2">
            <div class="min-w-0">
              <div class="font-medium">Persona Temp Hint: {activePersona.temperature_hint}</div>
              <div class="text-[11px] text-[var(--aos-muted)] truncate">
                {activePersona.compiled_instructions?.slice(0, 120) || 'Markdown core active'}
              </div>
            </div>
            <button
              type="button"
              disabled={busy}
              onclick={() => onRollback(activePersona.id)}
              class="shrink-0 rounded-lg border aos-border px-2.5 py-1 text-[11px] hover:border-[var(--aos-accent)]"
            >
              Rollback Drift
            </button>
          </div>
        {/if}
      </div>
    </div>
  </div>
{/if}
