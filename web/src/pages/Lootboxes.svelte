<script>
  // Content -> Loot boxes (mradmin.lootbox): the three boxes - tier 1 (common) to tier 3 (epic) - each with its own
  // pool of items and weights, and the evaluation of handing out and opening (protection against abuse: every box has
  // a serial number, copies are refused).
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { loadItems, baseName } from '../lib/items.svelte.js';
  import { miniSpans } from '../lib/minimessage.js';
  import { dateTime } from '../lib/format.js';
  import PageHead from '../components/PageHead.svelte';
  import PageTabs from '../components/PageTabs.svelte';
  import FilterChips from '../components/FilterChips.svelte';
  import ItemIcon from '../components/ItemIcon.svelte';
  import ItemEditor from '../components/ItemEditor.svelte';
  import Toast from '../components/Toast.svelte';

  let { tab = 'boxes' } = $props();

  const tabs = [
    { id: 'boxes', label: t('lootbox.tab.boxes'), path: '/admin/content/lootboxes' },
    { id: 'log', label: t('lootbox.tab.log'), path: '/admin/content/lootboxes/log' },
  ];

  let data = $state(null);
  let boxes = $state(null);
  let saved = $state('');
  let selected = $state(1);
  let editing = $state(null); // index in the pool or 'new'
  let busy = $state(false);
  let error = $state('');
  let message = $state('');
  let file = $state(null);

  async function load() {
    error = '';
    try {
      loadItems();
      data = await api('GET', '/lootboxes');
      boxes = data.boxes;
      saved = JSON.stringify(boxes);
    } catch (e) {
      error = errorText(e);
    }
  }
  load();

  const changed = $derived(!!boxes && JSON.stringify(boxes) !== saved);
  const box = $derived(boxes?.[selected - 1]);
  const total = $derived(box ? box.pool.reduce((s, e) => s + (Number(e.weight) || 0), 0) : 0);

  function chance(weight) {
    if (!total) return '0 %';
    const p = (Number(weight) || 0) * 100 / total;
    return (p >= 10 ? p.toFixed(0) : p >= 1 ? p.toFixed(1) : p.toFixed(2)).replace('.', ',') + ' %';
  }

  function itemLabel(item) {
    if (item?.name) return miniSpans(item.name).map((s) => s.text).join('');
    return baseName(item);
  }

  async function save() {
    busy = true;
    error = '';
    try {
      const body = boxes.map((b) => ({ tier: b.tier, name: b.name, description: b.description, enabled: b.enabled,
        draws: Number(b.draws), pool: b.pool.map((e) => ({ item: e.item, weight: Number(e.weight) })) }));
      await api('POST', '/lootboxes', { boxes: body });
      await load();
      message = t('lootbox.saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  function setItem(index, item) {
    const pool = [...box.pool];
    if (item) {
      if (index === 'new') pool.push({ item, weight: 10 });
      else pool[index] = { ...pool[index], item };
    } else if (index !== 'new') {
      pool.splice(index, 1);
    }
    box.pool = pool;
  }

  async function upload() {
    const f = file?.files?.[0];
    if (file) file.value = '';
    if (!f) return;
    busy = true;
    error = '';
    try {
      const response = await fetch(`/api/lootboxes/${selected}/sprite`, {
        method: 'POST', credentials: 'same-origin', body: f,
        headers: { 'X-MRadmin': '1', 'Content-Type': 'image/png' },
      });
      if (!response.ok) {
        const b = await response.json().catch(() => ({}));
        throw Object.assign(new Error(b.error), { key: b.error, status: response.status });
      }
      await reloadSprites();
      message = t('events.items.sprite-saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  async function resetSprite() {
    busy = true;
    try {
      await api('DELETE', `/lootboxes/${selected}/sprite`);
      await reloadSprites();
      message = t('events.items.sprite-saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  // only the pictures - unsaved changes of the boxes stay
  async function reloadSprites() {
    const fresh = await api('GET', '/lootboxes');
    for (const b of fresh.boxes) {
      const mine = boxes.find((x) => x.tier === b.tier);
      mine.sprite = b.sprite;
      mine.customSprite = b.customSprite;
    }
    saved = JSON.stringify(boxes.map((b, i) => ({ ...JSON.parse(saved)[i], sprite: b.sprite, customSprite: b.customSprite })));
  }

  // ------------------------------------------------------------------ evaluation
  let log = $state(null);
  let days = $state('7');
  let tierFilter = $state('0');
  let kind = $state('');
  let search = $state('');
  let timer;

  async function loadLog() {
    try {
      const q = new URLSearchParams({ days, tier: tierFilter, kind, player: search });
      log = await api('GET', '/lootboxes/log?' + q);
    } catch (e) {
      error = errorText(e);
    }
  }
  $effect(() => {
    if (tab !== 'log') return;
    days; tierFilter; kind;
    loadLog();
  });
  function onSearch(text) {
    search = text;
    clearTimeout(timer);
    timer = setTimeout(loadLog, 300);
  }
  const TONES = { give: 'info', open: 'good', copy: 'bad' };
</script>

<div class="page">
  <PageHead title={t('lootbox.title')} />
  <PageTabs current={tab} {tabs} />

  {#if error}<p class="error">{error}</p>{/if}

  {#if tab === 'log'}
    <FilterChips value={days} onchange={(v) => (days = v)}
      options={[['1', t('lootbox.log.day')], ['7', t('lootbox.log.week')], ['30', t('lootbox.log.month')], ['365', t('lootbox.log.year')]].map(([id, label]) => ({ id, label }))}
      search={search} onsearch={onSearch} placeholder={t('lootbox.log.search')} />
    <FilterChips value={tierFilter} onchange={(v) => (tierFilter = v)}
      options={[{ id: '0', label: t('lootbox.log.allTiers') }, ...[1, 2, 3].map((n) => ({ id: String(n), label: t('lootbox.tier', { n }) }))]} />
    <FilterChips value={kind} onchange={(v) => (kind = v)}
      options={[{ id: '', label: t('lootbox.log.all') }, { id: 'give', label: t('lootbox.kind.give'), tone: 'info' },
        { id: 'open', label: t('lootbox.kind.open'), tone: 'good' }, { id: 'copy', label: t('lootbox.kind.copy'), tone: 'bad' },
        { id: 'flagged', label: t('lootbox.log.flagged'), tone: 'warn', n: log?.flagged }]} />

    {#if log}
      <div class="tiles">
        {#each log.tiers as s (s.tier)}
          <section class="card tile">
            <h3>{t('lootbox.tier', { n: s.tier })}</h3>
            <dl>
              <div><dt>{t('lootbox.stat.given')}</dt><dd>{s.given}</dd></div>
              <div><dt>{t('lootbox.stat.opened')}</dt><dd>{s.opened}</dd></div>
              <div><dt>{t('lootbox.stat.unopened')}</dt><dd>{s.unopened}</dd></div>
              <div><dt>{t('lootbox.stat.copies')}</dt><dd class:bad={s.copies > 0}>{s.copies}</dd></div>
            </dl>
          </section>
        {/each}
      </div>
      <section class="card">
        {#if log.rows.length}
          <div class="table-wrap">
            <table>
              <thead><tr>
                <th>{t('lootbox.col.time')}</th><th>{t('lootbox.col.kind')}</th><th>{t('lootbox.col.box')}</th>
                <th>{t('lootbox.col.player')}</th><th>{t('lootbox.col.detail')}</th><th>{t('lootbox.col.serial')}</th>
              </tr></thead>
              <tbody>
                {#each log.rows as r, i (i)}
                  <tr class:flag={r.flag}>
                    <td class="nowrap">{dateTime(r.at)}</td>
                    <td><span class="badge {TONES[r.kind]}">{t('lootbox.kind.' + r.kind)}</span>
                      {#if r.flag}<span class="badge warn" title={t('lootbox.flag.' + r.flag + 'Hint')}>{t('lootbox.flag.' + r.flag)}</span>{/if}</td>
                    <td>{t('lootbox.tier', { n: r.tier })}</td>
                    <td><a href={`/admin/community/players/${r.player}`}>{r.name}</a></td>
                    <td class="detail">{r.kind === 'give' ? t('lootbox.from', { by: r.by }) : r.items.join(', ')}</td>
                    <td class="mono">{r.serial}</td>
                  </tr>
                {/each}
              </tbody>
            </table>
          </div>
          {#if log.matched > log.rows.length}<p class="muted small">{t('lootbox.log.more', { n: log.matched, shown: log.rows.length })}</p>{/if}
        {:else}
          <p class="muted">{t('lootbox.log.empty')}</p>
        {/if}
      </section>
    {/if}
  {:else if boxes}
    {#if data?.pack?.problem}<p class="hint warn">{t('events.items.pack.' + data.pack.problem)}</p>{/if}
    {#if data && !data.settings.enabled}<p class="hint warn">{t('lootbox.disabled')}</p>{/if}
    <div class="tiers" role="tablist">
      {#each boxes as b (b.tier)}
        <button role="tab" aria-selected={selected === b.tier} class="tier t{b.tier}" class:on={selected === b.tier} onclick={() => (selected = b.tier)}>
          <img src={`/api/lootboxes/${b.tier}/sprite.png?v=${b.sprite}`} alt="" width="40" height="40" />
          <span class="t-text">
            <strong>{b.name ? miniSpans(b.name).map((s) => s.text).join('') : b.defaultName}</strong>
            <small>{t('lootbox.tier', { n: b.tier })} · {t('lootbox.items', { n: b.pool.length })}{b.enabled ? '' : ' · ' + t('lootbox.off')}</small>
          </span>
        </button>
      {/each}
    </div>

    <div class="layout">
      <section class="card part">
        <h2>{t('lootbox.box')}</h2>
        <label class="field">{t('lootbox.name')}
          <input bind:value={box.name} maxlength="80" placeholder={box.defaultName} />
          <small class="muted">{t('lootbox.nameHint')}</small>
        </label>
        <label class="field">{t('lootbox.description')}
          <textarea rows="3" maxlength="300" bind:value={box.description}></textarea>
        </label>
        <div class="row2">
          <label class="field">{t('lootbox.draws')}
            <input type="number" min="1" max={data.maxDraws} bind:value={box.draws} />
          </label>
          <label class="switch-row"><input type="checkbox" bind:checked={box.enabled} /> {t('lootbox.enabled')}</label>
        </div>
        <div class="field">
          <span>{t('lootbox.picture')}</span>
          <div class="pic">
            <img class="sprite" src={`/api/lootboxes/${box.tier}/sprite.png?v=${box.sprite}`} alt="" width="48" height="48" />
            <input type="file" accept="image/png" hidden bind:this={file} onchange={upload} />
            <button disabled={busy} onclick={() => file?.click()}>{t('events.items.upload')}</button>
            {#if box.customSprite}<button class="ghost" disabled={busy} onclick={resetSprite}>{t('events.items.sprite-reset')}</button>{/if}
          </div>
        </div>
        <p class="muted small">{t('lootbox.giveHint', { n: box.tier })}</p>
      </section>

      <section class="card part">
        <div class="p-head">
          <h2>{t('lootbox.pool')}</h2>
          <small class="muted">{t('lootbox.poolHint')}</small>
        </div>
        {#if box.pool.length}
          <div class="pool">
            {#each box.pool as entry, i (i)}
              <div class="entry">
                <ItemIcon item={entry.item} size={40} onclick={() => (editing = i)} />
                <button class="name" onclick={() => (editing = i)}>
                  <strong>{itemLabel(entry.item)}</strong>
                </button>
                <label class="w">{t('lootbox.weight')}
                  <input type="number" min="1" max="100000" bind:value={entry.weight} />
                </label>
                <span class="chance">{chance(entry.weight)}</span>
                <button class="ghost x" aria-label={t('items.remove')} onclick={() => setItem(i, null)}>✕</button>
              </div>
            {/each}
          </div>
        {:else}
          <p class="muted">{t('lootbox.poolEmpty')}</p>
        {/if}
        {#if box.pool.length < data.maxPool}
          <button class="add" onclick={() => (editing = 'new')}>+ {t('lootbox.addItem')}</button>
        {/if}
      </section>
    </div>

    {#if changed}
      <div class="savebar" role="region" aria-label={t('appearance.unsaved')}>
        <span>{t('appearance.unsaved')}</span>
        <div class="sb-acts">
          <button class="ghost" disabled={busy} onclick={load}>{t('appearance.discard')}</button>
          <button disabled={busy} onclick={save}>{t('common.save')}</button>
        </div>
      </div>
    {/if}
  {:else if !error}
    <p class="muted">{t('common.loading')}</p>
  {/if}
</div>

{#if editing !== null && box}
  <ItemEditor item={editing === 'new' ? null : box.pool[editing]?.item} heading={t('lootbox.tier', { n: box.tier })}
    onsave={(item) => setItem(editing, item)} onclose={() => (editing = null)} />
{/if}
<Toast text={message} />

<style>
  .savebar {
    position: sticky;
    bottom: 16px;
    z-index: 5;
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin-top: 14px;
    padding: 10px 12px 10px 18px;
    border-radius: var(--radius);
    background: var(--surface);
    border: 1px solid color-mix(in srgb, var(--accent) 45%, var(--border));
    box-shadow: var(--shadow);
  }
  .sb-acts {
    display: flex;
    gap: 8px;
  }
  .tiers {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 10px;
    margin-bottom: 14px;
  }
  .tier {
    display: flex;
    align-items: center;
    justify-content: flex-start;
    gap: 12px;
    padding: 12px 14px;
    border-radius: 12px;
    background: var(--surface);
    border: 1.5px solid var(--border);
    color: var(--text);
    text-align: left;
  }
  .tier img {
    image-rendering: pixelated;
    flex: none;
  }
  .tier.on {
    border-color: var(--accent);
    box-shadow: 0 0 0 2px color-mix(in srgb, var(--accent) 30%, transparent);
  }
  .t-text {
    display: grid;
    min-width: 0;
  }
  .t-text strong {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .t-text small {
    color: var(--muted);
  }
  .layout {
    display: grid;
    gap: 14px;
    grid-template-columns: minmax(260px, 380px) 1fr;
    align-items: start;
  }
  @container (max-width: 760px) {
    .layout,
    .tiers {
      grid-template-columns: 1fr;
    }
  }
  .part {
    display: grid;
    gap: 12px;
  }
  .part h2 {
    margin: 0;
  }
  .p-head {
    display: grid;
    gap: 2px;
  }
  .field {
    display: grid;
    gap: 4px;
    margin: 0;
  }
  .row2 {
    display: flex;
    gap: 14px;
    align-items: end;
    flex-wrap: wrap;
  }
  .row2 .field input {
    width: 100px;
  }
  .switch-row {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    margin: 0 0 8px;
  }
  .switch-row input {
    width: auto;
    padding: 0;
  }
  .pic {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }
  .sprite {
    image-rendering: pixelated;
    background: var(--surface-2);
    border-radius: 8px;
    padding: 4px;
  }
  .pool {
    display: grid;
  }
  .entry {
    display: grid;
    grid-template-columns: 40px minmax(0, 1fr) auto 70px auto;
    align-items: center;
    gap: 10px;
    padding: 8px 0;
    border-top: 1px solid var(--border);
  }
  .entry:first-child {
    border-top: 0;
  }
  .entry .name {
    display: grid;
    justify-content: flex-start;
    justify-items: start;
    text-align: left;
    background: none;
    border: 0;
    padding: 0;
    color: var(--text);
    min-width: 0;
  }
  .entry .name strong {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    max-width: 100%;
  }
  .w {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    margin: 0;
    font-size: 0.85rem;
    color: var(--muted);
  }
  .w input {
    width: 90px;
    padding: 4px 6px;
  }
  .chance {
    font-variant-numeric: tabular-nums;
    text-align: right;
    font-weight: 600;
  }
  .x {
    padding: 4px 9px;
    background: none;
    color: var(--muted);
    border: 1px solid var(--border);
  }
  .x:hover {
    color: var(--bad, #e74c3c);
    border-color: var(--bad, #e74c3c);
  }
  .add {
    justify-self: start;
  }
  .hint.warn {
    padding: 8px 12px;
    border-radius: 8px;
    background: color-mix(in srgb, var(--warn, #f1c40f) 14%, transparent);
    margin: 0 0 12px;
  }
  .tiles {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 10px;
    margin: 12px 0;
  }
  @container (max-width: 640px) {
    .tiles {
      grid-template-columns: 1fr;
    }
    .entry {
      grid-template-columns: 40px minmax(0, 1fr) auto;
    }
  }
  .tile h3 {
    margin: 0 0 8px;
    font-size: 0.95rem;
  }
  .tile dl {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 6px 12px;
    margin: 0;
  }
  .tile dt {
    color: var(--muted);
    font-size: 0.8rem;
  }
  .tile dd {
    margin: 0;
    font-size: 1.2rem;
    font-weight: 700;
  }
  .tile dd.bad {
    color: var(--bad, #e74c3c);
  }
  .table-wrap {
    overflow-x: auto;
  }
  table {
    width: 100%;
    border-collapse: collapse;
    font-size: 0.9rem;
  }
  th,
  td {
    text-align: left;
    padding: 8px 10px;
    border-bottom: 1px solid var(--border);
    vertical-align: top;
  }
  th {
    color: var(--muted);
    font-weight: 600;
    font-size: 0.8rem;
  }
  tr.flag td {
    background: color-mix(in srgb, var(--warn, #f1c40f) 8%, transparent);
  }
  .nowrap {
    white-space: nowrap;
  }
  .mono {
    font-family: ui-monospace, monospace;
    font-size: 0.8rem;
  }
  .detail {
    max-width: 380px;
  }
  .badge {
    display: inline-block;
    padding: 1px 8px;
    border-radius: 999px;
    font-size: 0.75rem;
    font-weight: 600;
    margin: 0 4px 2px 0;
    background: var(--surface-2);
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
</style>
