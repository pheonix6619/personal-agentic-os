<script>
  let {
    open = false,
    busy = false,
    statusMessage = '',
    errorMessage = '',
    defaultMode = $bindable('agent'),
    quizEnabled = $bindable(true),
    canUseStdioMcp = false,
    plugins = $bindable([]),
    mcpServers = $bindable([]),
    discoveredToolsByServer = {},
    onClose = () => {},
    onSave = () => {},
    onInstallPlugin = () => {},
    onUninstallPlugin = () => {},
    onDiscoverMcp = () => {},
  } = $props();

  let activeCategory = $state('all');
  let showAddMcp = $state(false);
  let showInstallPlugin = $state(false);

  let mcpName = $state('');
  let mcpUrl = $state('');
  let mcpTransport = $state('http');
  let mcpReadOnly = $state(true);
  let mcpAuthToken = $state('');

  let plgId = $state('');
  let plgName = $state('');
  let plgDesc = $state('');
  let plgRepo = $state('');
  let plgLicense = $state('MIT');
  let plgCategory = $state('productivity');
  let plgMcpUrl = $state('');

  let categories = $derived(['all', ...new Set(plugins.map((p) => p.category || 'other'))]);
  let filteredPlugins = $derived(
    activeCategory === 'all' ? plugins : plugins.filter((p) => (p.category || 'other') === activeCategory)
  );

  function addMcpServer(e) {
    e.preventDefault();
    if (!mcpName.trim() || !mcpUrl.trim()) return;
    const slug = mcpName.trim().toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '') || `mcp_${Date.now()}`;
    mcpServers = [
      ...mcpServers,
      {
        id: `${slug}_${Date.now().toString(36).slice(-4)}`,
        name: mcpName.trim(),
        url: mcpUrl.trim(),
        transport: mcpTransport,
        enabled: true,
        read_only: mcpReadOnly,
        auth_header_name: 'Authorization',
        auth_token: mcpAuthToken.trim(),
        has_auth: Boolean(mcpAuthToken.trim()),
      },
    ];
    mcpName = '';
    mcpUrl = '';
    mcpAuthToken = '';
    showAddMcp = false;
  }

  function removeMcp(id) {
    mcpServers = mcpServers.filter((m) => m.id !== id);
  }

  function submitInstallPlugin(e) {
    e.preventDefault();
    if (!plgId.trim() || !plgName.trim()) return;
    onInstallPlugin({
      id: plgId.trim(),
      name: plgName.trim(),
      description: plgDesc.trim(),
      repository: plgRepo.trim(),
      license: plgLicense.trim() || 'MIT',
      category: plgCategory,
      mcp_url: plgMcpUrl.trim(),
    });
    plgId = '';
    plgName = '';
    plgDesc = '';
    plgRepo = '';
    plgMcpUrl = '';
    showInstallPlugin = false;
  }
</script>

