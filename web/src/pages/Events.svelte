<script>
  // Content -> Festive events (mradmin.events): the winter look of the player area and what happens in game
  // (greeting, snow, fireworks); the Advent calendar has its own tab. More events (Easter ...) get their own tabs.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { load as loadBrand } from '../lib/branding.svelte.js';
  import { seasonDay } from '../lib/season.svelte.js';
  import PageHead from '../components/PageHead.svelte';
  import PageTabs from '../components/PageTabs.svelte';
  import Toast from '../components/Toast.svelte';
  import AdventEditor from '../components/AdventEditor.svelte';
  import FestiveItemsEditor from '../components/FestiveItemsEditor.svelte';

  let { tab = 'winter' } = $props();

  let data = $state(null);
  let form = $state(null);
  let busy = $state(false);
  let error = $state('');
  let message = $state('');

  async function load() {
    error = '';
    try {
      data = await api('GET', '/festive');
      form = { winter: data.winter, greeting: data.greeting, snow: data.snow, fireworks: data.fireworks };
    } catch (e) {
      error = errorText(e);
    }
  }
  load();

  const changed = $derived(!!form && !!data && JSON.stringify(form) !== JSON.stringify({ winter: data.winter, greeting: data.greeting,
    snow: data.snow, fireworks: data.fireworks }));
  const day = $derived(seasonDay());

  async function save() {
    busy = true;
    error = '';
    try {
      await api('POST', '/festive', form);
      await Promise.all([load(), loadBrand()]);
      message = t('events.saved');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  // test date: everything of the events (in game and in the browser) acts as if it were this day
  let testInput = $state('');
  $effect(() => {
    if (data) testInput = data.testDate || '';
  });
  async function setTest(date) {
    busy = true;
    error = '';
    try {
      await api('POST', '/festive/testdate', { date });
      await Promise.all([load(), loadBrand()]);
      message = t(date ? 'events.test.saved' : 'events.test.removed');
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  const MODES = [['none', '○'], ['auto', '🎄'], ['winter', '❄']];
  const GAME = [['greeting', '💬'], ['snow', '🌨'], ['fireworks', '🎆']];
  const tabs = [
    { id: 'winter', label: t('events.tab.winter'), path: '/admin/content/events' },
    { id: 'advent', label: t('events.tab.advent'), path: '/admin/content/events/advent' },
    { id: 'items', label: t('events.tab.items'), path: '/admin/content/events/items' },
  ];
  // what is going on right now (for the hint under the mode)
  const now = $derived(!form ? '' : form.winter === 'none' ? t('events.now.off')
    : form.winter === 'winter' || day.window ? t('events.now.on') : t('events.now.waiting'));
</script>

<div class="page">
  <PageHead title={t('events.title')} />
  <PageTabs current={tab} {tabs} />

  {#if error}<p class="error">{error}</p>{/if}

  {#if tab === 'advent'}
    <AdventEditor />
  {:else if tab === 'items'}
    <FestiveItemsEditor />
  {:else if form}
    <section class="card part">
      <div class="p-head">
        <h2>{t('events.winter.title')}</h2>
        <p class="muted small">{t('events.winter.hint')}</p>
      </div>
      <div class="modes" role="radiogroup" aria-label={t('events.winter.title')}>
        {#each MODES as [m, icon] (m)}
          <button class="mode" role="radio" aria-checked={form.winter === m} class:on={form.winter === m} onclick={() => (form.winter = m)}>
            <span class="m-ico" aria-hidden="true">{icon}</span>
            <span class="m-text"><strong>{t('appearance.season.' + m)}</strong><small>{t('appearance.season.' + m + 'Hint')}</small></span>
          </button>
        {/each}
      </div>
      <p class="state" class:on={form.winter !== 'none'}><span class="dot"></span>{now}</p>
    </section>

    <section class="card part">
      <div class="p-head">
        <h2>{t('events.game.title')}</h2>
        <p class="muted small">{t('events.game.hint')}</p>
      </div>
      <div class="rows">
        {#each GAME as [key, icon] (key)}
          <div class="row">
            <span class="r-ico" aria-hidden="true">{icon}</span>
            <span class="r-text"><strong>{t('events.game.' + key)}</strong><small>{t('events.game.' + key + 'Hint')}</small></span>
            <button class="sw" role="switch" aria-checked={form[key]} aria-label={t('events.game.' + key)}
              onclick={() => (form[key] = !form[key])}><span></span></button>
          </div>
        {/each}
      </div>
    </section>

    <section class="card part">
      <div class="p-head">
        <h2>{t('events.test.title')}</h2>
        <p class="muted small">{t('events.test.hint')}</p>
      </div>
      <div class="test">
        <input type="date" bind:value={testInput} aria-label={t('events.test.title')} />
        <button disabled={busy || !testInput || testInput === data.testDate} onclick={() => setTest(testInput)}>{t('events.test.set')}</button>
        {#if data.testDate}
          <button class="ghost" disabled={busy} onclick={() => setTest('')}>{t('events.test.off')}</button>
        {/if}
      </div>
      <p class="state" class:warn={!!data.testDate}><span class="dot"></span>{data.testDate
        ? t('events.test.active', { date: new Date(data.testDate + 'T12:00').toLocaleDateString([], { day: 'numeric', month: 'long', year: 'numeric' }) })
        : t('events.test.real')}</p>
    </section>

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
<Toast text={message} />

<style>
  .test {
    display: flex;
    gap: 8px;
    flex-wrap: wrap;
    align-items: center;
  }
  .test input {
    width: auto;
    min-width: 170px;
  }
  .page {
    display: grid;
    gap: 14px;
  }
  .part {
    display: grid;
    gap: 14px;
  }
  .p-head h2 {
    margin: 0 0 2px;
    font-size: 1.05rem;
  }
  .p-head p {
    margin: 0;
  }
  .modes {
    display: grid;
    gap: 8px;
    grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  }
  .mode {
    display: flex;
    align-items: center;
    justify-content: flex-start;
    gap: 10px;
    text-align: left;
    padding: 10px 12px;
    background: var(--surface-2);
    color: var(--text);
    border: 1.5px solid var(--border);
    border-radius: 12px;
    font-weight: 400;
  }
  .mode.on {
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 9%, var(--surface));
  }
  .m-ico,
  .r-ico {
    font-size: 1.3rem;
    width: 28px;
    text-align: center;
    flex: none;
  }
  .m-text,
  .r-text {
    display: grid;
    line-height: 1.3;
  }
  .m-text small,
  .r-text small {
    font-size: 0.78rem;
    color: var(--muted);
  }
  .state {
    display: flex;
    align-items: center;
    gap: 8px;
    margin: 0;
    font-size: 0.85rem;
    color: var(--muted);
  }
  .dot {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: var(--muted);
  }
  .state.on .dot {
    background: var(--good, #2fb26b);
  }
  .state.warn {
    color: var(--text);
  }
  .state.warn .dot {
    background: var(--warn, #e0a030);
  }
  .rows {
    display: grid;
  }
  .row {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 10px 2px;
    border-top: 1px solid var(--border);
  }
  .row:first-child {
    border-top: 0;
  }
  .r-text {
    flex: 1;
  }
  .sw {
    flex: none;
    width: 42px;
    height: 24px;
    padding: 0;
    border-radius: 999px;
    background: var(--border);
    border: 0;
    position: relative;
    justify-content: flex-start;
  }
  .sw span {
    position: absolute;
    top: 3px;
    left: 3px;
    width: 18px;
    height: 18px;
    border-radius: 50%;
    background: #fff;
    transition: transform 0.15s;
  }
  .sw[aria-checked='true'] {
    background: var(--accent);
  }
  .sw[aria-checked='true'] span {
    transform: translateX(18px);
  }
  .savebar {
    position: sticky;
    bottom: 16px;
    z-index: 5;
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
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
