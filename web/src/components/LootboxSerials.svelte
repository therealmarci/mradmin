<script>
  // Every loot box that was handed out - one row per serial number with a short status (box, owner, given, opened with
  // prizes, lost, replaced, copies). A click unfolds its whole history. The search finds everything (serial number,
  // player name or UUID, who gave it, prizes, box), the chips narrow it by status and time.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { dateTime, ago } from '../lib/format.js';
  import FilterChips from './FilterChips.svelte';

  /** box: id or '' for all boxes; query: the search text (bindable) */
  let { box = '', query = $bindable('') } = $props();

  let data = $state(null);
  let days = $state('3650');
  let state = $state('');
  let error = $state('');
  let opened = $state(null); // serial of the unfolded row
  let detail = $state(null);
  let timer;

  async function load() {
    error = '';
    try {
      const q = new URLSearchParams({ box, q: query, state, days });
      data = await api('GET', '/lootboxes/serials?' + q);
    } catch (e) {
      error = errorText(e);
    }
  }
  $effect(() => {
    box; days; state;
    load();
  });
  // typing waits a moment before it asks the server
  let typed = query;
  $effect(() => {
    if (query === typed) return;
    typed = query;
    clearTimeout(timer);
    timer = setTimeout(load, 300);
  });

  async function toggle(serial) {
    if (opened === serial) {
      opened = null;
      return;
    }
    opened = serial;
    detail = null;
    try {
      detail = await api('GET', `/lootboxes/serial/${serial}`);
    } catch (e) {
      error = errorText(e);
    }
  }

  function jump(serial) {
    query = serial;
    opened = null;
  }

  const TONES = { open: 'info', opened: 'good', lost: 'warn', replaced: 'muted', old: 'muted' };
  const EVENT_TONES = { give: 'info', replace: 'info', open: 'good', copy: 'bad', lost: 'warn' };
  const n = (k) => data?.counts?.[k];

  function eventText(e) {
    if (e.kind === 'give') return t('lootbox.ev.give', { player: e.name, by: e.by });
    if (e.kind === 'replace') return t('lootbox.ev.replace', { player: e.name, serial: e.by.replace(/^replace /, '') });
    if (e.kind === 'open') return t('lootbox.ev.open', { player: e.name, items: e.items.join(', ') });
    if (e.kind === 'lost') return t('lootbox.ev.lost', { player: e.name, how: t('lootbox.lostBy.' + e.by) });
    if (e.kind === 'copy') return t('lootbox.ev.copy', { player: e.name });
    return e.kind;
  }
</script>

<FilterChips value={days} onchange={(v) => (days = v)}
  options={[['1', t('lootbox.log.day')], ['7', t('lootbox.log.week')], ['30', t('lootbox.log.month')], ['365', t('lootbox.log.year')], ['3650', t('lootbox.log.always')]].map(([id, label]) => ({ id, label }))}
  search={query} onsearch={(v) => (query = v)} placeholder={t('lootbox.searchAll')} />
<FilterChips value={state} onchange={(v) => (state = v)}
  options={[{ id: '', label: t('lootbox.log.all') }, { id: 'open', label: t('lootbox.state.open'), tone: 'info', n: n('open') },
    { id: 'opened', label: t('lootbox.state.opened'), tone: 'good', n: n('opened') }, { id: 'lost', label: t('lootbox.state.lost'), tone: 'warn', n: n('lost') },
    { id: 'replaced', label: t('lootbox.state.replaced'), n: n('replaced') }, { id: 'copies', label: t('lootbox.state.copies'), tone: 'bad', n: n('copies') }]} />

