<script>
  // One backup in detail, in four clearly separated sections: head (time, job, size, bubbles), overview (occasion,
  // files, where it lies, kind), actions, and the content as a tree - parts (world data, worlds, plugins, plugin JARs,
  // server files) with their size, opened down to single folders and files when the backup lies on this machine
  // (GET /api/backups/item/{id}/tree). Every part, folder and file can be restored on its own.
  import { api } from '../../lib/api.js';
  import { t, errorText } from '../../lib/i18n.js';
  import { dateTime } from '../../lib/format.js';
  import Badge from './Badge.svelte';
  import { marks } from '../../lib/backupMarks.js';

  let { backup, data, color, size, onrestore, onaction, busy = false } = $props();

  const GROUPS = ['world-data', 'world', 'plugin', 'plugin-files', 'server'];
  let open = $state({});
  let nodes = $state({});
  let remote = $state(false);
  let error = $state('');

  // the page reloads its data every few seconds: start over only when another backup is chosen
  let shown = null;
  $effect(() => {
    if (backup.id === shown) return;
    shown = backup.id;
    open = {};
    nodes = {};
    remote = false;
    error = '';
  });

  // opened folders close by themselves after a minute without a click in the tree
  const IDLE_MS = 60_000;
  let touched = Date.now();
  $effect(() => {
    const timer = setInterval(() => {
      if (Object.values(open).some(Boolean) && Date.now() - touched > IDLE_MS) open = {};
    }, 5_000);
    return () => clearInterval(timer);
  });

  const targetName = (id) => data.targets.find((x) => x.id === id)?.name ?? id;
  const partLabel = (p) => p.kind === 'world-data' ? t('bk.part.world-data') : p.kind === 'plugin-files' ? t('bk.part.plugin-files')
    : p.kind === 'server' ? t('bk.part.server') : p.label;
  const time = $derived(new Date(backup.time));

  async function load(path) {
    if (nodes[path]) return;
    try {
      const r = await api('GET', '/backups/item/' + encodeURIComponent(backup.id) + '/tree?path=' + encodeURIComponent(path));
      if (!r.available) {
        remote = true;
        return;
      }
      // only what the server says about exactly this folder (never the same folder inside itself)
      if (r.path !== undefined && r.path !== path) return;
      nodes = { ...nodes, [path]: { ...r, dirs: r.dirs.filter((d) => d.name && !d.name.includes('/')) } };
    } catch (e) {
      error = errorText(e);
    }
  }

  async function toggle(path) {
    touched = Date.now();
    open = { ...open, [path]: !open[path] };
    if (open[path]) await load(path);
  }

  /** A part with one folder can be opened; parts with single files (server files, JARs) list them. */
  const folderOf = (p) => (p.paths.length === 1 && p.paths[0].endsWith('/') ? p.paths[0] : null);
</script>

