<script>
  // Content -> Festive events -> Advent calendar: 24 doors, each with a text (Markdown) and up to 9 items (item
  // editor). Players see them on the start page (widget "Advent calendar") and collect the items in game with
  // /adventkalender.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { loadItems } from '../lib/items.svelte.js';
  import ItemIcon from './ItemIcon.svelte';
  import ItemEditor from './ItemEditor.svelte';
  import Toast from './Toast.svelte';

  const MAX = 9;
  let doors = $state(null);
  // the Christmas items to add with one click
  let festive = $state([]);
  let lootboxes = $state([]);
  let saved = $state('');
  let selected = $state(1);
  let editing = $state(null); // index of the item slot in the editor, or 'new'
  let busy = $state(false);
  let error = $state('');
  let message = $state('');

  async function load() {
    error = '';
    try {
      loadItems();
      const data = await api('GET', '/festive/advent');
      api('GET', '/festive/items').then((d) => { festive = d.items; lootboxes = d.lootboxes ?? []; }).catch(() => {});
      doors = data.doors;
      saved = JSON.stringify(doors);
    } catch (e) {
      error = errorText(e);
    }
  }
  load();

  const changed = $derived(!!doors && JSON.stringify(doors) !== saved);
  const door = $derived(doors?.[selected - 1]);

  async function save() {
    busy = true;
    error = '';
    try {
      await api('POST', '/festive/advent', { doors });
      saved = JSON.stringify(doors);
      message = t('events.advent.saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  function setItem(index, item) {
    const items = [...door.items];
    if (item) {
      if (index === 'new') items.push(item);
      else items[index] = item;
    } else if (index !== 'new') {
      items.splice(index, 1);
    }
    door.items = items;
  }
</script>

{#if error}<p class="error">{error}</p>{/if}
{#if doors}
  <div class="layout">
    <section class="card doors" aria-label={t('events.tab.advent')}>
      {#each doors as d, i (i)}
        <button class="door" class:on={selected === i + 1} class:filled={d.items.length || d.text}
          onclick={() => (selected = i + 1)}>
          <span class="num">{i + 1}</span>
          {#if d.items.length}<span class="gift" title={t('events.advent.items', { n: d.items.length })}>🎁{d.items.length}</span>{/if}
        </button>
      {/each}
    </section>

    <section class="card part">
      <h2>{t('widget.adventDoor', { n: selected })}</h2>
      <label class="field">{t('events.advent.text')}
        <textarea rows="4" maxlength="600" bind:value={door.text} placeholder={t('events.advent.textHint')}></textarea>
      </label>
      <div class="field">
        <span>{t('events.advent.itemsTitle')}</span>
        <div class="slots">
          {#each door.items as item, k (k)}
            <ItemIcon {item} size={48} onclick={() => (editing = k)} />
          {/each}
          {#if door.items.length < MAX}
            <button class="add" onclick={() => (editing = 'new')} aria-label={t('events.advent.addItem')}>+</button>
          {/if}
        </div>
        {#if festive.length && door.items.length < MAX}
          <div class="quick">
            <span class="muted small">{t('events.advent.quick')}</span>
            {#each festive as f (f.id)}
              <button class="chip" onclick={() => setItem('new', structuredClone($state.snapshot(f.item)))} title={t('events.items.' + f.id)}>
                <img src={`/api/festive/items/${f.id}/face.png?v=${f.texture}`} alt="" width="18" height="18" />{t('events.items.' + f.id)}
              </button>
            {/each}
            {#each lootboxes as b (b.tier)}
              <button class="chip" onclick={() => setItem('new', structuredClone($state.snapshot(b.item)))} title={t('lootbox.tier', { n: b.tier })}>
                <ItemIcon item={b.item} size={18} />{t('lootbox.tier', { n: b.tier })}
              </button>
            {/each}
          </div>
        {/if}
        <small class="muted">{t('events.advent.itemsHint')}</small>
      </div>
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

{#if editing !== null && door}
  <ItemEditor item={editing === 'new' ? null : door.items[editing]} heading={t('widget.adventDoor', { n: selected })}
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
  @container (max-width: 700px) {
    .layout {
      grid-template-columns: 1fr;
    }
  }
  @media (max-width: 760px) {
    .layout {
      grid-template-columns: 1fr;
    }
  }
  .doors {
    display: grid;
    grid-template-columns: repeat(6, minmax(0, 1fr));
    gap: 6px;
  }
  .door {
    position: relative;
    aspect-ratio: 1;
    min-height: 0;
    padding: 0;
    display: grid;
    place-items: center;
    border-radius: 10px;
    background: var(--surface-2);
    color: var(--muted);
    border: 1.5px dashed var(--border);
    font-weight: 700;
  }
  .door.filled {
    border-style: solid;
    color: var(--text);
    background: color-mix(in srgb, #b3202a 14%, var(--surface));
  }
  .door.on {
    border-color: var(--accent);
    box-shadow: 0 0 0 2px color-mix(in srgb, var(--accent) 35%, transparent);
  }
  .gift {
    position: absolute;
    right: 3px;
    bottom: 2px;
    font-size: 0.62rem;
    font-weight: 600;
  }
  .part {
    display: grid;
    gap: 12px;
  }
  .part h2 {
    margin: 0;
    font-size: 1.05rem;
  }
  .field {
    display: grid;
    gap: 6px;
    margin: 0;
  }
  .slots {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
  }
  .quick {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 6px;
  }
  .chip {
    display: inline-flex;
    align-items: center;
    justify-content: flex-start;
    gap: 6px;
    padding: 4px 10px 4px 5px;
    border-radius: 999px;
    background: var(--surface-2);
    color: var(--text);
    border: 1px solid var(--border);
    font-size: 0.82rem;
    font-weight: 500;
  }
  .chip img {
    border-radius: 4px;
    image-rendering: pixelated;
  }
  .add {
    width: 48px;
    height: 48px;
    padding: 0;
    border-radius: 8px;
    border: 1.5px dashed var(--border);
    background: transparent;
    color: var(--muted);
    font-size: 1.4rem;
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
