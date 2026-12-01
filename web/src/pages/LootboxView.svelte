<script>
  // One kind of loot box (Content -> Loot boxes -> Boxes -> <box>): every box of it handed out (one row per serial
  // number, searchable for everything) and its settings -
  // name, description, rarity, items per opening, on/off, picture and the pool with weights (item editor with the
  // Christmas items and the other boxes as quick choice). Standard boxes cannot be deleted.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { loadItems, baseName } from '../lib/items.svelte.js';
  import { miniSpans } from '../lib/minimessage.js';
  import { go } from '../lib/router.svelte.js';
  import { loadSpecials } from '../lib/specials.js';
  import PageHead from '../components/PageHead.svelte';
  import PageTabs from '../components/PageTabs.svelte';
  import ItemIcon from '../components/ItemIcon.svelte';
  import ItemEditor from '../components/ItemEditor.svelte';
  import Toast from '../components/Toast.svelte';
  import LootboxSerials from '../components/LootboxSerials.svelte';

  let { id, tab = 'history' } = $props();

  let box = $state(null);
  let stats = $state(null);
  let saved = $state('');
  let specials = $state([]);
  let editing = $state(null); // index in the pool or 'new'
  let busy = $state(false);
  let error = $state('');
  let message = $state('');
  let file = $state(null);
  let query = $state('');
  const LIMITS = { pool: 45, draws: 9 };

  async function load() {
    error = '';
    try {
      loadItems();
      box = await api('GET', `/lootboxes/box/${id}`);
      saved = JSON.stringify(editable(box));
      const all = await api('GET', '/lootboxes');
      stats = all.boxes.find((b) => b.id === id) ?? null;
    } catch (e) {
      error = errorText(e);
    }
  }
  load();
  loadSpecials().then((s) => (specials = s.filter((x) => x.key !== 'lootbox:' + id)));

  const editable = (b) => ({ name: b.name, description: b.description, rarity: b.rarity, enabled: b.enabled, draws: b.draws,
    pool: b.pool.map((e) => ({ item: e.item, weight: Number(e.weight) })) });
  const changed = $derived(!!box && JSON.stringify(editable(box)) !== saved);
  const total = $derived(box ? box.pool.reduce((s, e) => s + (Number(e.weight) || 0), 0) : 0);
  const tabs = $derived([
    { id: 'history', label: t('lootbox.tab.serials'), path: `/admin/content/lootboxes/${id}` },
    { id: 'settings', label: t('lootbox.tab.settings'), path: `/admin/content/lootboxes/${id}/settings` },
  ]);

  function chance(weight) {
    if (!total) return '0 %';
    const p = (Number(weight) || 0) * 100 / total;
    return (p >= 10 ? p.toFixed(0) : p >= 1 ? p.toFixed(1) : p.toFixed(2)).replace('.', ',') + ' %';
  }

  function itemLabel(entry) {
    if (entry.item?.name) return miniSpans(entry.item.name).map((s) => s.text).join('');
    const n = baseName(entry.item) || entry.label;
    return entry.item.amount > 1 ? entry.item.amount + '× ' + n : n;
  }

  async function save() {
    busy = true;
    error = '';
    try {
      await api('POST', `/lootboxes/box/${id}`, editable(box));
      await load();
      message = t('lootbox.saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  async function remove() {
    if (!confirm(t('lootbox.deleteConfirm', { name: box.title }))) return;
    busy = true;
    try {
      await api('DELETE', `/lootboxes/box/${id}`);
      go('/admin/content/lootboxes');
    } catch (e) {
      error = errorText(e);
      busy = false;
    }
  }

  function setItem(index, item) {
    const pool = [...box.pool];
    if (item) {
      if (index === 'new') pool.push({ item, weight: 10 });
      else pool[index] = { ...pool[index], item, label: '' };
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
      const response = await fetch(`/api/lootboxes/box/${id}/sprite`, {
        method: 'POST', credentials: 'same-origin', body: f,
        headers: { 'X-MRadmin': '1', 'Content-Type': 'image/png' },
      });
      if (!response.ok) {
        const b = await response.json().catch(() => ({}));
        throw Object.assign(new Error(b.error), { key: b.error, status: response.status });
      }
      await refreshPicture();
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
      await api('DELETE', `/lootboxes/box/${id}/sprite`);
      await refreshPicture();
      message = t('events.items.sprite-saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  // only the picture - unsaved changes stay
  async function refreshPicture() {
    const fresh = await api('GET', `/lootboxes/box/${id}`);
    box.sprite = fresh.sprite;
    box.customSprite = fresh.customSprite;
  }
</script>

<div class="page">
  <PageHead title={box?.title ?? '…'} crumbs={[{ label: t('lootbox.title'), path: '/admin/content/lootboxes/types' }]}
    stats={stats ? [{ label: t('lootbox.stat.given'), value: stats.given }, { label: t('lootbox.stat.opened'), value: stats.opened },
      { label: t('lootbox.stat.unopened'), value: stats.unopened }, { label: t('lootbox.stat.lost'), value: stats.lost, tone: stats.lost ? 'warn' : undefined },
      { label: t('lootbox.stat.copies'), value: stats.copies, tone: stats.copies ? 'bad' : undefined }] : []} />
  <PageTabs current={tab} {tabs} />

  {#if error}<p class="error">{error}</p>{/if}

  {#if tab === 'history'}
    <LootboxSerials box={id} bind:query />
  {:else if box}
    <div class="layout">
      <section class="card part r{box.rarity}">
        <div class="pic">
          <img class="sprite" src={`/api/lootboxes/box/${id}/sprite.png?v=${box.sprite}`} alt="" width="56" height="56" />
          <div class="pic-acts">
            <input type="file" accept="image/png" hidden bind:this={file} onchange={upload} />
            <button class="ghost" disabled={busy} onclick={() => file?.click()}>{t('events.items.upload')}</button>
            {#if box.customSprite}<button class="ghost" disabled={busy} onclick={resetSprite}>{t('lootbox.pictureReset')}</button>{/if}
          </div>
        </div>
        <label class="field">{t('lootbox.name')}
          <input bind:value={box.name} maxlength="80" placeholder={box.defaultName} />
          <small class="muted">{t('lootbox.nameHint')}</small>
        </label>
        <label class="field">{t('lootbox.description')}
          <textarea rows="3" maxlength="300" bind:value={box.description}></textarea>
        </label>
        <div class="field">
          <span>{t('lootbox.rarityLabel')}</span>
          <div class="rarities">
            {#each [1, 2, 3] as r (r)}
              <button class="rar-pick q{r}" class:on={box.rarity === r} onclick={() => (box.rarity = r)}>{t('lootbox.rarity.' + r)}</button>
            {/each}
          </div>
          <small class="muted">{t('lootbox.rarityHint')}</small>
        </div>
        <div class="row2">
          <label class="field">{t('lootbox.draws')}
            <input type="number" min="1" max={LIMITS.draws} bind:value={box.draws} />
          </label>
          <label class="switch-row"><input type="checkbox" bind:checked={box.enabled} /> {t('lootbox.enabled')}</label>
        </div>
        <p class="muted small">{t('lootbox.giveHint', { id })}</p>
        {#if !box.standard}
          <button class="danger-ghost" disabled={busy} onclick={remove}>{t('lootbox.delete')}</button>
        {:else}
          <p class="muted small">{t('lootbox.standardHint')}</p>
        {/if}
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
                <button class="name" onclick={() => (editing = i)}><strong>{itemLabel(entry)}</strong></button>
                <label class="w">{t('lootbox.weight')}
                  <input type="number" min="1" max="100000" bind:value={entry.weight} />
                </label>
                <span class="chance">{chance(entry.weight)}</span>
                <button class="x" aria-label={t('items.remove')} onclick={() => setItem(i, null)}>✕</button>
              </div>
            {/each}
          </div>
        {:else}
          <p class="muted">{t('lootbox.poolEmpty')}</p>
        {/if}
        {#if box.pool.length < LIMITS.pool}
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
  <ItemEditor item={editing === 'new' ? null : box.pool[editing]?.item} heading={box.title} {specials}
    onsave={(item) => setItem(editing, item)} onclose={() => (editing = null)} />
{/if}
<Toast text={message} />

<style>
  .layout {
    display: grid;
    gap: 14px;
    grid-template-columns: minmax(260px, 380px) 1fr;
    align-items: start;
  }
  @container (max-width: 760px) {
    .layout {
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
  .r1, .q1 {
    --rar: #c08040;
  }
  .r2, .q2 {
    --rar: #aab4c0;
  }
  .r3, .q3 {
    --rar: #e4b938;
  }
  .part.r1, .part.r2, .part.r3 {
    border-top: 3px solid var(--rar);
  }
  .p-head {
    display: grid;
    gap: 2px;
  }
  .pic {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .pic-acts {
    display: flex;
    gap: 6px;
    flex-wrap: wrap;
  }
  .sprite {
    image-rendering: pixelated;
    background: var(--surface-2);
    border-radius: 10px;
    padding: 5px;
  }
  .field {
    display: grid;
    gap: 4px;
    margin: 0;
  }
  .rarities {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 6px;
  }
  .rar-pick {
    background: var(--surface-2);
    color: var(--rar);
    border: 1.5px solid var(--border);
    font-weight: 600;
    padding: 6px 8px;
  }
  .rar-pick.on {
    border-color: var(--rar);
    background: color-mix(in srgb, var(--rar) 16%, transparent);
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
  .danger-ghost {
    justify-self: start;
    background: none;
    color: var(--bad, #e74c3c);
    border: 1px solid color-mix(in srgb, var(--bad, #e74c3c) 50%, var(--border));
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
  @container (max-width: 640px) {
    .entry {
      grid-template-columns: 40px minmax(0, 1fr) auto;
    }
  }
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
</style>