{#snippet icon(dir)}
  <svg class="ic" viewBox="0 0 16 16" aria-hidden="true">
    {#if dir}
      <path d="M1.5 4.5a1 1 0 0 1 1-1h3.6l1.4 1.5h6a1 1 0 0 1 1 1v6.5a1 1 0 0 1-1 1h-11a1 1 0 0 1-1-1z" />
    {:else}
      <path d="M4 1.5h5l3 3v10H4z M9 1.5v3h3" />
    {/if}
  </svg>
{/snippet}

{#snippet restore(ids, labels)}
  {#if data.may.restore}<button type="button" class="mini-act" title={t('bk.tree.restoreThis')} aria-label={t('bk.tree.restoreThis')}
    disabled={busy} onclick={() => onrestore?.(ids, labels)}>↺</button>{:else}<span></span>{/if}
{/snippet}

{#snippet folder(path, depth)}
  {@const n = nodes[path]}
  {#if n}
    {#each n.dirs as d (d.name)}
      {@const sub = path + d.name + '/'}
      <div class="node" style="--depth: {depth}">
        <button type="button" class="twist" aria-expanded={!!open[sub]} onclick={() => toggle(sub)}>{open[sub] ? '▾' : '▸'}</button>
        {@render icon(true)}
        <span class="name">{d.name}</span>
        <span class="meta"><strong>{size(d.size)}</strong><em>{t('bk.list.files', { n: d.files })}</em></span>
        {@render restore(['path:' + sub], [sub])}
      </div>
      {#if open[sub]}{@render folder(sub, depth + 1)}{/if}
    {/each}
    {#each n.files as f (f.name)}
      <div class="node" style="--depth: {depth}">
        <span class="twist"></span>
        {@render icon(false)}
        <span class="name">{f.name}</span>
        <span class="meta"><strong>{size(f.size)}</strong></span>
        {@render restore(['path:' + path + f.name], [path + f.name])}
      </div>
    {/each}
    {#if n.more}<div class="note" style="--depth: {depth}">{t('bk.tree.more', { n: n.more })}</div>{/if}
  {:else}
    <div class="note" style="--depth: {depth}">{t('common.loading')}</div>
  {/if}
{/snippet}

<div class="detail">
  <!-- head -->
  <section class="sec head" style="--c: {color}">
    <div class="h-main">
      <div class="h-when">
        <span class="h-date">{time.toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'long', year: 'numeric' })}</span>
        <span class="h-time">{time.toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' })}</span>
      </div>
      <div class="h-size">
        <span class="h-big">{size(backup.size)}</span>
        <span class="h-job"><i></i>{backup.jobName}</span>
      </div>
    </div>
    <div class="badges">
      {#each marks(backup).filter((m) => m !== 'broken') as m (m)}
        {#if m === 'pinned'}<Badge kind="pinned" text={backup.label || t('bk.list.pinned')} />
        {:else if m === 'manual'}<Badge kind="manual" text={t('bk.detail.manual')} />
        {:else if m === 'auto'}<Badge kind="auto" text={backup.expires ? t('bk.detail.auto', { time: dateTime(backup.expires) }) : t('bk.badge.short.auto')} title={backup.label || ''} />
        {:else if m === 'delta'}{@const full = data.backups.find((x) => x.id === backup.base)}
          <Badge kind="delta" text={t('bk.detail.incremental', { time: full ? dateTime(full.time) : '?' })} />
        {:else}<Badge kind="full" text={t('bk.badge.short.full')} />{/if}
      {/each}
      {#if backup.verified}<Badge kind={backup.verifiedOk ? 'checked' : 'broken'} text={backup.verifiedOk ? t('bk.list.checked') : t('bk.list.broken')} />{/if}
      {#if backup.skipped}<Badge kind="skipped" text={t('bk.list.skipped', { n: backup.skipped })} title={t('bk.list.skippedHint')} />{/if}
    </div>
  </section>

  <!-- overview -->
  <section class="sec">
    <div class="sec-h"><span>{t('bk.detail.overview')}</span></div>
    <dl class="facts">
      <div><dt>{t('bk.detail.trigger')}</dt><dd>{t('bk.trigger.' + backup.trigger)}{backup.by && !['schedule', 'update', 'restart'].includes(backup.by) ? ' · ' + backup.by : ''}</dd></div>
      <div><dt>{t('bk.detail.files')}</dt><dd>{t('bk.list.files', { n: backup.files })}</dd></div>
      <div><dt>{t('bk.detail.where')}</dt><dd title={backup.copies.map(targetName).join(', ')}>{backup.copies.map(targetName).join(', ')}</dd></div>
      <div><dt>{t('bk.detail.kind')}</dt><dd>{backup.base ? t('bk.detail.kindDelta') : t('bk.detail.kindFull')}</dd></div>
    </dl>
  </section>

  <!-- actions -->
  {#if data.may.restore || data.may.download || data.may.manage}
    <section class="sec">
      <div class="sec-h"><span>{t('bk.detail.actions')}</span></div>
      <div class="actions">
        {#if data.may.restore}
          <button class="primary" disabled={busy || !data.canRestore} title={data.canRestore ? '' : t('bk.restore.noStarter')}
            onclick={() => onrestore?.(null, null)}>↺ {t('bk.restore.button')}</button>
        {/if}
        {#if data.may.download}<a class="button secondary" href={'/api/backups/item/' + encodeURIComponent(backup.id) + '/download'} download>⬇ {t('bk.list.download')}</a>{/if}
        {#if data.may.manage}
          <button class="secondary" disabled={busy} onclick={() => onaction?.('pin')}>{backup.pinned ? t('bk.list.unpin') : t('bk.list.pin')}</button>
          <button class="secondary" disabled={busy || !!data.progress} onclick={() => onaction?.('verify')}>{t('bk.list.verify')}</button>
          <span class="grow"></span>
          <button class="danger-outline" disabled={busy} onclick={() => onaction?.('delete')}>{t('bk.list.delete')}</button>
        {/if}
      </div>
      {#if !data.canRestore && data.may.restore}<p class="sec-note">{t('bk.restore.noStarterHint')}</p>{/if}
    </section>
  {/if}

  <!-- content -->
  <section class="sec">
    <div class="sec-h"><span>{t('bk.tree.title')}</span><span class="sec-info">{t('bk.detail.parts', { n: backup.parts.length })}</span></div>
    {#if error}<div class="error">{error}</div>{/if}
    <div class="tree">
      {#each GROUPS as kind (kind)}
        {@const parts = backup.parts.filter((p) => p.kind === kind)}
        {#if parts.length}
          <div class="group">{t('bk.partGroup.' + kind)}</div>
          {#each parts as p (p.id)}
            {@const dir = folderOf(p)}
            <div class="node part" style="--depth: 0">
              {#if dir || p.paths.length > 1}
                <button type="button" class="twist" aria-expanded={!!open[p.id]}
                  onclick={() => { touched = Date.now(); open = { ...open, [p.id]: !open[p.id] }; if (dir && open[p.id]) load(dir); }}>{open[p.id] ? '▾' : '▸'}</button>
              {:else}<span class="twist"></span>{/if}
              {@render icon(true)}
              <span class="name strong">{partLabel(p)}</span>
              <span class="meta"><strong>{size(p.bytes)}</strong>{#if p.files}<em>{t('bk.list.files', { n: p.files })}</em>{/if}</span>
              {@render restore([p.id], [partLabel(p)])}
            </div>
            {#if open[p.id]}
              {#if dir}
                {#if remote}<div class="note" style="--depth: 1">{t('bk.tree.remote')}</div>{:else}{@render folder(dir, 1)}{/if}
              {:else}
                {#each p.paths as path (path)}
                  <div class="node" style="--depth: 1">
                    <span class="twist"></span>
                    {@render icon(path.endsWith('/'))}
                    <span class="name">{path}</span>
                    <span class="meta"></span>
                    {@render restore(['path:' + path], [path])}
                  </div>
                {/each}
              {/if}
            {/if}
          {/each}
        {/if}
      {/each}
    </div>
  </section>
</div>

<style>
  .detail {
    display: grid;
    gap: 10px;
    align-content: start;
    min-width: 0;
  }

  /* a section = a sub-tile with a title strip */
  .sec {
    display: grid;
    border: 1px solid var(--border);
    border-radius: 12px;
    background: var(--surface);
    overflow: hidden;
    min-width: 0;
  }
  .sec-h {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding: 8px 14px;
    border-bottom: 1px solid var(--border);
    background: color-mix(in srgb, var(--surface-2) 55%, var(--surface));
    font-size: 0.7rem;
    font-weight: 700;
    letter-spacing: 0.05em;
    text-transform: uppercase;
    color: var(--muted);
  }
  .sec-info {
    text-transform: none;
    letter-spacing: 0;
    font-weight: 500;
    font-size: 0.76rem;
  }
  .sec-note {
    margin: 0;
    padding: 0 14px 12px;
    font-size: 0.78rem;
    color: var(--muted);
  }

  /* head */
  .head {
    gap: 12px;
    padding: 14px 16px 14px 20px;
    position: relative;
  }
  .head::before {
    content: '';
    position: absolute;
    left: 0;
    top: 0;
    bottom: 0;
    width: 5px;
    background: var(--c);
  }
  .h-main {
    display: flex;
    align-items: flex-end;
    justify-content: space-between;
    gap: 16px;
  }
  .h-when,
  .h-size {
    display: grid;
    gap: 2px;
    min-width: 0;
  }
  .h-size {
    justify-items: end;
    text-align: right;
  }
  .h-date {
    font-size: 0.8rem;
    color: var(--muted);
  }
  .h-time {
    font-size: 1.6rem;
    font-weight: 700;
    line-height: 1.1;
    font-variant-numeric: tabular-nums;
  }
  .h-big {
    font-size: 1.6rem;
    font-weight: 700;
    line-height: 1.1;
    font-variant-numeric: tabular-nums;
  }
  .h-job {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    font-size: 0.82rem;
    color: var(--muted);
  }
  .h-job i {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: var(--c);
  }
  .badges {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    padding-top: 12px;
    border-top: 1px solid var(--border);
  }

  /* overview */
  .facts {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    margin: 0;
  }
  .facts div {
    display: grid;
    gap: 3px;
    padding: 10px 14px;
    min-width: 0;
  }
  .facts div + div {
    border-left: 1px solid var(--border);
  }
  .facts dt {
    font-size: 0.72rem;
    color: var(--muted);
  }
  .facts dd {
    margin: 0;
    font-size: 0.9rem;
    font-weight: 600;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  /* actions */
  .actions {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
    padding: 12px 14px;
  }
  .actions button,
  .actions .button {
    padding: 7px 12px;
    font-size: 0.86rem;
    border-radius: 9px;
    text-decoration: none;
  }
  .actions .secondary {
    background: var(--surface);
    color: var(--text);
    border: 1px solid var(--border);
  }
  .danger-outline {
    background: transparent;
    color: var(--bad);
    border: 1px solid color-mix(in srgb, var(--bad) 40%, transparent);
  }
  .grow {
    flex: 1;
  }

  /* content tree: every row has the same columns */
  .tree {
    padding: 4px 0 6px;
    max-height: 520px;
    overflow: auto;
  }
  .group {
    font-size: 0.7rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.05em;
    color: var(--muted);
    padding: 10px 14px 4px;
  }
  .group:not(:first-child) {
    margin-top: 4px;
    border-top: 1px solid var(--border);
  }
  .node {
    display: grid;
    grid-template-columns: 16px 16px minmax(0, 1fr) 110px 26px;
    align-items: center;
    gap: 8px;
    min-height: 34px;
    padding-top: 3px;
    padding-bottom: 3px;
    padding: 0 10px 0 calc(10px + var(--depth) * 20px);
    font-size: 0.86rem;
  }
  .node:hover {
    background: color-mix(in srgb, var(--accent) 6%, transparent);
  }
  .note {
    color: var(--muted);
    font-size: 0.8rem;
    padding: 4px 14px 4px calc(42px + var(--depth) * 20px);
  }
  .twist {
    background: transparent;
    border: 0;
    color: var(--muted);
    padding: 0;
    width: 16px;
    font-size: 0.8rem;
    justify-content: center;
  }
  .ic {
    width: 16px;
    height: 16px;
    fill: none;
    stroke: var(--muted);
    stroke-width: 1.3;
    stroke-linejoin: round;
  }
  .part .ic {
    stroke: var(--text);
  }
  .name {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .strong {
    font-weight: 600;
  }
  .meta {
    display: grid;
    justify-items: end;
    line-height: 1.2;
    white-space: nowrap;
    font-variant-numeric: tabular-nums;
  }
  .meta strong {
    font-size: 0.82rem;
    font-weight: 600;
  }
  .meta em {
    font-style: normal;
    font-size: 0.72rem;
    color: var(--muted);
  }
  .mini-act {
    width: 26px;
    height: 24px;
    padding: 0;
    justify-content: center;
    background: transparent;
    color: var(--muted);
    border: 1px solid transparent;
    border-radius: 6px;
    font-size: 0.85rem;
    opacity: 0;
  }
  .node:hover .mini-act,
  .mini-act:focus-visible {
    opacity: 1;
    border-color: var(--border);
  }
  .mini-act:hover {
    color: var(--accent);
  }
  @media (hover: none) {
    .mini-act {
      opacity: 1;
    }
  }
  @container (max-width: 560px) {
    .facts {
      grid-template-columns: repeat(2, minmax(0, 1fr));
    }
    .facts div:nth-child(3) {
      border-left: 0;
    }
    .facts div:nth-child(n + 3) {
      border-top: 1px solid var(--border);
    }
    .node {
      grid-template-columns: 16px 16px minmax(0, 1fr) auto 26px;
    }
  }
</style>
