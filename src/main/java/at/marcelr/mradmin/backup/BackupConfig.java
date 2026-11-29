package at.marcelr.mradmin.backup;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * plugins/MRadmin/backups.yml: the backup jobs (what, when, to which targets) and the targets (where backups go). Edited
 * on the page Server -> Backups of the web interface; by hand it works too ({@code /mradmin reload} afterwards).
 * Without Bukkit apart from the YAML reader, so it can be tested on its own.
 */
public final class BackupConfig {

    /** Kinds of targets. */
    public static final List<String> TYPES = List.of("local", "sftp", "s3", "gdrive", "onedrive", "dropbox");
    /** Options of a target that are never sent to the browser (only replaced). */
    public static final Set<String> SECRETS = Set.of("password", "private-key", "passphrase", "secret-key",
            "client-secret", "refresh-token");
    /** Options per kind of target (everything else is dropped when saving). */
    public static final Map<String, List<String>> OPTIONS = Map.of(
            "local", List.of("path"),
            "sftp", List.of("host", "port", "user", "password", "private-key", "passphrase", "path", "host-key"),
            "s3", List.of("endpoint", "region", "bucket", "prefix", "access-key", "secret-key", "path-style"),
            "gdrive", List.of("client-id", "client-secret", "refresh-token", "account", "folder-id"),
            "onedrive", List.of("client-id", "tenant", "refresh-token", "account"),
            "dropbox", List.of("client-id", "refresh-token", "account"));
    /** Files that are compressed already (JARs, pictures, archives): put into the ZIP without packing again. */
    public static boolean compressed(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        int dot = n.lastIndexOf('.');
        return dot >= 0 && COMPRESSED.contains(n.substring(dot + 1));
    }

    // Not .mca: region files have lots of empty sectors and shrink a lot (measured: 164 MB stored vs. 46 MB packed).
    private static final Set<String> COMPRESSED = Set.of("jar", "zip", "gz", "tgz", "xz", "zst", "lz4", "bz2", "7z", "rar",
            "png", "jpg", "jpeg", "webp", "gif", "ogg", "mp3", "mp4", "woff2");

    /** Ids of jobs and targets: lower case, digits, "-" and "_". */
    public static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
    /** Excluded in every new job (rendered map pictures, logs, caches - all made again by themselves). */
    public static final List<String> DEFAULT_EXCLUDES = List.of("logs/", "*.lck", "plugins/.paper-remapped/",
            "plugins/squaremap/web/", "plugins/MRadmin/map-roof/", "plugins/MRadmin/items/", "plugins/bStats/");

    /** One place backups go. {@code options} per kind, see {@link #OPTIONS}. */
    public record Target(String id, String name, String type, Map<String, String> options, long maxBytes) {

        public String option(String key) {
            return options.getOrDefault(key, "");
        }
    }

    /**
     * What, when and where to. Worlds by their name, plugin folders by their name, server files as in
     * {@link Collector#SERVER_FILES}; {@code *} = all (also ones added later).
     */
    public record Job(String id, String name, boolean enabled, List<String> worlds, List<String> skipWorlds,
                      boolean plugins, List<String> pluginFolders, boolean pluginJars, boolean serverFiles,
                      List<String> serverFileList, List<String> exclude,
                      List<String> times, int intervalHours, boolean onlyIfPlayed, boolean beforeRestart,
                      boolean beforeUpdates, List<String> targets, Retention.Policy keep, boolean incremental) {

        public boolean allWorlds() {
            return worlds.contains("*");
        }

        public boolean includesWorld(String world) {
            return !skipWorlds.contains(world) && (allWorlds() || worlds.contains(world));
        }

        public boolean allPlugins() {
            return pluginFolders.contains("*");
        }

        public boolean includesPlugin(String folder) {
            return plugins && (allPlugins() || pluginFolders.contains(folder));
        }

        public boolean includesServerFile(String file) {
            return serverFiles && (serverFileList.contains("*") || serverFileList.contains(file));
        }
    }

    private final Map<String, Target> targets = new LinkedHashMap<>();
    private final Map<String, Job> jobs = new LinkedHashMap<>();

