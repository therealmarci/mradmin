// Preview of a backup job's retention: simulates the backups of the schedule back from now and applies the same rules
// as the server (backup/Retention.java) - all / the last n / rules (all of the last x days, the newest of each
// hour/day/week/month/year for x of them, always the newest n). With "save space" the full backups MRadmin chooses and
// the full backups a kept change backup needs are counted too. Only for the picture in the job assistant.

const H = 3_600_000;
const D = 24 * H;

export const DEFAULT_KEEP = { mode: 'rules', last: 10, allDays: 0, hourly: 0, daily: 7, weekly: 4, monthly: 3, yearly: 0, newest: 0 };

/** How many days back the rules reach. */
export function spanDays(k) {
  if (k.mode !== 'rules') return Infinity;
  return Math.max(k.allDays, k.hourly / 24, k.daily, k.weekly * 7, k.monthly * 31, k.yearly * 366);
}

/** Days between two full backups of a job that only saves changes (as Retention.Policy#fullEveryDays). */
export function fullEveryDays(k) {
  const span = spanDays(k);
  return span >= 14 ? 7 : Math.max(1, Math.floor(span / 2));
}

/** Backup times (ms, newest first) of a schedule over the last {@code days} days. */
function schedule(when, times, intervalHours, days, now) {
  const out = [];
  if (when === 'interval') {
    const step = Math.max(1, intervalHours) * H;
    for (let t = now - (now % step); t > now - days * D; t -= step) out.push(t);
    return out;
  }
  const list = when === 'times' && times.length ? times : ['04:00'];
  const today = new Date(now);
  today.setHours(0, 0, 0, 0);
  for (let d = 0; d <= days; d++) {
    const base = new Date(today);
    base.setDate(base.getDate() - d);
    for (const hm of [...list].sort().reverse()) {
      const [h, m] = hm.split(':').map(Number);
      const t = new Date(base);
      t.setHours(h, m, 0, 0);
      if (t.getTime() <= now) out.push(t.getTime());
    }
  }
  return out;
}

const keys = {
  hourly: (d) => `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}-${d.getHours()}`,
  daily: (d) => `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`,
  weekly: (d) => {
    const x = new Date(d);
    x.setHours(0, 0, 0, 0);
    x.setDate(x.getDate() - ((x.getDay() + 6) % 7));
    return String(x.getTime());
  },
  monthly: (d) => `${d.getFullYear()}-${d.getMonth()}`,
  yearly: (d) => String(d.getFullYear()),
};

function since(now, rule, n) {
  const d = new Date(now);
  if (rule === 'hourly') d.setHours(d.getHours() - n);
  else if (rule === 'daily') d.setDate(d.getDate() - n);
  else if (rule === 'weekly') d.setDate(d.getDate() - 7 * n);
  else if (rule === 'monthly') d.setMonth(d.getMonth() - n);
  else d.setFullYear(d.getFullYear() - n);
  return d.getTime();
}

/** Which of the times (newest first) stay. */
function kept(times, k, now) {
  const keep = new Set();
  if (times.length) keep.add(times[0]);
  if (k.mode === 'all') times.forEach((t) => keep.add(t));
  else if (k.mode === 'last') times.slice(0, k.last).forEach((t) => keep.add(t));
  else {
    const allFrom = now - k.allDays * D;
    if (k.allDays > 0) times.filter((t) => t >= allFrom).forEach((t) => keep.add(t));
    times.slice(0, k.newest).forEach((t) => keep.add(t));
    for (const rule of ['hourly', 'daily', 'weekly', 'monthly', 'yearly']) {
      if (!(k[rule] > 0)) continue;
      const from = since(now, rule, k[rule]);
      const seen = new Set();
      for (const t of times) {
        if (t < from) break;
        const key = keys[rule](new Date(t));
        if (!seen.has(key)) {
          seen.add(key);
          keep.add(t);
        }
      }
    }
  }
  return keep;
}

/**
 * @returns {{points: {t: number, full: boolean}[], days: number, count: number, fulls: number, every: number}}
 *   the backups that stay (newest first), how many days the picture covers
 */
export function preview(job, now = Date.now()) {
  const k = job.keep;
  const span = spanDays(k);
  const perDay = job.when === 'interval' ? 24 / Math.max(1, job.intervalHours) : Math.max(1, job.times.length || 1);
  const days = k.mode === 'all' ? 366 : k.mode === 'last' ? Math.min(1100, Math.ceil(k.last / perDay) + 2)
    : Math.min(1100, Math.max(7, Math.ceil(Math.max(span, k.newest / perDay)) + 1));
  const times = schedule(job.when, job.times, job.intervalHours, days, now);
  const keep = kept(times, k, now);
  const every = fullEveryDays(k);

  // which are full backups: the oldest of each chain, a new chain after "every" days (as BackupManager#make)
  const full = new Map();
  let lastFull = -Infinity;
  for (const t of [...times].reverse()) {
    const isFull = !job.incremental || t - lastFull >= every * D;
    if (isFull) lastFull = t;
    full.set(t, isFull ? t : lastFull);
  }
  if (job.incremental) for (const t of [...keep]) keep.add(full.get(t));
  const points = times.filter((t) => keep.has(t)).map((t) => ({ t, full: full.get(t) === t }));
  return { points, days, count: points.length, fulls: points.filter((p) => p.full).length, every };
}

/** Rough size of the kept backups from the job's last backups (null without any). */
export function estimate(result, backups, jobId, incremental) {
  const own = backups.filter((b) => b.job === jobId && !b.auto);
  const fulls = (own.length ? own : backups.filter((b) => !b.auto)).filter((b) => !b.base);
  if (!fulls.length) return null;
  const full = fulls.reduce((a, b) => (b.time > a.time ? b : a)).size;
  const deltas = own.filter((b) => b.base);
  const delta = deltas.length ? deltas.reduce((s, b) => s + b.size, 0) / deltas.length : full * 0.15;
  if (!incremental) return result.count * full;
  return result.fulls * full + (result.count - result.fulls) * delta;
}

/** Position 0..1 of an age on the time line: equal room for the first week, the month, the year and the rest. */
export function axis(days) {
  const stops = [0, ...[7, 31, 366].filter((m) => m < days), days];
  const n = stops.length - 1;
  const at = (age) => {
    for (let i = 0; i < n; i++) if (age <= stops[i + 1]) return (i + (age - stops[i]) / (stops[i + 1] - stops[i])) / n;
    return 1;
  };
  return { stops, at };
}
