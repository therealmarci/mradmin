<script>
  // A backup job in four steps - What, When, Where to, How long - with a sentence on top that says what the job
  // does. New jobs go step by step; when editing, every step can be opened directly and saved from anywhere.
  // POST /api/backups/jobs (checked again by the server).
  import { api } from '../../lib/api.js';
  import { t, errorText } from '../../lib/i18n.js';

  let { data, ondone } = $props();

  const STEPS = ['what', 'when', 'where', 'keep'];
  let dialog = $state();
  let isNew = $state(false);
  let step = $state(0);
  let f = $state(null);
  let newTime = $state('04:00');
  let idTouched = $state(false);
  let busy = $state(false);
  let error = $state('');

  const slug = (name) => name.toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss')
    .replace(/[^a-z0-9_-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 32);

  export function open(job, at = 0) {
    isNew = !job;
    idTouched = false;
    const j = job ?? {
      id: '', name: '', enabled: true, worlds: ['*'], skipWorlds: data.worlds.includes('mrpvp_arenas') ? ['mrpvp_arenas'] : [],
      plugins: true, pluginJars: false, serverFiles: true, exclude: data.defaults.exclude, times: ['04:00'], intervalHours: 0,
      onlyIfPlayed: true, beforeRestart: false, beforeUpdates: true, targets: data.targets.slice(0, 1).map((x) => x.id),
      keep: { hourly: 0, daily: 7, weekly: 4, monthly: 6 }, incremental: false, fullEveryDays: 7,
    };
    f = { ...j, worlds: [...j.worlds], skipWorlds: [...j.skipWorlds], times: [...j.times], targets: [...j.targets],
      keep: { ...j.keep }, incremental: !!j.incremental, fullEveryDays: j.fullEveryDays || 7, excludeText: j.exclude.join('\n'), intervalHours: j.intervalHours || 6,
      when: j.intervalHours > 0 ? 'interval' : j.times.length ? 'times' : 'manual' };
    step = at;
    error = '';
    dialog?.showModal();
  }

  const close = () => dialog?.close();
  const allWorlds = $derived(f?.worlds.includes('*'));
  const toggle = (list, v) => (list.includes(v) ? list.filter((x) => x !== v) : [...list, v]);
  const worldOn = (w) => (allWorlds ? !f.skipWorlds.includes(w) : f.worlds.includes(w));

  function setWorld(w) {
    if (allWorlds) f.skipWorlds = toggle(f.skipWorlds, w);
    else f.worlds = toggle(f.worlds, w);
  }

  function setAll(on) {
    if (on) {
      f.worlds = ['*'];
    } else {
      f.worlds = data.worlds.filter((w) => !f.skipWorlds.includes(w));
      f.skipWorlds = [];
    }
  }

  function addTime() {
    if (/^([01]\d|2[0-3]):[0-5]\d$/.test(newTime) && !f.times.includes(newTime)) f.times = [...f.times, newTime].sort();
  }

  const names = (ids) => ids.map((id) => data.targets.find((x) => x.id === id)?.name ?? id);
  const join = (list) => (list.length <= 1 ? list.join('') : list.slice(0, -1).join(', ') + ' ' + t('bk.wz.and') + ' ' + list.at(-1));

  /** "Backs up all worlds and plugins daily at 04:00 to Local, keeps 7 days, 4 weeks, 6 months." */
  const summary = $derived.by(() => {
    if (!f) return '';
    const what = [];
    if (allWorlds) what.push(f.skipWorlds.length ? t('bk.wz.s.allWorldsBut', { list: f.skipWorlds.join(', ') }) : t('bk.wz.s.allWorlds'));
    else if (f.worlds.length) what.push(t('bk.wz.s.worlds', { list: join(f.worlds) }));
    if (f.plugins) what.push(f.pluginJars ? t('bk.wz.s.pluginsJars') : t('bk.wz.s.plugins'));
    if (f.serverFiles) what.push(t('bk.wz.s.server'));
    const when = f.when === 'times' && f.times.length ? t('bk.wz.s.at', { times: join(f.times) })
      : f.when === 'interval' ? t('bk.wz.s.every', { n: f.intervalHours }) : t('bk.wz.s.manual');
    const keep = [];
    for (const k of ['hourly', 'daily', 'weekly', 'monthly']) if (Number(f.keep[k]) > 0) keep.push(t('bk.wz.s.keep.' + k, { n: f.keep[k] }));
    const inc = f.incremental ? ' ' + t('bk.wz.s.incremental', { n: f.fullEveryDays }) : '';
    return t('bk.wz.s.sentence', {
      what: what.length ? join(what) : t('bk.wz.s.nothing'), when,
      where: f.targets.length ? join(names(f.targets)) : '…', keep: keep.length ? join(keep) : t('bk.wz.s.keepNewest'),
    }) + inc;
  });

  const stepOk = (i) => i === 0 ? (f.worlds.length > 0 || f.plugins || f.serverFiles) && f.name.trim() && f.id.trim()
    : i === 1 ? f.when !== 'times' || f.times.length > 0 : i === 2 ? f.targets.length > 0 : true;

  async function save() {
    busy = true;
    error = '';
    try {
      await api('POST', '/backups/jobs', {
        isNew, id: f.id.trim().toLowerCase(), name: f.name.trim(), enabled: f.enabled, worlds: f.worlds, skipWorlds: f.skipWorlds,
        plugins: f.plugins, pluginJars: f.plugins && f.pluginJars, serverFiles: f.serverFiles,
        exclude: f.excludeText.split('\n').map((x) => x.trim()).filter(Boolean),
        times: f.when === 'times' ? f.times : [], intervalHours: f.when === 'interval' ? Number(f.intervalHours) || 1 : 0,
        onlyIfPlayed: f.onlyIfPlayed, beforeRestart: f.beforeRestart, beforeUpdates: f.beforeUpdates, targets: f.targets,
        keep: { hourly: Number(f.keep.hourly) || 0, daily: Number(f.keep.daily) || 0, weekly: Number(f.keep.weekly) || 0, monthly: Number(f.keep.monthly) || 0 },
        incremental: f.incremental, fullEveryDays: Number(f.fullEveryDays) || 7,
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

<dialog bind:this={dialog} aria-labelledby="bk-wz-title">
  {#if f}
    <div class="wz">
      <div class="top">
        <h3 id="bk-wz-title">{isNew ? t('bk.jobs.new') : f.name}</h3>
        {#if !isNew}<label class="switch"><input type="checkbox" bind:checked={f.enabled} /> <span>{t('bk.f.enabled')}</span></label>{/if}
        <button type="button" class="x" onclick={close} aria-label={t('common.close')}>✕</button>
      </div>

      <ol class="steps">
        {#each STEPS as s, i (s)}
          <li>
            <button type="button" class:on={step === i} class:done={i < step || !isNew}
              disabled={isNew && i > step && !STEPS.slice(0, i).every((_, k) => stepOk(k))}
              onclick={() => (step = i)}><span class="num">{i + 1}</span>{t('bk.wz.step.' + s)}</button>
          </li>
        {/each}
      </ol>

      <p class="summary">{summary}</p>
      {#if error}<div class="error">{error}</div>{/if}

      <div class="body">
        {#if step === 0}
          <div class="grid2">
            <label class="field"><span class="label">{t('bk.f.name')}</span>
              <input type="text" maxlength="60" bind:value={f.name} placeholder={t('bk.wz.namePlaceholder')}
                oninput={() => { if (isNew && !idTouched) f.id = slug(f.name); }} /></label>
            {#if isNew}
              <label class="field"><span class="label">{t('bk.f.id')}</span>
                <input type="text" maxlength="32" bind:value={f.id} oninput={() => (idTouched = true)} /></label>
            {/if}
          </div>
          <div class="choice-cards">
            <button type="button" class="card-choice" class:on={allWorlds || f.worlds.length > 0}
              onclick={() => {
                if (allWorlds || f.worlds.length > 0) { f.worlds = []; f.skipWorlds = []; } else f.worlds = ['*'];
              }}>
              <span class="ico">🌍</span><strong>{t('bk.wz.worlds')}</strong><span class="muted tiny">{t('bk.wz.worldsHint')}</span></button>
            <button type="button" class="card-choice" class:on={f.plugins} onclick={() => (f.plugins = !f.plugins)}>
              <span class="ico">🧩</span><strong>{t('bk.wz.plugins')}</strong><span class="muted tiny">{t('bk.wz.pluginsHint')}</span></button>
            <button type="button" class="card-choice" class:on={f.serverFiles} onclick={() => (f.serverFiles = !f.serverFiles)}>
              <span class="ico">⚙️</span><strong>{t('bk.wz.server')}</strong><span class="muted tiny">{t('bk.wz.serverHint')}</span></button>
          </div>
          {#if allWorlds || f.worlds.length > 0}
            <div class="sub">
              <span class="label">{t('bk.wz.whichWorlds')}</span>
              <div class="chips">
                {#each data.worlds as w (w)}
                  <button type="button" class="chip" class:on={worldOn(w)} onclick={() => setWorld(w)}>{worldOn(w) ? '✓ ' : ''}{w}</button>
                {/each}
              </div>
              <label class="switch"><input type="checkbox" checked={allWorlds} onchange={(e) => setAll(e.currentTarget.checked)} />
                <span>{t('bk.wz.newWorlds')}</span></label>
            </div>
          {/if}
          {#if f.plugins}
            <label class="switch"><input type="checkbox" bind:checked={f.pluginJars} /> <span>{t('bk.f.pluginJars')}</span></label>
          {/if}
          <details>
            <summary>{t('bk.f.exclude')} <span class="muted">({f.excludeText.split('\n').filter((x) => x.trim()).length})</span></summary>
            <textarea rows="6" bind:value={f.excludeText} spellcheck="false"></textarea>
            <span class="hint">{t('bk.f.excludeHint')}</span>
          </details>
        {:else if step === 1}
          <div class="choice-cards">
            {#each ['times', 'interval', 'manual'] as w (w)}
              <button type="button" class="card-choice" class:on={f.when === w} onclick={() => (f.when = w)}>
                <span class="ico">{w === 'times' ? '🕓' : w === 'interval' ? '🔁' : '✋'}</span>
                <strong>{t('bk.f.when.' + w)}</strong><span class="muted tiny">{t('bk.wz.whenHint.' + w)}</span></button>
            {/each}
          </div>
          {#if f.when === 'times'}
            <div class="sub">
              <div class="chips">
                {#each f.times as time (time)}
                  <span class="chip on">{time}<button type="button" class="chip-x" aria-label={t('bk.delete')}
                    onclick={() => (f.times = f.times.filter((x) => x !== time))}>✕</button></span>
                {/each}
              </div>
              <div class="add-time">
                <input type="time" bind:value={newTime} />
                <button type="button" class="secondary" onclick={addTime}>+ {t('bk.f.addTime')}</button>
              </div>
            </div>
          {:else if f.when === 'interval'}
            <div class="sub inline">
              <span>{t('bk.f.every')}</span>
              <input type="number" min="1" max="168" bind:value={f.intervalHours} />
              <span>{t('bk.f.hours')}</span>
            </div>
          {/if}
          <div class="options">
            <label class="switch"><input type="checkbox" bind:checked={f.onlyIfPlayed} /> <span>{t('bk.f.onlyIfPlayed')}</span></label>
            <label class="switch"><input type="checkbox" bind:checked={f.beforeUpdates} /> <span>{t('bk.f.beforeUpdates')}</span></label>
            <label class="switch"><input type="checkbox" bind:checked={f.beforeRestart} /> <span>{t('bk.f.beforeRestart')}</span></label>
          </div>
        {:else if step === 2}
          {#if data.targets.length}
            <div class="choice-cards">
              {#each data.targets as x (x.id)}
                <button type="button" class="card-choice" class:on={f.targets.includes(x.id)} onclick={() => (f.targets = toggle(f.targets, x.id))}>
                  <span class="type">{t('bk.type.' + x.type)}</span><strong>{x.name}</strong>
                  <span class="muted tiny">{f.targets.includes(x.id) ? '✓ ' + t('bk.wz.chosen') : t('bk.wz.notChosen')}</span></button>
              {/each}
            </div>
            <p class="hint">{t('bk.wz.whereHint')}</p>
          {:else}
            <p class="muted">{t('bk.wz.noTargets')}</p>
          {/if}
        {:else}
          <p class="hint">{t('bk.f.keepHint')}</p>
          <div class="keep">
            {#each ['hourly', 'daily', 'weekly', 'monthly'] as k (k)}
              <label class="keep-cell"><span class="label">{t('bk.f.keep.' + k)}</span>
                <input type="number" min="0" max="1000" bind:value={f.keep[k]} />
                <span class="muted tiny">{t('bk.wz.keepUnit.' + k)}</span></label>
            {/each}
          </div>
          <div class="sub">
            <label class="switch"><input type="checkbox" bind:checked={f.incremental} /> <span><strong>{t('bk.wz.incremental')}</strong></span></label>
            <span class="hint">{t('bk.wz.incrementalHint')}</span>
            {#if f.incremental}
              <div class="inline">
                <span>{t('bk.wz.fullEvery')}</span>
                <input type="number" min="1" max="90" bind:value={f.fullEveryDays} />
                <span>{t('bk.wz.days')}</span>
              </div>
            {/if}
          </div>
          <div class="presets">
            <span class="muted small">{t('bk.wz.presets')}</span>
            <button type="button" class="secondary mini" onclick={() => (f.keep = { hourly: 24, daily: 7, weekly: 4, monthly: 6 })}>{t('bk.wz.preset.hourly')}</button>
            <button type="button" class="secondary mini" onclick={() => (f.keep = { hourly: 0, daily: 7, weekly: 4, monthly: 6 })}>{t('bk.wz.preset.daily')}</button>
            <button type="button" class="secondary mini" onclick={() => (f.keep = { hourly: 0, daily: 0, weekly: 8, monthly: 12 })}>{t('bk.wz.preset.archive')}</button>
          </div>
        {/if}
      </div>

      <div class="foot">
        {#if !isNew}<button type="button" class="danger-outline" disabled={busy} onclick={remove}>{t('bk.delete')}</button>{/if}
        <span class="grow"></span>
        {#if step > 0}<button type="button" class="ghost" onclick={() => step--}>← {t('bk.wz.back')}</button>{/if}
        {#if isNew && step < STEPS.length - 1}
          <button type="button" disabled={!stepOk(step)} onclick={() => step++}>{t('bk.wz.next')} →</button>
        {:else}
          <button type="button" disabled={busy || !STEPS.every((_, i) => stepOk(i))} onclick={save}>{isNew ? t('bk.wz.create') : t('common.save')}</button>
        {/if}
      </div>
    </div>
  {/if}
</dialog>

<style>
  dialog {
    width: min(680px, calc(100vw - 32px));
    max-height: calc(100dvh - 32px);
    border: 1px solid var(--border);
    border-radius: var(--radius);
    background: var(--surface);
    color: var(--text);
    padding: 0;
  }
  dialog::backdrop {
    background: rgb(0 0 0 / 50%);
  }
  .wz {
    display: grid;
    gap: 14px;
    padding: 18px 20px 20px;
  }
  .top {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .top h3 {
    margin: 0;
    flex: 1;
  }
  .x {
    background: transparent;
    color: var(--muted);
    border: 0;
    padding: 4px 8px;
  }
  .steps {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 6px;
  }
  .steps button {
    width: 100%;
    justify-content: flex-start;
    gap: 8px;
    padding: 8px 10px;
    font-size: 0.86rem;
    background: var(--surface-2);
    color: var(--muted);
    border: 1px solid var(--border);
  }
  .steps button.done {
    color: var(--text);
  }
  .steps button.on {
    color: var(--accent);
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 10%, transparent);
  }
  .num {
    display: inline-grid;
    place-items: center;
    width: 20px;
    height: 20px;
    border-radius: 50%;
    font-size: 0.75rem;
    background: var(--surface);
    border: 1px solid currentColor;
    flex: none;
  }
  .summary {
    margin: 0;
    padding: 12px 14px;
    border-radius: 12px;
    background: color-mix(in srgb, var(--accent) 8%, var(--surface-2));
    font-size: 0.92rem;
    line-height: 1.45;
  }
  .body {
    display: grid;
    gap: 14px;
    min-height: 260px;
    align-content: start;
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
  .label {
    font-weight: 600;
    font-size: 0.86rem;
  }
  .choice-cards {
    display: grid;
    gap: 10px;
    grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  }
  .card-choice {
    display: grid;
    justify-items: start;
    justify-content: stretch;
    text-align: left;
    gap: 3px;
    padding: 12px 14px;
    background: var(--surface-2);
    color: var(--text);
    border: 1.5px solid var(--border);
    border-radius: 12px;
    font-weight: 400;
  }
  .card-choice.on {
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 9%, var(--surface));
  }
  .ico {
    font-size: 1.2rem;
  }
  .type {
    font-size: 0.7rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--muted);
  }
  .sub {
    display: grid;
    gap: 8px;
    padding: 12px 14px;
    border: 1px solid var(--border);
    border-radius: 12px;
  }
  .inline {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .inline input {
    width: 80px;
  }
  .sub.inline {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .sub.inline input {
    width: 90px;
  }
  .options {
    display: grid;
    gap: 8px;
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
  .keep {
    display: grid;
    gap: 10px;
    grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  }
  .keep-cell {
    display: grid;
    gap: 4px;
    margin: 0;
    padding: 10px 12px;
    border: 1px solid var(--border);
    border-radius: 12px;
    font-weight: 400;
  }
  .keep-cell input {
    font-size: 1.2rem;
    font-weight: 700;
    padding: 6px 8px;
  }
  .presets {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    align-items: center;
  }
  .mini {
    padding: 5px 10px;
    font-size: 0.82rem;
    border-radius: 8px;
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
  .hint {
    font-size: 0.8rem;
    color: var(--muted);
    margin: 0;
  }
  .tiny {
    font-size: 0.76rem;
  }
  .small {
    font-size: 0.84rem;
  }
  .foot {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    border-top: 1px solid var(--border);
    padding-top: 14px;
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
  @media (max-width: 560px) {
    .steps {
      grid-template-columns: repeat(4, auto);
      overflow-x: auto;
    }
    .steps button {
      white-space: nowrap;
    }
  }
</style>
