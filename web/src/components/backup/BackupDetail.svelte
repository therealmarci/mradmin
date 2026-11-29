<script>
  // One backup in detail: when, which job, where it lies, and its content as a tree - parts (world data, worlds,
  // plugins, plugin JARs, server files) with their size, opened down to single folders and files when the backup
  // lies on this machine (GET /api/backups/item/{id}/tree). Every part, folder and file can be restored on its own.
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

  $effect(() => {
    backup.id;
    open = {};
    nodes = {};
    remote = false;
    error = '';
  });

  const targetName = (id) => data.targets.find((x) => x.id === id)?.name ?? id;
  const partLabel = (p) => p.kind === 'world-data' ? t('bk.part.world-data') : p.kind === 'plugin-files' ? t('bk.part.plugin-files')
    : p.kind === 'server' ? t('bk.part.server') : p.label;
  const share = (bytes) => (backup.size > 0 ? Math.max(1, Math.round((bytes / backup.size) * 100)) : 0);

  async function load(path) {
    if (nodes[path]) return;
    try {
      const r = await api('GET', '/backups/item/' + encodeURIComponent(backup.id) + '/tree?path=' + encodeURIComponent(path));
      if (!r.available) {
        remote = true;
        return;
      }
      nodes = { ...nodes, [path]: r };
    } catch (e) {
      error = errorText(e);
    }
  }

  async function toggle(path) {
    open = { ...open, [path]: !open[path] };
    if (open[path]) await load(path);
  }

  /** A part with one folder can be opened; parts with single files (server files, JARs) list them. */
  const folderOf = (p) => (p.paths.length === 1 && p.paths[0].endsWith('/') ? p.paths[0] : null);
</script>