{#if open}
  <div
    class="fixed inset-0 z-50 bg-black/55 flex items-end sm:items-center justify-center p-2.5 sm:p-4"
    role="dialog"
    aria-modal="true"
    aria-label="Plugins and MCP Hub"
  >
    <div class="w-full max-w-2xl rounded-2xl border aos-border aos-surface shadow-2xl flex flex-col max-h-[86vh]">
      <div class="p-3.5 border-b aos-border flex items-center justify-between gap-2">
        <div>
          <h2 class="text-sm font-semibold">Plugins &amp; MCP Ecosystem</h2>
          <p class="text-[11px] text-[var(--aos-muted)]">
            {plugins.filter((p) => p.enabled).length}/{plugins.length} plugins enabled &middot; {mcpServers.length} MCP server(s)
          </p>
        </div>
        <div class="flex items-center gap-2">
          <button
            type="button"
            disabled={busy}
            onclick={onSave}
            class="rounded-xl bg-[var(--aos-accent)] text-[var(--aos-accent-contrast)] px-3 py-1.5 text-xs font-medium disabled:opacity-50"
          >
            {busy ? 'Saving…' : 'Save'}
          </button>
          <button
            type="button"
            onclick={onClose}
            class="rounded-xl border aos-border px-2.5 py-1.5 text-xs hover:bg-[var(--aos-elevated)]"
          >
            Close
          </button>
        </div>
      </div>

      <div class="flex-1 overflow-y-auto p-3.5 space-y-4 text-xs">
        {#if errorMessage}
          <div class="rounded-xl border border-[var(--aos-danger)]/40 bg-[var(--aos-danger-soft)] px-3 py-2 text-[var(--aos-danger)]">
            {errorMessage}
          </div>
        {/if}
        {#if statusMessage}
          <div class="rounded-xl border border-[var(--aos-signal)]/40 bg-[var(--aos-signal-soft)] px-3 py-2 text-[var(--aos-signal)]">
            {statusMessage}
          </div>
        {/if}

        <div class="flex flex-wrap items-center justify-between gap-2 rounded-xl border aos-border aos-elevated p-2.5">
          <div class="flex items-center gap-2">
            <span class="font-medium">Default Mode:</span>
            <select bind:value={defaultMode} class="rounded-lg border aos-border aos-surface px-2 py-1 text-xs">
              <option value="chat">Chat</option>
              <option value="agent">Agent Tools</option>
            </select>
          </div>
          <label class="flex items-center gap-2 cursor-pointer">
            <input type="checkbox" bind:checked={quizEnabled} class="accent-[var(--aos-accent)]" />
            <span>Interactive Quizzes (`aos-quiz`)</span>
          </label>
        </div>

        <!-- MCP Servers -->
        <section class="space-y-2">
          <div class="flex items-center justify-between">
            <h3 class="font-semibold text-[13px]">MCP Servers (Streamable HTTP / SSE{canUseStdioMcp ? ' / Owner stdio' : ''})</h3>
            <button
              type="button"
              onclick={() => (showAddMcp = !showAddMcp)}
              class="rounded-lg border border-[var(--aos-signal)]/40 bg-[var(--aos-signal-soft)] text-[var(--aos-signal)] px-2.5 py-1 text-[11px] font-medium"
            >
              {showAddMcp ? 'Cancel' : '+ Attach MCP'}
            </button>
          </div>

          {#if showAddMcp}
            <form onsubmit={addMcpServer} class="rounded-xl border aos-border aos-elevated p-3 space-y-2">
              <div class="grid gap-2 sm:grid-cols-2">
                <input bind:value={mcpName} placeholder="Server name (e.g. Context7)" required class="rounded-lg border aos-border aos-surface px-2.5 py-1.5" />
                <select bind:value={mcpTransport} class="rounded-lg border aos-border aos-surface px-2.5 py-1.5">
                  <option value="http">Streamable HTTP</option>
                  <option value="sse">SSE</option>
                  {#if canUseStdioMcp}
                    <option value="stdio">stdio (Owner only)</option>
                  {/if}
                </select>
              </div>
              <input
                bind:value={mcpUrl}
                placeholder={mcpTransport === 'stdio' ? 'npx -y @modelcontextprotocol/server-time' : 'https://mcp.example.com/mcp'}
                required
                class="w-full rounded-lg border aos-border aos-surface px-2.5 py-1.5 aos-mono"
              />
              <div class="flex flex-wrap items-center justify-between gap-2">
                <input
                  bind:value={mcpAuthToken}
                  type="password"
                  placeholder="Optional Bearer token / API key"
                  class="flex-1 min-w-44 rounded-lg border aos-border aos-surface px-2.5 py-1.5"
                />
                <label class="flex items-center gap-1.5">
                  <input type="checkbox" bind:checked={mcpReadOnly} />
                  <span>Read-only (Chat safe)</span>
                </label>
                <button type="submit" class="rounded-lg bg-[var(--aos-accent)] text-[var(--aos-accent-contrast)] px-3 py-1.5 font-medium">
                  Add
                </button>
              </div>
            </form>
          {/if}

          {#if mcpServers.length === 0}
            <p class="text-[var(--aos-muted)]">No external MCP servers attached.</p>
          {:else}
            <div class="space-y-2">
              {#each mcpServers as srv (srv.id)}
                {@const disc = discoveredToolsByServer[srv.id]}
                <div class="rounded-xl border aos-border aos-elevated p-2.5 space-y-1.5">
                  <div class="flex items-center justify-between gap-2">
                    <div class="min-w-0">
                      <div class="font-medium flex items-center gap-1.5 flex-wrap">
                        <span>{srv.name}</span>
                        <span class="rounded px-1.5 py-0.5 text-[10px] aos-surface border aos-border uppercase">{srv.transport}</span>
                        {#if srv.read_only}
                          <span class="rounded px-1.5 py-0.5 text-[10px] bg-[var(--aos-signal-soft)] text-[var(--aos-signal)]">read-only</span>
                        {/if}
                        {#if srv.has_auth}
                          <span class="rounded px-1.5 py-0.5 text-[10px] aos-surface border aos-border text-[var(--aos-muted)]">auth encrypted</span>
                        {/if}
                      </div>
                      <div class="text-[10px] text-[var(--aos-muted)] aos-mono truncate">{srv.url}</div>
                    </div>
                    <div class="flex items-center gap-1.5 shrink-0">
                      <button
                        type="button"
                        onclick={() => onDiscoverMcp(srv.id)}
                        class="rounded-lg border aos-border px-2 py-1 text-[11px] hover:border-[var(--aos-accent)]"
                      >
                        Discover
                      </button>
                      <input type="checkbox" bind:checked={srv.enabled} aria-label={`Enable ${srv.name}`} />
                      <button
                        type="button"
                        onclick={() => removeMcp(srv.id)}
                        class="rounded-lg border border-[var(--aos-danger)]/40 px-2 py-1 text-[11px] text-[var(--aos-danger)]"
                      >
                        Remove
                      </button>
                    </div>
                  </div>
                  {#if disc}
                    <div class="text-[10px] text-[var(--aos-muted)] pt-1 border-t aos-border">
                      Discovered {disc.tools_count} tool(s) in {disc.latency_ms} ms:
                      {disc.tools.map((t) => t.name).join(', ') || 'none'}
                    </div>
                  {/if}
                </div>
              {/each}
            </div>
          {/if}
        </section>

        <!-- Plugin Catalog -->
        <section class="space-y-2">
          <div class="flex items-center justify-between gap-2 flex-wrap">
            <h3 class="font-semibold text-[13px]">Plugin Registry</h3>
            <button
              type="button"
              onclick={() => (showInstallPlugin = !showInstallPlugin)}
              class="rounded-lg border aos-border px-2.5 py-1 text-[11px] hover:border-[var(--aos-accent)]"
            >
              {showInstallPlugin ? 'Cancel' : '+ Install Declarative Plugin'}
            </button>
          </div>

          {#if showInstallPlugin}
            <form onsubmit={submitInstallPlugin} class="rounded-xl border aos-border aos-elevated p-3 space-y-2">
              <div class="grid gap-2 sm:grid-cols-2">
                <input bind:value={plgId} placeholder="plugin_id (letters/digits/_)" required class="rounded-lg border aos-border aos-surface px-2.5 py-1.5 aos-mono" />
                <input bind:value={plgName} placeholder="Display name" required class="rounded-lg border aos-border aos-surface px-2.5 py-1.5" />
                <input bind:value={plgLicense} placeholder="License (e.g. MIT)" class="rounded-lg border aos-border aos-surface px-2.5 py-1.5" />
                <select bind:value={plgCategory} class="rounded-lg border aos-border aos-surface px-2.5 py-1.5">
                  <option value="productivity">productivity</option>
                  <option value="development">development</option>
                  <option value="information_retrieval">information_retrieval</option>
                  <option value="ai_utilities">ai_utilities</option>
                </select>
              </div>
              <input bind:value={plgDesc} placeholder="Short description" class="w-full rounded-lg border aos-border aos-surface px-2.5 py-1.5" />
              <div class="grid gap-2 sm:grid-cols-2">
                <input bind:value={plgRepo} placeholder="GitHub repo URL (optional)" class="rounded-lg border aos-border aos-surface px-2.5 py-1.5" />
                <input bind:value={plgMcpUrl} placeholder="MCP HTTP URL (optional)" class="rounded-lg border aos-border aos-surface px-2.5 py-1.5 aos-mono" />
              </div>
              <div class="flex justify-end">
                <button type="submit" class="rounded-lg bg-[var(--aos-accent)] text-[var(--aos-accent-contrast)] px-3 py-1.5 font-medium">Install Plugin</button>
              </div>
            </form>
          {/if}

          <div class="flex flex-wrap gap-1.5">
            {#each categories as cat (cat)}
              <button
                type="button"
                onclick={() => (activeCategory = cat)}
                class="rounded-full px-2.5 py-1 text-[11px] border transition-colors {activeCategory === cat
                  ? 'border-[var(--aos-accent)] bg-[var(--aos-accent-soft)] text-[var(--aos-accent)] font-medium'
                  : 'aos-border aos-elevated text-[var(--aos-muted)]'}"
              >
                {cat.replace('_', ' ')}
              </button>
            {/each}
          </div>

          <div class="space-y-2">
            {#each filteredPlugins as plugin (plugin.id)}
              <div class="rounded-xl border aos-border aos-elevated p-2.5 space-y-1.5">
                <div class="flex items-start justify-between gap-2">
                  <div class="min-w-0 space-y-0.5">
                    <div class="font-medium flex items-center gap-1.5 flex-wrap">
                      <span>{plugin.name}</span>
                      <span class="rounded px-1.5 py-0.5 text-[10px] aos-surface border aos-border">{plugin.execution_scope || 'server'}</span>
                      <span class="rounded px-1.5 py-0.5 text-[10px] aos-surface border aos-border text-[var(--aos-muted)]">{plugin.license || 'MIT'}</span>
                      {#if plugin.last_status && plugin.last_status !== 'idle'}
                        <span class="rounded px-1.5 py-0.5 text-[10px] bg-[var(--aos-signal-soft)] text-[var(--aos-signal)] aos-tabular">
                          {plugin.last_status}{plugin.last_latency_ms ? ` · ${plugin.last_latency_ms}ms` : ''}
                        </span>
                      {/if}
                    </div>
                    {#if plugin.description}
                      <p class="text-[11px] text-[var(--aos-muted)]">{plugin.description}</p>
                    {/if}
                    <div class="flex flex-wrap gap-1 text-[10px] text-[var(--aos-muted)]">
                      <span>Modes: {(plugin.supported_modes || []).join(', ')}</span>
                      {#if plugin.resource_requirements}
                        <span>&middot; {plugin.resource_requirements}</span>
                      {/if}
                      {#if (plugin.required_permissions || []).length > 0}
                        <span>&middot; Perms: {plugin.required_permissions.join(', ')}</span>
                      {/if}
                    </div>
                  </div>
                  <div class="flex items-center gap-2 shrink-0">
                    {#if plugin.is_builtin === false}
                      <button
                        type="button"
                        onclick={() => onUninstallPlugin(plugin.id)}
                        class="text-[11px] text-[var(--aos-danger)] hover:underline"
                      >
                        Uninstall
                      </button>
                    {/if}
                    <input type="checkbox" bind:checked={plugin.enabled} aria-label={`Toggle ${plugin.name}`} />
                  </div>
                </div>
              </div>
            {/each}
          </div>
        </section>
      </div>
    </div>
  </div>
{/if}
