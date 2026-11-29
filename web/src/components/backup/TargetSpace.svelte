<script>
  // Details of a target's storage: a pie of the whole storage (backups of MRadmin, other data, free), the size limit
  // of the target, and an estimate - how many more backups fit and whether the retention of the jobs that go there
  // has room. The space comes from GET /api/backups/space (asked when the page opens or with "Measure again").
  import { t } from '../../lib/i18n.js';
  import { preview, estimate } from '../../lib/retention.js';

  let { data, space = {}, size, onrefresh } = $props();

  let dialog = $state();
  let target = $state(null);
  let busy = $state(false);

  export function open(x) {
    target = x;
    dialog?.showModal();
  }
  const close = () => dialog?.close();

  async function refresh() {
    busy = true;
    try {
      await onrefresh?.();
    } finally {
      busy = false;
    }
  }

  const s = $derived(target ? space[target.id] : null);
  const used = $derived(target?.used || 0);
  const limit = $derived(target?.maxGb > 0 ? target.maxGb * 1024 ** 3 : 0);
  const total = $derived(s && s.total > 0 ? s.total : 0);
  const free = $derived(s && s.free >= 0 ? s.free : -1);
  const other = $derived(total > 0 && free >= 0 ? Math.max(0, total - free - used) : 0);
  /** What backups may still use here: free space, and not more than the limit allows. */
  const room = $derived.by(() => {
    let r = free;
    if (limit) r = r < 0 ? limit - used : Math.min(r, limit - used);
    return r < 0 && !limit ? -1 : Math.max(0, r);
  });

  // the pie: backups, other data, free
  const slices = $derived.by(() => {
    if (!total) return [];
    const list = [
      { key: 'backups', bytes: Math.min(used, total), color: 'var(--accent)' },
      { key: 'other', bytes: other, color: 'color-mix(in srgb, var(--muted) 60%, var(--surface))' },
      { key: 'free', bytes: Math.max(0, free), color: 'color-mix(in srgb, var(--good) 35%, var(--surface))' },
    ];
    let start = 0;
    return list.map((x) => {
      const part = x.bytes / total;
      const slice = { ...x, part, start };
      start += part;
      return slice;
    });
  });
  const R = 54;
  const C = 2 * Math.PI * R;

  const jobs = $derived(target ? data.jobs.filter((j) => j.targets.includes(target.id)) : []);
  const mine = $derived(target ? data.backups.filter((b) => b.copies.includes(target.id) && !b.auto) : []);
  /** The next backup: as big as the newest complete backup of the jobs that go here. */
  const next = $derived.by(() => {
    let n = 0;
    for (const j of jobs) {
      const full = mine.find((b) => b.job === j.id && !b.base);
      if (full) n = Math.max(n, full.size);
    }
    return n;
  });
  const fits = $derived(next > 0 && room >= 0 ? Math.floor(room / next) : null);
  /** What the retention of the jobs needs here when it is full, against what backups may use. */
  const rotation = $derived.by(() => {
    if (!jobs.length) return null;
    let need = 0;
    const rows = [];
    for (const j of jobs) {
      const keep = { mode: 'rules', last: 10, allDays: 0, hourly: 0, daily: 0, weekly: 0, monthly: 0, yearly: 0, newest: 0, ...j.keep };
      const job = { ...j, keep, when: j.intervalHours > 0 ? 'interval' : j.times.length ? 'times' : 'manual' };
      const r = preview(job);
      const bytes = estimate(r, data.backups, j.id, j.incremental);
      if (bytes == null) continue;
      need += bytes;
      rows.push({ name: j.name, count: r.count, bytes });
    }
    if (!rows.length || room < 0) return { rows, need, verdict: null };
    const capacity = used + room;
    const verdict = need > capacity ? 'no' : need > capacity * 0.9 ? 'tight' : 'yes';
    return { rows, need, capacity, verdict };
  });
  const pct = (n, of) => (of > 0 ? Math.round((n / of) * 100) : 0);
</script>