{#snippet folder(path, depth)}
  {@const n = nodes[path]}
  {#if n}
    {#each n.dirs as d (d.name)}
      {@const sub = path + d.name + '/'}
      <div class="node" style="--depth: {depth}">
        <button type="button" class="twist" aria-expanded={!!open[sub]} onclick={() => toggle(sub)}>{open[sub] ? '▾' : '▸'}</button>
        <span class="icon" aria-hidden="true">📁</span>
        <span class="name">{d.name}</span>
        <span class="meta">{t('bk.list.files', { n: d.files })} · {size(d.size)}</span>
        {#if data.may.restore}<button type="button" class="mini-act" title={t('bk.tree.restoreThis')} disabled={busy}
          onclick={() => onrestore?.(['path:' + sub], [sub])}>↺</button>{/if}
      </div>
      {#if open[sub]}{@render folder(sub, depth + 1)}{/if}
    {/each}
    {#each n.files as f (f.name)}
      <div class="node file" style="--depth: {depth}">
        <span class="twist"></span>
        <span class="icon" aria-hidden="true">📄</span>
        <span class="name">{f.name}</span>
        <span class="meta">{dateTime(f.time)} · {size(f.size)}</span>
        {#if data.may.restore}<button type="button" class="mini-act" title={t('bk.tree.restoreThis')} disabled={busy}
          onclick={() => onrestore?.(['path:' + path + f.name], [path + f.name])}>↺</button>{/if}
      </div>
    {/each}
    {#if n.more}<div class="node more" style="--depth: {depth}">{t('bk.tree.more', { n: n.more })}</div>{/if}
  {:else}
    <div class="node more" style="--depth: {depth}">{t('common.loading')}</div>
  {/if}
{/snippet}

<div class="detail">
  <div class="head">
    <span class="swatch" style="background: {color}"></span>
    <div class="title">
      <h3>{dateTime(backup.time)}</h3>
      <span class="muted small">{backup.jobName}</span>
    </div>
    <span class="big">{size(backup.size)}</span>
  </div>

  <dl class="facts">
    <div><dt>{t('bk.detail.trigger')}</dt><dd>{t('bk.trigger.' + backup.trigger)}{backup.by && !['schedule', 'update', 'restart'].includes(backup.by) ? ' · ' + backup.by : ''}</dd></div>
    <div><dt>{t('bk.detail.files')}</dt><dd>{t('bk.list.files', { n: backup.files })}</dd></div>
    <div><dt>{t('bk.detail.where')}</dt><dd>{backup.copies.map(targetName).join(', ')}</dd></div>
    <div><dt>{t('bk.detail.kind')}</dt><dd>{backup.base ? t('bk.detail.kindDelta') : t('bk.detail.kindFull')}</dd></div>
  </dl>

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

  <div class="actions">
    {#if data.may.restore}
      <button class="primary" disabled={busy || !data.canRestore} title={data.canRestore ? '' : t('bk.restore.noStarter')}
        onclick={() => onrestore?.(null, null)}>↺ {t('bk.restore.button')}</button>
    {/if}
    {#if data.may.download}<a class="button secondary" href={'/api/backups/item/' + encodeURIComponent(backup.id) + '/download'} download>⬇ {t('bk.list.download')}</a>{/if}
    {#if data.may.manage}
      <button class="secondary" disabled={busy} onclick={() => onaction?.('pin')}>{backup.pinned ? t('bk.list.unpin') : t('bk.list.pin')}</button>
      <button class="secondary" disabled={busy || !!data.progress} onclick={() => onaction?.('verify')}>{t('bk.list.verify')}</button>
      <button class="danger" disabled={busy} onclick={() => onaction?.('delete')}>{t('bk.list.delete')}</button>
    {/if}
  </div>
  {#if !data.canRestore && data.may.restore}<p class="muted tiny">{t('bk.restore.noStarterHint')}</p>{/if}

  <section class="content">
    <h4>{t('bk.tree.title')}</h4>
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
                onclick={() => { open = { ...open, [p.id]: !open[p.id] }; if (dir && open[p.id]) load(dir); }}>{open[p.id] ? '▾' : '▸'}</button>
            {:else}<span class="twist"></span>{/if}
            <span class="name strong">{partLabel(p)}</span>
            <span class="bar" title={share(p.bytes) + ' %'}><span style="width: {share(p.bytes)}%; background: {color}"></span></span>
            <span class="meta">{p.files ? t('bk.list.files', { n: p.files }) + ' · ' : ''}{size(p.bytes)}</span>
            {#if data.may.restore}<button type="button" class="mini-act" title={t('bk.tree.restoreThis')} disabled={busy}
              onclick={() => onrestore?.([p.id], [partLabel(p)])}>↺</button>{/if}
          </div>
          {#if open[p.id]}
            {#if dir}
              {#if remote}<div class="node more" style="--depth: 1">{t('bk.tree.remote')}</div>{:else}{@render folder(dir, 1)}{/if}
            {:else}
              {#each p.paths as path (path)}
                <div class="node file" style="--depth: 1">
                  <span class="twist"></span>
                  <span class="icon" aria-hidden="true">{path.endsWith('/') ? '📁' : '📄'}</span>
                  <span class="name">{path}</span>
                  <span class="meta"></span>
                  {#if data.may.restore}<button type="button" class="mini-act" title={t('bk.tree.restoreThis')} disabled={busy}
                    onclick={() => onrestore?.(['path:' + path], [path])}>↺</button>{/if}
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
    gap: 12px;
    align-content: start;
    min-width: 0;
  }
  .head {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .swatch {
    width: 12px;
    height: 36px;
    border-radius: 6px;
    flex: none;
  }
  .title {
    display: grid;
    min-width: 0;
    flex: 1;
  }
  h3 {
    margin: 0;
    font-size: 1.15rem;
  }
  h4 {
    margin: 4px 0 0;
    font-size: 0.85rem;
    color: var(--muted);
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }
  .big {
    font-size: 1.3rem;
    font-weight: 700;
    font-variant-numeric: tabular-nums;
  }
  .facts {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
    gap: 1px;
    margin: 0;
    border: 1px solid var(--border);
    border-radius: 12px;
    overflow: hidden;
    background: var(--border);
  }
  .facts div {
    display: grid;
    gap: 2px;
    padding: 9px 12px;
    background: var(--surface);
    min-width: 0;
  }
  .facts dt {
    font-size: 0.7rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--muted);
  }
  .facts dd {
    margin: 0;
    font-size: 0.88rem;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .badges,
  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
  }
  .actions button, .actions .button {
    padding: 7px 12px;
    font-size: 0.86rem;
    border-radius: 9px;
    text-decoration: none;
  }
  .actions .secondary {
    background: var(--surface-2);
    color: var(--text);
    border: 1px solid var(--border);
  }
  .actions .danger {
    margin-left: auto;
  }
  .content {
    display: grid;
    gap: 8px;
  }
  .tree {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 12px;
    padding: 6px 0;
    max-height: 520px;
    overflow: auto;
  }
  .group {
    font-size: 0.72rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.05em;
    color: var(--muted);
    padding: 8px 12px 2px;
  }
  .node {
    display: grid;
    grid-template-columns: 18px auto minmax(0, 1fr) auto auto;
    align-items: center;
    gap: 6px;
    padding: 3px 10px 3px calc(10px + var(--depth) * 18px);
    font-size: 0.88rem;
  }
  .node.part {
    grid-template-columns: 18px minmax(0, 1fr) 90px auto auto;
  }
  .node:hover {
    background: var(--surface-2);
  }
  .node.more {
    display: block;
    color: var(--muted);
    font-size: 0.8rem;
    padding-left: calc(38px + var(--depth) * 18px);
  }
  .twist {
    background: transparent;
    border: 0;
    color: var(--muted);
    padding: 0;
    width: 18px;
    font-size: 0.8rem;
    justify-content: center;
  }
  .icon {
    font-size: 0.85rem;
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
    color: var(--muted);
    font-size: 0.78rem;
    white-space: nowrap;
    font-variant-numeric: tabular-nums;
  }
  .bar {
    height: 6px;
    border-radius: 999px;
    background: var(--surface-2);
    overflow: hidden;
  }
  .bar span {
    display: block;
    height: 100%;
    border-radius: 999px;
  }
  .mini-act {
    background: transparent;
    color: var(--muted);
    border: 1px solid transparent;
    padding: 1px 7px;
    border-radius: 6px;
    font-size: 0.85rem;
    opacity: 0;
  }
  .node:hover .mini-act, .mini-act:focus-visible {
    opacity: 1;
    border-color: var(--border);
  }
  .mini-act:hover {
    color: var(--accent);
  }
  .tiny {
    font-size: 0.78rem;
    margin: 0;
  }
  .small {
    font-size: 0.85rem;
  }
  @media (hover: none) {
    .mini-act {
      opacity: 1;
    }
  }
</style>
