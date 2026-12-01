<script>
  // Content -> Festive events -> Items: the Christmas items. Each has its own picture in the resource pack of MRadmin
  // (pixel art of MRadmin or an uploaded PNG) and a head picture (the placed decoration, and all items when the
  // resource pack is off): paste the texture link or the "value" of a head from a head collection.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { items as catalog, loadItems, effectName } from '../lib/items.svelte.js';
  import Toast from './Toast.svelte';

  let items = $state(null);
  let pack = $state(null);
  let input = $state({});
  let busy = $state('');
  let error = $state('');
  let message = $state('');
  let files = {};
  // drink id -> effects being edited
  let effects = $state({});

  async function load() {
    error = '';
    try {
      const data = await api('GET', '/festive/items');
      items = data.items;
      pack = data.pack;
      input = Object.fromEntries(items.map((i) => [i.id, '']));
      effects = Object.fromEntries(data.items.filter((i) => i.drink).map((i) => [i.id, JSON.parse(JSON.stringify(i.effects ?? []))]));
      if (items.some((i) => i.drink)) loadItems();
    } catch (e) {
      error = errorText(e);
    }
  }
  load();

  async function save(id, texture) {
    busy = id;
    error = '';
    try {
      await api('POST', '/festive/items', { id, texture });
      await load();
      message = t('events.items.saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = '';
    }
  }

  async function upload(id) {
    const file = files[id]?.files?.[0];
    if (files[id]) files[id].value = '';
    if (!file) return;
    if (file.size > 64 * 1024) {
      error = t('error.festive-sprite-too-large');
      return;
    }
    busy = id;
    error = '';
    try {
      const response = await fetch(`/api/festive/items/${id}/sprite`, {
        method: 'POST', credentials: 'same-origin', body: file,
        headers: { 'X-MRadmin': '1', 'Content-Type': 'image/png' },
      });
      if (!response.ok) {
        const body = await response.json().catch(() => ({}));
        throw Object.assign(new Error(body.error), { key: body.error, status: response.status });
      }
      await load();
      message = t('events.items.sprite-saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = '';
    }
  }

  async function saveEffects(id, reset) {
    busy = id;
    error = '';
    try {
      await api('POST', `/festive/items/${id}/effects`, reset ? { reset: true } : { effects: effects[id] });
      await load();
      message = t('events.items.effects-saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = '';
    }
  }

  function addEffect(id, type) {
    if (!type || effects[id].length >= 6) return;
    effects[id] = [...effects[id], { type, level: 1, seconds: 30 }];
  }

  async function resetSprite(id) {
    busy = id;
    error = '';
    try {
      await api('DELETE', `/festive/items/${id}/sprite`);
      await load();
      message = t('events.items.sprite-saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = '';
    }
  }
</script>

{#if error}<p class="error">{error}</p>{/if}
{#if items}
  <section class="card part">
    <p class="muted small">{t('events.items.hint')}</p>
    {#if pack}
      <p class="pack" class:ok={!pack.problem} class:warn={pack.problem}>
        <span class="dot"></span>
        {pack.problem ? t('events.items.pack.' + pack.problem) : t('events.items.pack.ok')}
      </p>
    {/if}
    <div class="list">
      {#each items as item (item.id)}
        <div class="row">
          <img class="sprite" src={`/api/festive/items/${item.id}/sprite.png?v=${item.sprite}`} alt="" width="48" height="48" />
          <div class="info">
            <strong>{t('events.items.' + item.id)}</strong>
            <small class="muted">{t(item.drink ? 'events.items.drink' : item.food ? 'events.items.food' : 'events.items.deco')}{item.customSprite ? ' · ' + t('events.items.custom-sprite') : ''}</small>
          </div>
          <div class="actions">
            <input type="file" accept="image/png" hidden bind:this={files[item.id]} onchange={() => upload(item.id)} />
            <button disabled={busy === item.id} onclick={() => files[item.id]?.click()}>{t('events.items.upload')}</button>
            {#if item.customSprite}
              <button class="ghost" disabled={busy === item.id} onclick={() => resetSprite(item.id)}>{t('events.items.sprite-reset')}</button>
            {/if}
          </div>
          {#if item.drink}
            <div class="effects">
              <span class="muted small">{t('events.items.effects')}</span>
              {#each effects[item.id] ?? [] as effect, i (i)}
                <div class="eff">
                  <span class="grow">{effectName(effect.type)}</span>
                  <label class="num">{t('events.items.level')} <input type="number" min="1" max="10" bind:value={effect.level} /></label>
                  <label class="num">{t('events.items.seconds')} <input type="number" min="1" max="600" bind:value={effect.seconds} /></label>
                  <button class="ghost small-btn" aria-label={t('items.remove')}
                    onclick={() => (effects[item.id] = effects[item.id].filter((_, k) => k !== i))}>✕</button>
                </div>
              {/each}
              <div class="eff">
                {#if catalog.catalog?.effects && (effects[item.id]?.length ?? 0) < 6}
                  <select class="grow" onchange={(e) => { addEffect(item.id, e.currentTarget.value); e.currentTarget.value = ''; }}>
                    <option value="">{t('items.addEffect')}</option>
                    {#each [...catalog.catalog.effects].sort((a, b) => effectName(a.id).localeCompare(effectName(b.id))) as e}
                      <option value={e.id}>{effectName(e.id)}</option>
                    {/each}
                  </select>
                {/if}
                <button disabled={busy === item.id} onclick={() => saveEffects(item.id, false)}>{t('common.save')}</button>
                <button class="ghost" disabled={busy === item.id} onclick={() => saveEffects(item.id, true)}>{t('events.items.effects-reset')}</button>
              </div>
            </div>
          {/if}
          <details class="head">
            <summary>
              <img class="face" src={`/api/festive/items/${item.id}/face.png?v=${item.texture}`} alt="" width="20" height="20" />
              {t(item.food ? 'events.items.head-food' : 'events.items.head-deco')}{item.custom ? ' · ' + t('events.items.custom') : ''}
            </summary>
            <div class="headrow">
              <input class="tex" bind:value={input[item.id]} placeholder={t('events.items.paste')} />
              <button disabled={busy === item.id || !input[item.id]?.trim()} onclick={() => save(item.id, input[item.id])}>{t('common.save')}</button>
              {#if item.custom}
                <button class="ghost" disabled={busy === item.id} onclick={() => save(item.id, '')}>{t('events.items.reset')}</button>
              {/if}
            </div>
          </details>
        </div>
      {/each}
    </div>
    <p class="muted small">{t('events.items.give')}</p>
  </section>
{:else if !error}
  <p class="muted">{t('common.loading')}</p>
{/if}
<Toast text={message} />

<style>
  .part {
    display: grid;
    gap: 12px;
  }
  .part p {
    margin: 0;
  }
  .pack {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 0.9rem;
  }
  .pack .dot {
    width: 9px;
    height: 9px;
    border-radius: 50%;
    flex: none;
  }
  .pack.ok .dot {
    background: var(--good, #2ecc71);
  }
  .pack.warn .dot {
    background: var(--warn, #f1c40f);
  }
  .list {
    display: grid;
  }
  .row {
    display: grid;
    grid-template-columns: 48px minmax(150px, 1fr) auto;
    align-items: center;
    gap: 6px 12px;
    padding: 12px 2px;
    border-top: 1px solid var(--border);
  }
  .row:first-child {
    border-top: 0;
  }
  .sprite {
    width: 48px;
    height: 48px;
    image-rendering: pixelated;
    background: var(--surface);
    border-radius: 8px;
    padding: 4px;
    box-sizing: border-box;
  }
  .info {
    display: grid;
  }
  .actions {
    display: flex;
    gap: 8px;
    flex-wrap: wrap;
    justify-content: flex-end;
  }
  .effects {
    grid-column: 2 / -1;
    display: grid;
    gap: 6px;
  }
  .eff {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }
  .eff .grow {
    flex: 1;
    min-width: 140px;
  }
  .eff select.grow {
    width: auto;
  }
  .num {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    margin: 0;
    font-size: 0.85rem;
    color: var(--muted);
  }
  .num input {
    width: 70px;
    padding: 4px 6px;
  }
  .small-btn {
    padding: 4px 8px;
  }
  .head {
    grid-column: 2 / -1;
    font-size: 0.85rem;
  }
  .head summary {
    cursor: pointer;
    display: flex;
    align-items: center;
    gap: 6px;
    color: var(--muted);
    list-style: none;
  }
  .head summary::-webkit-details-marker {
    display: none;
  }
  .face {
    width: 20px;
    height: 20px;
    border-radius: 4px;
    image-rendering: pixelated;
  }
  .headrow {
    display: flex;
    gap: 8px;
    margin-top: 8px;
    flex-wrap: wrap;
  }
  .tex {
    flex: 1;
    min-width: 220px;
    width: auto;
  }
  @container (max-width: 520px) {
    .row {
      grid-template-columns: 48px 1fr;
    }
    .actions {
      grid-column: 1 / -1;
      justify-content: flex-start;
    }
    .head,
    .effects {
      grid-column: 1 / -1;
    }
  }
</style>
