<script>
  // Content -> Loot boxes (mradmin.lootbox). Tab "Loot boxes": every box handed out as a row (one per serial number)
  // with its status - a click unfolds its whole history, the search finds everything. Tab "Boxes": the kinds of boxes
  // as tiles; a click opens their settings, new ones get a name and rarity first.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { ago } from '../lib/format.js';
  import { go } from '../lib/router.svelte.js';
  import PageHead from '../components/PageHead.svelte';
  import PageTabs from '../components/PageTabs.svelte';
  import LootboxSerials from '../components/LootboxSerials.svelte';

  let { tab = 'serials' } = $props();
  const tabs = [
    { id: 'serials', label: t('lootbox.tab.serials'), path: '/admin/content/lootboxes' },
    { id: 'types', label: t('lootbox.tab.types'), path: '/admin/content/lootboxes/types' },
  ];

  let data = $state(null);
  let error = $state('');
  let query = $state('');
  let creating = $state(null); // {name, rarity}
  let busy = $state(false);
  let dialog = $state();

  async function load() {
    error = '';
    try {
      data = await api('GET', '/lootboxes');
    } catch (e) {
      error = errorText(e);
    }
  }
  load();

  $effect(() => {
    if (creating) dialog?.showModal();
  });

  async function create() {
    busy = true;
    error = '';
    try {
      const { id } = await api('POST', '/lootboxes', { name: creating.name, rarity: creating.rarity });
      dialog?.close();
      creating = null;
      go(`/admin/content/lootboxes/${id}/settings`);
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  const totals = $derived(!data ? null : data.boxes.reduce((s, b) => ({ unopened: s.unopened + b.unopened,
    opened: s.opened + b.opened, copies: s.copies + b.copies, lost: s.lost + b.lost }), { unopened: 0, opened: 0, copies: 0, lost: 0 }));
</script>

<div class="page">
  <PageHead title={t('lootbox.title')}
    stats={totals ? [{ label: t('lootbox.stat.unopened'), value: totals.unopened }, { label: t('lootbox.stat.opened'), value: totals.opened },
      { label: t('lootbox.stat.lost'), value: totals.lost, tone: totals.lost ? 'warn' : undefined },
      { label: t('lootbox.stat.copies'), value: totals.copies, tone: totals.copies ? 'bad' : undefined }] : []}>
    {#snippet actions()}
      {#if tab === 'types' && data && data.boxes.length < data.maxBoxes}
        <button onclick={() => (creating = { name: '', rarity: 1 })}>+ {t('lootbox.new')}</button>
      {/if}
    {/snippet}
  </PageHead>
  <PageTabs current={tab} {tabs} />

  {#if error}<p class="error">{error}</p>{/if}
  {#if data?.pack?.problem}<p class="hint warn">{t('events.items.pack.' + data.pack.problem)}</p>{/if}
  {#if data && !data.settings.enabled}<p class="hint warn">{t('lootbox.disabled')}</p>{/if}

  {#if tab === 'serials'}
    <LootboxSerials bind:query />
  {:else if data}
    <div class="tiles">
      {#each data.boxes as b (b.id)}
        <a class="card tile r{b.rarity}" class:off={!b.enabled || !b.pool} href={`/admin/content/lootboxes/${b.id}`}>
          <div class="top">
            <img src={`/api/lootboxes/box/${b.id}/sprite.png?v=${b.sprite}`} alt="" width="44" height="44" />
            <div class="name">
              <strong>{b.title}</strong>
              <span class="chips">
                <span class="chip rar">{t('lootbox.rarity.' + b.rarity)}</span>
                {#if b.standard}<span class="chip">{t('lootbox.standard')}</span>{/if}
                <span class="chip state" class:on={b.enabled && b.pool}>{b.enabled && b.pool ? t('lootbox.active') : t('lootbox.off')}</span>
              </span>
            </div>
          </div>
          <dl>
            <div><dt>{t('lootbox.stat.openShort')}</dt><dd>{b.unopened}</dd></div>
            <div><dt>{t('lootbox.stat.opened')}</dt><dd>{b.opened}</dd></div>
            <div><dt>{t('lootbox.stat.lost')}</dt><dd class:warn={b.lost}>{b.lost}</dd></div>
            <div><dt>{t('lootbox.stat.copies')}</dt><dd class:bad={b.copies}>{b.copies}</dd></div>
          </dl>
          <p class="foot muted small">
            {t('lootbox.items', { n: b.pool })} · {t('lootbox.perOpening', { n: b.draws })}{b.last ? ' · ' + t('lootbox.lastAt', { when: ago(b.last) }) : ''}
          </p>
        </a>
      {/each}
    </div>
  {:else if !error}
    <p class="muted">{t('common.loading')}</p>
  {/if}
</div>

{#if creating}
  <dialog bind:this={dialog} onclose={() => (creating = null)}>
    <h3>{t('lootbox.new')}</h3>
    <label class="field">{t('lootbox.name')}
      <input bind:value={creating.name} maxlength="80" placeholder={t('lootbox.namePlaceholder')} />
    </label>
    <div class="field">
      <span>{t('lootbox.rarityLabel')}</span>
      <div class="rarities">
        {#each [1, 2, 3] as r (r)}
          <button class="rar-pick r{r}" class:on={creating.rarity === r} onclick={() => (creating.rarity = r)}>{t('lootbox.rarity.' + r)}</button>
        {/each}
      </div>
      <small class="muted">{t('lootbox.rarityHint')}</small>
    </div>
    <div class="acts">
      <button class="ghost" onclick={() => dialog.close()}>{t('common.cancel')}</button>
      <button disabled={busy || !creating.name.trim()} onclick={create}>{t('lootbox.create')}</button>
    </div>
  </dialog>
{/if}

<style>
  .tiles {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
    gap: 12px;
  }
  .tile {
    display: grid;
    gap: 12px;
    color: var(--text);
    text-decoration: none;
    border-top: 3px solid var(--rar);
    transition: transform 0.15s, box-shadow 0.15s;
  }
  .tile:hover {
    transform: translateY(-1px);
    box-shadow: 0 0 0 1px var(--rar);
  }
  .tile.off {
    opacity: 0.75;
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
  .top {
    display: flex;
    gap: 12px;
    align-items: center;
  }
  .top img {
    image-rendering: pixelated;
    flex: none;
    background: var(--surface-2);
    border-radius: 10px;
    padding: 4px;
  }
  .name {
    display: grid;
    gap: 4px;
    min-width: 0;
  }
  .name strong {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .chips {
    display: flex;
    gap: 4px;
    flex-wrap: wrap;
  }
  .chip {
    font-size: 0.7rem;
    padding: 1px 7px;
    border-radius: 999px;
    background: var(--surface-2);
    color: var(--muted);
  }
  .chip.rar {
    color: var(--rar);
    background: color-mix(in srgb, var(--rar) 16%, transparent);
    font-weight: 600;
  }
  .chip.state.on {
    color: var(--good, #2ecc71);
    background: color-mix(in srgb, var(--good, #2ecc71) 15%, transparent);
  }
  dl {
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 6px;
    margin: 0;
  }
  dt {
    color: var(--muted);
    font-size: 0.72rem;
  }
  dd {
    margin: 0;
    font-size: 1.15rem;
    font-weight: 700;
  }
  dd.warn {
    color: var(--warn, #f1c40f);
  }
  dd.bad {
    color: var(--bad, #e74c3c);
  }
  .foot {
    margin: 0;
  }
  .hint.warn {
    padding: 8px 12px;
    border-radius: 8px;
    background: color-mix(in srgb, var(--warn, #f1c40f) 14%, transparent);
    margin: 0 0 12px;
  }
  dialog {
    width: min(440px, 92vw);
    border: 1px solid var(--border);
    border-radius: var(--radius);
    background: var(--surface);
    color: var(--text);
    padding: 18px;
  }
  dialog h3 {
    margin: 0 0 12px;
  }
  .field {
    display: grid;
    gap: 6px;
    margin: 0 0 12px;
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
  }
  .rar-pick.on {
    border-color: var(--rar);
    background: color-mix(in srgb, var(--rar) 16%, transparent);
  }
  .acts {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
  }
</style>