<dialog bind:this={dialog} aria-labelledby="bk-sp-title">
  {#if target}
    <div class="wz">
      <header class="top">
        <h3 id="bk-sp-title">{t('bk.space.title', { target: target.name })}</h3>
        <button type="button" class="x" onclick={close} aria-label={t('common.close')}>✕</button>
      </header>

      <section class="group">
        <div class="g-head"><strong>{t('bk.space.g.usage')}</strong><span>{t('bk.space.g.usageSub')}</span></div>
        <div class="tile usage">
          {#if total}
            <svg class="pie" viewBox="0 0 140 140" role="img" aria-label={t('bk.space.g.usage')}>
              <circle cx="70" cy="70" r={R} class="ring" />
              {#each slices as x (x.key)}
                {#if x.part > 0}
                  <circle cx="70" cy="70" r={R} fill="none" stroke={x.color} stroke-width="20"
                    stroke-dasharray="{x.part * C} {C}" stroke-dashoffset={-x.start * C} transform="rotate(-90 70 70)" />
                {/if}
              {/each}
              <text x="70" y="66" class="p-big">{pct(Math.max(0, free), total)} %</text>
              <text x="70" y="84" class="p-small">{t('bk.space.free')}</text>
            </svg>
            <div class="legend">
              {#each slices as x (x.key)}
                <div class="lg"><i style="background: {x.color}"></i><span>{t('bk.space.part.' + x.key)}</span>
                  <strong>{size(x.bytes)}</strong><em>{pct(x.bytes, total)} %</em></div>
              {/each}
              <div class="lg total"><i></i><span>{t('bk.space.total')}</span><strong>{size(total)}</strong><em></em></div>
            </div>
          {:else}
            <div class="unknown">
              <p>{s ? t('bk.space.noTotal') : t('bk.space.notMeasured')}</p>
              <div class="lg"><i style="background: var(--accent)"></i><span>{t('bk.space.part.backups')}</span><strong>{size(used)}</strong><em></em></div>
              {#if free >= 0}<div class="lg"><i style="background: color-mix(in srgb, var(--good) 35%, var(--surface))"></i><span>{t('bk.space.part.free')}</span><strong>{size(free)}</strong><em></em></div>{/if}
            </div>
          {/if}
        </div>
        {#if limit}
          <div class="tile">
            <div class="lim-head"><span>{t('bk.space.limit')}</span><strong>{size(used)} / {size(limit)}</strong></div>
            <div class="meter" class:warn={used / limit > 0.85}><span style="width: {Math.min(100, (used / limit) * 100)}%"></span></div>
          </div>
        {/if}
      </section>

      <section class="group">
        <div class="g-head"><strong>{t('bk.space.g.forecast')}</strong><span>{t('bk.space.g.forecastSub')}</span></div>
        <div class="facts">
          <div class="tile fact"><span class="f-label">{t('bk.space.room')}</span><strong>{room >= 0 ? size(room) : '–'}</strong>
            <span class="f-sub">{limit ? t('bk.space.roomLimit') : t('bk.space.roomFree')}</span></div>
          <div class="tile fact"><span class="f-label">{t('bk.space.next')}</span><strong>{next ? size(next) : '–'}</strong>
            <span class="f-sub">{t('bk.space.nextSub')}</span></div>
          <div class="tile fact" class:bad={fits === 0}><span class="f-label">{t('bk.space.fits')}</span>
            <strong>{fits == null ? '–' : fits > 999 ? '999+' : fits}</strong><span class="f-sub">{t('bk.space.fitsSub')}</span></div>
        </div>
        {#if rotation}
          <div class="tile">
            <div class="rot-head">
              <span>{t('bk.space.rotation')}</span>
              {#if rotation.verdict}<span class="pill {rotation.verdict}">{t('bk.space.verdict.' + rotation.verdict)}</span>{/if}
            </div>
            {#each rotation.rows as r (r.name)}
              <div class="rot-row"><span>{r.name}</span><span class="muted">{t('bk.space.backups', { n: r.count })}</span><strong>~{size(r.bytes)}</strong></div>
            {/each}
            {#if rotation.verdict}
              <p class="hint">{rotation.verdict === 'no' ? t('bk.space.rotationNo', { need: size(rotation.need), have: size(rotation.capacity), missing: size(rotation.need - rotation.capacity) })
                : t('bk.space.rotationYes', { need: size(rotation.need), have: size(rotation.capacity) })}</p>
            {:else}
              <p class="hint">{t('bk.space.rotationUnknown')}</p>
            {/if}
          </div>
        {:else}
          <p class="hint pad">{t('bk.space.noJobs')}</p>
        {/if}
      </section>

      <footer class="foot">
        <span class="hint">{s?.checked ? t('bk.space.checked', { time: new Date(s.checked).toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' }) }) : ''}</span>
        <span class="grow"></span>
        <button type="button" class="ghost" disabled={busy} onclick={refresh}>{busy ? t('bk.space.measuring') : t('bk.space.measure')}</button>
        <button type="button" onclick={close}>{t('common.close')}</button>
      </footer>
    </div>
  {/if}
</dialog>

<style>
  dialog {
    width: min(640px, calc(100vw - 32px));
    max-height: calc(100dvh - 32px);
    border: 1px solid var(--border);
    border-radius: var(--radius);
    background: var(--surface);
    color: var(--text);
    padding: 0;
    scrollbar-width: none;
  }
  dialog::-webkit-scrollbar {
    display: none;
  }
  dialog::backdrop {
    background: rgb(0 0 0 / 50%);
  }
  .wz {
    display: grid;
    gap: 14px;
    padding: 18px 20px;
  }
  .top {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .top h3 {
    margin: 0;
    flex: 1;
    font-size: 1.15rem;
  }
  .x {
    background: transparent;
    color: var(--muted);
    border: 0;
    padding: 4px 8px;
  }
  .group {
    display: grid;
    gap: 10px;
    padding: 12px;
    border: 1px solid var(--border);
    border-radius: 16px;
    background: color-mix(in srgb, var(--surface-2) 40%, var(--surface));
  }
  .g-head {
    display: grid;
    gap: 1px;
    padding: 0 2px;
  }
  .g-head strong {
    font-size: 0.95rem;
  }
  .g-head span {
    font-size: 0.78rem;
    color: var(--muted);
  }
  .tile {
    display: grid;
    gap: 8px;
    padding: 12px 14px;
    border: 1px solid var(--border);
    border-radius: 12px;
    background: var(--surface-2);
    min-width: 0;
  }
  .usage {
    grid-template-columns: 150px minmax(0, 1fr);
    align-items: center;
    gap: 18px;
  }
  .pie {
    width: 150px;
    height: 150px;
  }
  .ring {
    fill: none;
    stroke: var(--surface);
    stroke-width: 20;
  }
  .p-big {
    text-anchor: middle;
    font-size: 20px;
    font-weight: 700;
    fill: var(--text);
  }
  .p-small {
    text-anchor: middle;
    font-size: 10px;
    fill: var(--muted);
  }
  .legend,
  .unknown {
    display: grid;
    gap: 8px;
  }
  .unknown p {
    margin: 0 0 4px;
    font-size: 0.84rem;
    color: var(--muted);
  }
  .lg {
    display: grid;
    grid-template-columns: 12px minmax(0, 1fr) auto 44px;
    align-items: center;
    gap: 8px;
    font-size: 0.88rem;
  }
  .lg i {
    width: 12px;
    height: 12px;
    border-radius: 4px;
  }
  .lg strong {
    font-variant-numeric: tabular-nums;
  }
  .lg em {
    font-style: normal;
    color: var(--muted);
    font-size: 0.78rem;
    text-align: right;
  }
  .lg.total {
    padding-top: 8px;
    border-top: 1px solid var(--border);
  }
  .lim-head,
  .rot-head {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 8px;
    font-size: 0.86rem;
  }
  .meter {
    height: 6px;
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
  .facts {
    display: grid;
    gap: 10px;
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .fact {
    gap: 2px;
  }
  .fact strong {
    font-size: 1.25rem;
    font-variant-numeric: tabular-nums;
  }
  .fact.bad strong {
    color: var(--bad);
  }
  .f-label {
    font-size: 0.72rem;
    color: var(--muted);
  }
  .f-sub {
    font-size: 0.72rem;
    color: var(--muted);
  }
  .rot-row {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto 90px;
    gap: 10px;
    font-size: 0.86rem;
    padding: 4px 0;
    border-top: 1px solid var(--border);
  }
  .rot-row strong {
    text-align: right;
    font-variant-numeric: tabular-nums;
  }
  .pill {
    font-size: 0.74rem;
    font-weight: 700;
    padding: 2px 10px;
    border-radius: 999px;
  }
  .pill.yes {
    color: var(--good);
    background: color-mix(in srgb, var(--good) 14%, transparent);
  }
  .pill.tight {
    color: var(--warn);
    background: color-mix(in srgb, var(--warn) 14%, transparent);
  }
  .pill.no {
    color: var(--bad);
    background: color-mix(in srgb, var(--bad) 14%, transparent);
  }
  .hint {
    margin: 0;
    font-size: 0.8rem;
    color: var(--muted);
  }
  .pad {
    padding: 0 2px;
  }
  .foot {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
  }
  .grow {
    flex: 1;
  }
  .ghost {
    background: transparent;
    color: var(--text);
    border: 1px solid var(--border);
  }
  @media (max-width: 560px) {
    .usage,
    .facts {
      grid-template-columns: minmax(0, 1fr);
    }
    .pie {
      justify-self: center;
    }
  }
</style>
