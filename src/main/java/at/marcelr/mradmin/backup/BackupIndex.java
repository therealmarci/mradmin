package at.marcelr.mradmin.backup;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The list of made backups (stored document "backup-index"): where each one lies (one copy per target), its size and
 * checksum, which parts it holds, whether it is pinned. Thread-safe (synchronized).
 */
public final class BackupIndex {

    /** A part of a backup that can be restored on its own (see {@link Collector.Part}). */
    public record Part(String id, String kind, String label, List<String> paths, long bytes, long files) {
    }

    /**
     * @param auto made by MRadmin itself (e.g. before a restore) - goes by itself after a few days
     * @param base for an incremental backup: the full backup it builds on ("" = a full backup)
     */
    public record Backup(String id, String job, String jobName, long time, long size, long files, String sha256,
                         String trigger, String by, boolean pinned, String label, List<Part> parts,
                         Map<String, String> copies, long verified, boolean verifiedOk, int skipped, boolean auto,
                         String base) {

        Backup with(Map<String, String> newCopies) {
            return new Backup(id, job, jobName, time, size, files, sha256, trigger, by, pinned, label, parts, newCopies,
                    verified, verifiedOk, skipped, auto, base);
        }

        Backup pin(boolean on, String newLabel) {
            return new Backup(id, job, jobName, time, size, files, sha256, trigger, by, on, newLabel, parts, copies,
                    verified, verifiedOk, skipped, on ? false : auto, base);
        }

        Backup checked(long when, boolean ok) {
            return new Backup(id, job, jobName, time, size, files, sha256, trigger, by, pinned, label, parts, copies,
                    when, ok, skipped, auto, base);
        }

        public boolean incremental() {
            return base != null && !base.isEmpty();
        }
    }

    private final Map<String, Backup> backups = new LinkedHashMap<>();

    public synchronized void load(YamlConfiguration y) {
        backups.clear();
        ConfigurationSection all = y.getConfigurationSection("backups");
        if (all == null) {
            return;
        }
        for (String id : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(id);
            if (s == null) {
                continue;
            }
            List<Part> parts = new ArrayList<>();
            for (Map<?, ?> m : s.getMapList("parts")) {
                Object paths = m.get("paths");
                parts.add(new Part(String.valueOf(m.get("id")), String.valueOf(m.get("kind")),
                        m.get("label") == null ? "" : String.valueOf(m.get("label")),
                        paths instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of(),
                        m.get("bytes") instanceof Number n ? n.longValue() : 0,
                        m.get("files") instanceof Number n2 ? n2.longValue() : 0));
            }
            Map<String, String> copies = new LinkedHashMap<>();
            ConfigurationSection c = s.getConfigurationSection("copies");
            if (c != null) {
                for (String target : c.getKeys(false)) {
                    copies.put(target, c.getString(target, ""));
                }
            }
            backups.put(id, new Backup(id, s.getString("job", ""), s.getString("job-name", ""), s.getLong("time"),
                    s.getLong("size"), s.getLong("files"), s.getString("sha256", ""), s.getString("trigger", ""),
                    s.getString("by", ""), s.getBoolean("pinned"), s.getString("label", ""), parts, copies,
                    s.getLong("verified"), s.getBoolean("verified-ok"), s.getInt("skipped"), s.getBoolean("auto"),
                    s.getString("base", "")));
        }
    }

    public synchronized YamlConfiguration save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Backup b : backups.values()) {
            String p = "backups." + b.id() + ".";
            y.set(p + "job", b.job());
            y.set(p + "job-name", b.jobName());
            y.set(p + "time", b.time());
            y.set(p + "size", b.size());
            y.set(p + "files", b.files());
            y.set(p + "sha256", b.sha256());
            y.set(p + "trigger", b.trigger());
            y.set(p + "by", b.by());
            y.set(p + "pinned", b.pinned());
            y.set(p + "label", b.label());
            List<Map<String, Object>> parts = new ArrayList<>();
            for (Part part : b.parts()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", part.id());
                m.put("kind", part.kind());
                m.put("label", part.label());
                m.put("paths", part.paths());
                m.put("bytes", part.bytes());
                m.put("files", part.files());
                parts.add(m);
            }
            y.set(p + "parts", parts);
            for (Map.Entry<String, String> c : b.copies().entrySet()) {
                y.set(p + "copies." + c.getKey(), c.getValue());
            }
            y.set(p + "verified", b.verified());
            y.set(p + "verified-ok", b.verifiedOk());
            y.set(p + "skipped", b.skipped());
            y.set(p + "auto", b.auto());
            y.set(p + "base", b.base());
        }
        return y;
    }

    public synchronized void put(Backup b) {
        backups.put(b.id(), b);
    }

    public synchronized Backup get(String id) {
        return backups.get(id);
    }

    public synchronized void remove(String id) {
        backups.remove(id);
    }

    /** A copy is gone from a target; the backup goes once no copy is left. */
    public synchronized void removeCopy(String id, String target) {
        Backup b = backups.get(id);
        if (b == null) {
            return;
        }
        Map<String, String> copies = new LinkedHashMap<>(b.copies());
        copies.remove(target);
        if (copies.isEmpty()) {
            backups.remove(id);
        } else {
            backups.put(id, b.with(copies));
        }
    }

    public synchronized void pin(String id, boolean on, String label) {
        Backup b = backups.get(id);
        if (b != null) {
            backups.put(id, b.pin(on, label));
        }
    }

    public synchronized void checked(String id, boolean ok) {
        Backup b = backups.get(id);
        if (b != null) {
            backups.put(id, b.checked(System.currentTimeMillis(), ok));
        }
    }

    /** Newest first. */
    public synchronized List<Backup> all() {
        List<Backup> list = new ArrayList<>(backups.values());
        list.sort(Comparator.comparingLong(Backup::time).reversed());
        return list;
    }

    /** Newest successful backup of the job, or null. */
    public synchronized Backup last(String job) {
        Backup best = null;
        for (Backup b : backups.values()) {
            if (b.job().equals(job) && (best == null || b.time() > best.time())) {
                best = b;
            }
        }
        return best;
    }
}
