<script>
  // A backup job in a window: what (worlds, plugins, server files, exclusions), when (times, interval, before
  // restarts and updates), where to (targets) and how long backups stay. POST /api/backups/jobs.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';

  let { data, ondone } = $props();

  let dialog = $state();
  let isNew = $state(false);
  let f = $state(null);
  let newTime = $state('04:00');
  let busy = $state(false);
  let idTouched = $state(false);
  // "Server täglich" -> "server-taeglich"
  const slug = (name) => name.toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss')
    .replace(/[^a-z0-9_-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 32);
  let error = $state('');

  export function open(job) {
    isNew = !job;
    idTouched = false;
    const j = job ?? {
      id: '', name: '', enabled: true, worlds: ['*'], skipWorlds: ['mrpvp_arenas'], plugins: true, pluginJars: false,
      serverFiles: true, exclude: data.defaults.exclude, times: ['04:00'], intervalHours: 0, onlyIfPlayed: true,
      beforeRestart: false, beforeUpdates: true, targets: data.targets.slice(0, 1).map((x) => x.id),
      keep: { hourly: 24, daily: 7, weekly: 4, monthly: 6 },
    };
    f = { ...j, worlds: [...j.worlds], skipWorlds: [...j.skipWorlds], times: [...j.times], targets: [...j.targets],
      keep: { ...j.keep }, excludeText: j.exclude.join('\n'), when: j.intervalHours > 0 ? 'interval' : j.times.length ? 'times' : 'manual' };
    error = '';
    dialog?.showModal();
  }

  const close = () => dialog?.close();
  const allWorlds = $derived(f?.worlds.includes('*'));

  function toggle(list, value) {
    return list.includes(value) ? list.filter((x) => x !== value) : [...list, value];
  }

  function worldOn(w) {
    return allWorlds ? !f.skipWorlds.includes(w) : f.worlds.includes(w);
  }

  function setWorld(w) {
    if (allWorlds) f.skipWorlds = toggle(f.skipWorlds, w);
    else f.worlds = toggle(f.worlds, w);
  }

  function setAll(on) {
    f.worlds = on ? ['*'] : data.worlds.filter((w) => !f.skipWorlds.includes(w));
    if (!on) f.skipWorlds = [];
  }

  function addTime() {
    if (/^([01]\d|2[0-3]):[0-5]\d$/.test(newTime) && !f.times.includes(newTime)) f.times = [...f.times, newTime].sort();
  }

  async function save(event) {
    event?.preventDefault();
    busy = true;
    error = '';
    try {
      await api('POST', '/backups/jobs', {
        isNew, id: f.id.trim().toLowerCase(), name: f.name.trim(), enabled: f.enabled, worlds: f.worlds, skipWorlds: f.skipWorlds,
        plugins: f.plugins, pluginJars: f.pluginJars, serverFiles: f.serverFiles,
        exclude: f.excludeText.split('\n').map((x) => x.trim()).filter(Boolean),
        times: f.when === 'times' ? f.times : [], intervalHours: f.when === 'interval' ? Number(f.intervalHours) || 1 : 0,
        onlyIfPlayed: f.onlyIfPlayed, beforeRestart: f.beforeRestart, beforeUpdates: f.beforeUpdates, targets: f.targets,
        keep: { hourly: Number(f.keep.hourly) || 0, daily: Number(f.keep.daily) || 0, weekly: Number(f.keep.weekly) || 0, monthly: Number(f.keep.monthly) || 0 },
      });
      close();
      ondone?.(t('bk.jobs.saved'));
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  async function remove() {
    if (!confirm(t('bk.jobs.deleteConfirm', { job: f.name }))) return;
    busy = true;
    try {
      await api('POST', '/backups/jobs/delete', { id: f.id });
      close();
      ondone?.(t('bk.jobs.deleted'));
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }
</script>

<dialog bind:this={dialog} aria-labelledby="bk-job-title">
  {#if f}
    <form onsubmit={save}>
      <div class="head">
        <h3 id="bk-job-title">{isNew ? t('bk.jobs.new') : t('bk.jobs.editTitle', { job: f.name })}</h3>
        <button type="button" class="x" onclick={close} aria-label={t('common.close')}>✕</button>
      </div>
      {#if error}<div class="error">{error}</div>{/if}

      <div class="grid2">
        <label class="field"><span class="label">{t('bk.f.name')}</span>
          <input type="text" maxlength="60" bind:value={f.name} required
            oninput={() => { if (isNew && !idTouched) f.id = slug(f.name); }} /></label>
        <label class="field"><span class="label">{t('bk.f.id')}</span>
          <input type="text" maxlength="32" bind:value={f.id} oninput={() => (idTouched = true)} disabled={!isNew} pattern="[a-z0-9][a-z0-9_\-]*" required />
          <span class="hint">{t('bk.f.idHint')}</span></label>
      </div>
      <label class="switch"><input type="checkbox" bind:checked={f.enabled} /> <span>{t('bk.f.enabled')}</span></label>

      <fieldset>
        <legend>{t('bk.f.what')}</legend>
        <label class="switch"><input type="checkbox" checked={allWorlds} onchange={(e) => setAll(e.currentTarget.checked)} />
          <span>{t('bk.f.allWorlds')}</span></label>
        <div class="chips">
          {#each data.worlds as w (w)}
            <button type="button" class="chip" class:on={worldOn(w)} onclick={() => setWorld(w)}>{w}</button>
          {/each}
        </div>
        <span class="hint">{allWorlds ? t('bk.f.worldsHintAll') : t('bk.f.worldsHint')}</span>
        <label class="switch"><input type="checkbox" bind:checked={f.plugins} /> <span>{t('bk.f.plugins')}</span></label>
        {#if f.plugins}<label class="switch sub"><input type="checkbox" bind:checked={f.pluginJars} /> <span>{t('bk.f.pluginJars')}</span></label>{/if}
        <label class="switch"><input type="checkbox" bind:checked={f.serverFiles} /> <span>{t('bk.f.serverFiles')}</span></label>
        <details>
          <summary>{t('bk.f.exclude')}</summary>
          <textarea rows="6" bind:value={f.excludeText} spellcheck="false"></textarea>
          <span class="hint">{t('bk.f.excludeHint')}</span>
        </details>
      </fieldset>

      <fieldset>
        <legend>{t('bk.f.when')}</legend>
        <div class="seg">
          {#each ['times', 'interval', 'manual'] as w (w)}
            <button type="button" class:on={f.when === w} onclick={() => (f.when = w)}>{t('bk.f.when.' + w)}</button>
          {/each}
        </div>
        {#if f.when === 'times'}
          <div class="chips">
            {#each f.times as time (time)}
              <span class="chip on">{time}<button type="button" class="chip-x" aria-label={t('bk.delete')}
                onclick={() => (f.times = f.times.filter((x) => x !== time))}>✕</button></span>
            {/each}
          </div>
          <div class="add-time">
            <input type="time" bind:value={newTime} />
            <button type="button" class="secondary" onclick={addTime}>{t('bk.f.addTime')}</button>
          </div>
        {:else if f.when === 'interval'}
          <label class="field inline"><span>{t('bk.f.every')}</span>
            <input type="number" min="1" max="168" bind:value={f.intervalHours} /> <span>{t('bk.f.hours')}</span></label>
        {/if}
        <label class="switch"><input type="checkbox" bind:checked={f.onlyIfPlayed} /> <span>{t('bk.f.onlyIfPlayed')}</span></label>
        <label class="switch"><input type="checkbox" bind:checked={f.beforeUpdates} /> <span>{t('bk.f.beforeUpdates')}</span></label>
        <label class="switch"><input type="checkbox" bind:checked={f.beforeRestart} /> <span>{t('bk.f.beforeRestart')}</span></label>
      </fieldset>

      <fieldset>
        <legend>{t('bk.f.where')}</legend>
        <div class="chips">
          {#each data.targets as x (x.id)}
            <button type="button" class="chip" class:on={f.targets.includes(x.id)} onclick={() => (f.targets = toggle(f.targets, x.id))}>
              {x.name} <span class="muted">· {t('bk.type.' + x.type)}</span></button>
          {/each}
        </div>
      </fieldset>

      <fieldset>
        <legend>{t('bk.f.keep')}</legend>
        <div class="keep">
          {#each ['hourly', 'daily', 'weekly', 'monthly'] as k (k)}
            <label class="field"><span class="label">{t('bk.f.keep.' + k)}</span>
              <input type="number" min="0" max="1000" bind:value={f.keep[k]} /></label>
          {/each}
        </div>
        <span class="hint">{t('bk.f.keepHint')}</span>
      </fieldset>

      <div class="actions">
        {#if !isNew}<button type="button" class="danger-outline" disabled={busy} onclick={remove}>{t('bk.delete')}</button>{/if}
        <span class="grow"></span>
        <button type="button" class="ghost" onclick={close}>{t('common.cancel')}</button>
        <button type="submit" disabled={busy || !f.targets.length}>{t('common.save')}</button>
      </div>
    </form>
  {/if}
</dialog>

<style>
  dialog {
    width: min(600px, calc(100vw - 32px));
    max-height: calc(100dvh - 32px);
    border: 1px solid var(--border);
    border-radius: var(--radius);
    background: var(--surface);
    color: var(--text);
    padding: 18px 20px 20px;
  }
  dialog::backdrop {
    background: rgb(0 0 0 / 50%);
  }
  form {
    display: grid;
    gap: 14px;
  }
  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }
  h3 {
    margin: 0;
  }
  .x {
    background: transparent;
    color: var(--muted);
    border: 0;
    padding: 4px 8px;
  }
  .grid2 {
    display: grid;
    gap: 12px;
    grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  }
  .field {
    display: grid;
    gap: 6px;
    margin: 0;
    font-weight: 400;
    align-content: start;
  }
  .field.inline {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .field.inline input {
    width: 90px;
  }
  .label {
    font-weight: 600;
    font-size: 0.88rem;
  }
  .hint {
    font-size: 0.8rem;
    color: var(--muted);
  }
  fieldset {
    border: 1px solid var(--border);
    border-radius: 12px;
    padding: 12px 14px;
    margin: 0;
    display: grid;
    gap: 10px;
  }
  legend {
    font-weight: 700;
    font-size: 0.9rem;
    padding: 0 6px;
  }
  .switch {
    display: flex;
    align-items: center;
    gap: 9px;
    margin: 0;
    font-weight: 400;
    font-size: 0.92rem;
    cursor: pointer;
  }
  .switch.sub {
    margin-left: 26px;
  }
  .switch input {
    width: 17px;
    height: 17px;
    padding: 0;
    margin: 0;
    flex: none;
    accent-color: var(--accent);
  }
  .chips {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
  }
  .chip {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    justify-content: flex-start;
    padding: 5px 11px;
    font-size: 0.85rem;
    font-weight: 600;
    border-radius: 999px;
    background: var(--surface-2);
    color: var(--muted);
    border: 1px solid var(--border);
  }
  .chip.on {
    color: var(--accent);
    border-color: color-mix(in srgb, var(--accent) 55%, var(--border));
    background: color-mix(in srgb, var(--accent) 10%, transparent);
  }
  .chip-x {
    background: transparent;
    color: inherit;
    border: 0;
    padding: 0 0 0 2px;
    font-size: 0.75rem;
  }
  .add-time {
    display: flex;
    gap: 8px;
  }
  .add-time input {
    width: 130px;
    padding: 7px 10px;
  }
  .add-time button {
    padding: 7px 12px;
    font-size: 0.88rem;
  }
  .seg {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
  }
  .seg button {
    justify-content: flex-start;
    padding: 6px 12px;
    font-size: 0.86rem;
    background: var(--surface-2);
    color: var(--text);
    border: 1px solid var(--border);
  }
  .seg button.on {
    color: var(--accent);
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 12%, transparent);
  }
  .keep {
    display: grid;
    gap: 10px;
    grid-template-columns: repeat(auto-fit, minmax(110px, 1fr));
  }
  textarea {
    width: 100%;
    font: 0.85rem ui-monospace, SFMono-Regular, Consolas, monospace;
    color: var(--text);
    background: var(--surface-2);
    border: 1px solid var(--border);
    border-radius: 10px;
    padding: 9px 11px;
    margin-top: 8px;
    resize: vertical;
  }
  details summary {
    cursor: pointer;
    font-size: 0.9rem;
  }
  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
  }
  .grow {
    flex: 1;
  }
  .ghost {
    background: transparent;
    color: var(--text);
    border: 1px solid var(--border);
  }
  .danger-outline {
    background: transparent;
    color: var(--bad);
    border: 1px solid color-mix(in srgb, var(--bad) 40%, transparent);
  }
</style>
