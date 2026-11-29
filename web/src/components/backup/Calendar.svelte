<script>
  // A month calendar to jump to a day: days with backups have a blue dot, the chosen day is filled, today has a
  // ring. Opens under the date button of the time line; Esc or a click outside closes it.
  import { t, lang } from '../../lib/i18n.js';

  let { days = new Set(), selected = null, onpick, onclose } = $props();

  const start = (d) => {
    const x = new Date(d);
    x.setHours(0, 0, 0, 0);
    return x;
  };
  let month = $state(start(selected ?? Date.now()));
  month.setDate(1);
  let box = $state();

  const today = start(Date.now()).getTime();
  const title = $derived(month.toLocaleDateString(lang, { month: 'long', year: 'numeric' }));
  // Monday first
  const weekdays = $derived(Array.from({ length: 7 }, (_, i) => new Date(2024, 0, 1 + i).toLocaleDateString(lang, { weekday: 'short' }).slice(0, 2)));
  const cells = $derived.by(() => {
    const first = new Date(month);
    const offset = (first.getDay() + 6) % 7;
    const count = new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate();
    const list = Array.from({ length: offset }, () => null);
    for (let d = 1; d <= count; d++) list.push(new Date(first.getFullYear(), first.getMonth(), d).getTime());
    return list;
  });

  function shift(n) {
    const m = new Date(month);
    m.setMonth(m.getMonth() + n);
    month = m;
  }

  $effect(() => {
    const away = (e) => {
      if (box && !box.contains(e.target) && !e.target.closest?.('.cal-toggle')) onclose?.();
    };
    const key = (e) => e.key === 'Escape' && onclose?.();
    window.addEventListener('pointerdown', away);
    window.addEventListener('keydown', key);
    return () => {
      window.removeEventListener('pointerdown', away);
      window.removeEventListener('keydown', key);
    };
  });
</script>

<div class="cal" bind:this={box} role="dialog" aria-label={t('bk.cal.title')}>
  <div class="c-head">
    <button type="button" class="nav" onclick={() => shift(-1)} aria-label={t('bk.cal.prev')}>‹</button>
    <strong>{title}</strong>
    <button type="button" class="nav" onclick={() => shift(1)} disabled={new Date(month).setMonth(month.getMonth() + 1) > today}
      aria-label={t('bk.cal.next')}>›</button>
  </div>
  <div class="grid">
    {#each weekdays as w (w)}<span class="wd">{w}</span>{/each}
    {#each cells as d, i (i)}
      {#if d === null}
        <span></span>
      {:else}
        <button type="button" class="day" class:on={d === selected} class:today={d === today} class:has={days.has(d)}
          disabled={d > today} onclick={() => { onpick?.(d); onclose?.(); }}>
          <span>{new Date(d).getDate()}</span>
          {#if days.has(d)}<i></i>{/if}
        </button>
      {/if}
    {/each}
  </div>
  <div class="c-foot">
    <span class="lg"><i></i>{t('bk.cal.hasBackups')}</span>
    <button type="button" class="link" onclick={() => { onpick?.(today); onclose?.(); }}>{t('bk.day.today')}</button>
  </div>
</div>

<style>
  .cal {
    position: absolute;
    top: calc(100% + 6px);
    right: 0;
    z-index: 20;
    width: 268px;
    padding: 12px;
    border: 1px solid var(--border);
    border-radius: 14px;
    background: var(--surface);
    box-shadow: var(--shadow, 0 10px 30px rgb(0 0 0 / 35%));
    display: grid;
    gap: 10px;
  }
  .c-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }
  .c-head strong {
    font-size: 0.92rem;
    text-transform: capitalize;
  }
  .nav {
    width: 28px;
    height: 28px;
    padding: 0;
    justify-content: center;
    background: var(--surface-2);
    color: var(--text);
    border: 1px solid var(--border);
    border-radius: 8px;
    font-size: 1rem;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(7, 1fr);
    gap: 3px;
  }
  .wd {
    text-align: center;
    font-size: 0.68rem;
    font-weight: 700;
    color: var(--muted);
    text-transform: uppercase;
    padding-bottom: 2px;
  }
  .day {
    position: relative;
    display: grid;
    place-items: center;
    height: 32px;
    padding: 0;
    background: transparent;
    color: var(--text);
    border: 1px solid transparent;
    border-radius: 8px;
    font-size: 0.82rem;
    font-weight: 500;
  }
  .day:hover:not(:disabled) {
    background: var(--surface-2);
  }
  .day:disabled {
    opacity: 0.3;
  }
  .day.today {
    border-color: var(--border);
  }
  .day.on {
    background: color-mix(in srgb, var(--accent) 18%, transparent);
    border-color: var(--accent);
    color: var(--accent);
    font-weight: 700;
  }
  .day i {
    position: absolute;
    bottom: 3px;
    width: 5px;
    height: 5px;
    border-radius: 50%;
    background: var(--accent);
  }
  .c-foot {
    display: flex;
    justify-content: space-between;
    align-items: center;
    padding-top: 8px;
    border-top: 1px solid var(--border);
    font-size: 0.76rem;
    color: var(--muted);
  }
  .lg {
    display: inline-flex;
    align-items: center;
    gap: 6px;
  }
  .lg i {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: var(--accent);
  }
  .link {
    background: transparent;
    border: 0;
    padding: 0;
    color: var(--accent);
    font-size: 0.8rem;
    font-weight: 600;
  }
</style>