{#if error}<p class="error">{error}</p>{/if}
{#if data}
  {#if data.rows.length}
    <div class="rows">
      {#each data.rows as r (r.serial)}
        <div class="row card r{r.rarity}" class:open={opened === r.serial}>
          <button class="line" onclick={() => toggle(r.serial)} aria-expanded={opened === r.serial}>
            <img src={`/api/lootboxes/box/${r.box}/sprite.png`} alt="" width="32" height="32" onerror={(e) => (e.currentTarget.style.visibility = 'hidden')} />
            <span class="id">
              <span class="sn">{r.serial}</span>
              <small>{r.boxTitle}</small>
            </span>
            <span class="who">
              <strong>{r.ownerName || '?'}</strong>
              <small class="muted">{r.given ? t('lootbox.givenWhen', { when: ago(r.given), by: r.by }) : t('lootbox.givenUnknown')}</small>
            </span>
            <span class="what">
              {#if r.state === 'opened'}<small class="muted">{t('lootbox.openedWhen', { when: ago(r.opened) })}</small><span class="items">{r.items.join(', ')}</span>
              {:else if r.state === 'replaced'}<small class="muted">{t('lootbox.replacedBy', { serial: r.replacedBy })}</small>
              {:else if r.state === 'lost'}<small class="muted">{t('lootbox.lostBy.' + r.lostHow)}</small>
              {/if}
            </span>
            <span class="badges">
              {#if r.copies}<span class="badge bad">{t('lootbox.copiesN', { n: r.copies })}</span>{/if}
              <span class="badge {TONES[r.state]}">{t('lootbox.state.' + r.state)}</span>
            </span>
          </button>
          {#if opened === r.serial}
            <div class="detail">
              {#if detail}
                <ol class="timeline">
                  {#each detail.events as e, i (i)}
                    <li>
                      <span class="dot {EVENT_TONES[e.kind]}"></span>
                      <span class="when">{dateTime(e.at)}</span>
                      <span class="txt">{eventText(e)}</span>
                    </li>
                  {/each}
                </ol>
                <div class="links">
                  {#if r.owner && r.owner !== '00000000-0000-0000-0000-000000000000'}<a href={`/admin/community/players/${r.owner}`}>{t('lootbox.toPlayer', { name: r.ownerName })}</a>{/if}
                  {#if detail.replaces}<button class="link" onclick={() => jump(detail.replaces)}>{t('lootbox.showOld', { serial: detail.replaces })}</button>{/if}
                  {#if detail.replacedBy}<button class="link" onclick={() => jump(detail.replacedBy)}>{t('lootbox.showNew', { serial: detail.replacedBy })}</button>{/if}
                </div>
              {:else}
                <p class="muted small">{t('common.loading')}</p>
              {/if}
            </div>
          {/if}
        </div>
      {/each}
    </div>
    {#if data.matched > data.rows.length}<p class="muted small">{t('lootbox.log.more', { n: data.matched, shown: data.rows.length })}</p>{/if}
  {:else}
    <p class="muted">{query ? t('lootbox.log.noMatch') : t('lootbox.log.empty')}</p>
  {/if}
{/if}

<style>
  .rows {
    display: grid;
    gap: 8px;
  }
  .row {
    padding: 0;
    border-left: 3px solid var(--rar);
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
    grid-template-columns: 32px minmax(110px, 160px) minmax(140px, 1fr) minmax(0, 2fr) auto;
    align-items: center;
    justify-content: flex-start;
    gap: 14px;
    padding: 10px 14px;
    background: none;
    border: 0;
    color: var(--text);
    text-align: left;
    border-radius: 0;
  }
  .line:hover {
    background: color-mix(in srgb, var(--accent) 5%, transparent);
  }
  .line img {
    image-rendering: pixelated;
  }
  .id,
  .who,
  .what {
    display: grid;
    min-width: 0;
  }
  .sn {
    font-family: ui-monospace, monospace;
    font-weight: 700;
    letter-spacing: 0.03em;
  }
  .id small {
    color: var(--rar);
    font-weight: 600;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .who strong,
  .items {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .items {
    font-size: 0.9rem;
  }
  .badges {
    display: flex;
    gap: 6px;
    justify-content: flex-end;
  }
  .badge {
    display: inline-block;
    padding: 2px 9px;
    border-radius: 999px;
    font-size: 0.75rem;
    font-weight: 600;
    background: var(--surface-2);
    white-space: nowrap;
  }
  .badge.info {
    background: color-mix(in srgb, var(--accent) 18%, transparent);
  }
  .badge.good {
    background: color-mix(in srgb, var(--good, #2ecc71) 20%, transparent);
  }
  .badge.bad {
    background: color-mix(in srgb, var(--bad, #e74c3c) 22%, transparent);
  }
  .badge.warn {
    background: color-mix(in srgb, var(--warn, #f1c40f) 25%, transparent);
  }
  .badge.muted {
    color: var(--muted);
  }
  .detail {
    padding: 4px 14px 14px 60px;
    border-top: 1px solid var(--border);
  }
  .timeline {
    list-style: none;
    margin: 10px 0 0;
    padding: 0;
    display: grid;
    gap: 8px;
  }
  .timeline li {
    display: grid;
    grid-template-columns: 10px 140px 1fr;
    gap: 10px;
    align-items: baseline;
    font-size: 0.9rem;
  }
  .dot {
    width: 9px;
    height: 9px;
    border-radius: 50%;
    background: var(--muted);
    align-self: center;
  }
  .dot.info {
    background: var(--accent);
  }
  .dot.good {
    background: var(--good, #2ecc71);
  }
  .dot.bad {
    background: var(--bad, #e74c3c);
  }
  .dot.warn {
    background: var(--warn, #f1c40f);
  }
  .when {
    color: var(--muted);
    font-size: 0.82rem;
  }
  .links {
    display: flex;
    gap: 16px;
    margin-top: 12px;
    flex-wrap: wrap;
    font-size: 0.85rem;
  }
  .link {
    background: none;
    border: 0;
    padding: 0;
    color: var(--accent);
    cursor: pointer;
  }
  @container (max-width: 760px) {
    .line {
      grid-template-columns: 32px 1fr auto;
    }
    .who,
    .what {
      grid-column: 2 / -1;
    }
    .detail {
      padding-left: 14px;
    }
    .timeline li {
      grid-template-columns: 10px 1fr;
    }
    .timeline .txt {
      grid-column: 2;
    }
  }
</style>
