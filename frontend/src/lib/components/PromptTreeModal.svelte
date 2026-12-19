<script>
  let { tree = null, onClose = () => {} } = $props();
</script>

{#if tree}
  <div
    class="fixed inset-0 z-50 bg-black/50 flex items-end sm:items-center justify-center p-3"
    role="dialog"
    aria-modal="true"
    aria-label="Prompt structure tree"
  >
    <div class="w-full max-w-lg rounded-2xl border aos-border aos-surface shadow-2xl p-4 space-y-3 max-h-[75vh] flex flex-col">
      <div class="flex items-center justify-between gap-2">
        <div class="text-sm font-semibold">Prompt Structure Tree</div>
        <button
          type="button"
          onclick={onClose}
          class="rounded-lg border aos-border px-2.5 py-1 text-xs"
        >
          Close
        </button>
      </div>
      <div class="overflow-y-auto space-y-2 text-xs">
        <div class="rounded-xl border border-[var(--aos-accent)]/40 bg-[var(--aos-accent-soft)] p-3">
          <div class="text-[10px] uppercase tracking-wider font-semibold text-[var(--aos-accent)]">
            {tree.intent || 'prompt'}
          </div>
          <div class="font-medium mt-1 break-words">{tree.root || tree.root_label || ''}</div>
        </div>
        {#each tree.branches || [] as branch, bIdx (bIdx)}
          <div class="ml-3 pl-3 border-l-2 border-[var(--aos-accent)]/40 rounded-r-xl aos-elevated p-2.5 space-y-1">
            <div class="flex items-center gap-2">
              <span class="rounded px-1.5 py-0.5 text-[10px] font-semibold bg-[var(--aos-signal-soft)] text-[var(--aos-signal)] uppercase">
                {branch.kind || 'subtask'}
              </span>
              <span class="font-medium text-[var(--aos-text)]">{branch.label}</span>
            </div>
            {#each branch.children || [] as leaf, lIdx (lIdx)}
              <div class="ml-2 text-[11px] text-[var(--aos-muted)]">&bull; {leaf.label || leaf}</div>
            {/each}
          </div>
        {/each}
      </div>
    </div>
  </div>
{/if}
