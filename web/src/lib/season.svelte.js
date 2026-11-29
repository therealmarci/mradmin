// Winter look of the player area (branding.season: none | auto | winter). The dates are worked out in the browser
// (local time of the visitor): the Christmas window runs from the 1st Sunday of Advent to the 6th of January.
// "auto" only shows the look in that window, "winter" always - the date-bound parts (Advent wreath, countdown,
// greeting, Advent calendar, fireworks) only ever appear inside the window.
// Season.svelte fills `festive`: active = the look is on here (player area, not the map), full = also the parts for a
// big screen (on phones only the snow).

export const festive = $state({ active: false, full: false });

const DAY = 86_400_000;
const TEST_KEY = 'mradmin.season-date';

/**
 * A test date as YYYY-MM-DD, or null. Takes 2026-12-31, 2026-31-12 (day before month), 31.12.2026 and 31-12-2026;
 * days that do not exist (2026-02-30) count as nothing.
 */
export function testDate(text) {
  const t = String(text).trim();
  let y, m, d;
  let match;
  if ((match = /^(\d{4})-(\d{1,2})-(\d{1,2})$/.exec(t))) {
    [y, m, d] = [Number(match[1]), Number(match[2]), Number(match[3])];
    if (m > 12 && d <= 12) [m, d] = [d, m];
  } else if ((match = /^(\d{1,2})[.-](\d{1,2})[.-](\d{4})$/.exec(t))) {
    [d, m, y] = [Number(match[1]), Number(match[2]), Number(match[3])];
  } else {
    return null;
  }
  const date = new Date(y, m - 1, d);
  if (date.getFullYear() !== y || date.getMonth() !== m - 1 || date.getDate() !== d) return null;
  return `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
}

/**
 * "Now" for the winter look. For trying the phases: ?season-date=2026-12-24 in the address sets the day for this tab
 * (kept while browsing, ?season-date=off ends it). Only the look changes - the server keeps its real date.
 */
export function seasonNow() {
  try {
    const asked = new URLSearchParams(location.search).get('season-date');
    if (asked === 'off') sessionStorage.removeItem(TEST_KEY);
    else if (asked && testDate(asked)) sessionStorage.setItem(TEST_KEY, testDate(asked));
    const test = sessionStorage.getItem(TEST_KEY);
    if (test) {
      const real = new Date();
      const [y, m, d] = test.split('-').map(Number);
      return new Date(y, m - 1, d, real.getHours(), real.getMinutes(), real.getSeconds());
    }
  } catch {
    // no storage - real date
  }
  return new Date();
}

/** The four Sundays of Advent of a year (the 4th is the last Sunday on or before the 24th of December). */
export function advents(year) {
  const eve = new Date(year, 11, 24);
  const fourth = new Date(year, 11, 24 - eve.getDay());
  return [3, 2, 1, 0].map((weeks) => new Date(fourth.getTime() - weeks * 7 * DAY));
}

/**
 * Where we are in the Christmas window.
 * window: inside 1st Advent - 6th January; advent: Sundays of Advent so far (0-4); phase: advent (until the 23rd),
 * christmas (24th-26th), rutsch (27th-31st), newyear (1st-6th January); daysToEve: days until the 24th (only in
 * Advent); door: highest door of the Advent calendar that may be opened (0-24); fireworks: 31st December - 6th January.
 */
export function seasonDay(now = seasonNow()) {
  const y = now.getFullYear();
  const m = now.getMonth();
  const d = now.getDate();
  const today = new Date(y, m, d);
  const year = m === 0 ? y - 1 : y;
  const sundays = advents(year);
  const window = today >= sundays[0] && today <= new Date(year + 1, 0, 6);
  const advent = sundays.filter((s) => today >= s).length;
  let phase = 'none';
  if (window) {
    if (m === 0) phase = 'newyear';
    else if (m === 11 && d >= 27) phase = 'rutsch';
    else if (m === 11 && d >= 24) phase = 'christmas';
    else phase = 'advent';
  }
  const daysToEve = phase === 'advent' ? Math.round((new Date(year, 11, 24) - today) / DAY) : 0;
  const door = !window ? 0 : m === 11 ? Math.min(d, 24) : m === 0 ? 24 : 0;
  const fireworks = window && ((m === 11 && d === 31) || m === 0);
  return { window, advent, phase, daysToEve, door, fireworks };
}

/** Whether the look is on for a mode on this day. */
export function seasonOn(mode, day = seasonDay()) {
  return mode === 'winter' || (mode === 'auto' && day.window);
}
