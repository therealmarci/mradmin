<script>
  // A backup job in three pages: Selection (worlds, plugins, server files - each "everything" or "choose"), Target
  // (where it goes) and Planning (when, how, how long). Every topic sits in its own tile. New jobs go page by page;
  // when editing, every page can be opened directly and saved from anywhere. POST /api/backups/jobs (checked again by
  // the server).
  import { api } from '../../lib/api.js';
  import { t, errorText } from '../../lib/i18n.js';
  import { DEFAULT_KEEP, fullEveryDays } from '../../lib/retention.js';
  import KeepStep from './KeepStep.svelte';

  let { data, ondone, size = (n) => n + ' B' } = $props();

  const STEPS = ['select', 'target', 'plan'];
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

  const worldList = $derived(data?.worlds ?? []);
  const pluginList = $derived(data?.pluginFolders ?? []);
  const serverList = $derived(data?.serverFiles ?? data?.defaults?.serverFiles ?? []);

  /** One of the three content tiles as the page edits it: on, everything or a choice. */
  function area(on, list, skip = []) {
    const all = list.includes('*');
    return { on, mode: all || !list.length ? 'all' : 'pick', pick: all ? [] : [...list], skip: [...skip] };
  }

  export function open(job, at = 0) {
    isNew = !job;
    idTouched = false;
    const j = job ?? {
      id: '', name: '', enabled: true, worlds: ['*'], skipWorlds: worldList.includes('mrpvp_arenas') ? ['mrpvp_arenas'] : [],
      plugins: true, pluginFolders: ['*'], pluginJars: false, serverFiles: true, serverFileList: ['*'],
      exclude: data.defaults.exclude, times: ['04:00'], intervalHours: 0, onlyIfPlayed: true, beforeRestart: false,
      beforeUpdates: true, targets: data.targets.slice(0, 1).map((x) => x.id), keep: { ...DEFAULT_KEEP }, incremental: false,
    };
    f = {
      id: j.id, name: j.name, enabled: j.enabled, pluginJars: j.pluginJars,
      worlds: area(j.worlds.length > 0, j.worlds, j.skipWorlds),
      plugins: area(j.plugins, j.pluginFolders ?? ['*']),
      server: area(j.serverFiles, j.serverFileList ?? ['*']),
      excludeText: j.exclude.join('\n'), times: [...j.times], intervalHours: j.intervalHours || 6,
      when: j.intervalHours > 0 ? 'interval' : j.times.length ? 'times' : 'manual',
      onlyIfPlayed: j.onlyIfPlayed, beforeRestart: j.beforeRestart, beforeUpdates: j.beforeUpdates,
      targets: [...j.targets], keep: { ...DEFAULT_KEEP, ...j.keep }, incremental: !!j.incremental,
    };
    step = at;
    error = '';
    dialog?.showModal();
  }

  const close = () => dialog?.close();
  const toggle = (list, v) => (list.includes(v) ? list.filter((x) => x !== v) : [...list, v]);

  function addTime() {
    if (/^([01]\d|2[0-3]):[0-5]\d$/.test(newTime) && !f.times.includes(newTime)) f.times = [...f.times, newTime].sort();
  }

  const names = (ids) => ids.map((id) => data.targets.find((x) => x.id === id)?.name ?? id);
  const join = (list) => (list.length <= 1 ? list.join('') : list.slice(0, -1).join(', ') + ' ' + t('bk.wz.and') + ' ' + list.at(-1));
  const areaOk = (a) => !a.on || a.mode === 'all' || a.pick.length > 0;

  /** "Backs up all worlds, the plugins and the server files daily at 04:00 to Local and keeps …" */
  const summary = $derived.by(() => {
    if (!f) return '';
    const what = [];
    const w = f.worlds;
    if (w.on) {
      if (w.mode === 'pick') what.push(t('bk.wz.s.worlds', { list: join(w.pick) }));
      else what.push(w.skip.length ? t('bk.wz.s.allWorldsBut', { list: w.skip.join(', ') }) : t('bk.wz.s.allWorlds'));
    }
    if (f.plugins.on) {
      what.push(f.plugins.mode === 'pick' ? t('bk.wz.s.pluginsSome', { n: f.plugins.pick.length })
        : f.pluginJars ? t('bk.wz.s.pluginsJars') : t('bk.wz.s.plugins'));
    }
    if (f.server.on) what.push(f.server.mode === 'pick' ? t('bk.wz.s.serverSome', { n: f.server.pick.length }) : t('bk.wz.s.server'));
    const when = f.when === 'times' && f.times.length ? t('bk.wz.s.at', { times: join(f.times) })
      : f.when === 'interval' ? (Number(f.intervalHours) === 1 ? t('bk.wz.s.hourly') : t('bk.wz.s.every', { n: f.intervalHours })) : t('bk.wz.s.manual');
    const keep = [];
    if (f.keep.mode === 'all') keep.push(t('bk.wz.s.keep.all'));
    else if (f.keep.mode === 'last') keep.push(t('bk.wz.s.keep.last', { n: f.keep.last }));
    else for (const k of ['allDays', 'hourly', 'daily', 'weekly', 'monthly', 'yearly', 'newest']) if (Number(f.keep[k]) > 0) keep.push(t('bk.wz.s.keep.' + k, { n: f.keep[k] }));
    return t('bk.wz.s.sentence', {
      what: what.length ? join(what) : t('bk.wz.s.nothing'), when,
      where: f.targets.length ? join(names(f.targets)) : '…', keep: keep.length ? join(keep) : t('bk.wz.s.keepNewest'),
    }) + (f.incremental ? ' ' + t('bk.wz.s.incremental') : '');
  });

  const stepOk = (i) => i === 0
    ? f.name.trim() && f.id.trim() && (f.worlds.on || f.plugins.on || f.server.on) && areaOk(f.worlds) && areaOk(f.plugins) && areaOk(f.server)
    : i === 1 ? f.targets.length > 0 : f.when !== 'times' || f.times.length > 0;

  async function save() {
    busy = true;
    error = '';
    try {
      const w = f.worlds;
      await api('POST', '/backups/jobs', {
        isNew, id: f.id.trim().toLowerCase(), name: f.name.trim(), enabled: f.enabled,
        worlds: !w.on ? [] : w.mode === 'all' ? ['*'] : w.pick, skipWorlds: w.on && w.mode === 'all' ? w.skip : [],
        plugins: f.plugins.on, pluginFolders: f.plugins.mode === 'all' ? ['*'] : f.plugins.pick,
        pluginJars: f.plugins.on && f.pluginJars,
        serverFiles: f.server.on, serverFileList: f.server.mode === 'all' ? ['*'] : f.server.pick,
        exclude: f.excludeText.split('\n').map((x) => x.trim()).filter(Boolean),
        times: f.when === 'times' ? f.times : [], intervalHours: f.when === 'interval' ? Number(f.intervalHours) || 1 : 0,
        onlyIfPlayed: f.onlyIfPlayed, beforeRestart: f.beforeRestart, beforeUpdates: f.beforeUpdates, targets: f.targets,
        keep: Object.fromEntries(Object.entries(f.keep).map(([k, v]) => [k, k === 'mode' ? v : Number(v) || 0])),
        incremental: f.incremental,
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

  /** Where a target puts its backups, in one line. */
  function where(x) {
    const o = x.options || {};
    if (x.type === 'local') return o.path || '';
    if (x.type === 'sftp') return (o.user ? o.user + '@' : '') + (o.host || '') + (o.path ? ':' + o.path : '');
    if (x.type === 's3') return (o.bucket || '') + (o.prefix ? '/' + o.prefix : '');
    return o.account || t('bk.wz.notConnected');
  }

  const AREAS = [
    { key: 'worlds', ico: '🌍', list: () => worldList, info: 'bk.wz.allWorldsInfo', mono: false },
    { key: 'plugins', ico: '🧩', list: () => pluginList, info: 'bk.wz.allPluginsInfo', mono: false },
    { key: 'server', ico: '⚙️', list: () => serverList, info: 'bk.wz.allServerInfo', mono: true },
  ];
</script>

<dialog bind:this={dialog} aria-labelledby="bk-wz-title">
  {#if f}
    <div class="wz">
      <header class="top">
        <h3 id="bk-wz-title">{isNew ? t('bk.jobs.new') : t('bk.wz.edit')}</h3>
        <button type="button" class="x" onclick={close} aria-label={t('common.close')}>✕</button>
      </header>

      <section class="job-tile">
        <label class="jf grow2"><span class="jl">{t('bk.f.name')}</span>
          <input type="text" maxlength="60" bind:value={f.name} placeholder={t('bk.wz.namePlaceholder')}
            oninput={() => { if (isNew && !idTouched) f.id = slug(f.name); }} /></label>
        <label class="jf"><span class="jl">{t('bk.f.id')}</span>
          {#if isNew}
            <input class="mono" type="text" maxlength="32" bind:value={f.id} oninput={() => (idTouched = true)} />
          {:else}
            <input class="mono" type="text" value={f.id} readonly title={t('bk.wz.idFixed')} />
          {/if}
          <span class="jh">{isNew ? t('bk.wz.idHint') : t('bk.wz.idFixed')}</span></label>
        {#if !isNew}
          <div class="jf state"><span class="jl">{t('bk.wz.state')}</span>
            <label class="toggle big" title={f.enabled ? t('bk.f.enabled') : t('bk.jobs.off')}>
              <input type="checkbox" bind:checked={f.enabled} /><span></span></label>
            <span class="jh">{f.enabled ? t('bk.wz.active') : t('bk.jobs.off')}</span></div>
        {/if}
      </section>

      <ol class="steps">
        {#each STEPS as s, i (s)}
          <li>
            <button type="button" class:on={step === i} class:done={!isNew || i < step}
              disabled={isNew && i > step && !STEPS.slice(0, i).every((_, k) => stepOk(k))}
              onclick={() => (step = i)}>
              <span class="num">{i + 1}</span>
              <span class="st"><strong>{t('bk.wz.step.' + s)}</strong><small>{t('bk.wz.stepHint.' + s)}</small></span>
            </button>
          </li>
        {/each}
      </ol>

      {#if error}<div class="error">{error}</div>{/if}

      <div class="body">
        {#if step === 0}
          <section class="group">
          <div class="g-head"><strong>{t('bk.wz.g.what')}</strong><span>{t('bk.wz.g.whatSub')}</span></div>
          <div class="areas">
            {#each AREAS as a (a.key)}
              {@const x = f[a.key]}
              {@const list = a.list()}
              <section class="tile" class:off={!x.on}>
                <div class="t-head">
                  <span class="ico">{a.ico}</span>
                  <div class="t-title"><strong>{t('bk.wz.' + a.key)}</strong><small>{t('bk.wz.' + a.key + 'Hint')}</small></div>
                  <label class="toggle" title={x.on ? t('bk.wz.included') : t('bk.wz.off')}>
                    <input type="checkbox" bind:checked={x.on} /><span></span></label>
                </div>
                {#if x.on}
                  <div class="seg" role="radiogroup">
                    {#each ['all', 'pick'] as m (m)}
                      <button type="button" role="radio" aria-checked={x.mode === m} class:on={x.mode === m}
                        onclick={() => { x.mode = m; if (m === 'pick' && !x.pick.length) x.pick = list.filter((v) => !x.skip.includes(v)); }}>
                        {t('bk.wz.' + m)}</button>
                    {/each}
                  </div>
                  {#if x.mode === 'all'}
                    <p class="info">{t(a.info, { n: list.length })}</p>
                    {#if x.skip.length}
                      <div class="chips">
                        {#each x.skip as s (s)}
                          <span class="chip">{t('bk.wz.except')} {s}
                            <button type="button" class="chip-x" aria-label={t('bk.delete')} onclick={() => (x.skip = x.skip.filter((v) => v !== s))}>✕</button></span>
                        {/each}
                      </div>
                    {/if}
                  {:else}
                    <div class="pick-head">
                      <span class="muted tiny">{t('bk.wz.picked', { n: x.pick.length, total: list.length })}</span>
                      <button type="button" class="link" onclick={() => (x.pick = x.pick.length === list.length ? [] : [...list])}>
                        {x.pick.length === list.length ? t('bk.wz.none') : t('bk.wz.everyOne')}</button>
                    </div>
                    <div class="pick" class:mono={a.mono}>
                      {#each list as v (v)}
                        <label class="row"><input type="checkbox" checked={x.pick.includes(v)} onchange={() => (x.pick = toggle(x.pick, v))} />
                          <span>{v}</span></label>
                      {:else}
                        <p class="muted tiny pad">{t('bk.wz.nothingThere')}</p>
                      {/each}
                    </div>
                    {#if !x.pick.length}<p class="warn tiny">{t('bk.wz.pickNone')}</p>{/if}
                  {/if}
                  {#if a.key === 'plugins'}
                    <div class="t-foot">
                      <label class="switch small"><input type="checkbox" bind:checked={f.pluginJars} /> <span>{t('bk.f.pluginJars')}</span></label>
                      <details>
                        <summary>{t('bk.f.exclude')} <span class="muted">({f.excludeText.split('\n').filter((v) => v.trim()).length})</span></summary>
                        <textarea rows="5" bind:value={f.excludeText} spellcheck="false"></textarea>
                        <span class="hint">{t('bk.f.excludeHint')}</span>
                      </details>
                    </div>
                  {/if}
                {:else}
                  <p class="info muted">{t('bk.wz.off')}</p>
                {/if}
              </section>
            {/each}
          </div>
          </section>
        {:else if step === 1}
          <section class="group">
          <div class="g-head"><strong>{t('bk.wz.g.where')}</strong><span>{t('bk.wz.g.whereSub')}</span></div>
          {#if data.targets.length}
            <div class="targets">
              {#each data.targets as x (x.id)}
                {@const on = f.targets.includes(x.id)}
                <button type="button" class="tile target" class:chosen={on} aria-pressed={on} onclick={() => (f.targets = toggle(f.targets, x.id))}>
                  <div class="t-head">
                    <span class="type">{t('bk.type.' + x.type)}</span>
                    <span class="check" class:on>{on ? '✓' : ''}</span>
                  </div>
                  <strong class="tname">{x.name}</strong>
                  <span class="where">{where(x)}</span>
                  {#if x.maxGb > 0}
                    <div class="meter"><span style="width: {Math.min(100, (x.used / (x.maxGb * 1073741824)) * 100)}%"></span></div>
                    <span class="muted tiny">{size(x.used)} / {size(x.maxGb * 1073741824)}</span>
                  {:else}
                    <span class="muted tiny">{t('bk.wz.used', { size: size(x.used || 0) })}</span>
                  {/if}
                </button>
              {/each}
            </div>
            <p class="hint">{t('bk.wz.whereHint')}</p>
          {:else}
            <p class="muted">{t('bk.wz.noTargets')}</p>
          {/if}
          </section>
        {:else}
          <section class="group">
          <div class="g-head"><strong>{t('bk.wz.g.schedule')}</strong><span>{t('bk.wz.g.scheduleSub')}</span></div>
          <div class="plan">
            <section class="tile">
              <div class="t-head">
                <span class="ico">🕓</span>
                <div class="t-title"><strong>{t('bk.wz.when')}</strong><small>{t('bk.wz.whenSub')}</small></div>
              </div>
              <div class="seg" role="radiogroup">
                {#each ['times', 'interval', 'manual'] as w (w)}
                  <button type="button" role="radio" aria-checked={f.when === w} class:on={f.when === w} onclick={() => (f.when = w)}>
                    {t('bk.f.when.' + w)}</button>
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
                  <button type="button" class="secondary" onclick={addTime}>+ {t('bk.f.addTime')}</button>
                </div>
              {:else if f.when === 'interval'}
                <div class="inline">
                  <span>{t('bk.f.every')}</span>
                  <input type="number" min="1" max="168" bind:value={f.intervalHours} />
                  <span>{t('bk.f.hours')}</span>
                </div>
              {:else}
                <p class="info muted">{t('bk.wz.whenHint.manual')}</p>
              {/if}
              <div class="t-foot">
                <label class="switch small"><input type="checkbox" bind:checked={f.onlyIfPlayed} /> <span>{t('bk.f.onlyIfPlayed')}</span></label>
                <label class="switch small"><input type="checkbox" bind:checked={f.beforeUpdates} /> <span>{t('bk.f.beforeUpdates')}</span></label>
                <label class="switch small"><input type="checkbox" bind:checked={f.beforeRestart} /> <span>{t('bk.f.beforeRestart')}</span></label>
              </div>
            </section>

            <section class="tile">
              <div class="t-head">
                <span class="ico">💾</span>
                <div class="t-title"><strong>{t('bk.wz.how')}</strong><small>{t('bk.wz.howSub')}</small></div>
              </div>
              <div class="seg" role="radiogroup">
                <button type="button" role="radio" aria-checked={!f.incremental} class:on={!f.incremental} onclick={() => (f.incremental = false)}>
                  {t('bk.wz.full')}</button>
                <button type="button" role="radio" aria-checked={f.incremental} class:on={f.incremental} onclick={() => (f.incremental = true)}>
                  {t('bk.wz.incremental')}</button>
              </div>
              <p class="info">{f.incremental ? t('bk.wz.incrementalHint', { n: fullEveryDays(f.keep) }) : t('bk.wz.fullHint')}</p>
            </section>

          </div>
          </section>
          <section class="group">
            <div class="g-head"><strong>{t('bk.wz.g.keep')}</strong><span>{t('bk.wz.g.keepSub')}</span></div>
            <KeepStep bind:f backups={data.backups} {size} />
          </section>
        {/if}
      </div>

      <p class="summary"><span class="s-label">{t('bk.wz.summary')}</span> {summary}</p>

      <footer class="foot">
        {#if !isNew}<button type="button" class="danger-outline" disabled={busy} onclick={remove}>{t('bk.delete')}</button>{/if}
        <span class="grow"></span>
        {#if step > 0}<button type="button" class="ghost" onclick={() => step--}>← {t('bk.wz.back')}</button>{/if}
        {#if isNew && step < STEPS.length - 1}
          <button type="button" disabled={!stepOk(step)} onclick={() => step++}>{t('bk.wz.next')} →</button>
        {:else}
          <button type="button" disabled={busy || !STEPS.every((_, i) => stepOk(i))} onclick={save}>{isNew ? t('bk.wz.create') : t('common.save')}</button>
        {/if}
      </footer>
    </div>
  {/if}
</dialog>

<style>
  dialog {
    width: min(940px, calc(100vw - 32px));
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
    padding: 18px 20px 18px;
  }
  /* no scroll bars in the assistant (it still scrolls) */
  dialog,
  .body,
  .pick,
  textarea {
    scrollbar-width: none;
  }
  dialog::-webkit-scrollbar,
  .body::-webkit-scrollbar,
  .pick::-webkit-scrollbar,
  textarea::-webkit-scrollbar {
    display: none;
  }

  /* header and the tile with name, id and state */
  .top {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .top h3 {
    margin: 0;
    flex: 1;
    font-size: 1.15rem;
  }
  .x {
    background: transparent;
    color: var(--muted);
    border: 0;
    padding: 4px 8px;
  }
  .job-tile {
    display: grid;
    grid-template-columns: minmax(0, 2fr) minmax(0, 1fr) auto;
    gap: 14px;
    padding: 12px 14px;
    border: 1px solid var(--border);
    border-radius: 14px;
    background: var(--surface-2);
    align-items: start;
  }
  .jf {
    display: grid;
    gap: 4px;
    margin: 0;
    font-weight: 400;
    min-width: 0;
  }
  .jl {
    font-size: 0.7rem;
    font-weight: 700;
    letter-spacing: 0.05em;
    text-transform: uppercase;
    color: var(--muted);
  }
  .jf input[type='text'] {
    padding: 7px 10px;
    font-size: 0.95rem;
    background: var(--surface);
  }
  .jf.grow2 input {
    font-weight: 600;
  }
  .jf input[readonly] {
    color: var(--muted);
    cursor: default;
  }
  .mono {
    font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  }
  .jh {
    font-size: 0.72rem;
    color: var(--muted);
  }
  .state {
    justify-items: start;
  }

  /* group = a big tile that holds tiles */
  .group {
    display: grid;
    gap: 12px;
    padding: 12px;
    border: 1px solid var(--border);
    border-radius: 16px;
    background: color-mix(in srgb, var(--surface-2) 40%, var(--surface));
  }
  .group + .group {
    margin-top: 12px;
  }
  .g-head {
    display: grid;
    gap: 1px;
    padding: 0 2px;
  }
  .g-head strong {
    font-size: 0.95rem;
  }
  .g-head span {
    font-size: 0.78rem;
    color: var(--muted);
  }

  /* steps */
  .steps {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 8px;
  }
  .steps button {
    width: 100%;
    justify-content: flex-start;
    gap: 10px;
    padding: 9px 12px;
    background: var(--surface-2);
    color: var(--muted);
    border: 1px solid var(--border);
    border-radius: 12px;
    text-align: left;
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
    width: 24px;
    height: 24px;
    border-radius: 50%;
    font-size: 0.78rem;
    background: var(--surface);
    border: 1.5px solid currentColor;
    flex: none;
  }
  .st {
    display: grid;
    line-height: 1.2;
  }
  .st strong {
    font-size: 0.9rem;
  }
  .st small {
    font-size: 0.74rem;
    font-weight: 400;
    color: var(--muted);
  }

  .body {
    min-height: 330px;
    max-height: calc(100dvh - 330px);
    overflow-y: auto;
    padding: 2px;
    margin: -2px;
  }

  /* tiles */
  .tile {
    display: flex;
    flex-direction: column;
    gap: 10px;
    padding: 14px;
    border: 1px solid var(--border);
    border-radius: 14px;
    background: var(--surface-2);
    min-width: 0;
  }
  .tile.off {
    background: transparent;
    border-style: dashed;
  }
  .t-head {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .ico {
    display: inline-grid;
    place-items: center;
    width: 34px;
    height: 34px;
    border-radius: 10px;
    background: var(--surface);
    border: 1px solid var(--border);
    font-size: 1.05rem;
    flex: none;
  }
  .t-title {
    flex: 1;
    display: grid;
    line-height: 1.25;
    min-width: 0;
  }
  .t-title small {
    font-size: 0.76rem;
    color: var(--muted);
  }
  .t-foot {
    display: grid;
    gap: 8px;
    margin-top: auto;
    padding-top: 10px;
    border-top: 1px solid var(--border);
  }
  .info {
    margin: 0;
    font-size: 0.84rem;
  }

  /* page 1 */
  .areas {
    display: grid;
    gap: 12px;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    align-items: stretch;
  }
  .seg {
    display: grid;
    grid-auto-flow: column;
    grid-auto-columns: 1fr;
    gap: 3px;
    padding: 3px;
    border-radius: 10px;
    background: var(--surface);
    border: 1px solid var(--border);
  }
  .seg button {
    padding: 6px 8px;
    font-size: 0.84rem;
    background: transparent;
    color: var(--muted);
    border: 0;
    border-radius: 7px;
  }
  .seg button.on {
    background: color-mix(in srgb, var(--accent) 14%, var(--surface-2));
    color: var(--accent);
  }
  .pick-head {
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
  .link {
    background: transparent;
    border: 0;
    padding: 0;
    color: var(--accent);
    font-size: 0.8rem;
    font-weight: 600;
  }
  .pick {
    display: grid;
    max-height: 190px;
    overflow-y: auto;
    border: 1px solid var(--border);
    border-radius: 10px;
    background: var(--surface);
  }
  .pick .row {
    display: flex;
    align-items: center;
    gap: 9px;
    margin: 0;
    padding: 6px 10px;
    font-weight: 400;
    font-size: 0.86rem;
    cursor: pointer;
  }
  .pick .row + .row {
    border-top: 1px solid var(--border);
  }
  .pick.mono .row span {
    font: 0.8rem ui-monospace, SFMono-Regular, Consolas, monospace;
  }
  .pick input,
  .switch input {
    width: 16px;
    height: 16px;
    padding: 0;
    margin: 0;
    flex: none;
    accent-color: var(--accent);
  }
  .pad {
    padding: 8px 10px;
    margin: 0;
  }
  .warn {
    color: var(--warn);
    margin: 0;
  }

  /* on/off switch of a tile */
  .toggle {
    position: relative;
    margin: 0;
    flex: none;
    cursor: pointer;
  }
  .toggle input {
    position: absolute;
    opacity: 0;
    width: 1px;
    height: 1px;
  }
  .toggle span {
    display: block;
    width: 38px;
    height: 22px;
    border-radius: 999px;
    background: var(--border);
    transition: background 0.15s;
  }
  .toggle span::after {
    content: '';
    position: absolute;
    top: 3px;
    left: 3px;
    width: 16px;
    height: 16px;
    border-radius: 50%;
    background: #fff;
    transition: transform 0.15s;
  }
  .toggle input:checked + span {
    background: var(--accent);
  }
  .toggle input:checked + span::after {
    transform: translateX(16px);
  }
  .toggle.big span {
    width: 44px;
    height: 26px;
  }
  .toggle.big span::after {
    top: 4px;
    left: 4px;
    width: 18px;
    height: 18px;
  }
  .toggle.big input:checked + span::after {
    transform: translateX(18px);
  }
  .toggle input:focus-visible + span {
    outline: 2px solid var(--accent);
    outline-offset: 2px;
  }

  /* page 2 */
  .targets {
    display: grid;
    gap: 12px;
    grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  }
  .tile.target {
    align-items: stretch;
    justify-content: flex-start;
    text-align: left;
    gap: 6px;
    color: var(--text);
    font-weight: 400;
    border-width: 1.5px;
  }
  .tile.target.chosen {
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 9%, var(--surface-2));
  }
  .type {
    flex: 1;
    font-size: 0.7rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--muted);
  }
  .check {
    display: inline-grid;
    place-items: center;
    width: 22px;
    height: 22px;
    border-radius: 50%;
    border: 1.5px solid var(--border);
    font-size: 0.75rem;
    font-weight: 700;
  }
  .check.on {
    background: var(--accent);
    border-color: var(--accent);
    color: #fff;
  }
  .tname {
    font-size: 1rem;
  }
  .where {
    font: 0.78rem ui-monospace, SFMono-Regular, Consolas, monospace;
    color: var(--muted);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .meter {
    height: 5px;
    border-radius: 999px;
    background: var(--surface);
    overflow: hidden;
    margin-top: 4px;
  }
  .meter span {
    display: block;
    height: 100%;
    background: var(--accent);
  }

  /* page 3 */
  .plan {
    display: grid;
    gap: 12px;
    grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
    align-items: stretch;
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
    padding: 4px 10px;
    font-size: 0.82rem;
    font-weight: 600;
    border-radius: 999px;
    background: var(--surface);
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
    padding: 6px 10px;
  }
  .add-time button {
    padding: 6px 12px;
    font-size: 0.86rem;
  }
  .inline {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .inline input {
    width: 90px;
  }
  .switch {
    display: flex;
    align-items: center;
    gap: 9px;
    margin: 0;
    font-weight: 400;
    font-size: 0.9rem;
    cursor: pointer;
  }
  .switch.small {
    font-size: 0.84rem;
  }
  textarea {
    width: 100%;
    font: 0.8rem ui-monospace, SFMono-Regular, Consolas, monospace;
    color: var(--text);
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 10px;
    padding: 8px 10px;
    margin-top: 8px;
    resize: vertical;
  }
  details summary {
    cursor: pointer;
    font-size: 0.84rem;
  }
  .hint {
    font-size: 0.8rem;
    color: var(--muted);
    margin: 12px 0 0;
  }
  .tiny {
    font-size: 0.76rem;
  }

  .summary {
    margin: 0;
    padding: 10px 14px;
    border-radius: 12px;
    background: color-mix(in srgb, var(--accent) 7%, var(--surface-2));
    font-size: 0.86rem;
    line-height: 1.45;
  }
  .s-label {
    font-weight: 700;
    color: var(--accent);
    margin-right: 4px;
  }
  .foot {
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

  @media (max-width: 820px) {
    .job-tile {
      grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
    }
    .job-tile .grow2 {
      grid-column: 1 / -1;
    }
    .areas,
    .plan {
      grid-template-columns: minmax(0, 1fr);
    }
  }
  @media (max-width: 560px) {
    .st small {
      display: none;
    }
    .steps button {
      padding: 8px;
      gap: 6px;
    }
    .body {
      max-height: none;
    }
  }
</style>
