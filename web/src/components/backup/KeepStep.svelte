<script>
  // Step "How long" of the job assistant, built like Synology's retention: keep all, only the last n, or rules with a
  // tick and a number each. Below a time line that shows which backups stay, and "save space" (only changes; MRadmin
  // places the full backups itself).
  import { t } from '../../lib/i18n.js';
  import { preview, estimate, axis } from '../../lib/retention.js';

  let { f = $bindable(), backups = [], size } = $props();

  const RULES = [
    ['allDays', 'days'],
    ['hourly', 'hours'],
    ['daily', 'days'],
    ['weekly', 'weeks'],
    ['monthly', 'months'],
    ['yearly', 'years'],
    ['newest', 'backups'],
  ];
  // a rule is on when its number is above 0; the number stays when switched off
  let remembered = $state({});
  const on = (k) => Number(f.keep[k]) > 0;

  function toggle(k) {
    if (on(k)) {
      remembered[k] = f.keep[k];
      f.keep[k] = 0;
    } else {
      f.keep[k] = remembered[k] || { allDays: 1, hourly: 24, daily: 7, weekly: 4, monthly: 3, yearly: 1, newest: 3 }[k];
    }
  }

  const result = $derived(preview({ ...f, keep: { ...f.keep } }));
  const bytes = $derived(estimate(result, backups, f.id, f.incremental));
  const line = $derived(axis(result.days));
  const now = Date.now();
  const age = (time) => (now - time) / 86_400_000;
  const stopLabel = (d) => d === 0 ? t('bk.keep.axis.now') : d === 7 ? t('bk.keep.axis.week') : d === 31 ? t('bk.keep.axis.month')
    : d === 366 ? t('bk.keep.axis.year') : d < 60 ? t('bk.keep.axis.days', { n: Math.round(d) })
    : d < 700 ? t('bk.keep.axis.months', { n: Math.round(d / 30.4) }) : t('bk.keep.axis.years', { n: Math.round(d / 365) });
</script>

