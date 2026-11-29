<script>
  // The backups of the last days on one line: one dot per day that has backups (a ring if one of them is pinned, red
  // if one is damaged). Click picks the day - the list below shows its backups. Range 7 / 14 / 30 / 90 days.
  import { t } from '../../lib/i18n.js';

  let { backups = [], day = null, onselect, range = $bindable(14) } = $props();

  const DAY = 86_400_000;
  let width = $state(800);
  const pad = 14;
  const lineY = 26;
  const height = 52;
  const end = $derived.by(() => {
    const d = new Date();
    d.setHours(24, 0, 0, 0);
    return d.getTime();
  });
  const start = $derived(end - range * DAY);
  // the middle of a day
  const x = (dayStart) => pad + ((dayStart + DAY / 2 - start) / (end - start)) * (width - 2 * pad);
  const dayOf = (time) => {
    const d = new Date(time);
    d.setHours(0, 0, 0, 0);
    return d.getTime();
  };
  const days = $derived.by(() => {
    const map = new Map();
    for (const b of backups) {
      if (b.time < start) continue;
      const k = dayOf(b.time);
      const d = map.get(k) ?? { day: k, n: 0, pinned: false, broken: false, size: 0 };
      d.n++;
      d.size += b.size;
      d.pinned ||= b.pinned;
      d.broken ||= b.verified && !b.verifiedOk;
      map.set(k, d);
    }
    return [...map.values()];
  });
  const ticks = $derived.by(() => {
    const list = [];
    const step = Math.max(1, Math.ceil(range / Math.max(3, Math.floor(width / 60))));
    for (let i = range - 1; i >= 0; i -= step) {
      const d = end - (range - i) * DAY;
      list.push({ x: x(d), label: new Date(d).toLocaleDateString(undefined, { day: 'numeric', month: 'numeric' }) });
    }
    return list;
  });
  const label = (d) => new Date(d.day).toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'numeric' })
    + ' · ' + t('bk.tl.count', { n: d.n });
</script>

<div class="timeline">
  <div class="head">
    <span class="muted small">{t('bk.tl.title', { n: days.reduce((s, d) => s + d.n, 0) })}</span>
    <div class="seg" role="radiogroup" aria-label={t('bk.tl.range')}>
      {#each [7, 14, 30, 90] as r (r)}
        <button type="button" role="radio" aria-checked={range === r} class:on={range === r} onclick={() => (range = r)}>{t('bk.tl.days', { n: r })}</button>
      {/each}
    </div>
  </div>
  <div class="canvas" bind:clientWidth={width}>
    <svg {width} {height} role="group" aria-label={t('bk.tl.range')}>
      <line x1={pad} x2={width - pad} y1={lineY} y2={lineY} class="line" />
      {#each ticks as tk (tk.x)}
        <line x1={tk.x} x2={tk.x} y1={lineY - 4} y2={lineY + 4} class="tick-mark" />
        <text x={tk.x} y={height - 4} class="tick">{tk.label}</text>
      {/each}
      {#each days as d (d.day)}
        {@const cx = x(d.day)}
        <g class="dot" class:on={day === d.day} role="button" tabindex="0" aria-label={label(d)} aria-pressed={day === d.day}
          onclick={() => onselect?.(d.day)} onkeydown={(e) => (e.key === 'Enter' || e.key === ' ') && onselect?.(d.day)}>
          <title>{label(d)}</title>
          <circle {cx} cy={lineY} r="14" class="hit" />
          {#if day === d.day}<circle {cx} cy={lineY} r="11" class="sel" />{/if}
          {#if d.pinned}<circle {cx} cy={lineY} r="8.5" class="pin" />{/if}
          <circle {cx} cy={lineY} r="5.5" class="core" class:bad={d.broken} />
        </g>
      {/each}
    </svg>
  </div>
</div>

<style>
  .timeline {
    display: grid;
    gap: 4px;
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
  .line {
    stroke: var(--border);
    stroke-width: 3;
    stroke-linecap: round;
  }
  .tick-mark {
    stroke: var(--border);
    stroke-width: 1.5;
  }
  .tick {
    fill: var(--muted);
    font-size: 10px;
    text-anchor: middle;
  }
  .dot {
    cursor: pointer;
    outline: none;
  }
  .hit {
    fill: transparent;
  }
  .core {
    fill: var(--accent);
    stroke: var(--surface);
    stroke-width: 2;
    transition: r 0.12s;
  }
  .core.bad {
    fill: var(--bad);
  }
  .dot:hover .core, .dot:focus-visible .core {
    r: 7;
  }
  .sel {
    fill: color-mix(in srgb, var(--accent) 22%, transparent);
    stroke: var(--accent);
    stroke-width: 1.5;
  }
  .pin {
    fill: none;
    stroke: var(--muted);
    stroke-width: 1.5;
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
