<script>
  // A backup target in three pages, built like the job assistant: Kind (folder, SFTP, S3, Google Drive, OneDrive,
  // Dropbox), Access (path, server, keys; for the cloud a guide and the app data) and Space (size limit). On top the
  // tile with name and id, at the bottom a sentence that sums up the target. After creating a cloud target the window
  // goes straight on to the sign-in: Google Drive and OneDrive show a code to enter on the provider's page, Dropbox a
  // link and a field for its code. Secrets are only sent when typed new (empty = keep the stored one).
  import { api } from '../../lib/api.js';
  import { t, errorText } from '../../lib/i18n.js';

  let { data, ondone } = $props();

  const FIELDS = {
    local: ['path'],
    sftp: ['host', 'port', 'user', 'password', 'private-key', 'passphrase', 'path'],
    s3: ['endpoint', 'region', 'bucket', 'prefix', 'access-key', 'secret-key', 'path-style'],
    gdrive: ['client-id', 'client-secret'],
    onedrive: ['client-id', 'tenant'],
    dropbox: ['client-id'],
  };
  const KINDS = [
    { key: 'here', types: ['local'] },
    { key: 'server', types: ['sftp', 's3'] },
    { key: 'cloud', types: ['gdrive', 'onedrive', 'dropbox'] },
  ];
  const ICONS = { local: '📁', sftp: '🖥️', s3: '🪣', gdrive: '☁️', onedrive: '☁️', dropbox: '☁️' };
  const SECRETS = ['password', 'private-key', 'passphrase', 'secret-key', 'client-secret'];
  const CLOUD = ['gdrive', 'onedrive', 'dropbox'];
  const STEPS = ['type', 'access', 'limit'];

  let dialog = $state();
  let mode = $state('edit');
  let step = $state(0);
  let isNew = $state(false);
  let f = $state(null);
  let stored = $state({});
  let busy = $state(false);
  let idTouched = $state(false);
  // the name follows the kind until it is typed by hand
  let nameAuto = $state(false);
  let error = $state('');
  let signIn = $state(null);
  let pasted = $state('');
  let poller;

  const slug = (name) => name.toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss')
    .replace(/[^a-z0-9_-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 32);

  export function open(target, at = 0) {
    isNew = !target;
    idTouched = false;
    nameAuto = isNew;
    stored = target?.options ?? {};
    f = target
      ? { id: target.id, name: target.name, type: target.type, maxGb: target.maxGb ? +target.maxGb.toFixed(2) : 0,
          limited: target.maxGb > 0,
          options: Object.fromEntries(Object.entries(target.options).map(([k, v]) => [k, typeof v === 'boolean' ? '' : v])) }
      : { id: 'local', name: t('bk.type.local'), type: 'local', maxGb: 100, limited: false, options: { path: 'backups', port: '22', tenant: 'common' } };
    mode = 'edit';
    step = at;
    error = '';
    dialog?.showModal();
  }

  export async function connect(target) {
    f = { id: target.id, name: target.name, type: target.type, maxGb: 0, limited: false, options: {} };
    mode = 'connect';
    error = '';
    signIn = null;
    pasted = '';
    if (!dialog?.open) dialog?.showModal();
    busy = true;
    try {
      signIn = await api('POST', '/backups/targets/connect', { id: target.id });
      if (signIn.state === 'pending') poll(target.id);
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  function poll(id) {
    clearInterval(poller);
    poller = setInterval(async () => {
      try {
        signIn = await api('GET', '/backups/targets/connect?id=' + encodeURIComponent(id));
        if (signIn.state !== 'pending') {
          clearInterval(poller);
          if (signIn.state === 'done') finish(t('bk.connect.done'));
        }
      } catch (e) {
        clearInterval(poller);
        error = errorText(e);
      }
    }, 3000);
  }

  function finish(text) {
    close();
    ondone?.(text);
  }

  async function sendCode(event) {
    event?.preventDefault();
    busy = true;
    error = '';
    try {
      signIn = await api('POST', '/backups/targets/connect/code', { id: f.id, code: pasted.trim() });
      if (signIn.state === 'done') finish(t('bk.connect.done'));
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  function close() {
    clearInterval(poller);
    dialog?.close();
  }

  function pickType(type) {
    if (!isNew) return;
    f.type = type;
    if (nameAuto) f.name = t('bk.type.' + type);
    if (!idTouched) f.id = slug(f.name);
  }

  async function save() {
    busy = true;
    error = '';
    try {
      const options = {};
      for (const k of FIELDS[f.type]) options[k] = k === 'path-style' ? String(!!f.options[k] && f.options[k] !== 'false') : (f.options[k] ?? '');
      const id = f.id.trim().toLowerCase();
      await api('POST', '/backups/targets', { isNew, id, name: f.name.trim(), type: f.type, options, maxGb: f.limited ? Number(f.maxGb) || 0 : 0 });
      if (isNew && CLOUD.includes(f.type)) {
        // straight on to the sign-in
        ondone?.(t('bk.targets.saved'), true);
        await connect({ id, name: f.name.trim(), type: f.type });
      } else {
        finish(t('bk.targets.saved'));
      }
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  async function post(path, okText, confirmText) {
    if (confirmText && !confirm(confirmText)) return;
    busy = true;
    try {
      await api('POST', path, { id: f.id });
      finish(okText);
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  const usedBy = $derived(f ? data.jobs.filter((j) => j.targets.includes(f.id)).map((j) => j.name) : []);
  const required = { local: ['path'], sftp: ['host', 'user'], s3: ['endpoint', 'bucket'], gdrive: ['client-id'], onedrive: ['client-id'], dropbox: ['client-id'] };
  const filled = (k) => String(f.options[k] ?? '').trim() !== '' || !!stored[k];
  const stepOk = (i) => i === 0 ? f.name.trim() && f.id.trim()
    : i === 1 ? (required[f.type] ?? []).every(filled) && (f.type !== 'sftp' || filled('password') || filled('private-key') || !isNew)
    : !f.limited || Number(f.maxGb) > 0;

  /** "Stores backups via SFTP on u123@host, at most 200 GB." */
  const summary = $derived.by(() => {
    if (!f) return '';
    const o = f.options;
    const where = f.type === 'local' ? t('bk.tw.s.local', { path: o.path || 'backups' })
      : f.type === 'sftp' ? t('bk.tw.s.sftp', { host: (o.user ? o.user + '@' : '') + (o.host || '…') })
      : f.type === 's3' ? t('bk.tw.s.s3', { bucket: o.bucket || '…' })
      : t('bk.tw.s.cloud', { type: t('bk.type.' + f.type) });
    const limit = f.limited && Number(f.maxGb) > 0 ? t('bk.tw.s.limit', { gb: f.maxGb }) : t('bk.tw.s.noLimit');
    return t('bk.tw.s.sentence', { where, limit });
  });
</script>

<dialog bind:this={dialog} onclose={() => clearInterval(poller)} aria-labelledby="bk-tw-title">
  {#if f}
    <div class="wz">
      <header class="top">
        <h3 id="bk-tw-title">{mode === 'connect' ? t('bk.connect.title', { target: f.name }) : isNew ? t('bk.targets.new') : t('bk.tw.edit')}</h3>
        <button type="button" class="x" onclick={close} aria-label={t('common.close')}>✕</button>
      </header>

      {#if mode === 'connect'}
        {#if error}<div class="error">{error}</div>{/if}
        <section class="group">
          <div class="g-head"><strong>{t('bk.tw.g.connect')}</strong><span>{t('bk.tw.g.connectSub', { type: t('bk.type.' + f.type) })}</span></div>
          <div class="tile connect">
            {#if !signIn}
              <p class="muted">{t('common.loading')}</p>
            {:else if signIn.state === 'pending'}
              <p>{t('bk.connect.enterCode')}</p>
              <div class="code mono">{signIn.code}</div>
              <a class="button" href={signIn.url} target="_blank" rel="noopener">{t('bk.connect.openPage')} ↗</a>
              <p class="hint">{t('bk.connect.waiting')}</p>
            {:else if signIn.state === 'paste'}
              <p>{t('bk.connect.dropbox')}</p>
              <a class="button" href={signIn.url} target="_blank" rel="noopener">{t('bk.connect.openDropbox')} ↗</a>
              <form class="paste" onsubmit={sendCode}>
                <input type="text" bind:value={pasted} placeholder={t('bk.connect.codePlaceholder')} autocomplete="off" />
                <button type="submit" disabled={busy || !pasted.trim()}>{t('bk.connect.send')}</button>
              </form>
            {:else if signIn.state === 'failed'}
              <div class="error">{t('bk.connect.failed', { error: signIn.error })}</div>
            {:else if signIn.state === 'expired'}
              <div class="error">{t('bk.connect.expired')}</div>
            {/if}
          </div>
        </section>
        <footer class="foot"><span class="grow"></span><button type="button" class="ghost" onclick={close}>{t('common.close')}</button></footer>
      {:else}
        <section class="name-tile">
          <label class="jf grow2"><span class="jl">{t('bk.f.name')}</span>
            <input type="text" maxlength="60" bind:value={f.name} placeholder={t('bk.tw.namePlaceholder')}
              oninput={() => { nameAuto = false; if (isNew && !idTouched) f.id = slug(f.name); }} /></label>
          <label class="jf"><span class="jl">{t('bk.f.id')}</span>
            {#if isNew}
              <input class="mono" type="text" maxlength="32" bind:value={f.id} oninput={() => (idTouched = true)} />
            {:else}
              <input class="mono" type="text" value={f.id} readonly title={t('bk.wz.idFixed')} />
            {/if}
            <span class="jh">{isNew ? t('bk.tw.idHint') : t('bk.wz.idFixed')}</span></label>
        </section>

        <ol class="steps">
          {#each STEPS as s, i (s)}
            <li>
              <button type="button" class:on={step === i} class:done={!isNew || i < step}
                disabled={isNew && i > step && !STEPS.slice(0, i).every((_, k) => stepOk(k))}
                onclick={() => (step = i)}>
                <span class="num">{i + 1}</span>
                <span class="st"><strong>{t('bk.tw.step.' + s)}</strong><small>{t('bk.tw.stepHint.' + s)}</small></span>
              </button>
            </li>
          {/each}
        </ol>

        {#if error}<div class="error">{error}</div>{/if}

        <div class="body">
          {#if step === 0}
            <section class="group">
              <div class="g-head"><strong>{t('bk.tw.g.type')}</strong><span>{isNew ? t('bk.tw.g.typeSub') : t('bk.tw.typeFixed')}</span></div>
              <div class="kinds">
                {#each KINDS as k (k.key)}
                  <section class="tile kind">
                    <div class="k-head">{t('bk.tw.kind.' + k.key)}</div>
                    {#each k.types as type (type)}
                      <button type="button" class="type" class:on={f.type === type} disabled={!isNew && f.type !== type}
                        aria-pressed={f.type === type} onclick={() => pickType(type)}>
                        <span class="ico">{ICONS[type]}</span>
                        <span class="t-title"><strong>{t('bk.type.' + type)}</strong><small>{t('bk.typeHint.' + type)}</small></span>
                        <span class="check" class:on={f.type === type}>{f.type === type ? '✓' : ''}</span>
                      </button>
                    {/each}
                  </section>
                {/each}
              </div>
            </section>
          {:else if step === 1}
            {#if CLOUD.includes(f.type)}
              <section class="group">
                <div class="g-head"><strong>{t('bk.guide.title.' + f.type)}</strong><span>{t('bk.tw.g.guideSub')}</span></div>
                <div class="tile">
                  <ol class="guide">
                    {#each t('bk.guide.' + f.type).split('\n') as line, i (i)}<li>{line}</li>{/each}
                  </ol>
                  <a class="ext" href={t('bk.guide.link.' + f.type)} target="_blank" rel="noopener">{t('bk.guide.open.' + f.type)} ↗</a>
                </div>
              </section>
            {/if}
            <section class="group">
              <div class="g-head"><strong>{t('bk.tw.g.access')}</strong><span>{t('bk.tw.g.accessSub.' + (CLOUD.includes(f.type) ? 'cloud' : f.type))}</span></div>
              <div class="tile">
                <div class="fields">
                  {#each FIELDS[f.type] as k (k)}
                    {#if k === 'path-style'}
                      <label class="switch wide"><input type="checkbox" checked={f.options[k] === 'true' || f.options[k] === true}
                        onchange={(e) => (f.options[k] = String(e.currentTarget.checked))} /> <span>{t('bk.o.path-style')}</span></label>
                    {:else if k === 'private-key'}
                      <label class="jf wide"><span class="jl">{t('bk.o.' + k)}</span>
                        <textarea rows="3" bind:value={f.options[k]} spellcheck="false" placeholder={stored[k] ? t('bk.o.stored') : '-----BEGIN OPENSSH PRIVATE KEY-----'}></textarea></label>
                    {:else}
                      <label class="jf" class:wide={k === 'endpoint' || (k === 'path' && f.type === 'local')}><span class="jl">{t('bk.o.' + k)}</span>
                        <input type={SECRETS.includes(k) ? 'password' : 'text'} autocomplete="off" maxlength="500" bind:value={f.options[k]}
                          placeholder={SECRETS.includes(k) && stored[k] ? t('bk.o.stored') : t('bk.oHint.' + k)} /></label>
                    {/if}
                  {/each}
                </div>
                {#if f.type === 'sftp' && stored['host-key']}<p class="hint mono">{t('bk.o.host-key')}: {stored['host-key']}</p>{/if}
                {#if f.type === 'sftp' && isNew}<p class="hint">{t('bk.tw.sftpKey')}</p>{/if}
                {#if CLOUD.includes(f.type)}
                  <p class="hint">{!isNew && stored['refresh-token'] ? t('bk.connect.as', { account: stored.account || '?' }) : t('bk.connect.afterSave')}</p>
                {/if}
              </div>
            </section>
          {:else}
            <section class="group">
              <div class="g-head"><strong>{t('bk.tw.g.limit')}</strong><span>{t('bk.tw.g.limitSub')}</span></div>
              <div class="tile">
                <div class="seg" role="radiogroup">
                  <button type="button" role="radio" aria-checked={!f.limited} class:on={!f.limited} onclick={() => (f.limited = false)}>{t('bk.tw.noLimit')}</button>
                  <button type="button" role="radio" aria-checked={f.limited} class:on={f.limited} onclick={() => (f.limited = true)}>{t('bk.tw.limit')}</button>
                </div>
                {#if f.limited}
                  <div class="inline">
                    <span>{t('bk.tw.atMost')}</span>
                    <input type="number" min="0.1" step="0.1" bind:value={f.maxGb} />
                    <span>GB</span>
                  </div>
                  <p class="hint">{t('bk.f.maxGbHint')}</p>
                {:else}
                  <p class="hint">{t('bk.tw.noLimitHint')}</p>
                {/if}
              </div>
            </section>
          {/if}
        </div>

        <p class="summary"><span class="s-label">{t('bk.wz.summary')}</span> {summary}</p>

        <footer class="foot">
          {#if !isNew}
            <button type="button" class="danger-outline" disabled={busy || usedBy.length > 0} title={usedBy.length ? t('bk.targets.inUse', { jobs: usedBy.join(', ') }) : ''}
              onclick={() => post('/backups/targets/delete', t('bk.targets.deleted'), t('bk.targets.deleteConfirm', { target: f.name }))}>{t('bk.delete')}</button>
            {#if CLOUD.includes(f.type) && stored['refresh-token']}
              <button type="button" class="ghost" disabled={busy}
                onclick={() => post('/backups/targets/disconnect', t('bk.connect.disconnected'), t('bk.connect.disconnectConfirm'))}>{t('bk.connect.disconnect')}</button>
            {/if}
          {/if}
          <span class="grow"></span>
          {#if step > 0}<button type="button" class="ghost" onclick={() => step--}>← {t('bk.wz.back')}</button>{/if}
          {#if isNew && step < STEPS.length - 1}
            <button type="button" disabled={!stepOk(step)} onclick={() => step++}>{t('bk.wz.next')} →</button>
          {:else}
            <button type="button" disabled={busy || !STEPS.every((_, i) => stepOk(i))} onclick={save}>{isNew ? t('bk.tw.create') : t('common.save')}</button>
          {/if}
        </footer>
      {/if}
    </div>
  {/if}
</dialog>

<style>
  dialog {
    width: min(820px, calc(100vw - 32px));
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
  /* no scroll bars in the assistant (it still scrolls) */
  dialog,
  .body,
  textarea {
    scrollbar-width: none;
  }
  dialog::-webkit-scrollbar,
  .body::-webkit-scrollbar,
  textarea::-webkit-scrollbar {
    display: none;
  }
  .wz {
    display: grid;
    gap: 14px;
    padding: 18px 20px;
  }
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

  /* name and id */
  .name-tile {
    display: grid;
    grid-template-columns: minmax(0, 2fr) minmax(0, 1fr);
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
  .jf input,
  .jf textarea {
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
    min-height: 280px;
    max-height: calc(100dvh - 330px);
    overflow-y: auto;
    padding: 2px;
    margin: -2px;
  }

  /* groups and tiles */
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

  /* page 1: kinds */
  .kinds {
    display: grid;
    gap: 12px;
    grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) minmax(0, 1.2fr);
    align-items: start;
  }
  .tile.kind {
    gap: 8px;
    padding: 12px;
  }
  .k-head {
    font-size: 0.7rem;
    font-weight: 700;
    letter-spacing: 0.05em;
    text-transform: uppercase;
    color: var(--muted);
    padding: 0 2px;
  }
  .type {
    display: flex;
    align-items: center;
    gap: 10px;
    justify-content: flex-start;
    text-align: left;
    padding: 10px 12px;
    background: var(--surface);
    color: var(--text);
    border: 1.5px solid var(--border);
    border-radius: 12px;
    font-weight: 400;
  }
  .type.on {
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 9%, var(--surface));
  }
  .type:disabled {
    opacity: 0.4;
  }
  .ico {
    display: inline-grid;
    place-items: center;
    width: 32px;
    height: 32px;
    border-radius: 9px;
    background: var(--surface-2);
    border: 1px solid var(--border);
    font-size: 1rem;
    flex: none;
  }
  .t-title {
    flex: 1;
    display: grid;
    line-height: 1.25;
    min-width: 0;
  }
  .t-title small {
    font-size: 0.74rem;
    color: var(--muted);
  }
  .check {
    display: inline-grid;
    place-items: center;
    width: 20px;
    height: 20px;
    border-radius: 50%;
    border: 1.5px solid var(--border);
    font-size: 0.7rem;
    font-weight: 700;
    flex: none;
  }
  .check.on {
    background: var(--accent);
    border-color: var(--accent);
    color: #fff;
  }

  /* page 2 */
  .fields {
    display: grid;
    gap: 12px;
    grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  }
  .wide {
    grid-column: 1 / -1;
  }
  .guide {
    margin: 0;
    padding-left: 20px;
    display: grid;
    gap: 5px;
    font-size: 0.86rem;
  }
  .ext {
    font-size: 0.86rem;
    font-weight: 600;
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
  .switch input {
    width: 16px;
    height: 16px;
    padding: 0;
    margin: 0;
    flex: none;
    accent-color: var(--accent);
  }
  textarea {
    width: 100%;
    font: 0.8rem ui-monospace, SFMono-Regular, Consolas, monospace;
    color: var(--text);
    border: 1px solid var(--border);
    border-radius: 10px;
    resize: vertical;
  }

  /* page 3 */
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
  .inline {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .inline input {
    width: 110px;
    background: var(--surface);
  }

  /* sign-in */
  .connect {
    align-items: flex-start;
  }
  .connect p {
    margin: 0;
  }
  .code {
    font-size: 1.8rem;
    font-weight: 700;
    letter-spacing: 0.15em;
    padding: 10px 16px;
    border-radius: 12px;
    background: var(--surface);
    border: 1px solid var(--border);
  }
  .paste {
    display: flex;
    gap: 8px;
    width: 100%;
  }
  .paste input {
    flex: 1;
  }

  .hint {
    font-size: 0.8rem;
    color: var(--muted);
    margin: 0;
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
  @media (max-width: 760px) {
    .kinds,
    .name-tile {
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
