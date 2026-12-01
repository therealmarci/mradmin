// The ready-made items for the item editor (Advent calendar and loot box pools): Christmas items and loot boxes.
import { api } from './api.js';
import { t } from './i18n.js';

/** Loads them as [{key, group, label, img, item}] - empty if the account may see neither. */
export async function loadSpecials() {
  try {
    const d = await api('GET', '/lootboxes/specials');
    return [
      ...d.festive.map((f) => ({ key: 'festive:' + f.id, group: t('specials.festive'), label: t('events.items.' + f.id),
        img: f.img, item: f.item })),
      ...d.lootboxes.map((b) => ({ key: 'lootbox:' + b.id, group: t('specials.lootboxes'), label: b.title,
        img: b.img, item: b.item })),
    ];
  } catch {
    return [];
  }
}
