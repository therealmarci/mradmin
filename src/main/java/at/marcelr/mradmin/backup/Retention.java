package at.marcelr.mradmin.backup;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Which backups of a job stay on a target - built like Synology's retention: keep all, keep the last n, or rules
 * ("all backups of the last x days", "the newest of each hour/day/week/month/year for x of them", "always the newest
 * n"). The periods count back from now on the calendar. Kept (protected) backups and the newest one always stay. Then
 * the size limit of the target: the oldest go until it fits (never protected ones, never the newest). Without Bukkit,
 * so it can be tested on its own.
 */
public final class Retention {

    public static final String ALL = "all";
    public static final String LAST = "last";
    public static final String RULES = "rules";

    /**
     * @param mode    {@link #ALL}, {@link #LAST} or {@link #RULES}
     * @param last    for {@link #LAST}: how many backups stay
     * @param allDays rules: every backup of the last x days stays
     * @param hourly  rules: the newest of each hour for x hours (0 = rule off); the same for days, weeks, months, years
     * @param newest  rules: additionally always the newest x backups
     */
    public record Policy(String mode, int last, int allDays, int hourly, int daily, int weekly, int monthly, int yearly,
                         int newest) {

        public static final Policy DEFAULT = rules(0, 0, 7, 4, 3, 0, 0);

        public Policy {
            mode = ALL.equals(mode) || LAST.equals(mode) ? mode : RULES;
            last = clamp(last, 1);
            allDays = clamp(allDays, 0);
            hourly = clamp(hourly, 0);
            daily = clamp(daily, 0);
            weekly = clamp(weekly, 0);
            monthly = clamp(monthly, 0);
            yearly = clamp(yearly, 0);
            newest = clamp(newest, 0);
        }

        public static Policy rules(int allDays, int hourly, int daily, int weekly, int monthly, int yearly, int newest) {
            return new Policy(RULES, 10, allDays, hourly, daily, weekly, monthly, yearly, newest);
        }

        private static int clamp(int value, int min) {
            return Math.max(min, Math.min(1000, value));
        }

        /** How many days back the rules reach (for the full-backup interval of incremental jobs). */
        public double spanDays() {
            if (!RULES.equals(mode)) {
                return Double.POSITIVE_INFINITY;
            }
            return Math.max(Math.max(allDays, hourly / 24.0), Math.max(daily, Math.max(weekly * 7.0,
                    Math.max(monthly * 31.0, yearly * 366.0))));
        }

        /**
         * Days between two full backups of an incremental job, chosen by MRadmin: a week, shorter when the rules keep
         * less than two weeks (a chain needs its full backup as long as one of its parts stays).
         */
        public int fullEveryDays() {
            double span = spanDays();
            return span >= 14 ? 7 : (int) Math.max(1, Math.floor(span / 2));
        }
    }

    /**
     * One backup on a target.
     *
     * @param kept never removed by the policy or the size limit (pinned, started by hand, made by MRadmin itself)
     */
    public record Item(String id, long time, long size, boolean kept) {
    }

    private Retention() {
    }

    /**
     * @param items    the backups of one job on one target
     * @param maxBytes size limit of the target for this job (0 = none)
     * @param now      the moment the periods count back from
     * @return the ids that go
     */
    public static Set<String> remove(List<Item> items, Policy policy, long maxBytes, ZoneId zone, long now) {
        List<Item> newest = new ArrayList<>(items);
        newest.sort(Comparator.comparingLong(Item::time).reversed());
        List<Item> normal = newest.stream().filter(i -> !i.kept()).toList();
        Set<String> keep = new HashSet<>();
        if (!newest.isEmpty()) {
            keep.add(newest.getFirst().id());
        }
        for (Item i : newest) {
            if (i.kept()) {
                keep.add(i.id());
            }
        }
        ZonedDateTime at = Instant.ofEpochMilli(now).atZone(zone);
        switch (policy.mode()) {
            case ALL -> normal.forEach(i -> keep.add(i.id()));
            case LAST -> normal.stream().limit(policy.last()).forEach(i -> keep.add(i.id()));
            default -> {
                long allSince = at.minusDays(policy.allDays()).toInstant().toEpochMilli();
                for (Item i : normal) {
                    if (policy.allDays() > 0 && i.time() >= allSince) {
                        keep.add(i.id());
                    }
                }
                normal.stream().limit(policy.newest()).forEach(i -> keep.add(i.id()));
                bucket(normal, at.minusHours(policy.hourly()), policy.hourly(), keep,
                        t -> t.getYear() * 1_000_000L + t.getDayOfYear() * 100L + t.getHour(), zone);
                bucket(normal, at.minusDays(policy.daily()), policy.daily(), keep,
                        t -> t.getYear() * 1000L + t.getDayOfYear(), zone);
                bucket(normal, at.minusWeeks(policy.weekly()), policy.weekly(), keep,
                        t -> t.get(IsoFields.WEEK_BASED_YEAR) * 100L + t.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), zone);
                bucket(normal, at.minusMonths(policy.monthly()), policy.monthly(), keep,
                        t -> t.getYear() * 100L + t.getMonthValue(), zone);
                bucket(normal, at.minusYears(policy.yearly()), policy.yearly(), keep, t -> (long) t.getYear(), zone);
            }
        }

        Set<String> remove = new LinkedHashSet<>();
        for (Item i : newest) {
            if (!keep.contains(i.id())) {
                remove.add(i.id());
            }
        }
        if (maxBytes > 0) {
            long total = 0;
            for (Item i : newest) {
                if (!remove.contains(i.id())) {
                    total += i.size();
                }
            }
            // oldest first, but never protected ones and never the newest
            for (int n = newest.size() - 1; n > 0 && total > maxBytes; n--) {
                Item i = newest.get(n);
                if (!i.kept() && remove.add(i.id())) {
                    total -= i.size();
                }
            }
        }
        return remove;
    }

    /** Keeps the newest backup of each bucket (hour, day …) that lies after {@code since}. */
    private static void bucket(List<Item> newest, ZonedDateTime since, int count, Set<String> keep,
                               Function<ZonedDateTime, Long> key, ZoneId zone) {
        if (count <= 0) {
            return;
        }
        long from = since.toInstant().toEpochMilli();
        Set<Long> seen = new HashSet<>();
        for (Item i : newest) {
            if (i.time() < from) {
                return;
            }
            if (seen.add(key.apply(Instant.ofEpochMilli(i.time()).atZone(zone)))) {
                keep.add(i.id());
            }
        }
    }
}
