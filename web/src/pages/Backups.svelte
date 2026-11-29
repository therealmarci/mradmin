<script>
  // Server -> Backups. On top the key figures (planned on/off, next and last backup, space) and what runs right now;
  // then the backup browser - a time line of all backups, the list by day and the chosen backup with its content
  // tree - and below it the jobs and the targets. Everything is checked again by the server
  // (BackupRoutes.java); secrets of the targets never come to the page.
  import { untrack } from 'svelte';
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { dateTime, ago } from '../lib/format.js';
  import Toast from '../components/Toast.svelte';
  import Timeline from '../components/backup/Timeline.svelte';
  import BackupDetail from '../components/backup/BackupDetail.svelte';
  import Badge from '../components/backup/Badge.svelte';
  import JobWizard from '../components/backup/JobWizard.svelte';
  import TargetWizard from '../components/backup/TargetWizard.svelte';
  import TargetSpace from '../components/backup/TargetSpace.svelte';
  import { marks } from '../lib/backupMarks.js';
  import BackupRestoreDialog from '../components/BackupRestoreDialog.svelte';

  let { me } = $props();

  let data = $state(null);
  let error = $state('');
  let message = $state('');
  let tone = $state('good');
  let busy = $state(false);
  let selected = $state(null);
  let day = $state(null);
  let range = $state(14);
  let tests = $state({});
  // free and total space per target, measured when the page opens (GET /api/backups/space)
  let space = $state({});
  let spaceLoading = $state(false);
  let spaceDialog = $state();

  let wizard = $state();
  let targetDialog = $state();
  let restoreDialog = $state();

  const PALETTE = ['var(--series-1)', 'var(--series-2)', 'var(--series-3)', '#9b6bd6', '#d9a520', '#2bb3b3'];

  async function load() {
    try {
      data = await api('GET', '/backups');
      error = '';
      // the newest day with backups, its newest backup - unless something is chosen that still exists
      // the newest day with backups at first; a day picked by hand stays, also when it has none
      if (day === null) day = data.backups[0] ? dayOf(data.backups[0].time) : null;
      if (!selected || !data.backups.some((b) => b.id === selected && dayOf(b.time) === day)) {
        selected = data.backups.find((b) => dayOf(b.time) === day)?.id ?? null;
      }
    } catch (e) {
      error = errorText(e);
    }
  }

  async function loadSpace() {
    spaceLoading = true;
    try {
      space = (await api('GET', '/backups/space')).targets ?? {};
    } catch {
      // the targets keep showing what they know
    } finally {
      spaceLoading = false;
    }
  }

  $effect(() => {
    load();
    untrack(() => loadSpace());
    // every 2 seconds while something runs, otherwise every 10
    let ticks = 0;
    const timer = setInterval(() => {
      ticks++;
      const running = untrack(() => !!(data?.progress || data?.queue?.length));
      if (document.visibilityState === 'visible' && (running || ticks % 5 === 0)) load();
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

  const may = $derived(data?.may ?? {});
  const colors = $derived(Object.fromEntries((data?.jobs ?? []).map((j, i) => [j.id, PALETTE[i % PALETTE.length]])));
  const colorOf = (job) => colors[job] ?? 'var(--muted)';
  const backup = $derived(data?.backups.find((b) => b.id === selected) ?? null);
  function dayOf(time) {
    const d = new Date(time);
    d.setHours(0, 0, 0, 0);
    return d.getTime();
  }
  const dayItems = $derived(!data || day === null ? [] : data.backups.filter((b) => dayOf(b.time) === day));
  function pickDay(d) {
    day = d;
    selected = data.backups.find((b) => dayOf(b.time) === d)?.id ?? null;
  }
  const dayLabel = (time) => {
    const d = new Date(time).toDateString();
    if (d === new Date().toDateString()) return t('bk.day.today');
    if (d === new Date(Date.now() - 86_400_000).toDateString()) return t('bk.day.yesterday');
    return new Date(time).toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long' });
  };
  const nextJob = $derived((data?.jobs ?? []).filter((j) => j.next > 0).sort((a, b) => a.next - b.next)[0] ?? null);
  const lastBackup = $derived(data?.backups[0] ?? null);
  const failedJobs = $derived((data?.jobs ?? []).filter((j) => j.last && !j.last.ok));
  const totalUsed = $derived((data?.targets ?? []).reduce((s, x) => s + (x.used || 0), 0));
  const percent = (p) => (p.total > 0 ? Math.min(100, Math.round((p.done / p.total) * 100)) : null);
  const cloud = (type) => ['gdrive', 'onedrive', 'dropbox'].includes(type);
  const time = (ms) => new Date(ms).toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' });

  /** "daily at 04:00", "every 6 hours", "only by hand" */
  function schedule(j) {
    if (j.intervalHours > 0) return j.intervalHours === 1 ? t('bk.wz.s.hourly') : t('bk.wz.s.every', { n: j.intervalHours });
    return j.times.length ? t('bk.wz.s.at', { times: j.times.join(', ') }) : t('bk.wz.s.manual');
  }

  function targetInfo(x) {
    const o = x.options;
    switch (x.type) {
      case 'local': return o.path || 'backups';
      case 'sftp': return (o.user ? o.user + '@' : '') + (o.host || '?');
      case 's3': return (o.bucket || '?') + (o.prefix ? '/' + o.prefix : '');
      default: return o.account || (o['refresh-token'] ? t('bk.target.connected') : t('bk.target.notConnected'));
    }
  }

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

  function backupAction(kind) {
    const b = backup;
    const path = '/backups/item/' + encodeURIComponent(b.id);
    if (kind === 'pin') {
      if (b.pinned) act('POST', path + '/pin', { on: 'false' }, t('bk.list.unpinned'));
      else {
        const label = prompt(t('bk.list.pinPrompt'), b.label || '');
        if (label !== null) act('POST', path + '/pin', { on: 'true', label }, t('bk.list.pinnedDone'));
      }
    } else if (kind === 'verify') {
      act('POST', path + '/verify', {}, t('bk.list.verifyStarted'));
    } else if (kind === 'delete') {
      act('POST', path + '/delete', {}, t('bk.list.deleted'),
        t('bk.list.deleteConfirm', { time: dateTime(b.time), targets: b.copies.map((c) => data.targets.find((x) => x.id === c)?.name ?? c).join(', ') }));
    }
  }
</script>

<div class="page">
  {#if error}<div class="error">{error}</div>{/if}
  <Toast text={message} {tone} />

  {#if data}
    <!-- Key figures -->
    <section class="kpis">
      <div class="kpi">
        <span class="k-label">{t('bk.kpi.state')}</span>
        <span class="k-value"><span class="dot {data.configError ? 'bad' : data.enabled ? 'good' : 'off'}"></span>
          {data.configError ? t('bk.state.brokenShort') : data.enabled ? t('bk.state.onShort') : t('bk.state.offShort')}</span>
        <span class="k-sub" title={data.configError || ''}>{data.configError ? data.configError : data.enabled
          ? t('bk.kpi.jobs', { n: data.jobs.filter((j) => j.enabled).length }) : t('bk.state.offHintShort')}</span>
      </div>
      <div class="kpi">
        <span class="k-label">{t('bk.kpi.next')}</span>
        <span class="k-value">{nextJob ? dateTime(nextJob.next) : '–'}</span>
        <span class="k-sub">{nextJob ? nextJob.name : data.enabled ? t('bk.kpi.noneNext') : t('bk.state.offShort')}</span>
      </div>
      <div class="kpi" class:warn={failedJobs.length}>
        <span class="k-label">{t('bk.kpi.last')}</span>
        <span class="k-value">{lastBackup ? ago(lastBackup.time) : '–'}</span>
        <span class="k-sub">{failedJobs.length ? t('bk.kpi.failed', { list: failedJobs.map((j) => j.name).join(', ') })
          : lastBackup ? lastBackup.jobName + ' · ' + size(lastBackup.size) : t('bk.list.emptyShort')}</span>
      </div>
      <div class="kpi">
        <span class="k-label">{t('bk.kpi.space')}</span>
        <span class="k-value">{size(totalUsed)}</span>
        <span class="k-sub">{t('bk.kpi.backups', { n: data.backups.length })}</span>
      </div>
    </section>

    {#if data.progress}
      {@const p = data.progress}
      {@const pc = percent(p)}
      <section class="running">
        <span class="spin" aria-hidden="true"></span>
        <div class="run-text">
          <div><strong>{p.jobName}</strong> <span class="muted small">{t('bk.phase.' + p.phase, { target: p.target })} · {t('bk.runningSince', { time: ago(p.started) })}{data.queue.length ? ' · ' + t('bk.queue') + ': ' + data.queue.map((q) => data.jobs.find((j) => j.id === q.job)?.name ?? q.job).join(', ') : ''}</span></div>
          <div class="bar" class:indeterminate={pc == null}><span style="width: {pc ?? 30}%"></span></div>
        </div>
        <span class="mono small">{pc == null ? '' : pc + ' %'}</span>
        {#if may.run}<button class="danger mini" disabled={busy} onclick={() => act('POST', '/backups/cancel', {}, t('bk.cancelled'), t('bk.cancelConfirm'))}>{t('bk.cancel')}</button>{/if}
      </section>
    {/if}
    {#if data.pendingRestore}
      <section class="pending">
        <span>↺ {t('bk.restore.pending', { id: data.pendingRestore })}</span>
        {#if may.restore}<button class="secondary mini" disabled={busy}
          onclick={() => act('POST', '/backups/restore/cancel', {}, t('bk.restore.cancelled'), t('bk.restore.cancelConfirm'))}>{t('bk.restore.cancel')}</button>{/if}
      </section>
    {/if}

    <section class="card group">
      <div class="g-head">
        <div class="g-title"><h2>{t('bk.list.title')}</h2><span class="muted small">{t('bk.browser.sub')}</span></div>
      </div>
      <div class="sub">
        <Timeline backups={data.backups} {day} bind:range onselect={pickDay} />
      </div>
      {#if data.backups.length}
        <div class="split">
          <div class="sub list">
            <div class="l-head">
              <strong>{day !== null ? dayLabel(day) : ''}</strong>
              <span class="muted tiny">{t('bk.day.summary', { n: dayItems.length, size: size(dayItems.reduce((s, b) => s + b.size, 0)) })}</span>
            </div>
            <div class="rows">
              {#each dayItems as b (b.id)}
                <button type="button" class="item" class:on={b.id === selected} onclick={() => (selected = b.id)}
                  title={time(b.time) + ' · ' + t('bk.trigger.' + b.trigger)}>
                  <i style="background: {colorOf(b.job)}"></i>
                  <span class="i-job">{b.jobName}</span>
                  <span class="i-flags">
                    {#each marks(b) as m (m)}
                      <Badge kind={m} title={m === 'pinned' && b.label ? t('bk.badge.pinned') + ': ' + b.label
                        : m === 'auto' && b.expires ? t('bk.list.autoHint', { why: t('bk.trigger.' + b.trigger), time: new Date(b.expires).toLocaleString(undefined, { dateStyle: 'short', timeStyle: 'short' }) }) : ''} />
                    {/each}
                  </span>
                  <span class="i-size">{size(b.size)}</span>
                </button>
              {/each}
              {#if !dayItems.length}<p class="muted small pad">{day === null ? t('bk.list.pickDay') : t('bk.list.noneThatDay')}</p>{/if}
            </div>
            <div class="legend">
              {#each ['full', 'delta', 'manual', 'pinned', 'auto'] as k (k)}
                <span title={t('bk.badge.' + k)}><Badge kind={k} /> {t('bk.badge.short.' + k)}</span>
              {/each}
            </div>
          </div>
          <div class="sub detail-wrap">
            {#if backup}
              <BackupDetail {backup} {data} {size} {busy} color={colorOf(backup.job)}
                onrestore={(ids, labels) => restoreDialog.open(backup, ids, labels)} onaction={backupAction} />
            {:else}
              <div class="none">
                <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="5" width="18" height="16" rx="3" /><path d="M3 10h18M8 2.5v4M16 2.5v4M9 14.5l6 4M15 14.5l-6 4" /></svg>
                <strong>{dayItems.length ? t('bk.list.pick') : t('bk.list.noneTitle')}</strong>
                {#if !dayItems.length && day !== null}<span class="muted small">{t('bk.list.noneHint', { day: dayLabel(day) })}</span>{/if}
              </div>
            {/if}
          </div>
        </div>
      {:else}
        <div class="sub empty">
          <strong>{t('bk.list.emptyTitle')}</strong>
          <span class="muted small">{t('bk.list.empty')}</span>
        </div>
      {/if}
    </section>

    <div class="manage">
      <section class="card group">
        <div class="g-head">
          <div class="g-title"><h2>{t('bk.jobs.title')}</h2><span class="muted small">{t('bk.jobs.sub')}</span></div>
          {#if may.manage}<button class="secondary mini" disabled={!data.targets.length} onclick={() => wizard.open(null)}>+ {t('bk.jobs.addShort')}</button>{/if}
        </div>
        <div class="tiles">
          {#each data.jobs as j (j.id)}
            <div class="sub job" class:off={!j.enabled} style="--c: {colorOf(j.id)}">
              <button type="button" class="job-main" disabled={!may.manage} onclick={() => wizard.open(j)}>
                <span class="j-name">{j.name}{#if !j.enabled}<span class="muted small"> · {t('bk.jobs.off')}</span>{/if}</span>
                <span class="j-line">{schedule(j)} · {j.targets.map((id) => data.targets.find((x) => x.id === id)?.name ?? id).join(', ')}</span>
                <span class="j-line" class:bad-text={j.last && !j.last.ok} title={j.last?.error || ''}>
                  {j.last && !j.last.ok ? t('bk.job.lastFailed') : j.next && data.enabled ? t('bk.job.next', { time: dateTime(j.next) })
                    : j.last ? t('bk.job.lastOk') + ' ' + ago(j.last.time) : t('bk.job.never')}
                </span>
              </button>
              {#if may.run}<button class="run" title={t('bk.jobs.run')} aria-label={t('bk.jobs.run')}
                disabled={busy || data.progress?.job === j.id || data.queue.some((q) => q.job === j.id)}
                onclick={() => act('POST', '/backups/run', { job: j.id }, t('bk.jobs.started', { job: j.name }))}>▶</button>{/if}
            </div>
          {/each}
          {#if !data.jobs.length}<p class="muted small">{t('bk.jobs.empty')}</p>{/if}
        </div>
      </section>

      <section class="card group">
        <div class="g-head">
          <div class="g-title"><h2>{t('bk.targets.title')}</h2><span class="muted small">{t('bk.targets.sub')}</span></div>
          {#if may.manage}<button class="secondary mini" onclick={() => targetDialog.open(null)}>+ {t('bk.targets.addShort')}</button>{/if}
        </div>
        <div class="tiles">
          {#each data.targets as x (x.id)}
            {@const tr = tests[x.id]}
            {@const max = x.maxGb > 0 ? x.maxGb * 1024 ** 3 : 0}
            {@const sp = space[x.id]}
            {@const left = max ? Math.max(0, sp && sp.free >= 0 ? Math.min(max - x.used, sp.free) : max - x.used) : sp && sp.free >= 0 ? sp.free : -1}
            {@const fill = max ? x.used / max : sp && sp.total > 0 && sp.free >= 0 ? 1 - sp.free / sp.total : -1}
            <div class="sub target">
              <div class="t-head">
                <span class="type">{t('bk.type.' + x.type)}</span>
                <button type="button" class="t-name" disabled={!may.manage} onclick={() => targetDialog.open(x)}>{x.name}</button>
              </div>
              <span class="t-info">{targetInfo(x)}</span>
              {#if fill >= 0}
                <div class="meter" class:warn={fill > 0.85}><span style="width: {Math.min(100, fill * 100)}%"></span></div>
              {/if}
              <div class="t-space">
                <span class="t-free">{t('bk.space.freeLabel')}
                  <strong>{left >= 0 ? size(left) : spaceLoading ? t('bk.space.measuring') : t('bk.space.unknown')}</strong>{#if max}<span class="muted">&nbsp;/ {size(max)}</span>{/if}</span>
                <span class="t-sub">{t('bk.space.byBackups', { size: size(x.used) })}</span>
              </div>
              {#if tr?.text}<span class="small" class:good-text={tr.ok} class:bad-text={!tr.ok}>{tr.text}</span>{/if}
              {#if may.manage}
                <div class="t-actions">
                  <button class="secondary mini" onclick={() => spaceDialog.open(x)}>{t('bk.space.details')}</button>
                  {#if cloud(x.type) && !x.options['refresh-token']}
                    <button class="mini" onclick={() => targetDialog.connect(x)}>{t('bk.targets.connect')}</button>
                  {:else}
                    <button class="secondary mini" disabled={tr?.busy} onclick={() => test(x)}>{tr?.busy ? t('bk.test.running') : t('bk.targets.test')}</button>
                  {/if}
                </div>
              {/if}
            </div>
          {/each}
        </div>
      </section>
    </div>
  {:else if !error}
    <p class="muted">{t('common.loading')}</p>
  {/if}
</div>

{#if data}
  <JobWizard bind:this={wizard} {data} {size} ondone={async (text) => { done(text); await load(); }} />
  <TargetWizard bind:this={targetDialog} {data} ondone={async (text) => { done(text); await load(); loadSpace(); }} />
  <TargetSpace bind:this={spaceDialog} {data} {space} {size} onrefresh={loadSpace} />
  <BackupRestoreDialog bind:this={restoreDialog} {me} {data} ondone={async (text, bad) => { done(text, bad); await load(); }} />
{/if}

<style>
  .page {
    display: grid;
    gap: 14px;
    grid-template-columns: minmax(0, 1fr);
  }
  .small {
    font-size: 0.84rem;
  }
  .mini {
    padding: 5px 10px;
    font-size: 0.82rem;
    border-radius: 8px;
  }
  button.secondary.mini {
    background: var(--surface-2);
    color: var(--text);
    border: 1px solid var(--border);
  }
  .dot {
    width: 9px;
    height: 9px;
    border-radius: 50%;
    display: inline-block;
    background: var(--border);
  }
  .dot.good {
    background: var(--good);
  }
  .dot.bad {
    background: var(--bad);
  }
  .good-text {
    color: var(--good);
  }
  .bad-text {
    color: var(--bad);
  }

  /* key figures */
  .kpis {
    display: grid;
    gap: 12px;
    grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  }
  .kpi {
    display: grid;
    gap: 2px;
    padding: 14px 16px;
    border: 1px solid var(--border);
    border-radius: var(--radius);
    background: var(--surface);
    min-width: 0;
  }
  .kpi.warn {
    border-color: color-mix(in srgb, var(--bad) 45%, var(--border));
  }
  .k-label {
    font-size: 0.72rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--muted);
  }
  .k-value {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 1.2rem;
    font-weight: 700;
    font-variant-numeric: tabular-nums;
  }
  .k-sub {
    font-size: 0.8rem;
    color: var(--muted);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .kpi.warn .k-sub {
    color: var(--bad);
  }

  /* running backup, waiting restore */
  .running, .pending {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 12px 16px;
    border-radius: var(--radius);
    border: 1px solid color-mix(in srgb, var(--accent) 40%, var(--border));
    background: color-mix(in srgb, var(--accent) 7%, var(--surface));
  }
  .pending {
    border-color: color-mix(in srgb, var(--warn) 45%, var(--border));
    background: color-mix(in srgb, var(--warn) 10%, var(--surface));
    font-size: 0.9rem;
    flex-wrap: wrap;
  }
  .run-text {
    display: grid;
    gap: 6px;
    flex: 1;
    min-width: 0;
  }
  .spin {
    width: 16px;
    height: 16px;
    border-radius: 50%;
    border: 2px solid color-mix(in srgb, var(--accent) 30%, transparent);
    border-top-color: var(--accent);
    animation: spin 0.9s linear infinite;
    flex: none;
  }
  @keyframes spin {
    to { transform: rotate(360deg); }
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

  /* groups (cards) with sub-tiles */
  .group {
    display: grid;
    gap: 12px;
    min-width: 0;
    align-content: start;
  }
  .g-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }
  .g-title {
    display: grid;
    gap: 1px;
    min-width: 0;
  }
  .g-title h2 {
    margin: 0;
    font-size: 1.05rem;
  }
  .sub {
    padding: 12px 14px;
    border: 1px solid var(--border);
    border-radius: 12px;
    background: var(--surface-2);
    min-width: 0;
  }
  .tiny {
    font-size: 0.76rem;
  }

  /* browser */
  .split {
    display: grid;
    grid-template-columns: 300px minmax(0, 1fr);
    gap: 12px;
    align-items: start;
  }
  @media (max-width: 860px) {
    .split {
      grid-template-columns: minmax(0, 1fr);
    }
  }
  .list {
    display: grid;
    gap: 8px;
    align-content: start;
  }
  .l-head {
    display: grid;
    gap: 1px;
    padding: 0 4px 6px;
    border-bottom: 1px solid var(--border);
  }
  .rows {
    display: grid;
    gap: 3px;
  }
  .item i {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    display: inline-block;
    flex: none;
  }
  .item {
    display: grid;
    grid-template-columns: 8px minmax(0, 1fr) auto 64px;
    align-items: center;
    gap: 8px;
    justify-content: stretch;
    text-align: left;
    padding: 7px 8px;
    border-radius: 8px;
    background: transparent;
    color: var(--text);
    border: 1px solid transparent;
    font-weight: 400;
    font-size: 0.86rem;
  }
  .item:hover {
    background: var(--surface);
    filter: none;
  }
  .item.on {
    background: color-mix(in srgb, var(--accent) 10%, var(--surface));
    border-color: color-mix(in srgb, var(--accent) 45%, transparent);
  }
  .i-job {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    font-weight: 600;
  }
  .i-flags {
    display: inline-flex;
    gap: 3px;
  }
  .i-size {
    color: var(--muted);
    font-size: 0.78rem;
    font-variant-numeric: tabular-nums;
    text-align: right;
  }
  .legend {
    display: flex;
    flex-wrap: wrap;
    gap: 6px 12px;
    padding: 8px 4px 0;
    border-top: 1px solid var(--border);
    font-size: 0.74rem;
    color: var(--muted);
  }
  .legend span {
    display: inline-flex;
    align-items: center;
    gap: 5px;
  }
  .detail-wrap {
    min-width: 0;
    container-type: inline-size;
  }
  .none {
    display: grid;
    justify-items: center;
    gap: 6px;
    padding: 40px 16px;
    text-align: center;
  }
  .none svg {
    width: 36px;
    height: 36px;
    fill: none;
    stroke: var(--muted);
    stroke-width: 1.4;
    stroke-linecap: round;
  }
  .pad {
    padding: 8px;
  }
  .empty {
    display: grid;
    justify-items: center;
    gap: 6px;
    padding: 30px 10px;
    text-align: center;
  }

  /* jobs and targets */
  .manage {
    display: grid;
    gap: 14px;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    align-items: start;
  }
  @media (max-width: 860px) {
    .manage {
      grid-template-columns: minmax(0, 1fr);
    }
  }
  .tiles {
    display: grid;
    gap: 8px;
  }
  .job {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    align-items: center;
    gap: 10px;
    border-left: 4px solid var(--c);
  }
  .job.off {
    opacity: 0.65;
  }
  .job-main {
    display: grid;
    gap: 2px;
    justify-items: start;
    justify-content: stretch;
    text-align: left;
    background: transparent;
    color: var(--text);
    border: 0;
    padding: 0;
    font-weight: 400;
    min-width: 0;
  }
  .job-main:disabled, .t-name:disabled {
    opacity: 1;
    cursor: default;
  }
  .j-name {
    font-weight: 600;
    font-size: 0.92rem;
  }
  .j-line {
    font-size: 0.78rem;
    color: var(--muted);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    max-width: 100%;
  }
  .j-line.bad-text {
    color: var(--bad);
  }
  .run {
    width: 32px;
    height: 32px;
    padding: 0;
    border-radius: 50%;
    font-size: 0.72rem;
  }
  .target {
    display: grid;
    gap: 4px;
  }
  .t-head {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .type {
    font-size: 0.66rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--muted);
    border: 1px solid var(--border);
    border-radius: 5px;
    padding: 1px 5px;
  }
  .t-name {
    background: transparent;
    color: var(--text);
    border: 0;
    padding: 0;
    font-weight: 600;
    font-size: 0.92rem;
  }
  .t-info {
    font: 0.76rem ui-monospace, SFMono-Regular, Consolas, monospace;
    color: var(--muted);
    overflow-wrap: anywhere;
  }
  .t-sub {
    font-size: 0.76rem;
    color: var(--muted);
  }
  .meter {
    height: 5px;
    border-radius: 999px;
    background: var(--surface);
    overflow: hidden;
  }
  .meter span {
    display: block;
    height: 100%;
    background: var(--accent);
  }
  .meter.warn span {
    background: var(--warn);
  }
  .t-actions {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    margin-top: 4px;
  }
  .t-space {
    display: grid;
    gap: 1px;
  }
  .t-free {
    font-size: 0.84rem;
  }
  .t-free strong {
    font-variant-numeric: tabular-nums;
  }
</style>

