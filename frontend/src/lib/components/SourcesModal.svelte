<script>
  import { extractDomain } from '../promptTree.js';

  let { items = null, onClose = () => {} } = $props();
</script>

{#if items}
  <div
    class="fixed inset-0 z-50 bg-black/50 flex items-end sm:items-center justify-center p-3"
    role="dialog"
    aria-modal="true"
    aria-label="Sources"
  >
    <div class="w-full max-w-lg rounded-2xl border aos-border aos-surface shadow-2xl p-4 space-y-3 max-h-[75vh] flex flex-col">
      <div class="flex items-center justify-between gap-2">
        <div class="text-sm font-semibold">Scanned Sources ({items.length})</div>
        <button
          type="button"
          onclick={onClose}
          class="rounded-lg border aos-border px-2.5 py-1 text-xs"
        >
          Close
        </button>
      </div>
      <div class="overflow-y-auto space-y-2 pr-1">
        {#each items as src, sIdx (sIdx)}
          {@const dom = extractDomain(src.url || src.title)}
          {#if src.url}
            <a
              href={src.url}
              target="_blank"
              rel="noopener noreferrer"
              class="block rounded-xl border aos-border aos-elevated p-3 hover:border-[var(--aos-signal)] transition-colors space-y-1 text-xs"
            >
              <div class="flex items-center gap-2">
                <span class="rounded-md px-1.5 py-0.5 text-[10px] font-semibold bg-[var(--aos-signal-soft)] text-[var(--aos-signal)]">{dom}</span>
                <span class="font-medium truncate">{src.title || dom}</span>
              </div>
              <div class="aos-mono text-[10px] text-[var(--aos-signal)] break-all">{src.url}</div>
              {#if src.detail}
                <div class="text-[11px] text-[var(--aos-muted)]">{src.detail}</div>
              {/if}
            </a>
          {:else}
            <div class="rounded-xl border aos-border aos-elevated p-3 space-y-1 text-xs">
              <div class="flex items-center gap-2">
                <span class="rounded-md px-1.5 py-0.5 text-[10px] font-semibold bg-[var(--aos-accent-soft)] text-[var(--aos-accent)]">{src.type}</span>
                <span class="font-medium">{src.title}</span>
              </div>
              {#if src.detail}
                <div class="text-[11px] text-[var(--aos-muted)]">{src.detail}</div>
              {/if}
            </div>
          {/if}
        {/each}
      </div>
    </div>
  </div>
{/if}
