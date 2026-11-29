<script>
  // Content -> Festive events -> Items: the Christmas items (heads with a picture). The picture of each can be
  // changed: paste the texture link or the "value" of a head from a head collection - players' items follow.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import Toast from './Toast.svelte';

  let items = $state(null);
  let input = $state({});
  let busy = $state('');
  let error = $state('');
  let message = $state('');

  async function load() {
    error = '';
    try {
      items = (await api('GET', '/festive/items')).items;
      input = Object.fromEntries(items.map((i) => [i.id, '']));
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
</script>

{#if error}<p class="error">{error}</p>{/if}
{#if items}
  <section class="card part">
    <p class="muted small">{t('events.items.hint')}</p>
    <div class="list">
      {#each items as item (item.id)}
        <div class="row">
          <img class="face" src={`/api/festive/items/${item.id}/face.png?v=${item.texture}`} alt="" width="48" height="48" />
          <div class="info">
            <strong>{t('events.items.' + item.id)}</strong>
            <small class="muted">{t(item.food ? 'events.items.food' : 'events.items.deco')}{item.custom ? ' · ' + t('events.items.custom') : ''}</small>
          </div>
          <input class="tex" bind:value={input[item.id]} placeholder={t('events.items.paste')} />
          <button disabled={busy === item.id || !input[item.id]?.trim()} onclick={() => save(item.id, input[item.id])}>{t('common.save')}</button>
          {#if item.custom}
            <button class="ghost" disabled={busy === item.id} onclick={() => save(item.id, '')}>{t('events.items.reset')}</button>
          {/if}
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
  .list {
    display: grid;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 10px 2px;
    border-top: 1px solid var(--border);
    flex-wrap: wrap;
  }
  .row:first-child {
    border-top: 0;
  }
  .face {
    width: 48px;
    height: 48px;
    border-radius: 8px;
    image-rendering: pixelated;
    flex: none;
  }
  .info {
    display: grid;
    min-width: 170px;
    flex: 1;
  }
  .tex {
    flex: 2;
    min-width: 220px;
    width: auto;
  }
</style>
