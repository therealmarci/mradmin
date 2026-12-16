<script>
  // The upgrade to the next Minecraft version (Server -> Control of the main server). The tile shows only when there is
  // something to say: an upgrade in the works or ready, Paper's end of support, a copy from before an upgrade, or a
  // running preparation. Nothing is ever forced - the admin decides if and when. The wizard (what happens, checks,
  // when + folder, confirm with a fresh sign-in) starts it; the starter copies the folder and swaps the JARs while the
  // server is down. GET/POST /api/upgrade...
  import { api } from '../lib/api.js';
  import { t, errorText, lang } from '../lib/i18n.js';
  import { ago, dateTime, duration } from '../lib/format.js';
  import { poll } from '../lib/poll.js';
  import * as passkeys from '../lib/passkeys.js';
  import Toast from './Toast.svelte';

  let { me } = $props();

  let s = $state(null);
  let toast = $state('');
  let toastTone = $state('good');
  let busy = $state(false);
  let error = $state('');

  // wizard
  let wizard = $state();
  let step = $state(0);
  let target = $state('');
  let delay = $state(0);
  let accepted = $state(false);
  // rollback / delete copy
  let small = $state();
  let mode = $state('rollback');
  let code = $state('');
  let password = $state('');

  const STEPS = ['what', 'check', 'when', 'confirm'];

  async function load() {
    try {
      s = await api('GET', '/upgrade');
    } catch {
      s = null;
    }
  }

  const fast = $derived(!!(s?.checking || s?.preparing));
  $effect(() => {
    const ms = fast ? 2000 : 60000;
    return poll(load, ms);
  });
  load();

  const visible = $derived(s && (s.state === 'working' || s.state === 'ready' || s.eol || s.copy || s.preparing || s.prepareError));
  const version = $derived(s?.paperVersion ?? s?.target ?? '');
  const tone = $derived(!s ? '' : s.eol ? 'bad' : s.state === 'ready' ? (s.beta ? 'warn' : 'good') : 'info');
  const blocked = $derived((s?.checks ?? []).some((c) => c.state === 'bad'));
  const betaParts = $derived(!s ? [] : [
    ...(s.paperChannel && s.paperChannel !== 'STABLE' ? [t('up.betaPaper')] : []),
    ...(s.plugins ?? []).filter((p) => p.beta).map((p) => p.name)
  ]);
  const note = $derived(s?.note ? (s.note[lang] ?? s.note.de ?? s.note.en ?? '') : '');

  function size(bytes) {
    if (bytes == null || bytes < 0) return '–';
    const units = ['B', 'KB', 'MB', 'GB', 'TB'];
    let v = bytes;
    let u = 0;
    while (v >= 1024 && u < units.length - 1) {
      v /= 1024;
      u++;
    }
    return (u ? v.toFixed(1) : v) + ' ' + units[u];
  }

  function line(prefix, c) {
    const v = { version, ...c.values };
    if (c.key === 'space') {
      v.need = size(c.values.need);
      v.free = size(c.values.free);
    }
    return t(prefix + c.key + (prefix === 'up.c.' ? '.' + c.state : ''), v);
  }

  async function check() {
    busy = true;
    try {
      await api('POST', '/upgrade/check');
      await load();
    } catch (e) {
      toastTone = 'bad'; toast = errorText(e);
    } finally {
      busy = false;
    }
  }

  function openWizard() {
    step = 0;
    target = '';
    delay = s.delays?.[s.delays.length - 1] ?? 0;
    accepted = false;
    code = '';
    password = '';
    error = '';
    wizard?.showModal();
  }

  function openSmall(m) {
    mode = m;
    delay = s.delays?.[0] ?? 0;
    code = '';
    password = '';
    error = '';
    small?.showModal();
  }

  async function proofFor(how) {
    return how === 'passkey' ? await passkeys.proof(api) : how === 'password' ? { password } : { code: code.trim() };
  }

  async function start(how) {
    busy = true;
    error = '';
    try {
      const proof = await proofFor(how);
      await api('POST', '/upgrade/start', { target: target.trim(), delay, ...proof });
      wizard?.close();
      toastTone = 'good'; toast = t('up.started');
      await load();
    } catch (e) {
      if (!passkeys.cancelled(e)) error = errorText(e);
    } finally {
      busy = false;
    }
  }

  async function finishSmall(how) {
    busy = true;
    error = '';
    try {
      const proof = await proofFor(how);
      if (mode === 'rollback') {
        await api('POST', '/upgrade/rollback', { delay, ...proof });
        toastTone = 'good'; toast = t('up.rbStarted');
      } else {
        await api('POST', '/upgrade/copy/delete', proof);
        toastTone = 'good'; toast = t('up.delDone');
      }
      small?.close();
      await load();
    } catch (e) {
      if (!passkeys.cancelled(e)) error = errorText(e);
    } finally {
      busy = false;
    }
  }
