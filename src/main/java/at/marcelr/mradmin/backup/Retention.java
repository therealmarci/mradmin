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
 * Which backups of a job stay on a target (staggered like restic's --keep-hourly/daily/weekly/monthly): of each of the
 * last {@code hourly} hours that have a backup the newest stays, the same for days, weeks and months. Pinned backups
 * and the newest one always stay. Then the size limit of the target: the oldest go until it fits (never pinned ones,
 * never the newest). Without Bukkit, so it can be tested on its own.
 */
public final class Retention {

    /** How many hours, days, weeks and months keep a backup; 0 = none of that kind. */
    public record Policy(int hourly, int daily, int weekly, int monthly) {

        public static final Policy DEFAULT = new Policy(24, 7, 4, 6);

        public Policy {
            hourly = Math.max(0, hourly);
            daily = Math.max(0, daily);
            weekly = Math.max(0, weekly);
            monthly = Math.max(0, monthly);
        }
    }

    /** One backup on a target. */
    public record Item(String id, long time, long size, boolean pinned) {
    }

    private Retention() {
    }

    /**
     * @param items    the backups of one job on one target
     * @param maxBytes size limit of the target for this job (0 = none)
     * @return the ids that go
     */
    public static Set<String> remove(List<Item> items, Policy policy, long maxBytes, ZoneId zone) {
        List<Item> newest = new ArrayList<>(items);
        newest.sort(Comparator.comparingLong(Item::time).reversed());
        Set<String> keep = new HashSet<>();
        if (!newest.isEmpty()) {
            keep.add(newest.getFirst().id());
        }
        for (Item i : newest) {
            if (i.pinned()) {
                keep.add(i.id());
            }
        }
        bucket(newest, policy.hourly(), keep, t -> t.getYear() * 1_000_000L + t.getDayOfYear() * 100L + t.getHour(), zone);
        bucket(newest, policy.daily(), keep, t -> t.getYear() * 1000L + t.getDayOfYear(), zone);
        bucket(newest, policy.weekly(), keep, t -> t.get(IsoFields.WEEK_BASED_YEAR) * 100L
                + t.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), zone);
        bucket(newest, policy.monthly(), keep, t -> t.getYear() * 100L + t.getMonthValue(), zone);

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
            // oldest first, but never pinned ones and never the newest
            for (int n = newest.size() - 1; n > 0 && total > maxBytes; n--) {
                Item i = newest.get(n);
                if (!i.pinned() && remove.add(i.id())) {
                    total -= i.size();
                }
            }
        }
        return remove;
    }

    /** Keeps the newest backup of each of the last {@code count} buckets that have one. */
    private static void bucket(List<Item> newest, int count, Set<String> keep, Function<ZonedDateTime, Long> key, ZoneId zone) {
        if (count <= 0) {
            return;
        }
        Set<Long> seen = new HashSet<>();
        for (Item i : newest) {
            long k = key.apply(Instant.ofEpochMilli(i.time()).atZone(zone));
            if (seen.add(k)) {
                keep.add(i.id());
                if (seen.size() >= count) {
                    return;
                }
            }
        }
    }
}
