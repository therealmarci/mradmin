<script>
  // A backup target in a window (folder, SFTP, S3, Google Drive, OneDrive, Dropbox) and the sign-in of the cloud
  // targets: Google Drive and OneDrive show a code to enter on the provider's page, Dropbox a link and a field for
  // the code it shows. Secrets are only sent when typed new (empty = keep the stored one).
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';

  let { data, ondone } = $props();

  const FIELDS = {
    local: ['path'],
    sftp: ['host', 'port', 'user', 'password', 'private-key', 'passphrase', 'path'],
    s3: ['endpoint', 'region', 'bucket', 'prefix', 'access-key', 'secret-key', 'path-style'],
    gdrive: ['client-id', 'client-secret'],
    onedrive: ['client-id', 'tenant'],
    dropbox: ['client-id'],
  };
  const SECRETS = ['password', 'private-key', 'passphrase', 'secret-key', 'client-secret'];
  const CLOUD = ['gdrive', 'onedrive', 'dropbox'];

  let dialog = $state();
  let step = $state('edit');
  let isNew = $state(false);
  let f = $state(null);
  let stored = $state({});
  let busy = $state(false);
  let idTouched = $state(false);
  // "Server täglich" -> "server-taeglich"
  const slug = (name) => name.toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue').replace(/ß/g, 'ss')
    .replace(/[^a-z0-9_-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 32);
  let error = $state('');
  let signIn = $state(null);
  let pasted = $state('');
  let poller;

  export function open(target) {
    isNew = !target;
    idTouched = false;
    stored = target?.options ?? {};
    f = target
      ? { id: target.id, name: target.name, type: target.type, maxGb: target.maxGb ? +target.maxGb.toFixed(2) : 0,
          options: Object.fromEntries(Object.entries(target.options).map(([k, v]) => [k, typeof v === 'boolean' ? '' : v])) }
      : { id: '', name: '', type: 'local', maxGb: 0, options: { path: 'backups', port: '22', tenant: 'common' } };
    step = 'edit';
    error = '';
    dialog?.showModal();
  }

  export async function connect(target) {
    f = { id: target.id, name: target.name, type: target.type, maxGb: 0, options: {} };
    step = 'connect';
    error = '';
    signIn = null;
    pasted = '';
    dialog?.showModal();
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
          if (signIn.state === 'done') finish();
        }
      } catch (e) {
        clearInterval(poller);
        error = errorText(e);
      }
    }, 3000);
  }

  function finish() {
    close();
    ondone?.(t('bk.connect.done'));
  }

  async function sendCode(event) {
    event?.preventDefault();
    busy = true;
    error = '';
    try {
      signIn = await api('POST', '/backups/targets/connect/code', { id: f.id, code: pasted.trim() });
      if (signIn.state === 'done') finish();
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

  async function save(event) {
    event?.preventDefault();
    busy = true;
    error = '';
    try {
      const options = {};
      for (const k of FIELDS[f.type]) options[k] = k === 'path-style' ? String(!!f.options[k] && f.options[k] !== 'false') : (f.options[k] ?? '');
      await api('POST', '/backups/targets', { isNew, id: f.id.trim().toLowerCase(), name: f.name.trim(), type: f.type, options, maxGb: Number(f.maxGb) || 0 });
      close();
      ondone?.(t('bk.targets.saved'));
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
      close();
      ondone?.(okText);
    } catch (e) {
      error = errorText(e);
    } finally {
      busy = false;
    }
  }

  const usedBy = $derived(f ? data.jobs.filter((j) => j.targets.includes(f.id)).map((j) => j.name) : []);
</script>

<dialog bind:this={dialog} onclose={() => clearInterval(poller)} aria-labelledby="bk-target-title">
  {#if f && step === 'edit'}
    <form onsubmit={save}>
      <div class="head">
        <h3 id="bk-target-title">{isNew ? t('bk.targets.new') : t('bk.targets.editTitle', { target: f.name })}</h3>
        <button type="button" class="x" onclick={close} aria-label={t('common.close')}>✕</button>
      </div>
      {#if error}<div class="error">{error}</div>{/if}

      {#if isNew}
        <div class="types">
          {#each Object.keys(FIELDS) as type (type)}
            <button type="button" class="type" class:on={f.type === type} onclick={() => (f.type = type)}>
              <strong>{t('bk.type.' + type)}</strong><span class="muted tiny">{t('bk.typeHint.' + type)}</span></button>
          {/each}
        </div>
      {/if}

      <div class="grid2">
        <label class="field"><span class="label">{t('bk.f.name')}</span>
          <input type="text" maxlength="60" bind:value={f.name} required
            oninput={() => { if (isNew && !idTouched) f.id = slug(f.name); }} /></label>
        <label class="field"><span class="label">{t('bk.f.id')}</span>
          <input type="text" maxlength="32" bind:value={f.id} oninput={() => (idTouched = true)} disabled={!isNew} pattern="[a-z0-9][a-z0-9_\-]*" required /></label>
      </div>

      {#if CLOUD.includes(f.type)}
        <details class="guide" open={isNew}>
          <summary>{t('bk.guide.title.' + f.type)}</summary>
          <ol>
            {#each t('bk.guide.' + f.type).split('\n') as line, i (i)}<li>{line}</li>{/each}
          </ol>
          <a href={t('bk.guide.link.' + f.type)} target="_blank" rel="noopener">{t('bk.guide.open.' + f.type)} ↗</a>
        </details>
      {/if}

      <div class="grid2">
        {#each FIELDS[f.type] as k (k)}
          {#if k === 'path-style'}
            <label class="switch wide"><input type="checkbox" checked={f.options[k] === 'true' || f.options[k] === true}
              onchange={(e) => (f.options[k] = String(e.currentTarget.checked))} /> <span>{t('bk.o.path-style')}</span></label>
          {:else if k === 'private-key'}
            <label class="field wide"><span class="label">{t('bk.o.' + k)}</span>
              <textarea rows="3" bind:value={f.options[k]} spellcheck="false" placeholder={stored[k] ? t('bk.o.stored') : '-----BEGIN OPENSSH PRIVATE KEY-----'}></textarea></label>
          {:else}
            <label class="field" class:wide={k === 'endpoint' || k === 'path' && f.type === 'local'}><span class="label">{t('bk.o.' + k)}</span>
              <input type={SECRETS.includes(k) ? 'password' : 'text'} autocomplete="off" maxlength="500" bind:value={f.options[k]}
                placeholder={SECRETS.includes(k) && stored[k] ? t('bk.o.stored') : t('bk.oHint.' + k)} /></label>
          {/if}
        {/each}
        <label class="field"><span class="label">{t('bk.f.maxGb')}</span>
          <input type="number" min="0" step="0.1" bind:value={f.maxGb} />
          <span class="hint">{t('bk.f.maxGbHint')}</span></label>
      </div>
      {#if f.type === 'sftp' && stored['host-key']}<p class="hint mono">{t('bk.o.host-key')}: {stored['host-key']}</p>{/if}
      {#if CLOUD.includes(f.type) && !isNew}
        <p class="hint">{stored['refresh-token'] ? t('bk.connect.as', { account: stored.account || '?' }) : t('bk.target.notConnected')}</p>
      {/if}

      <div class="actions">
        {#if !isNew}
          <button type="button" class="danger-outline" disabled={busy || usedBy.length > 0} title={usedBy.length ? t('bk.targets.inUse', { jobs: usedBy.join(', ') }) : ''}
            onclick={() => post('/backups/targets/delete', t('bk.targets.deleted'), t('bk.targets.deleteConfirm', { target: f.name }))}>{t('bk.delete')}</button>
          {#if CLOUD.includes(f.type) && stored['refresh-token']}
            <button type="button" class="ghost" disabled={busy}
              onclick={() => post('/backups/targets/disconnect', t('bk.connect.disconnected'), t('bk.connect.disconnectConfirm'))}>{t('bk.connect.disconnect')}</button>
          {/if}
        {/if}
        <span class="grow"></span>
        <button type="button" class="ghost" onclick={close}>{t('common.cancel')}</button>
        <button type="submit" disabled={busy}>{t('common.save')}</button>
      </div>
      {#if isNew && CLOUD.includes(f.type)}<p class="hint">{t('bk.connect.afterSave')}</p>{/if}
    </form>
  {:else if f && step === 'connect'}
    <div class="connect">
      <div class="head">
        <h3 id="bk-target-title">{t('bk.connect.title', { target: f.name })}</h3>
        <button type="button" class="x" onclick={close} aria-label={t('common.close')}>✕</button>
      </div>
      {#if error}<div class="error">{error}</div>{/if}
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
  {/if}
</dialog>

<style>
  /* no scroll bars in the window (it still scrolls) */
  dialog, dialog * {
    scrollbar-width: none;
  }
  dialog::-webkit-scrollbar, dialog *::-webkit-scrollbar {
    display: none;
  }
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
  form, .connect {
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
  .types {
    display: grid;
    gap: 8px;
    grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  }
  .type {
    display: grid;
    gap: 2px;
    justify-content: flex-start;
    justify-items: start;
    text-align: left;
    padding: 10px 12px;
    background: var(--surface-2);
    color: var(--text);
    border: 1px solid var(--border);
    font-weight: 400;
  }
  .type.on {
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 10%, transparent);
  }
  .tiny {
    font-size: 0.76rem;
  }
  .grid2 {
    display: grid;
    gap: 12px;
    grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  }
  .wide {
    grid-column: 1 / -1;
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
    font-size: 0.88rem;
  }
  .hint {
    font-size: 0.8rem;
    color: var(--muted);
    margin: 0;
  }
  .mono {
    font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
    overflow-wrap: anywhere;
  }
  .switch {
    display: flex;
    align-items: center;
    gap: 9px;
    margin: 0;
    font-weight: 400;
    font-size: 0.92rem;
  }
  .switch input {
    width: 17px;
    height: 17px;
    padding: 0;
    margin: 0;
    flex: none;
    accent-color: var(--accent);
  }
  textarea {
    width: 100%;
    font: 0.82rem ui-monospace, SFMono-Regular, Consolas, monospace;
    color: var(--text);
    background: var(--surface-2);
    border: 1px solid var(--border);
    border-radius: 10px;
    padding: 9px 11px;
    resize: vertical;
  }
  .guide {
    border: 1px solid var(--border);
    border-radius: 12px;
    padding: 10px 14px;
    font-size: 0.9rem;
  }
  .guide summary {
    cursor: pointer;
    font-weight: 600;
  }
  .guide ol {
    margin: 10px 0;
    padding-left: 20px;
    display: grid;
    gap: 5px;
  }
  .code {
    font-size: 2rem;
    font-weight: 700;
    letter-spacing: 0.12em;
    text-align: center;
    padding: 14px;
    border-radius: 12px;
    background: var(--surface-2);
  }
  .paste {
    display: flex;
    gap: 8px;
  }
  .paste input {
    flex: 1;
    min-width: 0;
  }
  a.button {
    text-decoration: none;
    justify-self: start;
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
