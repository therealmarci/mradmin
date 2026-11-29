<script>
  // Server -> Backups: what runs now, the list of backups (pin, check, download, restore, delete), the jobs (what,
  // when, where to) and the targets (folder, SFTP, S3, Google Drive, OneDrive, Dropbox). Everything checked again by
  // the server (BackupRoutes.java); secrets of the targets never come to the page.
  import { untrack } from 'svelte';
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { dateTime, ago } from '../lib/format.js';
  import Toast from '../components/Toast.svelte';
  import FilterChips from '../components/FilterChips.svelte';
  import BackupJobDialog from '../components/BackupJobDialog.svelte';
  import BackupTargetDialog from '../components/BackupTargetDialog.svelte';
  import BackupRestoreDialog from '../components/BackupRestoreDialog.svelte';

  let { me } = $props();

  let data = $state(null);
  let error = $state('');
  let message = $state('');
  let tone = $state('good');
  let busy = $state(false);
  let filter = $state('all');
  let tests = $state({});

  let jobDialog = $state();
  let targetDialog = $state();
  let restoreDialog = $state();

  async function load() {
    try {
      data = await api('GET', '/backups');
      error = '';
    } catch (e) {
      error = errorText(e);
    }
  }

  $effect(() => {
    load();
    // every 2 seconds while something runs, otherwise every 10
    let ticks = 0;
    const timer = setInterval(() => {
      ticks++;
      const busyNow = untrack(() => !!(data?.progress || data?.queue?.length));
      if (document.visibilityState === 'visible' && (busyNow || ticks % 5 === 0)) load();
    }, 2000);
    return () => clearInterval(timer);
  });

  function done(text, bad = false) {
    tone = bad ? 'bad' : 'good';
    message = '';
    queueMicrotask(() => (message = text));
  }

  async function act(method, path, body, okText, confirmText) {
    if (confirmText && !confirm(confirmText)) return;
    busy = true;
    error = '';
    try {
      await api(method, path, body);
      if (okText) done(okText);
      await load();
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  const may = $derived(data?.may ?? {});
  const targetName = (id) => data?.targets.find((x) => x.id === id)?.name ?? id;
  const jobName = (id) => data?.jobs.find((x) => x.id === id)?.name ?? id;

  function size(bytes) {
    if (bytes == null || bytes < 0) return '–';
    if (bytes < 1024) return bytes + ' B';
    const units = ['KB', 'MB', 'GB', 'TB'];
    let v = bytes;
    let u = -1;
    while (v >= 1024 && u < units.length - 1) {
      v /= 1024;
      u++;
    }
    return (v >= 100 ? v.toFixed(0) : v.toFixed(1)).replace('.', t('bk.decimal')) + ' ' + units[u];
  }

  const shown = $derived(!data ? [] : data.backups.filter((b) => filter === 'all' || (filter === 'pinned' ? b.pinned : b.job === filter)));
  const filters = $derived(!data ? [] : [
    { id: 'all', label: t('bk.filter.all'), n: data.backups.length },
    ...data.jobs.map((j) => ({ id: j.id, label: j.name, n: data.backups.filter((b) => b.job === j.id).length })),
    ...(data.backups.some((b) => b.pinned) ? [{ id: 'pinned', label: t('bk.filter.pinned'), n: data.backups.filter((b) => b.pinned).length }] : []),
  ]);

  const percent = (p) => (p.total > 0 ? Math.min(100, Math.round((p.done / p.total) * 100)) : null);

  function schedule(j) {
    const parts = [];
    if (j.times.length) parts.push(t('bk.job.at', { times: j.times.join(', ') }));
    if (j.intervalHours > 0) parts.push(t('bk.job.every', { n: j.intervalHours }));
    if (!parts.length) parts.push(t('bk.job.manualOnly'));
    if (j.beforeRestart) parts.push(t('bk.job.beforeRestart'));
    if (j.beforeUpdates) parts.push(t('bk.job.beforeUpdates'));
    return parts.join(' · ');
  }

  function contents(j) {
    const parts = [];
    if (j.worlds.includes('*')) parts.push(j.skipWorlds.length ? t('bk.job.allWorldsBut', { list: j.skipWorlds.join(', ') }) : t('bk.job.allWorlds'));
    else if (j.worlds.length) parts.push(t('bk.job.worlds', { list: j.worlds.join(', ') }));
    if (j.plugins) parts.push(j.pluginJars ? t('bk.job.pluginsJars') : t('bk.job.plugins'));
    if (j.serverFiles) parts.push(t('bk.job.serverFiles'));
    return parts.join(' · ') || t('bk.job.nothing');
  }

  function targetInfo(x) {
    const o = x.options;
    switch (x.type) {
      case 'local': return o.path || 'backups';
      case 'sftp': return (o.user ? o.user + '@' : '') + (o.host || '?') + (o.port && o.port !== '22' ? ':' + o.port : '') + (o.path ? ':' + o.path : '');
      case 's3': return (o.bucket || '?') + (o.prefix ? '/' + o.prefix : '');
      default: return o.account || (o['refresh-token'] ? t('bk.target.connected') : t('bk.target.notConnected'));
    }
  }

  const cloud = (type) => ['gdrive', 'onedrive', 'dropbox'].includes(type);

  async function test(x) {
    tests = { ...tests, [x.id]: { busy: true } };
    try {
      const r = await api('POST', '/backups/targets/test', { id: x.id });
      if (r.ok) {
        tests = { ...tests, [x.id]: { ok: true, text: t('bk.test.ok') + (r.free >= 0 ? ' · ' + t('bk.test.free', { size: size(r.free) }) : '') } };
      } else if (r.error === 'host-key') {
        tests = { ...tests, [x.id]: {} };
        if (confirm(t('bk.test.hostKey', { fingerprint: r.fingerprint }))) {
          await api('POST', '/backups/targets/hostkey', { id: x.id, fingerprint: r.fingerprint });
          await test(x);
        }
      } else {
        tests = { ...tests, [x.id]: { ok: false, text: r.error === 'timeout' ? t('bk.test.timeout') : r.error } };
      }
    } catch (e) {
      tests = { ...tests, [x.id]: { ok: false, text: errorText(e) } };
    }
  }

  function lastLine(j) {
    if (!j.last) return t('bk.job.never');
    return (j.last.ok ? t('bk.job.lastOk') : t('bk.job.lastFailed')) + ' ' + ago(j.last.time);
  }
</script>

<div class="page">
  {#if error}<div class="error">{error}</div>{/if}
  <Toast text={message} {tone} />

  {#if data}
    <!-- State: planned on/off, what runs right now, a waiting restore -->
    <section class="card state-card">
      <div class="state-row">
        <span class="chip {data.configError ? 'bad' : data.enabled ? 'good' : 'off'}"><span class="dot"></span>
          {data.configError ? t('bk.state.broken') : data.enabled ? t('bk.state.on') : t('bk.state.off')}</span>
        {#if !data.enabled && !data.configError}<span class="muted small">{t('bk.state.offHint')}</span>{/if}
        {#if data.configError}<span class="muted small">{data.configError}</span>{/if}
      </div>

      {#if data.progress}
        {@const p = data.progress}
        {@const pc = percent(p)}
        <div class="running">
          <div class="running-head">
            <strong>{p.jobName}</strong>
            <span class="muted small">{t('bk.phase.' + p.phase, { target: p.target })} · {t('bk.trigger.' + p.trigger)}</span>
            <span class="grow"></span>
            <span class="mono small">{pc == null ? '' : pc + ' %'} {p.total > 0 ? '· ' + size(p.done) + ' / ' + size(p.total) : ''}</span>
            {#if may.run}<button class="danger mini" disabled={busy} onclick={() => act('POST', '/backups/cancel', {}, t('bk.cancelled'), t('bk.cancelConfirm'))}>{t('bk.cancel')}</button>{/if}
          </div>
          <div class="bar" class:indeterminate={pc == null}><span style="width: {pc ?? 30}%"></span></div>
          <span class="muted tiny">{t('bk.runningSince', { time: ago(p.started) })}</span>
        </div>
      {/if}
      {#if data.queue.length}
        <p class="muted small">{t('bk.queue')}: {data.queue.map((q) => jobName(q.job)).join(', ')}</p>
      {/if}
      {#if data.pendingRestore}
        <div class="pending">
          <span>{t('bk.restore.pending', { id: data.pendingRestore })}</span>
          {#if may.restore}<button class="secondary mini" disabled={busy}
            onclick={() => act('POST', '/backups/restore/cancel', {}, t('bk.restore.cancelled'), t('bk.restore.cancelConfirm'))}>{t('bk.restore.cancel')}</button>{/if}
        </div>
      {/if}
    </section>

    <!-- The backups -->
    <section class="card">
      <div class="section-head">
        <h2>{t('bk.list.title')}</h2>
      </div>
      {#if data.backups.length}
        <FilterChips options={filters} value={filter} onchange={(id) => (filter = id)} />
        <div class="rows">
          {#each shown as b (b.id)}
            <div class="row">
              <div class="row-main">
                <div class="row-title">
                  <strong>{dateTime(b.time)}</strong>
                  <span class="muted small">{b.jobName}</span>
                  {#if b.pinned}<span class="tag info" title={b.label}>📌 {b.label || t('bk.list.pinned')}</span>{/if}
                  {#if b.verified}<span class="tag {b.verifiedOk ? 'good' : 'bad'}">{b.verifiedOk ? t('bk.list.checked') : t('bk.list.broken')}</span>{/if}
                  {#if b.skipped}<span class="tag warn" title={t('bk.list.skippedHint')}>{t('bk.list.skipped', { n: b.skipped })}</span>{/if}
                </div>
                <div class="muted small">
                  {size(b.size)} · {t('bk.list.files', { n: b.files })} · {t('bk.trigger.' + b.trigger)}{b.by && !['schedule', 'update', 'restart'].includes(b.by) ? ' (' + b.by + ')' : ''}
                  · {b.copies.map(targetName).join(', ')}
                </div>
              </div>
              <div class="row-actions">
                {#if may.restore}
                  <button class="secondary mini" disabled={busy || !data.canRestore} title={data.canRestore ? '' : t('bk.restore.noStarter')}
                    onclick={() => restoreDialog.open(b)}>{t('bk.restore.button')}</button>
                {/if}
                {#if may.download}<a class="button secondary mini" href={'/api/backups/item/' + encodeURIComponent(b.id) + '/download'} download>{t('bk.list.download')}</a>{/if}
                {#if may.manage}
                  <details class="more">
                    <summary class="button secondary mini" aria-label={t('bk.list.more')}>⋯</summary>
                    <div class="menu">
                      <button type="button" disabled={busy}
                        onclick={(e) => {
                          e.currentTarget.closest('details').open = false;
                          if (b.pinned) act('POST', '/backups/item/' + encodeURIComponent(b.id) + '/pin', { on: 'false' }, t('bk.list.unpinned'));
                          else {
                            const label = prompt(t('bk.list.pinPrompt'), b.label || '');
                            if (label !== null) act('POST', '/backups/item/' + encodeURIComponent(b.id) + '/pin', { on: 'true', label }, t('bk.list.pinnedDone'));
                          }
                        }}>{b.pinned ? t('bk.list.unpin') : t('bk.list.pin')}</button>
                      <button type="button" disabled={busy || !!data.progress}
                        onclick={(e) => { e.currentTarget.closest('details').open = false; act('POST', '/backups/item/' + encodeURIComponent(b.id) + '/verify', {}, t('bk.list.verifyStarted')); }}>{t('bk.list.verify')}</button>
                      <button type="button" class="bad-text" disabled={busy}
                        onclick={(e) => { e.currentTarget.closest('details').open = false; act('POST', '/backups/item/' + encodeURIComponent(b.id) + '/delete', {}, t('bk.list.deleted'),
                          t('bk.list.deleteConfirm', { time: dateTime(b.time), targets: b.copies.map(targetName).join(', ') })); }}>{t('bk.list.delete')}</button>
                    </div>
                  </details>
                {/if}
              </div>
            </div>
          {/each}
        </div>
      {:else}
        <p class="muted">{t('bk.list.empty')}</p>
      {/if}
      {#if !data.canRestore && may.restore}<p class="muted tiny">{t('bk.restore.noStarterHint')}</p>{/if}
    </section>

    <!-- Jobs -->
    <section class="card">
      <div class="section-head">
        <h2>{t('bk.jobs.title')}</h2>
        <span class="grow"></span>
        {#if may.manage}<button class="secondary mini" disabled={!data.targets.length} onclick={() => jobDialog.open(null)}>+ {t('bk.jobs.add')}</button>{/if}
      </div>
      <div class="tiles">
        {#each data.jobs as j (j.id)}
          <div class="tile" class:off={!j.enabled}>
            <div class="tile-head">
              <span class="dot {!j.enabled ? 'off' : !j.last ? 'off' : j.last.ok ? 'good' : 'bad'}"></span>
              <strong>{j.name}</strong>
              {#if !j.enabled}<span class="tag">{t('bk.jobs.off')}</span>{/if}
            </div>
            <div class="small">{contents(j)}</div>
            <div class="muted small">{schedule(j)}</div>
            <div class="muted small">→ {j.targets.map(targetName).join(', ')}</div>
            <div class="muted small" title={j.last?.error || ''}>
              {lastLine(j)}{#if j.last && !j.last.ok}{' · '}<span class="bad-text">{j.last.error}</span>{/if}
              {#if j.next && data.enabled} · {t('bk.job.next', { time: dateTime(j.next) })}{/if}
            </div>
            <div class="tile-actions">
              {#if may.run}<button class="mini" disabled={busy || data.progress?.job === j.id || data.queue.some((q) => q.job === j.id)}
                onclick={() => act('POST', '/backups/run', { job: j.id }, t('bk.jobs.started', { job: j.name }))}>{t('bk.jobs.run')}</button>{/if}
              {#if may.manage}<button class="secondary mini" onclick={() => jobDialog.open(j)}>{t('bk.edit')}</button>{/if}
            </div>
          </div>
        {/each}
      </div>
      {#if !data.jobs.length}<p class="muted">{t('bk.jobs.empty')}</p>{/if}
    </section>

    <!-- Targets -->
    <section class="card">
      <div class="section-head">
        <h2>{t('bk.targets.title')}</h2>
        <span class="grow"></span>
        {#if may.manage}<button class="secondary mini" onclick={() => targetDialog.open(null)}>+ {t('bk.targets.add')}</button>{/if}
      </div>
      <div class="tiles">
        {#each data.targets as x (x.id)}
          {@const test = tests[x.id]}
          <div class="tile">
            <div class="tile-head">
              <span class="type">{t('bk.type.' + x.type)}</span>
              <strong>{x.name}</strong>
            </div>
            <div class="muted small mono-wrap">{targetInfo(x)}</div>
            <div class="muted small">
              {t('bk.targets.used', { size: size(x.used) + (x.maxGb > 0 ? ' / ' + size(x.maxGb * 1024 ** 3) : '') })}
            </div>
            {#if test?.text}<div class="small" class:good-text={test.ok} class:bad-text={!test.ok}>{test.text}</div>{/if}
            <div class="tile-actions">
              {#if may.manage}
                {#if cloud(x.type) && !x.options['refresh-token']}
                  <button class="mini" onclick={() => targetDialog.connect(x)}>{t('bk.targets.connect')}</button>
                {:else}
                  <button class="secondary mini" disabled={test?.busy} onclick={() => test(x)}>{test?.busy ? t('bk.test.running') : t('bk.targets.test')}</button>
                {/if}
                <button class="secondary mini" onclick={() => targetDialog.open(x)}>{t('bk.edit')}</button>
              {/if}
            </div>
          </div>
        {/each}
      </div>
    </section>
  {:else if !error}
    <p class="muted">{t('common.loading')}</p>
  {/if}
</div>

{#if data}
  <BackupJobDialog bind:this={jobDialog} {data} ondone={async (text) => { done(text); await load(); }} />
  <BackupTargetDialog bind:this={targetDialog} {data} ondone={async (text) => { done(text); await load(); }} />
  <BackupRestoreDialog bind:this={restoreDialog} {me} {data} ondone={async (text, bad) => { done(text, bad); await load(); }} />
{/if}

<style>
  .page {
    display: grid;
    gap: 16px;
    grid-template-columns: minmax(0, 1fr);
  }
  h2 {
    font-size: 1.05rem;
    margin: 0;
  }
  .section-head {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-bottom: 12px;
  }
  .grow {
    flex: 1;
  }
  .tiny {
    font-size: 0.78rem;
  }
  .mini {
    padding: 6px 11px;
    font-size: 0.85rem;
    border-radius: 8px;
  }
  a.mini, summary.mini {
    text-decoration: none;
  }
  a.button.secondary, summary.button.secondary {
    background: var(--surface-2);
    color: var(--text);
    border-color: var(--border);
  }
  .more {
    position: relative;
  }
  .more summary {
    list-style: none;
    cursor: pointer;
    min-width: 34px;
  }
  .more summary::-webkit-details-marker {
    display: none;
  }
  .menu {
    position: absolute;
    right: 0;
    top: calc(100% + 4px);
    z-index: 5;
    display: grid;
    min-width: 150px;
    padding: 4px;
    border: 1px solid var(--border);
    border-radius: 10px;
    background: var(--surface);
    box-shadow: var(--shadow);
  }
  .menu button {
    justify-content: flex-start;
    background: transparent;
    color: var(--text);
    font-weight: 500;
    padding: 8px 10px;
    border-radius: 7px;
  }
  .menu button:hover {
    background: var(--surface-2);
    filter: none;
  }
  .menu button.bad-text {
    color: var(--bad);
  }
  .state-card {
    display: grid;
    gap: 12px;
  }
  .state-row {
    display: flex;
    align-items: center;
    gap: 10px;
    flex-wrap: wrap;
  }
  .chip {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    font-weight: 600;
    font-size: 0.88rem;
    padding: 4px 11px;
    border-radius: 999px;
    background: var(--surface-2);
  }
  .dot {
    width: 9px;
    height: 9px;
    border-radius: 50%;
    background: var(--muted);
    flex: none;
  }
  .good .dot, .dot.good {
    background: var(--good);
  }
  .bad .dot, .dot.bad {
    background: var(--bad);
  }
  .dot.off {
    background: var(--border);
  }
  .running {
    display: grid;
    gap: 6px;
  }
  .running-head {
    display: flex;
    align-items: center;
    gap: 10px;
    flex-wrap: wrap;
  }
  .bar {
    height: 8px;
    border-radius: 999px;
    background: var(--surface-2);
    overflow: hidden;
  }
  .bar span {
    display: block;
    height: 100%;
    background: var(--accent);
    border-radius: 999px;
    transition: width 0.6s;
  }
  .bar.indeterminate span {
    animation: slide 1.4s ease-in-out infinite;
  }
  @keyframes slide {
    from { margin-left: -30%; }
    to { margin-left: 100%; }
  }
  .pending {
    display: flex;
    align-items: center;
    gap: 10px;
    flex-wrap: wrap;
    padding: 10px 12px;
    border-radius: 10px;
    background: color-mix(in srgb, var(--warn) 14%, transparent);
    font-size: 0.9rem;
  }
  .rows {
    display: grid;
  }
  .row {
    display: flex;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    padding: 10px 0;
    border-top: 1px solid var(--border);
    flex-wrap: wrap;
  }
  .row:first-child {
    border-top: 0;
  }
  .row-main {
    min-width: 0;
    flex: 1 1 320px;
  }
  .row-title {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }
  .row-actions, .tile-actions {
    display: flex;
    gap: 6px;
    flex-wrap: wrap;
    justify-content: flex-start;
  }
  .tag {
    font-size: 0.74rem;
    font-weight: 700;
    padding: 2px 8px;
    border-radius: 999px;
    background: var(--surface-2);
    color: var(--muted);
  }
  .tag.good {
    color: var(--good);
    background: color-mix(in srgb, var(--good) 14%, transparent);
  }
  .tag.bad {
    color: var(--bad);
    background: color-mix(in srgb, var(--bad) 14%, transparent);
  }
  .tag.warn {
    color: var(--warn);
    background: color-mix(in srgb, var(--warn) 14%, transparent);
  }
  .tag.info {
    color: var(--accent);
    background: color-mix(in srgb, var(--accent) 12%, transparent);
  }
  .tiles {
    display: grid;
    gap: 12px;
    grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  }
  .tile {
    display: grid;
    gap: 5px;
    align-content: start;
    padding: 14px;
    border: 1px solid var(--border);
    border-radius: 12px;
    background: var(--surface);
  }
  .tile.off {
    opacity: 0.7;
  }
  .tile-head {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .tile-actions {
    margin-top: 6px;
  }
  .type {
    font-size: 0.72rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--muted);
    border: 1px solid var(--border);
    border-radius: 6px;
    padding: 1px 6px;
  }
  .mono-wrap {
    font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
    overflow-wrap: anywhere;
  }
  .good-text {
    color: var(--good);
  }
  .bad-text {
    color: var(--bad);
  }
</style>
