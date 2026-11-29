<script>
  // A coloured bubble with one letter that marks a backup (pinned, started by hand, made automatically, only changes,
  // checked, damaged, files missing). Letter and meaning come from the language file (bk.badge.<kind>[.letter]); with
  // a text it becomes a pill: bubble + text.
  import { t } from '../../lib/i18n.js';

  let { kind, text = '', title = '' } = $props();

  const COLORS = {
    pinned: '#d9a520',
    manual: 'var(--accent)',
    auto: '#9b6bd6',
    delta: '#2bb3b3',
    checked: 'var(--good)',
    broken: 'var(--bad)',
    skipped: 'var(--warn)',
  };
  const color = $derived(COLORS[kind] ?? 'var(--muted)');
  const hint = $derived(title || t('bk.badge.' + kind));
</script>

{#if text}
  <span class="pill" style="--c: {color}" title={hint}><span class="b">{t('bk.badge.' + kind + '.letter')}</span>{text}</span>
{:else}
  <span class="b solo" style="--c: {color}" title={hint} aria-label={hint}>{t('bk.badge.' + kind + '.letter')}</span>
{/if}

<style>
  .b {
    display: inline-grid;
    place-items: center;
    width: 18px;
    height: 18px;
    border-radius: 50%;
    font-size: 0.66rem;
    font-weight: 800;
    line-height: 1;
    color: var(--c);
    background: color-mix(in srgb, var(--c) 16%, transparent);
    border: 1.5px solid color-mix(in srgb, var(--c) 70%, transparent);
    flex: none;
  }
  .pill {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 2px 10px 2px 3px;
    border-radius: 999px;
    font-size: 0.78rem;
    font-weight: 600;
    color: var(--c);
    background: color-mix(in srgb, var(--c) 10%, transparent);
    border: 1px solid color-mix(in srgb, var(--c) 30%, transparent);
    white-space: nowrap;
  }
</style>
