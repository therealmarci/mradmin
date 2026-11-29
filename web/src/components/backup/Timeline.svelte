<script>
  // The backups of the last days on a time axis: one lane per job, a dot per backup in the job's colour (pinned with
  // a ring, damaged in red). Click selects one. Range 7 / 30 / 90 days.
  import { t } from '../../lib/i18n.js';
  import { dateTime } from '../../lib/format.js';

  let { backups = [], jobs = [], colors = {}, selected = null, onselect, range = $bindable(14) } = $props();

  const DAY = 86_400_000;
  let width = $state(800);
  const lanes = $derived([...jobs.map((j) => j.id), ...new Set(backups.map((b) => b.job).filter((j) => !jobs.some((x) => x.id === j)))]);
  const laneH = 22;
  const top = 8;
  const left = 0;
  const height = $derived(top + Math.max(1, lanes.length) * laneH + 22);
  const end = $derived.by(() => {
    const d = new Date();
    d.setHours(24, 0, 0, 0);
    return d.getTime();
  });
  const start = $derived(end - range * DAY);
  const x = (time) => left + ((time - start) / (end - start)) * (width - left);
  const shown = $derived(backups.filter((b) => b.time >= start));
  const days = $derived.by(() => {
    const list = [];
    // a label at least every ~56 px
    const step = Math.max(1, Math.ceil(range / Math.max(3, Math.floor(width / 56))));
    for (let i = 0; i < range; i += step) {
      const t0 = start + i * DAY;
      list.push({ x: x(t0), label: new Date(t0).toLocaleDateString(undefined, { day: 'numeric', month: 'numeric' }) });
    }
    return list;
  });
</script>

<div class="timeline">
  <div class="head">
    <span class="muted small">{t('bk.tl.title', { n: shown.length })}</span>
    <div class="seg" role="radiogroup" aria-label={t('bk.tl.range')}>
      {#each [7, 14, 30, 90] as r (r)}
        <button type="button" role="radio" aria-checked={range === r} class:on={range === r} onclick={() => (range = r)}>{t('bk.tl.days', { n: r })}</button>
      {/each}
    </div>
  </div>
  <div class="canvas" bind:clientWidth={width}>
    <svg {width} {height} role="img" aria-label={t('bk.tl.title', { n: shown.length })}>
      {#each days as d (d.x)}
        <line x1={d.x} x2={d.x} y1={top - 4} y2={height - 20} class="grid" />
        <text x={d.x + 3} y={height - 6} class="tick">{d.label}</text>
      {/each}
      {#each lanes as lane, i (lane)}
        <line x1={0} x2={width} y1={top + i * laneH + laneH / 2} y2={top + i * laneH + laneH / 2} class="lane" />
      {/each}
      {#each shown as b (b.id)}
        {@const i = Math.max(0, lanes.indexOf(b.job))}
        {@const cx = x(b.time)}
        {@const cy = top + i * laneH + laneH / 2}
        <g class="dot" role="button" tabindex="0" aria-label={b.jobName + ' ' + dateTime(b.time)}
          onclick={() => onselect?.(b.id)} onkeydown={(e) => (e.key === 'Enter' || e.key === ' ') && onselect?.(b.id)}>
          <title>{b.jobName} · {dateTime(b.time)}</title>
          {#if selected === b.id}<circle {cx} {cy} r="9" class="sel" />{/if}
          {#if b.pinned}<circle {cx} {cy} r="7" class="pin" style="stroke: {colors[b.job]}" />{/if}
          <circle {cx} {cy} r="4.5" style="fill: {b.verified && !b.verifiedOk ? 'var(--bad)' : colors[b.job]}" />
        </g>
      {/each}
    </svg>
  </div>
  <div class="legend">
    {#each jobs as j (j.id)}
      <span><i style="background: {colors[j.id]}"></i>{j.name}</span>
    {/each}
    <span><i class="ring"></i>{t('bk.tl.pinned')}</span>
  </div>
</div>

<style>
  .timeline {
    display: grid;
    gap: 6px;
  }
  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    flex-wrap: wrap;
  }
  .canvas {
    width: 100%;
    overflow: hidden;
  }
  svg {
    display: block;
  }
  .grid {
    stroke: var(--border);
    stroke-width: 1;
  }
  .lane {
    stroke: var(--surface-2);
    stroke-width: 6;
    stroke-linecap: round;
  }
  .tick {
    fill: var(--muted);
    font-size: 10px;
  }
  .dot {
    cursor: pointer;
    outline: none;
  }
  .dot:hover circle:last-child, .dot:focus-visible circle:last-child {
    r: 6;
  }
  .sel {
    fill: color-mix(in srgb, var(--accent) 25%, transparent);
    stroke: var(--accent);
    stroke-width: 2;
  }
  .pin {
    fill: none;
    stroke-width: 1.5;
  }
  .legend {
    display: flex;
    flex-wrap: wrap;
    gap: 12px;
    font-size: 0.78rem;
    color: var(--muted);
  }
  .legend span {
    display: inline-flex;
    align-items: center;
    gap: 5px;
  }
  .legend i {
    width: 9px;
    height: 9px;
    border-radius: 50%;
    display: inline-block;
  }
  .legend i.ring {
    border: 1.5px solid var(--muted);
    background: transparent;
  }
  .seg {
    display: flex;
    gap: 4px;
  }
  .seg button {
    padding: 3px 9px;
    font-size: 0.78rem;
    font-weight: 600;
    border-radius: 7px;
    background: transparent;
    color: var(--muted);
    border: 1px solid var(--border);
  }
  .seg button.on {
    color: var(--accent);
    border-color: color-mix(in srgb, var(--accent) 55%, var(--border));
    background: color-mix(in srgb, var(--accent) 10%, transparent);
  }
  .small {
    font-size: 0.82rem;
  }
</style>