    public Map<String, Target> targets() {
        return targets;
    }

    public Map<String, Job> jobs() {
        return jobs;
    }

    /** A first job and a local target (folder "backups" next to the server). */
    public static BackupConfig defaults() {
        BackupConfig c = new BackupConfig();
        c.targets.put("local", new Target("local", "Local", "local", Map.of("path", "backups"), 0));
        c.jobs.put("server", new Job("server", "Server", true, List.of("*"), List.of("mrpvp_arenas"), true, List.of("*"),
                false, true, List.of("*"), DEFAULT_EXCLUDES, List.of("04:00"), 0, true, false, true, List.of("local"), Retention.Policy.DEFAULT,
                false));
        return c;
    }

    public static BackupConfig load(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            BackupConfig c = defaults();
            c.save(file);
            return c;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            y.loadFromString(text.startsWith("﻿") ? text.substring(1) : text);
        } catch (InvalidConfigurationException e) {
            throw new IOException("backups.yml is invalid: " + e.getMessage(), e);
        }
        return from(y);
    }

    static BackupConfig from(YamlConfiguration y) {
        BackupConfig c = new BackupConfig();
        ConfigurationSection ts = y.getConfigurationSection("targets");
        if (ts != null) {
            for (String id : ts.getKeys(false)) {
                ConfigurationSection s = ts.getConfigurationSection(id);
                if (s == null || !ID.matcher(id).matches()) {
                    continue;
                }
                String type = s.getString("type", "local");
                if (!TYPES.contains(type)) {
                    continue;
                }
                Map<String, String> options = new LinkedHashMap<>();
                for (String key : OPTIONS.get(type)) {
                    if (s.isSet(key)) {
                        options.put(key, String.valueOf(s.get(key)));
                    }
                }
                long max = Math.round(s.getDouble("max-size-gb", 0) * 1024 * 1024 * 1024);
                c.targets.put(id, new Target(id, s.getString("name", id), type, options, Math.max(0, max)));
            }
        }
        ConfigurationSection js = y.getConfigurationSection("jobs");
        if (js != null) {
            for (String id : js.getKeys(false)) {
                ConfigurationSection s = js.getConfigurationSection(id);
                if (s == null || !ID.matcher(id).matches()) {
                    continue;
                }
                List<String> times = new ArrayList<>();
                for (Object t : s.getList("times", List.of())) {
                    String time = time(t);
                    if (time != null && !times.contains(time)) {
                        times.add(time);
                    }
                }
                times.sort(null);
                Retention.Policy keep = new Retention.Policy(s.getString("keep.mode", Retention.RULES),
                        s.getInt("keep.last", 10), s.getInt("keep.all-days", 0), s.getInt("keep.hourly", 0),
                        s.getInt("keep.daily", 7), s.getInt("keep.weekly", 4), s.getInt("keep.monthly", 3),
                        s.getInt("keep.yearly", 0), s.getInt("keep.newest", 0));
                c.jobs.put(id, new Job(id, s.getString("name", id), s.getBoolean("enabled", true),
                        strings(s.getStringList("worlds")), strings(s.getStringList("skip-worlds")),
                        s.getBoolean("plugins", true), all(strings(s.getStringList("plugin-folders"))),
                        s.getBoolean("plugin-jars", false), s.getBoolean("server-files", true),
                        all(strings(s.getStringList("server-file-list"))), strings(s.getStringList("exclude")), List.copyOf(times),
                        Math.max(0, Math.min(168, s.getInt("interval-hours", 0))), s.getBoolean("only-if-played", true),
                        s.getBoolean("before-restart", false), s.getBoolean("before-updates", true),
                        strings(s.getStringList("targets")), keep, s.getBoolean("incremental", false)));
            }
        }
        return c;
    }

    /** An empty list (older files, nothing chosen) means all. */
    private static List<String> all(List<String> list) {
        return list.isEmpty() ? List.of("*") : list;
    }

    /** "4:30", "04:30" or a number YAML 1.1 read from an unquoted 4:30 (sexagesimal: 270) -> "04:30"; null if invalid. */
    static String time(Object value) {
        try {
            if (value instanceof Number n) {
                int minutes = n.intValue();
                return minutes < 0 || minutes >= 24 * 60 ? null : String.format("%02d:%02d", minutes / 60, minutes % 60);
            }
            String s = String.valueOf(value).strip();
            if (s.length() == 4) {
                s = "0" + s;
            }
            return LocalTime.parse(s).toString().substring(0, 5);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static List<String> strings(List<String> list) {
        return list.stream().map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
    }

    /** Writes the file (atomically; comments are made by MRadmin). */
    public void save(Path file) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of(
                "Backups of MRadmin: the targets (where backups go) and the jobs (what is backed up, when and where to).",
                "Edited in the web interface (Server -> Backups). By hand: run /mradmin reload afterwards.",
                "Passwords and tokens are stored here - keep this file private.",
                "",
                "targets.<id>: name, type (local | sftp | s3 | gdrive | onedrive | dropbox), max-size-gb (0 = no limit),",
                "  local: path (relative to the server folder or absolute)",
                "  sftp: host, port, user, password or private-key (+ passphrase), path, host-key (SHA256 fingerprint, set",
                "        when the first test is confirmed)",
                "  s3: endpoint, region, bucket, prefix, access-key, secret-key, path-style",
                "  gdrive / onedrive / dropbox: client-id (+ client-secret for Google, tenant for OneDrive); refresh-token",
                "        and account are set by \"Connect\" in the web interface",
                "jobs.<id>: name, enabled, worlds ([\"*\"] = all), skip-worlds, plugins, plugin-folders ([\"*\"] = all), plugin-jars,",
                "  server-files, server-file-list ([\"*\"] = all), exclude,",
                "  times (HH:MM) or interval-hours, only-if-played, before-restart, before-updates, targets,",
                "  keep (mode all | last | rules; last; all-days, hourly, daily, weekly, monthly, yearly = how many of them back;",
                "  newest = always the newest n), incremental (between full backups only changed files; MRadmin picks",
                "  when a full backup is due). Backups started by hand never go; backups before updates go after 48 hours."));
        for (Target t : targets.values()) {
            String p = "targets." + t.id() + ".";
            y.set(p + "name", t.name());
            y.set(p + "type", t.type());
            for (Map.Entry<String, String> o : t.options().entrySet()) {
                y.set(p + o.getKey(), o.getValue());
            }
            y.set(p + "max-size-gb", t.maxBytes() == 0 ? 0 : Math.round(t.maxBytes() * 100.0 / (1024L * 1024 * 1024)) / 100.0);
        }
        for (Job j : jobs.values()) {
            String p = "jobs." + j.id() + ".";
            y.set(p + "name", j.name());
            y.set(p + "enabled", j.enabled());
            y.set(p + "worlds", j.worlds());
            y.set(p + "skip-worlds", j.skipWorlds());
            y.set(p + "plugins", j.plugins());
            y.set(p + "plugin-folders", j.pluginFolders());
            y.set(p + "plugin-jars", j.pluginJars());
            y.set(p + "server-files", j.serverFiles());
            y.set(p + "server-file-list", j.serverFileList());
            y.set(p + "exclude", j.exclude());
            y.set(p + "times", j.times());
            y.set(p + "interval-hours", j.intervalHours());
            y.set(p + "only-if-played", j.onlyIfPlayed());
            y.set(p + "before-restart", j.beforeRestart());
            y.set(p + "before-updates", j.beforeUpdates());
            y.set(p + "targets", j.targets());
            Retention.Policy k = j.keep();
            y.set(p + "keep.mode", k.mode());
            y.set(p + "keep.last", k.last());
            y.set(p + "keep.all-days", k.allDays());
            y.set(p + "keep.hourly", k.hourly());
            y.set(p + "keep.daily", k.daily());
            y.set(p + "keep.weekly", k.weekly());
            y.set(p + "keep.monthly", k.monthly());
            y.set(p + "keep.yearly", k.yearly());
            y.set(p + "keep.newest", k.newest());
            y.set(p + "incremental", j.incremental());
        }
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, y.saveToString(), StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
