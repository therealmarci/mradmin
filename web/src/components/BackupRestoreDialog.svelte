<script>
  // Restoring a backup: choose the parts (world data, worlds, plugin folders, plugin JARs, server files) and when the
  // server restarts for it, then confirm with a fresh sign-in (2FA code, passkey or password) - like an emergency
  // restart. The starter puts the files back while the server is down; before that MRadmin makes a pinned backup of
  // what is there now. POST /api/backups/item/{id}/restore.
  import { api } from '../lib/api.js';
  import { t, errorText } from '../lib/i18n.js';
  import { dateTime, duration } from '../lib/format.js';
  import * as passkeys from '../lib/passkeys.js';

  let { me, data, ondone } = $props();

  let dialog = $state();
  let backup = $state(null);
  let chosen = $state([]);
  let extra = $state([]);
  let delay = $state(0);
  let code = $state('');
  let password = $state('');
  let busy = $state(false);
  let error = $state('');

  const KINDS = ['world-data', 'world', 'plugin', 'plugin-files', 'server'];

  /** ids: preselected part ids or "path:<folder/ or file>" (null = everything); labels: their names. */
  export function open(b, ids = null, labels = null) {
    backup = b;
    extra = (ids ?? []).map((id, i) => ({ id, label: labels?.[i] ?? id })).filter((x) => x.id.startsWith('path:'));
    chosen = ids ? [...ids] : b.parts.map((p) => p.id);
    delay = data.restartDelays?.[0] ?? 0;
    code = '';
    password = '';
    error = '';
    dialog?.showModal();
  }

  const close = () => dialog?.close();
  const label = (p) => p.kind === 'world-data' ? t('bk.part.world-data') : p.kind === 'plugin-files' ? t('bk.part.plugin-files')
    : p.kind === 'server' ? t('bk.part.server') : p.label;
  const all = $derived(backup ? backup.parts.every((p) => chosen.includes(p.id)) : false);

  function toggle(id) {
    chosen = chosen.includes(id) ? chosen.filter((x) => x !== id) : [...chosen, id];
  }

  async function go(how) {
    busy = true;
    error = '';
    try {
      const proof = how === 'passkey' ? await passkeys.proof(api) : how === 'password' ? { password } : { code: code.trim() };
      const r = await api('POST', '/backups/item/' + encodeURIComponent(backup.id) + '/restore', { parts: chosen, delay, ...proof });
      close();
      if (r.ok) ondone?.(t('bk.restore.started'));
      else ondone?.(t('bk.restore.failed', { error: r.error }), true);
    } catch (e) {
      if (!passkeys.cancelled(e)) error = errorText(e);
    } finally {
      busy = false;
    }
  }
</script>