</script>

{#if visible}
  <section class="card up {tone}">
    <div class="head">
      <h3>{t('up.title')}</h3>
      <span class="muted small">
        {#if s.checking}{t('up.checking')}{:else if s.checked}{t('up.checked', { time: ago(s.checked) })}{:else}{t('up.notChecked')}{/if}
      </span>
    </div>

    {#if s.eol}
      <p class="eol">{s.eolEnd ? t('up.eolSince', { version: s.current, date: s.eolEnd }) : t('up.eol', { version: s.current })}</p>
    {/if}

    {#if s.state === 'working'}
      <strong>{t('up.working', { version })}</strong>
      <p class="muted small">{t('up.workingHint', { version })}</p>
      <ul class="list">
        {#each s.missing as m (m.key + JSON.stringify(m.values))}<li>{line('up.missing.', m)}</li>{/each}
      </ul>
    {:else if s.state === 'ready'}
      <strong>{s.beta ? t('up.readyBeta', { version }) : t('up.ready', { version })}</strong>
      <p class="muted small">{t('up.readyHint', { current: s.current })}</p>
      {#if s.beta}<p class="muted small">{t('up.readyBetaHint', { version })}</p>{/if}
    {/if}

    {#if s.preparing}
      <p class="info small">{t('up.preparing', { what: s.preparing })}</p>
    {:else if s.prepareError}
      <p class="error-text small">{t('up.prepareError', { error: s.prepareError })}</p>
    {/if}

    {#if s.copy}
      <div class="copy">
        <strong class="small">{t('up.copyTitle', { version: s.copy.from })}</strong>
        <span class="mono small">{s.copy.folder}</span>
        <span class="muted small">{dateTime(s.copy.time)} · {size(s.copy.bytes)}</span>
        {#if s.copy.missing}<span class="error-text small">{t('up.copyMissing')}</span>{/if}
        <div class="actions">
          {#if !s.copy.missing}
            <button class="danger-ghost" disabled={busy || !s.starter} onclick={() => openSmall('rollback')}>{t('up.rollback', { version: s.copy.from })}</button>
          {/if}
          <button class="ghost" disabled={busy} onclick={() => openSmall('delete')}>{t('up.deleteCopy')}</button>
        </div>
      </div>
    {/if}

    <div class="actions">
      {#if s.state === 'ready' && !s.preparing}
        <button class={s.beta ? 'warn-btn' : ''} disabled={busy || s.countdown > 0} onclick={openWizard}>
          {s.beta ? t('up.buttonBeta', { version }) : t('up.button', { version })}
        </button>
      {/if}
      <button class="ghost" disabled={busy || s.checking} onclick={check}>{t('up.check')}</button>
    </div>
  </section>
{/if}

<dialog bind:this={wizard} aria-labelledby="up-title">
  {#if s && s.state === 'ready'}
    <div class="body">
      <div class="dhead">
        <h3 id="up-title">{s.beta ? t('up.readyBeta', { version }) : t('up.ready', { version })}</h3>
        <button type="button" class="x" onclick={() => wizard?.close()} aria-label={t('common.close')}>✕</button>
      </div>
      <ol class="steps">
        {#each STEPS as st, i (st)}
          <li class:on={i === step} class:done={i < step}>{i + 1}. {t('up.step.' + st)}</li>
        {/each}
      </ol>
      {#if error}<div class="error">{error}</div>{/if}

      {#if step === 0}
        <ul class="what">
          <li>{t('up.what1')}</li>
          <li>{t('up.what2', { version })}</li>
          <li>{t('up.what3')}</li>
          <li>{t('up.what4', { version })}</li>
          {#if s.plugins.some((p) => p.server === 'room')}<li>{t('up.what5', { version })}</li>{/if}
        </ul>
        {#if s.beta}<p class="betawarn">{t('up.betaWarn', { parts: betaParts.join(', ') })}</p>{/if}
        {#if note}<div class="note"><strong class="small">{t('up.note')}</strong><p>{note}</p></div>{/if}
      {:else if step === 1}
        <ul class="checks">
          {#each s.checks as c (c.key + JSON.stringify(c.values))}
            <li class={c.state}><span class="dot"></span>{line('up.c.', c)}</li>
          {/each}
        </ul>
        <div class="group">
          <span class="group-title">{t('up.plugins')}</span>
          {#each s.plugins as p (p.server + p.name)}
            <div class="prow">
              <span>{p.name}{#if p.server === 'room'} <span class="muted">({t('up.pluginRoom')})</span>{/if}</span>
              <span class="mono small">{p.installed} → {p.version ?? t('up.pluginMissing')}</span>
            </div>
          {/each}
        </div>
        {#if s.foreign.length}
          <div class="group">
            <span class="group-title">{t('up.foreign')}</span>
            {#each s.foreign as f (f.name)}
              <div class="prow">
                <span>{f.name}</span>
                <span class="small" class:warn-text={f.state !== 'ok'}>{t('up.foreign.' + f.state, { version })}</span>
              </div>
            {/each}
          </div>
        {/if}
      {:else if step === 2}
        <div class="field">
          <span class="label">{t('up.step.when')}</span>
          <div class="seg">
            <button type="button" class:on={delay === 0} onclick={() => (delay = 0)}>{t('up.now')}</button>
            {#each s.delays ?? [] as d (d)}
              <button type="button" class:on={delay === d} onclick={() => (delay = d)}>{t('up.in', { time: duration(d) })}</button>
            {/each}
          </div>
          <p class="hint">{t('up.whenHint')}</p>
        </div>
        <label class="field">
          <span class="label">{t('up.target')}</span>
          <input type="text" maxlength="500" bind:value={target} placeholder={t('up.targetPlaceholder')} />
          <span class="hint">{t('up.targetHint')}</span>
        </label>
      {:else}
        <label class="switch"><input type="checkbox" bind:checked={accepted} /> <span>{t('up.accept')}</span></label>
        <p class="hint">{t('up.confirmHint')}</p>
        {@render auth(start, !accepted || blocked, t('up.start'), t('up.startPasskey'))}
      {/if}

      <div class="nav">
        {#if step > 0}<button type="button" class="ghost" onclick={() => (step -= 1)}>{t('up.back')}</button>{:else}<span></span>{/if}
        {#if step < STEPS.length - 1}
          <button type="button" disabled={step === 1 && blocked} onclick={() => (step += 1)}>{t('up.next')}</button>
        {/if}
      </div>
    </div>
  {/if}
</dialog>

<dialog bind:this={small} aria-labelledby="up-small-title">
  {#if s?.copy}
    <div class="body">
      <div class="dhead">
        <h3 id="up-small-title">{mode === 'rollback' ? t('up.rbTitle', { version: s.copy.from }) : t('up.delTitle')}</h3>
        <button type="button" class="x" onclick={() => small?.close()} aria-label={t('common.close')}>✕</button>
      </div>
      <p class="betawarn">{mode === 'rollback' ? t('up.rbWarn') : t('up.delWarn', { version: s.copy.from })}</p>
      {#if error}<div class="error">{error}</div>{/if}
      {#if mode === 'rollback'}
        <div class="seg">
          <button type="button" class:on={delay === 0} onclick={() => (delay = 0)}>{t('up.now')}</button>
          {#each s.delays ?? [] as d (d)}
            <button type="button" class:on={delay === d} onclick={() => (delay = d)}>{t('up.in', { time: duration(d) })}</button>
          {/each}
        </div>
      {/if}
      <p class="hint">{t('up.confirmHint')}</p>
      {@render auth(finishSmall, false, mode === 'rollback' ? t('up.rbGo', { version: s.copy.from }) : t('up.delGo'), mode === 'rollback' ? t('up.rbGo', { version: s.copy.from }) : t('up.delGo'))}
    </div>
  {/if}
</dialog>

{#snippet auth(go, off, label, passkeyLabel)}
  <div class="auth">
    {#if me.totp}
      <div class="row">
        <input inputmode="numeric" autocomplete="one-time-code" maxlength="6" bind:value={code} placeholder="123456" aria-label={t('login.code')} />
        <button type="button" class="danger" disabled={busy || off || code.trim().length < 6} onclick={() => go('code')}>{label}</button>
      </div>
    {/if}
    {#if me.passkeys > 0 && passkeys.supported}
      <button type="button" class="danger" disabled={busy || off} onclick={() => go('passkey')}>🔑 {passkeyLabel}</button>
    {/if}
    {#if !me.totp}
      <div class="row">
        <input type="password" autocomplete="current-password" bind:value={password} placeholder={t('up.password')} />
        <button type="button" class="danger" disabled={busy || off || !password} onclick={() => go('password')}>{label}</button>
      </div>
    {/if}
  </div>
{/snippet}

<Toast text={toast} tone={toastTone} />

<style>
  .up {
    display: grid;
    gap: 8px;
    border-top: 4px solid var(--accent);
  }
  .up.good { border-top-color: var(--good); }
  .up.warn { border-top-color: var(--warn); }
  .up.bad { border-top-color: var(--bad); }
  .head, .dhead {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }
  h3 {
    margin: 0;
  }
  p {
    margin: 0;
  }
  .small {
    font-size: 0.85rem;
  }
  .mono {
    font-family: var(--mono, monospace);
    word-break: break-all;
  }
  .eol, .error-text {
    color: var(--bad);
  }
  .info {
    color: var(--accent);
  }
  .warn-text {
    color: var(--warn);
  }
  .list {
    margin: 0;
    padding-left: 18px;
    font-size: 0.9rem;
  }
  .copy {
    display: grid;
    gap: 4px;
    padding: 10px 12px;
    border: 1px solid var(--border);
    border-radius: 12px;
  }
  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }
  .warn-btn {
    background: var(--warn);
    color: #000;
  }
  .danger-ghost {
    background: transparent;
    color: var(--bad);
    border: 1px solid var(--bad);
  }

  dialog, dialog * {
    scrollbar-width: none;
  }
  dialog::-webkit-scrollbar, dialog *::-webkit-scrollbar {
    display: none;
  }
  dialog {
    width: min(560px, calc(100vw - 32px));
    max-height: calc(100dvh - 32px);
    border: 1px solid var(--border);
    border-top: 5px solid var(--accent);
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
  .x {
    background: transparent;
    color: var(--muted);
    border: 0;
    padding: 4px 8px;
  }
  .steps {
    display: flex;
    flex-wrap: wrap;
    gap: 6px 14px;
    margin: 0;
    padding: 0;
    list-style: none;
    font-size: 0.82rem;
    color: var(--muted);
  }
  .steps .on {
    color: var(--accent);
    font-weight: 700;
  }
  .steps .done {
    color: var(--text);
  }
  .what {
    margin: 0;
    padding-left: 18px;
    display: grid;
    gap: 6px;
    font-size: 0.92rem;
  }
  .betawarn {
    color: var(--warn);
    font-size: 0.88rem;
  }
  .note {
    border-left: 3px solid var(--accent);
    padding: 4px 10px;
  }
  .checks {
    list-style: none;
    margin: 0;
    padding: 0;
    display: grid;
    gap: 6px;
    font-size: 0.9rem;
  }
  .checks li {
    display: flex;
    gap: 8px;
    align-items: baseline;
  }
  .dot {
    flex: none;
    width: 9px;
    height: 9px;
    border-radius: 50%;
    background: var(--muted);
  }
  .checks .ok .dot { background: var(--good); }
  .checks .warn .dot, .checks .unknown .dot { background: var(--warn); }
  .checks .bad .dot { background: var(--bad); }
  .checks .bad { color: var(--bad); }
  .group {
    display: grid;
    gap: 4px;
  }
  .group-title {
    font-size: 0.78rem;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--muted);
  }
  .prow {
    display: flex;
    justify-content: space-between;
    gap: 10px;
    font-size: 0.9rem;
  }
  .field, .auth {
    display: grid;
    gap: 8px;
    margin: 0;
  }
  .label {
    font-weight: 600;
    font-size: 0.88rem;
  }
  .hint {
    font-size: 0.8rem;
    color: var(--muted);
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
  .switch {
    display: flex;
    align-items: flex-start;
    gap: 9px;
    margin: 0;
    font-weight: 400;
    font-size: 0.92rem;
  }
  .switch input {
    width: 17px;
    height: 17px;
    padding: 0;
    margin: 2px 0 0;
    flex: none;
    accent-color: var(--accent);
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
  .nav {
    display: flex;
    justify-content: space-between;
  }
</style>
