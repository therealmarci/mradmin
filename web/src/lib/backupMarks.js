// Which bubbles (components/backup/Badge.svelte) a backup gets.
/** The bubbles of a backup: what made it (planned complete/changes, by hand, automatically) and whether it is pinned. */
export function marks(b) {
  const list = [];
  if (b.expires || (b.auto && !b.pinned)) list.push('auto');
  else if (b.trigger === 'manual') list.push('manual');
  else list.push(b.base ? 'delta' : 'full');
  if (b.pinned) list.push('pinned');
  if (b.verified && !b.verifiedOk) list.push('broken');
  return list;
}