<dialog bind:this={dialog} aria-labelledby="bk-restore-title">
  {#if backup}
    <div class="body">
      <div class="head">
        <h3 id="bk-restore-title">{t('bk.restore.title')}</h3>
        <button type="button" class="x" onclick={close} aria-label={t('common.close')}>✕</button>
      </div>
      <p class="muted small">{backup.jobName} · {dateTime(backup.time)}</p>
      <p class="warn small">{t('bk.restore.warning')}</p>
      {#if backup.base}<p class="muted small">{t('bk.restore.incremental')}</p>{/if}
      {#if error}<div class="error">{error}</div>{/if}

      <div class="parts">
        {#if extra.length}
          <div class="group">
            <span class="group-title">{t('bk.restore.picked')}</span>
            {#each extra as x (x.id)}
              <label class="switch"><input type="checkbox" checked={chosen.includes(x.id)} onchange={() => toggle(x.id)} /> <span class="mono">{x.label}</span></label>
            {/each}
          </div>
        {/if}
        <label class="switch all"><input type="checkbox" checked={all}
          onchange={(e) => (chosen = e.currentTarget.checked ? [...new Set([...chosen, ...backup.parts.map((p) => p.id)])] : chosen.filter((c) => c.startsWith('path:')))} /> <strong>{t('bk.restore.all')}</strong></label>
        {#each KINDS as kind (kind)}
          {@const parts = backup.parts.filter((p) => p.kind === kind)}
          {#if parts.length}
            <div class="group">
              <span class="group-title">{t('bk.partGroup.' + kind)}</span>
              {#each parts as p (p.id)}
                <label class="switch"><input type="checkbox" checked={chosen.includes(p.id)} onchange={() => toggle(p.id)} /> <span>{label(p)}</span></label>
              {/each}
            </div>
          {/if}
        {/each}
      </div>

      <div class="field">
        <span class="label">{t('bk.restore.when')}</span>
        <div class="seg">
          <button type="button" class:on={delay === 0} onclick={() => (delay = 0)}>{t('bk.restore.now')}</button>
          {#each data.restartDelays ?? [] as d (d)}
            <button type="button" class:on={delay === d} onclick={() => (delay = d)}>{t('bk.restore.in', { time: duration(d) })}</button>
          {/each}
        </div>
      </div>

      <div class="auth">
        <span class="label">{t('bk.restore.confirm')}</span>
        {#if me.totp}
          <div class="row">
            <input inputmode="numeric" autocomplete="one-time-code" maxlength="6" bind:value={code} placeholder="123456" aria-label={t('login.code')} />
            <button type="button" class="danger" disabled={busy || !chosen.length || code.trim().length < 6} onclick={() => go('code')}>{t('bk.restore.go')}</button>
          </div>
        {/if}
        {#if me.passkeys > 0 && passkeys.supported}
          <button type="button" class="danger" disabled={busy || !chosen.length} onclick={() => go('passkey')}>🔑 {t('bk.restore.goPasskey')}</button>
        {/if}
        {#if !me.totp}
          <div class="row">
            <input type="password" autocomplete="current-password" bind:value={password} placeholder={t('bk.restore.password')} />
            <button type="button" class="danger" disabled={busy || !chosen.length || !password} onclick={() => go('password')}>{t('bk.restore.go')}</button>
          </div>
        {/if}
      </div>
      <p class="hint">{t('bk.restore.hint')}</p>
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
    width: min(520px, calc(100vw - 32px));
    max-height: calc(100dvh - 32px);
    border: 1px solid color-mix(in srgb, var(--bad) 45%, var(--border));
    border-top: 5px solid var(--bad);
    border-radius: var(--radius);
    background: var(--surface);
    color: var(--text);
    padding: 18px 20px 20px;
  }
  dialog::backdrop {
    background: rgb(0 0 0 / 50%);
  }
  .body {
    display: grid;
    gap: 12px;
  }
  .body p {
    margin: 0;
  }
  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }
  h3 {
    margin: 0;
    color: var(--bad);
  }
  .x {
    background: transparent;
    color: var(--muted);
    border: 0;
    padding: 4px 8px;
  }
  .warn {
    color: var(--bad);
  }
  .parts {
    display: grid;
    gap: 10px;
    max-height: 40vh;
    overflow: auto;
    border: 1px solid var(--border);
    border-radius: 12px;
    padding: 10px 14px;
  }
  .group {
    display: grid;
    gap: 6px;
  }
  .group-title {
    font-size: 0.78rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--muted);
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
  .field, .auth {
    display: grid;
    gap: 8px;
  }
  .label {
    font-weight: 600;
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
    color: var(--bad);
    border-color: var(--bad);
    background: color-mix(in srgb, var(--bad) 12%, transparent);
  }
  .row {
    display: flex;
    gap: 8px;
  }
  .row input {
    flex: 1;
    min-width: 0;
  }
  .danger {
    background: var(--bad);
    color: #fff;
    border: 0;
  }
  .hint {
    font-size: 0.8rem;
    color: var(--muted);
  }
  .small {
    font-size: 0.85rem;
  }
  .mono {
    font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
    font-size: 0.85rem;
    overflow-wrap: anywhere;
  }
</style>