<div class="modes" role="radiogroup">
  {#each ['rules', 'last', 'all'] as m (m)}
    <button type="button" role="radio" aria-checked={f.keep.mode === m} class:on={f.keep.mode === m} onclick={() => (f.keep.mode = m)}>
      {t('bk.keep.mode.' + m)}</button>
  {/each}
</div>

{#if f.keep.mode === 'rules'}
  <div class="rules">
    {#each RULES as [k, unit] (k)}
      <div class="rule" class:off={!on(k)}>
        <label class="tick"><input type="checkbox" checked={on(k)} onchange={() => toggle(k)} /> <span>{t('bk.keep.r.' + k)}</span></label>
        <input type="number" min="1" max="1000" disabled={!on(k)} value={on(k) ? f.keep[k] : remembered[k] || ''}
          oninput={(e) => (f.keep[k] = Math.max(0, Math.min(1000, Number(e.currentTarget.value) || 0)))} />
        <span class="unit">{t('bk.keep.unit.' + unit)}</span>
      </div>
    {/each}
  </div>
{:else if f.keep.mode === 'last'}
  <div class="rule single">
    <span>{t('bk.keep.lastLabel')}</span>
    <input type="number" min="1" max="1000" bind:value={f.keep.last} />
    <span class="unit">{t('bk.keep.unit.backups')}</span>
  </div>
{:else}
  <p class="hint">{t('bk.keep.allHint')}</p>
{/if}

<div class="preview">
  <div class="p-head">
    <strong>{t('bk.keep.preview')}</strong>
    <span class="muted small">{t('bk.keep.count', { n: result.count })}{bytes != null ? ' · ~' + size(bytes) + ' ' + t('bk.keep.perTarget') : ''}</span>
  </div>
  <div class="line">
    <div class="track"></div>
    {#each line.stops as s, i (s)}
      <span class="stop" style="left: {line.at(s) * 100}%"><i></i><em class:end={i === line.stops.length - 1} class:start={i === 0}>{stopLabel(s)}</em></span>
    {/each}
    {#each result.points as p (p.t)}
      <span class="dot" class:full={p.full && f.incremental} class:delta={!p.full && f.incremental}
        style="left: {line.at(age(p.t)) * 100}%" title={new Date(p.t).toLocaleString()}></span>
    {/each}
  </div>
  {#if f.incremental}
    <div class="legend small muted"><span><i class="lg full"></i>{t('bk.keep.legend.full')}</span><span><i class="lg delta"></i>{t('bk.keep.legend.delta')}</span></div>
  {/if}
  {#if f.when === 'manual'}<p class="hint">{t('bk.keep.noSchedule')}</p>{/if}
</div>

<div class="sub">
  <label class="switch"><input type="checkbox" bind:checked={f.incremental} /> <span><strong>{t('bk.wz.incremental')}</strong></span></label>
  <span class="hint">{t('bk.wz.incrementalHint', { n: result.every })}</span>
</div>

<p class="hint always">{t('bk.keep.always')}</p>

<style>
  .modes {
    display: inline-flex;
    gap: 4px;
    padding: 4px;
    border-radius: 12px;
    background: var(--surface-2);
    border: 1px solid var(--border);
    justify-self: start;
    flex-wrap: wrap;
  }
  .modes button {
    padding: 7px 14px;
    font-size: 0.88rem;
    background: transparent;
    color: var(--muted);
    border: 0;
    border-radius: 9px;
  }
  .modes button.on {
    background: var(--surface);
    color: var(--accent);
    box-shadow: 0 1px 3px rgb(0 0 0 / 18%);
  }
  .rules {
    display: grid;
    border: 1px solid var(--border);
    border-radius: 12px;
    overflow: hidden;
  }
  .rule {
    display: grid;
    grid-template-columns: 1fr 84px 72px;
    align-items: center;
    gap: 10px;
    padding: 4px 12px;
  }
  .rules .rule + .rule {
    border-top: 1px solid var(--border);
  }
  .rule.single {
    border: 1px solid var(--border);
    border-radius: 12px;
    padding: 10px 12px;
  }
  .rule.off span {
    color: var(--muted);
  }
  .rule input[type='number'] {
    padding: 4px 8px;
    font-weight: 700;
    text-align: right;
  }
  .rule input:disabled {
    opacity: 0.45;
  }
  .unit {
    font-size: 0.84rem;
    color: var(--muted);
  }
  .tick,
  .switch {
    display: flex;
    align-items: center;
    gap: 9px;
    margin: 0;
    font-weight: 400;
    font-size: 0.92rem;
    cursor: pointer;
  }
  .tick input,
  .switch input {
    width: 17px;
    height: 17px;
    padding: 0;
    margin: 0;
    flex: none;
    accent-color: var(--accent);
  }
  .preview {
    display: grid;
    gap: 10px;
    padding: 12px 14px 10px;
    border-radius: 12px;
    background: var(--surface-2);
  }
  .p-head {
    display: flex;
    justify-content: space-between;
    gap: 10px;
    flex-wrap: wrap;
    font-size: 0.9rem;
  }
  .line {
    position: relative;
    height: 44px;
    margin: 0 10px;
  }
  .track {
    position: absolute;
    left: 0;
    right: 0;
    top: 12px;
    height: 2px;
    background: var(--border);
  }
  .stop {
    position: absolute;
    top: 6px;
  }
  .stop i {
    position: absolute;
    left: -1px;
    width: 2px;
    height: 14px;
    background: var(--border);
  }
  .stop em {
    position: absolute;
    top: 20px;
    transform: translateX(-50%);
    font-style: normal;
    font-size: 0.72rem;
    color: var(--muted);
    white-space: nowrap;
  }
  .stop em.start {
    transform: none;
  }
  .stop em.end {
    transform: translateX(-100%);
  }
  .dot {
    position: absolute;
    top: 9px;
    width: 8px;
    height: 8px;
    margin-left: -4px;
    border-radius: 50%;
    background: var(--accent);
  }
  .dot.full {
    top: 7px;
    width: 12px;
    height: 12px;
    margin-left: -6px;
  }
  .dot.delta {
    top: 10px;
    width: 6px;
    height: 6px;
    margin-left: -3px;
    background: color-mix(in srgb, var(--accent) 55%, var(--surface));
  }
  .legend {
    display: flex;
    gap: 14px;
  }
  .legend span {
    display: inline-flex;
    align-items: center;
    gap: 6px;
  }
  .lg {
    display: inline-block;
    border-radius: 50%;
    background: var(--accent);
  }
  .lg.full {
    width: 11px;
    height: 11px;
  }
  .lg.delta {
    width: 6px;
    height: 6px;
    background: color-mix(in srgb, var(--accent) 55%, var(--surface));
  }
  .sub {
    display: grid;
    gap: 6px;
    padding: 12px 14px;
    border: 1px solid var(--border);
    border-radius: 12px;
  }
  .hint {
    font-size: 0.8rem;
    color: var(--muted);
    margin: 0;
  }
  .small {
    font-size: 0.84rem;
  }
  @media (max-width: 520px) {
    .rule {
      grid-template-columns: 1fr 58px 58px;
      gap: 8px;
      padding: 4px 10px;
    }
    .unit {
      font-size: 0.78rem;
    }
    .modes {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      justify-self: stretch;
    }
    .modes button {
      padding: 7px 4px;
      font-size: 0.82rem;
    }
  }
</style>
