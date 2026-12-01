<script>
  // The loot boxes of the ticket's creator in its log: every box they were given, opened, lost or tried to copy, with
  // its whole history. Only in MRadmin - never in the sealed log for MRtechnology.
  //
  // part: log.lootboxes   lang
  import { tl } from './texts.js';

  let { part, lang } = $props();
  const T = (k, v) => tl(lang, k, v);

  let openSerial = $state(null);
  const TONES = { open: 'info', opened: 'good', lost: 'warn', replaced: 'muted', old: 'muted' };
  const EV = { give: 'info', replace: 'info', open: 'good', copy: 'bad', lost: 'warn' };
  const time = (ms) => new Date(ms).toLocaleString(lang === 'de' ? 'de-AT' : 'en-GB', { dateStyle: 'short', timeStyle: 'short' });

  function text(e) {
    if (e.kind === 'give') return T('lb_give', { player: e.name, by: e.by });
    if (e.kind === 'replace') return T('lb_replace', { player: e.name, serial: e.by.replace(/^replace /, '') });
    if (e.kind === 'open') return T('lb_open', { player: e.name, items: e.items.join(', ') });
    if (e.kind === 'lost') return T('lb_lost', { player: e.name });
    if (e.kind === 'copy') return T('lb_copy', { player: e.name });
    return e.kind;
  }
</script>

<section class="lbpart">
  <dl class="counts">
    <div><dt>{T('lb_s_open')}</dt><dd>{part.counts.open}</dd></div>
    <div><dt>{T('lb_s_opened')}</dt><dd>{part.counts.opened}</dd></div>
    <div><dt>{T('lb_s_lost')}</dt><dd class:warn={part.counts.lost}>{part.counts.lost}</dd></div>
    <div><dt>{T('lb_s_copies')}</dt><dd class:bad={part.counts.copies}>{part.counts.copies}</dd></div>
  </dl>
  <div class="rows">
    {#each part.boxes as b (b.serial)}
      <div class="row r{b.rarity}">
        <button class="line" onclick={() => (openSerial = openSerial === b.serial ? null : b.serial)} aria-expanded={openSerial === b.serial}>
          <span class="sn">{b.serial}</span>
          <span class="box">{b.boxTitle}</span>
          <span class="last">{b.events.length ? text(b.events[b.events.length - 1]) : ''}</span>
          <span class="badges">
            {#if b.copies}<span class="badge bad">{T('lb_copiesN', { n: b.copies })}</span>{/if}
            <span class="badge {TONES[b.state]}">{T('lb_st_' + b.state)}</span>
          </span>
        </button>
        {#if openSerial === b.serial}
          <ol class="events">
            {#each b.events as e, i (i)}
              <li><span class="dot {EV[e.kind]}"></span><span class="when">{time(e.at)}</span><span>{text(e)}</span></li>
            {/each}
          </ol>
        {/if}
      </div>
    {/each}
  </div>
</section>

<style>
  .lbpart {
    display: grid;
    gap: 12px;
  }
  .counts {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 8px;
    margin: 0;
  }
  .counts div {
    padding: 10px 12px;
    border-radius: 10px;
    border: 1px solid var(--border);
    background: color-mix(in srgb, var(--surface-2) 50%, transparent);
  }
  dt {
    font-size: 0.75rem;
    color: var(--muted);
  }
  dd {
    margin: 0;
    font-size: 1.2rem;
    font-weight: 700;
  }
  dd.warn {
    color: var(--warn);
  }
  dd.bad {
    color: var(--bad);
  }
  .rows {
    display: grid;
    gap: 6px;
  }
  .row {
    border: 1px solid var(--border);
    border-left: 3px solid var(--rar);
    border-radius: 10px;
    overflow: hidden;
  }
  .r1 {
    --rar: #c08040;
  }
  .r2 {
    --rar: #aab4c0;
  }
  .r3 {
    --rar: #e4b938;
  }
  .line {
    width: 100%;
    display: grid;
    grid-template-columns: 110px minmax(100px, 180px) minmax(0, 1fr) auto;
    gap: 12px;
    align-items: center;
    justify-content: flex-start;
    padding: 8px 12px;
    background: none;
    border: 0;
    border-radius: 0;
    color: var(--text);
    text-align: left;
    font-size: 0.9rem;
  }
  .sn {
    font-family: ui-monospace, monospace;
    font-weight: 700;
  }
  .box {
    color: var(--rar);
    font-weight: 600;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .last {
    color: var(--muted);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .badges {
    display: flex;
    gap: 6px;
  }
  .badge {
    padding: 1px 8px;
    border-radius: 999px;
    font-size: 0.72rem;
    font-weight: 600;
    background: var(--surface-2);
    white-space: nowrap;
  }
  .badge.info {
    background: color-mix(in srgb, var(--accent) 18%, transparent);
  }
  .badge.good {
    background: color-mix(in srgb, var(--good) 20%, transparent);
  }
  .badge.bad {
    background: color-mix(in srgb, var(--bad) 22%, transparent);
  }
  .badge.warn {
    background: color-mix(in srgb, var(--warn) 25%, transparent);
  }
  .badge.muted {
    color: var(--muted);
  }
  .events {
    list-style: none;
    margin: 0;
    padding: 6px 12px 12px 24px;
    display: grid;
    gap: 6px;
    border-top: 1px solid var(--border);
    font-size: 0.88rem;
  }
  .events li {
    display: grid;
    grid-template-columns: 10px 130px 1fr;
    gap: 10px;
    align-items: baseline;
  }
  .dot {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: var(--muted);
    align-self: center;
  }
  .dot.info {
    background: var(--accent);
  }
  .dot.good {
    background: var(--good);
  }
  .dot.bad {
    background: var(--bad);
  }
  .dot.warn {
    background: var(--warn);
  }
  .when {
    color: var(--muted);
    font-size: 0.8rem;
  }
  @container (max-width: 640px) {
    .line {
      grid-template-columns: 1fr auto;
    }
    .box,
    .last {
      grid-column: 1 / -1;
    }
    .counts {
      grid-template-columns: repeat(2, minmax(0, 1fr));
    }
  }
</style>
