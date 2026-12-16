package at.marcelr.mradmin.backup;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Texts;
import at.marcelr.mradmin.backup.target.CloudLogin;
import at.marcelr.mradmin.backup.target.LocalTarget;
import at.marcelr.mradmin.backup.target.Target;
import at.marcelr.mradmin.player.Npcs;
import at.marcelr.mradmin.starter.Restore;
import at.marcelr.mradmin.starter.StarterFiles;
import at.marcelr.mradmin.web.push.PushService;
import com.google.gson.Gson;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * MRadmin's backups (replaces plugins like Backuper): jobs from backups.yml run on their times, before updates or
 * planned restarts, or by hand; each run is one complete ZIP that goes to every target of the job. Worlds are saved
 * first and their automatic saving stays off until their files are packed, so no half-written file ends up in the
 * ZIP. Everything but saving and switching the automatic saving runs on its own thread, one backup at a time.
 * Restoring is done by the starter while Paper is down ({@link Restore}).
 */
public final class BackupManager {

    /** What runs right now, for the web interface. */
    public record Progress(String job, String jobName, String trigger, String by, String phase, String target,
                           long done, long total, long started) {
    }

    /** A waiting run. */
    public record Request(String job, String trigger, String by) {
    }

    /** How the last run of a job went. */
    public record LastRun(long time, boolean ok, String error) {
    }

    public static final String CONFIG_FILE = "backups.yml";
    private static final String INDEX = "backup-index";
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Gson GSON = new Gson();
    /** Backups MRadmin makes itself (before a restore) go after this many days. */
    public static final int AUTO_KEEP_DAYS = 3;
    /** Backups before Paper or plugin updates: marked, outside the retention, gone after this many hours. */
    public static final int UPDATE_KEEP_HOURS = 48;
    /** At most this many file names of unreadable files in the log. */
    private static final int MAX_SKIPPED_LOGGED = 10;

    private final MRAdmin plugin;
    private final Path server;
    private final Path file;
    private final BackupIndex index = new BackupIndex();
    private final CloudLogin login;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MRadmin backup");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private final List<Request> queue = new CopyOnWriteArrayList<>();
    private final Map<String, LastRun> lastRuns = new ConcurrentHashMap<>();
    /** job -> epoch ms of the last planned slot that was started (times) */
    private final Map<String, Long> slots = new ConcurrentHashMap<>();
    /** job -> epoch ms the last run started (interval) */
    private final Map<String, Long> started = new ConcurrentHashMap<>();
    private volatile BackupConfig config = new BackupConfig();
    private volatile String configError;
    private volatile Progress progress;
    private volatile boolean cancel;
    private volatile long played;
    private volatile long holdingSince;
    private BukkitTask tick;
    private final AtomicLong done = new AtomicLong();
    private final java.util.concurrent.atomic.AtomicBoolean expiring = new java.util.concurrent.atomic.AtomicBoolean();

    public BackupManager(MRAdmin plugin) {
        this.plugin = plugin;
        this.server = plugin.getServer().getWorldContainer().getAbsoluteFile().toPath().normalize();
        this.file = plugin.getDataFolder().toPath().resolve(CONFIG_FILE);
        this.login = new CloudLogin(this::connected);
    }

    // ------------------------------------------------------------------ settings (config.yml, section backup)

    public boolean enabled() {
        return plugin.getConfig().getBoolean("backup.enabled", false);
    }

    private int level() {
        return Math.max(0, Math.min(9, plugin.getConfig().getInt("backup.compression-level", 6)));
    }

    private long packRate() {
        return Math.max(0, plugin.getConfig().getLong("backup.max-mb-per-second", 0)) * 1024 * 1024;
    }

    private long uploadRate() {
        return Math.max(0, plugin.getConfig().getLong("backup.upload-mb-per-second", 0)) * 1024 * 1024;
    }

    private long restartWaitMillis() {
        return Math.max(0, plugin.getConfig().getLong("backup.restart-wait-minutes", 10)) * 60_000L;
    }

    /** Where backups are packed when a job has no local target (and restores from remote targets are fetched). */
    private Path tempFolder() {
        String t = plugin.getConfig().getString("backup.temp-folder", "backups/.tmp");
        return server.resolve(t == null || t.isBlank() ? "backups/.tmp" : t.strip()).toAbsolutePath().normalize();
    }

    // ------------------------------------------------------------------ life cycle

    /** Loads backups.yml (made with a first job on first start) and the list of backups. */
    public void load() {
        YamlConfiguration y = plugin.storage().loadYaml(INDEX, plugin.getLogger());
        index.load(y);
        played = y.getLong("state.played");
        var s = y.getConfigurationSection("state.slots");
        if (s != null) {
            s.getKeys(false).forEach(k -> slots.put(k, s.getLong(k)));
        }
        var st = y.getConfigurationSection("state.started");
        if (st != null) {
            st.getKeys(false).forEach(k -> started.put(k, st.getLong(k)));
        }
        var lr = y.getConfigurationSection("state.last");
        if (lr != null) {
            for (String k : lr.getKeys(false)) {
                lastRuns.put(k, new LastRun(lr.getLong(k + ".time"), lr.getBoolean(k + ".ok"), lr.getString(k + ".error", "")));
            }
        }
        reloadConfig();
    }

    /** Reads backups.yml again (after /mradmin reload or changes by hand). */
    public void reloadConfig() {
        try {
            config = BackupConfig.load(file);
            configError = null;
        } catch (IOException e) {
            configError = e.getMessage();
            plugin.getLogger().severe("Backups: " + e.getMessage() + " - backups are paused until it is fixed.");
        }
    }

    public void start() {
        stopTimer();
        // every 20 seconds: planned times, intervals, who played
        tick = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 200L, 400L);
    }

    private void stopTimer() {
        if (tick != null) {
            tick.cancel();
            tick = null;
        }
    }

    /** Server goes down: a running backup is stopped (its part file goes), the automatic saving is on again. */
    public void stop() {
        stopTimer();
        cancel = true;
        queue.clear();
        worker.shutdown();
        try {
            if (!worker.awaitTermination(5, TimeUnit.SECONDS)) {
                worker.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        saveIndex();
    }

    // ------------------------------------------------------------------ state for the web interface

    public BackupConfig config() {
        return config;
    }

    public String configError() {
        return configError;
    }

    public BackupIndex index() {
        return index;
    }

    public CloudLogin login() {
        return login;
    }

    public Progress progress() {
        Progress p = progress;
        return p == null ? null : new Progress(p.job(), p.jobName(), p.trigger(), p.by(), p.phase(), p.target(),
                done.get(), p.total(), p.started());
    }

    public List<Request> queue() {
        return List.copyOf(queue);
    }

    public LastRun lastRun(String job) {
        return lastRuns.get(job);
    }

    /** When a job runs next by its times or interval (epoch ms), 0 = only by hand or on events. */
    public long next(BackupConfig.Job job) {
        if (!job.enabled()) {
            return 0;
        }
        ZonedDateTime now = ZonedDateTime.now(plugin.settings().zone());
        long best = 0;
        for (String time : job.times()) {
            ZonedDateTime slot = ZonedDateTime.of(LocalDate.now(now.getZone()), LocalTime.parse(time), now.getZone());
            if (!slot.isAfter(now)) {
                slot = slot.plusDays(1);
            }
            long at = slot.toInstant().toEpochMilli();
            if (best == 0 || at < best) {
                best = at;
            }
        }
        if (job.intervalHours() > 0) {
            long at = started.getOrDefault(job.id(), System.currentTimeMillis()) + job.intervalHours() * 3_600_000L;
            best = best == 0 ? at : Math.min(best, at);
        }
        return best;
    }

    public boolean busy() {
        return progress != null || !queue.isEmpty();
    }

    /** Whether the server may be restarted with the starter (restore needs it). */
    public boolean canRestore() {
        return plugin.starter().active();
    }

    // ------------------------------------------------------------------ planning (server thread)

    private void tick() {
        if (!Npcs.online().isEmpty()) {
            played = System.currentTimeMillis();
        }
        if (System.currentTimeMillis() - lastSpaceCheck > SPACE_CHECK_MS && configError == null) {
            lastSpaceCheck = System.currentTimeMillis();
            Thread.ofVirtual().name("MRadmin backup space check").start(() -> {
                try {
                    checkSpace();
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Backup space check failed: " + e.getMessage());
                }
            });
        }
        long nowMs0 = System.currentTimeMillis();
        if (index.all().stream().anyMatch(b -> expired(b, nowMs0)) && expiring.compareAndSet(false, true)) {
            worker.execute(() -> {
                try {
                    for (BackupIndex.Backup b : index.all()) {
                        if (expired(b, nowMs0)) {
                            try {
                                delete(b.id());
                                plugin.getLogger().info("Automatic backup " + b.id() + " deleted (" + b.trigger() + ", expired).");
                            } catch (IOException e) {
                                plugin.getLogger().warning("Could not delete automatic backup " + b.id() + ": " + e.getMessage());
                            }
                        }
                    }
                } finally {
                    expiring.set(false);
                }
            });
        }
        if (!enabled() || configError != null) {
            return;
        }
        ZonedDateTime now = ZonedDateTime.now(plugin.settings().zone());
        long nowMs = now.toInstant().toEpochMilli();
        for (BackupConfig.Job job : config.jobs().values()) {
            if (!job.enabled()) {
                continue;
            }
            boolean due = false;
            for (String time : job.times()) {
                ZonedDateTime slot = ZonedDateTime.of(now.toLocalDate(), LocalTime.parse(time), now.getZone());
                long at = slot.toInstant().toEpochMilli();
                // within 10 minutes after the time (a server that was down at that time does not catch up hours later)
                if (nowMs >= at && nowMs < at + 600_000 && slots.getOrDefault(job.id(), 0L) < at) {
                    slots.put(job.id(), at);
                    due = true;
                }
            }
            if (job.intervalHours() > 0) {
                long last = started.computeIfAbsent(job.id(), k -> nowMs);
                if (nowMs - last >= job.intervalHours() * 3_600_000L) {
                    due = true;
                }
            }
            if (!due) {
                continue;
            }
            LastRun last = lastRuns.get(job.id());
            if (job.onlyIfPlayed() && last != null && last.ok() && played < last.time()) {
                started.put(job.id(), nowMs);
                plugin.getLogger().info("Backup '" + job.id() + "' skipped - nobody was online since the last one.");
                notice(PushService.LOW, null, "backup-skipped", "job", job.name());
                saveIndex();
                continue;
            }
            run(job.id(), "schedule", "schedule");
        }
    }

    /** Before an update is installed (plugin or Paper downloaded): the jobs that want it, at most once an hour. */
    public void beforeUpdate() {
        if (!enabled() || configError != null) {
            return;
        }
        for (BackupConfig.Job job : config.jobs().values()) {
            LastRun last = lastRuns.get(job.id());
            if (job.enabled() && job.beforeUpdates() && (last == null || System.currentTimeMillis() - last.time() > 3_600_000L)) {
                run(job.id(), "update", "update");
            }
        }
    }

    /** A planned restart counts down: the jobs that want a backup before it. */
    public void beforeRestart() {
        if (!enabled() || configError != null) {
            return;
        }
        for (BackupConfig.Job job : config.jobs().values()) {
            if (job.enabled() && job.beforeRestart()) {
                run(job.id(), "restart", "restart");
            }
        }
    }

    /**
     * The countdown of a restart ended: hold it while a backup runs (a stop would save the worlds into the files
     * being packed), at most {@code backup.restart-wait-minutes}; then the backup is stopped.
     *
     * @return true = wait a moment longer
     */
    public boolean holdRestart() {
        if (!busy()) {
            holdingSince = 0;
            return false;
        }
        long now = System.currentTimeMillis();
        if (holdingSince == 0) {
            holdingSince = now;
            plugin.getLogger().info("A backup is still running - the restart waits for it (at most "
                    + Texts.duration(restartWaitMillis()) + ").");
            plugin.messages().broadcast("backup-restart-waiting");
            return true;
        }
        if (now - holdingSince < restartWaitMillis()) {
            return true;
        }
        plugin.getLogger().warning("The backup took too long - stopped, the restart goes on.");
        queue.clear();
        cancel = true;
        holdingSince = 0;
        return false;
    }

    // ------------------------------------------------------------------ running

    /**
     * Queues a run of the job.
     *
     * @return false if the job does not exist or already waits or runs
     */
    public boolean run(String jobId, String trigger, String by) {
        BackupConfig.Job job = config.jobs().get(jobId);
        if (job == null || configError != null) {
            return false;
        }
        Progress p = progress;
        if ((p != null && p.job().equals(jobId)) || queue.stream().anyMatch(r -> r.job().equals(jobId))) {
            return false;
        }
        queue.add(new Request(jobId, trigger, by));
        worker.execute(this::next);
        return true;
    }

    /** Stops the running backup and empties the queue. */
    public boolean cancel() {
        boolean any = busy();
        queue.clear();
        cancel = true;
        return any;
    }

    private void next() {
        if (queue.isEmpty()) {
            return;
        }
        Request r = queue.removeFirst();
        BackupConfig.Job job = config.jobs().get(r.job());
        if (job == null) {
            return;
        }
        started.put(job.id(), System.currentTimeMillis());
        cancel = false;
        notice(PushService.LOW, null, "backup-started", "job", job.name(),
                "trigger", plugin.messages().server(() -> plugin.messages().plain("backup-trigger-" + r.trigger())));
        try {
            BackupIndex.Backup b = make(job, r.trigger(), r.by(), UPDATE.equals(r.trigger()), "");
            lastRuns.put(job.id(), new LastRun(System.currentTimeMillis(), true, ""));
            plugin.notices().resolve("backup:" + job.id());
            String where = String.join(", ", b.copies().keySet().stream().map(this::targetName).toList());
            plugin.getLogger().info("Backup '" + job.id() + "' done: " + size(b.size()) + " to " + where + ".");
            plugin.discord().log("backup-done", "job", job.name(), "size", size(b.size()), "targets", where,
                    "time", Texts.duration(System.currentTimeMillis() - b.time()));
            notice(PushService.MEDIUM, null, "backup-done", "job", job.name(), "size", size(b.size()), "targets", where);
        } catch (PartlyFailed e) {
            lastRuns.put(job.id(), new LastRun(System.currentTimeMillis(), false, e.getMessage()));
            fail(job, e.getMessage());
        } catch (Throttle.Cancelled e) {
            lastRuns.put(job.id(), new LastRun(System.currentTimeMillis(), false, "cancelled"));
            plugin.getLogger().warning("Backup '" + job.id() + "' was stopped.");
        } catch (IOException | RuntimeException e) {
            lastRuns.put(job.id(), new LastRun(System.currentTimeMillis(), false, String.valueOf(e.getMessage())));
            fail(job, String.valueOf(e.getMessage()));
        } finally {
            progress = null;
            saveIndex();
        }
    }

    private void fail(BackupConfig.Job job, String reason) {
        plugin.getLogger().warning("Backup '" + job.id() + "' failed: " + reason);
        plugin.discord().log("backup-failed", "job", job.name(), "reason", reason);
        notice(PushService.HIGH, "backup:" + job.id(), "backup-failed", "job", job.name(), "reason", reason);
    }

    /** A team notice of the kind "backup" (inbox, push, game line - as far as each member's level reaches). */
    private void notice(int level, String ref, String text, Object... placeholders) {
        plugin.pushLevel("backup", level, ref, text, "/admin/server/backups", placeholders);
    }

    /** Some targets failed - the backup exists, but not everywhere. */
    private static final class PartlyFailed extends IOException {
        PartlyFailed(String message) {
            super(message);
        }
    }

    private static final String MANUAL = "manual";
    private static final String UPDATE = "update";

    /**
     * When a backup MRadmin made itself goes by itself (0 = never by itself): before an update after
     * {@link #UPDATE_KEEP_HOURS} hours, before a restore after {@link #AUTO_KEEP_DAYS} days. Pinned ones stay.
     */
    public long expiresAt(BackupIndex.Backup b) {
        if (!b.auto() || b.pinned()) {
            return 0;
        }
        return b.time() + (UPDATE.equals(b.trigger()) ? UPDATE_KEEP_HOURS * 3_600_000L : AUTO_KEEP_DAYS * 86_400_000L);
    }

    private boolean expired(BackupIndex.Backup b, long now) {
        long at = expiresAt(b);
        return at > 0 && at < now;
    }

    private String targetName(String id) {
        BackupConfig.Target t = config.targets().get(id);
        return t == null ? id : t.name();
    }

    /**
     * Makes one backup of the job: save the worlds, pack, store at all targets, clean up old ones.
     *
     * @param auto a backup MRadmin makes itself (before a restore): marked, gone after {@link #AUTO_KEEP_DAYS} days, no
     *             clean-up of the job's other backups, always complete
     */
    private BackupIndex.Backup make(BackupConfig.Job job, String trigger, String by, boolean auto, String label)
            throws IOException {
        long begin = System.currentTimeMillis();
        String id = job.id() + "-" + NAME.format(Instant.ofEpochMilli(begin).atZone(plugin.settings().zone()));
        String name = id + ".zip";
        done.set(0);
        progress = new Progress(job.id(), job.name(), trigger, by, "saving", "", 0, 0, begin);

        List<BackupConfig.Target> targets = new ArrayList<>();
        for (String t : job.targets()) {
            BackupConfig.Target target = config.targets().get(t);
            if (target != null) {
                targets.add(target);
            }
        }
        if (targets.isEmpty()) {
            throw new IOException("the job has no target");
        }
        BackupConfig.Target local = targets.stream().filter(t -> t.type().equals("local")).findFirst().orElse(null);
        Path packFolder = local != null ? ((LocalTarget) target(local)).folder() : tempFolder();
        Files.createDirectories(packFolder);

        // worlds: save now, automatic saving off until their files are packed (server thread)
        List<Collector.World> worlds;
        Map<String, Boolean> autosave = new LinkedHashMap<>();
        try {
            worlds = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                List<Collector.World> list = new ArrayList<>();
                boolean any = false;
                for (World w : Bukkit.getWorlds()) {
                    if (job.includesWorld(w.getName())) {
                        any = true;
                    }
                }
                if (any) {
                    Bukkit.savePlayers();
                }
                for (World w : Bukkit.getWorlds()) {
                    Path folder = w.getWorldFolder().toPath().toAbsolutePath().normalize();
                    list.add(new Collector.World(w.getName(), folder, saveFolder(folder)));
                    if (job.includesWorld(w.getName())) {
                        autosave.put(w.getName(), w.isAutoSave());
                        w.setAutoSave(false);
                        w.save(true);
                    }
                }
                return list;
            }).get(5, TimeUnit.MINUTES);
        } catch (Exception e) {
            restoreAutosave(autosave);
            throw new IOException("could not save the worlds: " + e.getMessage(), e);
        }

        // incremental: only what changed since the job's last full backup (while it is younger than the interval Retention.Policy#fullEveryDays picks)
        BackupIndex.Backup base = null;
        Map<String, long[]> baseFiles = null;
        if (job.incremental() && !auto) {
            long limit = begin - job.keep().fullEveryDays() * 86_400_000L;
            base = index.all().stream().filter(x -> x.job().equals(job.id()) && !x.incremental() && !x.auto()
                    && x.time() > limit && Files.isRegularFile(stateFile(x.id()))).findFirst().orElse(null);
            if (base != null) {
                baseFiles = readState(base.id());
                if (baseFiles == null) {
                    base = null;
                }
            }
        }
        List<String> removed = new ArrayList<>();
        int packed = 0;

        Path part = packFolder.resolve(name + ".mradmin-part");
        Path out = packFolder.resolve(name);
        Collector.Result content;
        String sha;
        int skipped = 0;
        try {
            List<String> excluded = new ArrayList<>();
            for (BackupConfig.Target t : config.targets().values()) {
                if (t.type().equals("local")) {
                    String rel = Collector.rel(server, ((LocalTarget) target(t)).folder());
                    if (rel != null && !rel.isEmpty()) {
                        excluded.add(rel + "/");
                    }
                }
            }
            String temp = Collector.rel(server, tempFolder());
            if (temp != null && !temp.isEmpty()) {
                excluded.add(temp + "/");
            }
            content = Collector.collect(server, plugin.getDataFolder().getParentFile().toPath(), worlds, job, excluded);
            long free = Files.getFileStore(packFolder).getUsableSpace();
            if (free > 0 && free < content.bytes() + 64L * 1024 * 1024) {
                throw new IOException("not enough free space for the backup (needs up to " + size(content.bytes())
                        + ", " + size(free) + " free)");
            }
            progress = new Progress(job.id(), job.name(), trigger, by, "packing", "", 0, content.bytes(), begin);
            Set<String> worldPaths = new java.util.HashSet<>();
            for (Collector.Part p : content.parts()) {
                if (p.kind().startsWith("world")) {
                    worldPaths.addAll(p.paths());
                }
            }
            List<Collector.Entry> worldEntries = new ArrayList<>();
            List<Collector.Entry> otherEntries = new ArrayList<>();
            if (baseFiles != null) {
                java.util.Set<String> now = new java.util.HashSet<>();
                for (Collector.Entry e : content.entries()) {
                    now.add(e.name());
                }
                for (String gone : baseFiles.keySet()) {
                    if (!now.contains(gone)) {
                        removed.add(gone);
                    }
                }
            }
            for (Collector.Entry e : content.entries()) {
                if (baseFiles != null) {
                    long[] was = baseFiles.get(e.name());
                    if (was != null && was[0] == e.size() && was[1] == e.time()) {
                        continue;
                    }
                }
                (worldPaths.stream().anyMatch(p -> p.endsWith("/") ? e.name().startsWith(p) : e.name().equals(p))
                        ? worldEntries : otherEntries).add(e);
            }
            List<String> unreadable = new ArrayList<>();
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (OutputStream fileOut = Files.newOutputStream(part);
                 DigestOutputStream digest = new DigestOutputStream(new java.io.BufferedOutputStream(fileOut, 1 << 16), md);
                 ZipOutputStream zip = new ZipOutputStream(digest)) {
                zip.setLevel(level());
                for (Collector.Entry e : worldEntries) {
                    pack(zip, e, unreadable);
                }
                // the worlds are in the ZIP - saving goes on as usual
                restoreAutosave(autosave);
                for (Collector.Entry e : otherEntries) {
                    pack(zip, e, unreadable);
                }
                Map<String, Object> manifest = new LinkedHashMap<>();
                manifest.put("format", 1);
                manifest.put("id", id);
                manifest.put("job", job.id());
                manifest.put("time", begin);
                manifest.put("minecraft", Bukkit.getMinecraftVersion());
                manifest.put("mradmin", plugin.getPluginMeta().getVersion());
                manifest.put("parts", content.parts());
                manifest.put("unreadable", unreadable);
                if (base != null) {
                    manifest.put("base", base.id());
                    manifest.put("removed", removed);
                }
                zip.putNextEntry(new ZipEntry("mradmin-backup.json"));
                zip.write(GSON.toJson(manifest).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            skipped = unreadable.size();
            packed = worldEntries.size() + otherEntries.size() - skipped;
            if (job.incremental() && base == null && !auto) {
                // the base of the next incremental backups: what this full backup holds
                writeState(id, content.entries());
            }
            if (skipped > 0) {
                plugin.getLogger().warning("Backup '" + job.id() + "': " + skipped + " files could not be read and are missing: "
                        + String.join(", ", unreadable.subList(0, Math.min(MAX_SKIPPED_LOGGED, skipped)))
                        + (skipped > MAX_SKIPPED_LOGGED ? " ..." : ""));
            }
            sha = HexFormat.of().formatHex(md.digest());
            Files.move(part, out, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(part);
            throw e;
        } finally {
            restoreAutosave(autosave);
        }

        // store at the targets
        long size = Files.size(out);
        Map<String, String> copies = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        if (local != null) {
            copies.put(local.id(), name);
        }
        for (BackupConfig.Target t : targets) {
            if (t == local) {
                continue;
            }
            progress = new Progress(job.id(), job.name(), trigger, by, "uploading", t.name(), 0, size, begin);
            done.set(0);
            try {
                String ref = target(t).upload(new Target.Source() {
                    @Override
                    public long size() {
                        return size;
                    }

                    @Override
                    public InputStream open() throws IOException {
                        return new Throttle(Files.newInputStream(out), uploadRate(), done, () -> cancel);
                    }
                }, name);
                copies.put(t.id(), ref);
            } catch (Throttle.Cancelled c) {
                throw c;
            } catch (IOException | RuntimeException e) {
                errors.add(t.name() + ": " + e.getMessage());
            }
        }
        if (local == null) {
            Files.deleteIfExists(out);
        }
        if (copies.isEmpty()) {
            throw new IOException(String.join("; ", errors));
        }
        List<BackupIndex.Part> parts = new ArrayList<>();
        for (Collector.Part p : content.parts()) {
            long bytes = 0;
            long files = 0;
            for (Collector.Entry e : content.entries()) {
                if (p.paths().stream().anyMatch(x -> x.endsWith("/") ? e.name().startsWith(x) : e.name().equals(x))) {
                    bytes += e.size();
                    files++;
                }
            }
            parts.add(new BackupIndex.Part(p.id(), p.kind(), p.label(), p.paths(), bytes, files));
        }
        BackupIndex.Backup b = new BackupIndex.Backup(id, job.id(), job.name(), begin, size, packed,
                sha, trigger, by, false, label, parts, copies, 0, false, skipped, auto, base == null ? "" : base.id());
        index.put(b);
        saveIndex();

        if (!auto) {
            // a backup before a restore leaves everything else as it is
            progress = new Progress(job.id(), job.name(), trigger, by, "cleanup", "", 0, 0, begin);
            cleanup(job);
        }
        if (!errors.isEmpty()) {
            throw new PartlyFailed(String.join("; ", errors));
        }
        return b;
    }

    private void pack(ZipOutputStream zip, Collector.Entry e, List<String> unreadable) throws IOException {
        InputStream in;
        try {
            in = Files.newInputStream(e.source());
        } catch (IOException ex) {
            unreadable.add(e.name());
            return;
        }
        try (InputStream t = new Throttle(in, packRate(), done, () -> cancel)) {
            ZipEntry entry = new ZipEntry(e.name());
            try {
                entry.setLastModifiedTime(Files.getLastModifiedTime(e.source()));
            } catch (IOException ignored) {
                // time is a nice-to-have
            }
            // worlds, JARs, pictures are compressed already - packing them again costs time and saves next to nothing
            zip.setLevel(BackupConfig.compressed(e.name()) ? 0 : level());
            zip.putNextEntry(entry);
            try {
                t.transferTo(zip);
            } catch (Throttle.Cancelled c) {
                throw c;
            } catch (IOException ex) {
                // locked part-way (Windows) - the entry stays, but is incomplete; name it
                unreadable.add(e.name());
            }
            zip.closeEntry();
        }
    }

    private void restoreAutosave(Map<String, Boolean> autosave) {
        if (autosave.isEmpty()) {
            return;
        }
        Map<String, Boolean> copy = new LinkedHashMap<>(autosave);
        autosave.clear();
        Runnable on = () -> copy.forEach((name, was) -> {
            World w = Bukkit.getWorld(name);
            if (w != null) {
                w.setAutoSave(was);
            }
        });
        if (Bukkit.isPrimaryThread()) {
            on.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, on);
        }
    }

    /** The folder with level.dat above a world's folder (Minecraft 26: worlds lie in world/dimensions/...). */
    static Path saveFolder(Path folder) {
        Path p = folder;
        for (int i = 0; i < 5 && p != null; i++, p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("level.dat"))) {
                return p;
            }
        }
        return folder;
    }

    /** Old backups of the job go at every target (see {@link Retention}). */
    private void cleanup(BackupConfig.Job job) {
        int removed = 0;
        for (String targetId : job.targets()) {
            BackupConfig.Target t = config.targets().get(targetId);
            if (t == null) {
                continue;
            }
            List<Retention.Item> items = new ArrayList<>();
            for (BackupIndex.Backup b : index.all()) {
                if (b.job().equals(job.id()) && b.copies().containsKey(targetId)) {
                    items.add(new Retention.Item(b.id(), b.time(), b.size(), b.pinned() || b.auto()
                            || MANUAL.equals(b.trigger())));
                }
            }
            java.util.Set<String> gone = new java.util.LinkedHashSet<>(Retention.remove(items, job.keep(), t.maxBytes(),
                    plugin.settings().zone(), System.currentTimeMillis()));
            for (BackupIndex.Backup b : index.all()) {
                if (b.incremental() && b.copies().containsKey(targetId) && !gone.contains(b.id())) {
                    gone.remove(b.base());
                }
            }
            for (String id : gone) {
                BackupIndex.Backup b = index.get(id);
                try {
                    target(t).delete(b.copies().get(targetId));
                    index.removeCopy(id, targetId);
                    if (index.get(id) == null) {
                        Files.deleteIfExists(stateFile(id));
                    }
                    removed++;
                } catch (IOException | RuntimeException e) {
                    plugin.getLogger().warning("Could not delete old backup " + id + " at " + t.name() + ": " + e.getMessage());
                }
            }
        }
        saveIndex();
        if (removed > 0) {
            notice(PushService.LOW, null, "backup-cleaned", "job", job.name(), "count", removed);
        }
    }

    private Target target(BackupConfig.Target t) {
        return Target.of(t, server, login);
    }

    // ------------------------------------------------------------------ single backups (web interface)

    /** Deletes a backup at all targets - a full backup together with the incremental ones built on it. */
    public void delete(String id) throws IOException {
        BackupIndex.Backup b = index.get(id);
        if (b == null) {
            return;
        }
        for (BackupIndex.Backup x : index.all()) {
            if (id.equals(x.base())) {
                delete(x.id());
            }
        }
        Files.deleteIfExists(stateFile(id));
        List<String> errors = new ArrayList<>();
        for (Map.Entry<String, String> c : b.copies().entrySet()) {
            BackupConfig.Target t = config.targets().get(c.getKey());
            try {
                if (t != null) {
                    target(t).delete(c.getValue());
                }
                index.removeCopy(id, c.getKey());
            } catch (IOException | RuntimeException e) {
                errors.add((t == null ? c.getKey() : t.name()) + ": " + e.getMessage());
            }
        }
        saveIndex();
        if (!errors.isEmpty()) {
            throw new IOException(String.join("; ", errors));
        }
    }

    public void pin(String id, boolean on, String label) {
        index.pin(id, on, label == null ? "" : label.strip());
        saveIndex();
    }

    /** Writes the backup (from the target {@code targetId}, null = the first that has it) to {@code out}. */
    public void download(String id, String targetId, OutputStream out) throws IOException {
        BackupIndex.Backup b = index.get(id);
        if (b == null) {
            throw new IOException("no such backup");
        }
        String tid = targetId != null && b.copies().containsKey(targetId) ? targetId : b.copies().keySet().iterator().next();
        BackupConfig.Target t = config.targets().get(tid);
        if (t == null) {
            throw new IOException("the target of this backup is gone");
        }
        target(t).download(b.copies().get(tid), out);
    }

    /** The backup as a file on this machine: the local copy, otherwise fetched into the temporary folder. */
    private Path localCopy(BackupIndex.Backup b) throws IOException {
        for (Map.Entry<String, String> c : b.copies().entrySet()) {
            BackupConfig.Target t = config.targets().get(c.getKey());
            if (t != null) {
                Path p = target(t).localFile(c.getValue());
                if (p != null) {
                    return p;
                }
            }
        }
        Path folder = tempFolder();
        Files.createDirectories(folder);
        Path p = folder.resolve("fetched-" + b.id() + ".zip");
        if (Files.isRegularFile(p) && Restore.sha256(p).equalsIgnoreCase(b.sha256())) {
            return p;
        }
        Path part = folder.resolve("fetched-" + b.id() + ".zip.mradmin-part");
        try (OutputStream o = Files.newOutputStream(part)) {
            download(b.id(), null, o);
        }
        Files.move(part, p, StandardCopyOption.REPLACE_EXISTING);
        return p;
    }

    /** Checks a backup in the background: checksum of the file and every entry of the ZIP. */
    public void verify(String id, String by) {
        worker.execute(() -> {
            BackupIndex.Backup b = index.get(id);
            if (b == null) {
                return;
            }
            progress = new Progress(b.job(), b.jobName(), "verify", by, "verifying", "", 0, b.size(), System.currentTimeMillis());
            done.set(0);
            boolean ok;
            String reason = "";
            try {
                Path p = localCopy(b);
                ok = Restore.sha256(p).equalsIgnoreCase(b.sha256());
                if (!ok) {
                    reason = "checksum differs";
                } else {
                    try (InputStream in = new Throttle(Files.newInputStream(p), 0, done, () -> cancel);
                         ZipInputStream z = new ZipInputStream(in)) {
                        while (z.getNextEntry() != null) {
                            z.transferTo(OutputStream.nullOutputStream());
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                ok = false;
                reason = String.valueOf(e.getMessage());
            } finally {
                progress = null;
            }
            index.checked(id, ok);
            saveIndex();
            plugin.getLogger().info("Backup " + id + " checked: " + (ok ? "ok" : "BROKEN (" + reason + ")"));
            if (!ok) {
                plugin.discord().log("backup-broken", "backup", id, "reason", reason);
                notice(PushService.HIGH, null, "backup-broken", "backup", id, "reason", reason);
            } else {
                notice(PushService.LOW, null, "backup-checked", "backup", id);
            }
        });
    }

    // ------------------------------------------------------------------ incremental backups

    /** What a full backup of an incremental job holds (path, size, time of change) - the base of the next ones. */
    private Path stateFile(String id) {
        return plugin.getDataFolder().toPath().resolve("backup-state").resolve(id + ".txt.gz");
    }

    private void writeState(String id, List<Collector.Entry> entries) throws IOException {
        Path file = stateFile(id);
        Files.createDirectories(file.getParent());
        try (var out = new java.io.PrintWriter(new java.io.OutputStreamWriter(
                new java.util.zip.GZIPOutputStream(Files.newOutputStream(file)), java.nio.charset.StandardCharsets.UTF_8))) {
            for (Collector.Entry e : entries) {
                out.print(e.name() + "\t" + e.size() + "\t" + e.time() + "\n");
            }
        }
    }

    private Map<String, long[]> readState(String id) {
        Map<String, long[]> files = new java.util.HashMap<>();
        try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.util.zip.GZIPInputStream(Files.newInputStream(stateFile(id))), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] p = line.split("\t");
                if (p.length == 3) {
                    files.put(p[0], new long[]{Long.parseLong(p[1]), Long.parseLong(p[2])});
                }
            }
            return files;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The files an incremental backup says are gone since its full backup (from its mradmin-backup.json). */
    private static List<String> removedIn(Path zip) throws IOException {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip.toFile())) {
            ZipEntry e = z.getEntry("mradmin-backup.json");
            if (e == null) {
                return List.of();
            }
            try (InputStream in = z.getInputStream(e)) {
                var json = com.google.gson.JsonParser.parseString(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject();
                List<String> list = new ArrayList<>();
                if (json.has("removed")) {
                    json.getAsJsonArray("removed").forEach(x -> list.add(x.getAsString()));
                }
                return list;
            }
        }
    }

    // ------------------------------------------------------------------ content

    /** A file in a backup: its path in the ZIP, size and time of change. */
    public record FileEntry(String name, long size, long time) {
    }

    /** The file lists of the last few backups looked at (reading a ZIP's directory is quick, but not free). */
    private final Map<String, List<FileEntry>> entryCache = java.util.Collections.synchronizedMap(
            new LinkedHashMap<>(4, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<FileEntry>> eldest) {
                    return size() > 3;
                }
            });

    /** The files of a backup that lies on this machine; null if it only lies at remote targets. */
    public List<FileEntry> entries(String id) throws IOException {
        List<FileEntry> cached = entryCache.get(id);
        if (cached != null) {
            return cached;
        }
        BackupIndex.Backup b = index.get(id);
        if (b == null) {
            throw new IOException("no such backup");
        }
        Path local = null;
        for (Map.Entry<String, String> c : b.copies().entrySet()) {
            BackupConfig.Target t = config.targets().get(c.getKey());
            if (t != null && (local = target(t).localFile(c.getValue())) != null) {
                break;
            }
        }
        if (local == null) {
            return null;
        }
        List<FileEntry> list = new ArrayList<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(local.toFile())) {
            var all = zip.entries();
            while (all.hasMoreElements()) {
                ZipEntry e = all.nextElement();
                if (!e.isDirectory() && !e.getName().equals("mradmin-backup.json")) {
                    list.add(new FileEntry(e.getName(), e.getSize(), e.getTime()));
                }
            }
        }
        list = List.copyOf(list);
        entryCache.put(id, list);
        return list;
    }

    // ------------------------------------------------------------------ restore

    /**
     * The backup folders inside the server folder (local targets and the temp folder), relative with "/" at the end -
     * left out of the copy before a Minecraft upgrade.
     */
    public List<String> localFolders() {
        List<String> list = new ArrayList<>(keep());
        list.removeIf(p -> p.startsWith("plugins/MRadmin/"));
        return list;
    }

    /** Paths never touched by a restore (the starter, the backup settings and list, the backups themselves). */
    private List<String> keep() {
        List<String> keep = new ArrayList<>(List.of("plugins/MRadmin/starter/", "plugins/MRadmin/" + CONFIG_FILE,
                "plugins/MRadmin/" + INDEX + ".yml", "plugins/MRadmin/backup-state/"));
        for (BackupConfig.Target t : config.targets().values()) {
            if (t.type().equals("local")) {
                String rel = Collector.rel(server, ((LocalTarget) target(t)).folder());
                if (rel != null && !rel.isEmpty()) {
                    keep.add(rel + "/");
                }
            }
        }
        String temp = Collector.rel(server, tempFolder());
        if (temp != null && !temp.isEmpty()) {
            keep.add(temp + "/");
        }
        return keep;
    }

    /**
     * Orders a restore: makes a pinned backup of what is there now ("before restore"), gets the ZIP onto this machine,
     * writes the order for the starter and restarts the server after {@code delayMillis}. Runs in the background;
     * {@code done} gets null on success, otherwise the reason.
     */
    public void restore(String id, List<String> partIds, long delayMillis, String by, java.util.function.Consumer<String> done) {
        worker.execute(() -> {
            String error = null;
            try {
                BackupIndex.Backup b = index.get(id);
                if (b == null) {
                    throw new IOException("no such backup");
                }
                if (!canRestore()) {
                    throw new IOException("restoring needs the starter (mrserver)");
                }
                List<String> paths = new ArrayList<>();
                List<String> worlds = List.of();
                boolean plugins = false;
                boolean jars = false;
                boolean serverFiles = false;
                for (String chosen : partIds) {
                    if (!chosen.startsWith("path:")) {
                        continue;
                    }
                    String path = chosen.substring(5);
                    BackupIndex.Part in = b.parts().stream().filter(p -> p.paths().stream().anyMatch(x ->
                            x.endsWith("/") ? path.startsWith(x) : path.equals(x))).findFirst().orElse(null);
                    if (in == null || path.contains("..")) {
                        throw new IOException("not in this backup: " + path);
                    }
                    paths.add(path);
                    switch (in.kind()) {
                        case "world", "world-data" -> worlds = List.of("*");
                        case "plugin" -> plugins = true;
                        case "plugin-files" -> jars = true;
                        case "server" -> serverFiles = true;
                        default -> {
                            // nothing more to know
                        }
                    }
                }
                for (BackupIndex.Part p : b.parts()) {
                    if (partIds.contains(p.id())) {
                        paths.addAll(p.paths());
                        switch (p.kind()) {
                            case "world", "world-data" -> worlds = List.of("*");
                            case "plugin" -> plugins = true;
                            case "plugin-files" -> jars = true;
                            case "server" -> serverFiles = true;
                            default -> {
                                // nothing more to know
                            }
                        }
                    }
                }
                if (paths.isEmpty()) {
                    throw new IOException("nothing selected");
                }
                // the state now, pinned, at a local target (or the temporary folder)
                BackupConfig.Job source = config.jobs().get(b.job());
                List<String> localTargets = config.targets().values().stream().filter(t -> t.type().equals("local"))
                        .map(BackupConfig.Target::id).toList();
                if (localTargets.isEmpty()) {
                    throw new IOException("a local target is needed for the backup before restoring");
                }
                BackupConfig.Job before = new BackupConfig.Job(b.job(), source == null ? b.jobName() : source.name(), true,
                        worlds, List.of(), plugins || jars, List.of("*"), jars, serverFiles, List.of("*"),
                        source == null ? BackupConfig.DEFAULT_EXCLUDES : source.exclude(), List.of(), 0, false, false, false,
                        List.of(localTargets.getFirst()), Retention.Policy.rules(0, 0, 0, 0, 0, 0, 0), false);
                cancel = false;
                make(before, "restore", by, true, "before restore of " + id);
                progress = new Progress(b.job(), b.jobName(), "restore", by, "fetching", "", 0, b.size(), System.currentTimeMillis());
                BackupIndex.Backup full = b.incremental() ? index.get(b.base()) : b;
                if (full == null) {
                    throw new IOException("the full backup this one builds on is gone");
                }
                Path zip = localCopy(full);
                if (!Restore.sha256(zip).equalsIgnoreCase(full.sha256())) {
                    throw new IOException("the backup file is damaged (checksum)");
                }
                Properties order = new Properties();
                order.setProperty("id", id);
                order.setProperty("zip", zip.toAbsolutePath().toString());
                order.setProperty("sha256", full.sha256());
                if (b.incremental()) {
                    Path changes = localCopy(b);
                    if (!Restore.sha256(changes).equalsIgnoreCase(b.sha256())) {
                        throw new IOException("the backup file is damaged (checksum)");
                    }
                    order.setProperty("zip2", changes.toAbsolutePath().toString());
                    order.setProperty("sha256-2", b.sha256());
                    order.setProperty("removed", String.join("\n", removedIn(changes)));
                }
                order.setProperty("parts", String.join(",", paths));
                order.setProperty("keep", String.join(",", keep()));
                order.setProperty("by", by);
                StarterFiles.write(new StarterFiles(server).restore(), order, "Restore ordered in MRadmin - carried out by the starter");
                plugin.getLogger().info(by + " restores backup " + id + " (" + partIds.size() + " parts) on the next restart.");
                plugin.discord().log("backup-restore-planned", "backup", id, "admin", by);
                notice(PushService.MEDIUM, null, "backup-restore-planned", "backup", id, "admin", by);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!plugin.restarts().running()) {
                        plugin.restarts().start(delayMillis, by, true,
                                plugin.messages().server(() -> plugin.messages().plain("backup-restore-reason")));
                    }
                });
            } catch (IOException | RuntimeException e) {
                error = String.valueOf(e.getMessage());
                plugin.getLogger().warning("Restore of backup " + id + " not started: " + error);
            } finally {
                progress = null;
                saveIndex();
            }
            done.accept(error);
        });
    }

    /** A waiting restore order (until the next restart carries it out), or null. */
    public String pendingRestore() {
        Path order = new StarterFiles(server).restore();
        return Files.isRegularFile(order) ? StarterFiles.read(order).getProperty("id", "?") : null;
    }

    /** Takes back a waiting restore order. */
    public boolean cancelRestore() throws IOException {
        return Files.deleteIfExists(new StarterFiles(server).restore());
    }

    /** Reported by the starter after it carried out a restore ({@code detail}: "id|files" or "id|error"). */
    public void restoreReported(boolean ok, String detail) {
        String[] d = detail.split("\\|", 2);
        String id = d[0];
        String more = d.length > 1 ? d[1] : "";
        if (ok) {
            plugin.getLogger().info("Backup " + id + " was restored (" + more + " files).");
            plugin.discord().log("backup-restored", "backup", id, "files", more);
            notice(PushService.MEDIUM, null, "backup-restored", "backup", id, "files", more);
        } else {
            plugin.getLogger().warning("Restoring backup " + id + " failed: " + more);
            plugin.discord().log("backup-restore-failed", "backup", id, "reason", more);
            notice(PushService.HIGH, null, "backup-restore-failed", "backup", id, "reason", more);
        }
    }

    // ------------------------------------------------------------------ editing backups.yml

    /** Replaces backups.yml with {@code next} (already checked). */
    public synchronized void save(BackupConfig next) throws IOException {
        next.save(file);
        config = next;
        configError = null;
    }

    /** A cloud sign-in finished: keep the refresh token in backups.yml. */
    private synchronized void connected(String targetId, String refreshToken, String account) {
        BackupConfig current = config;
        BackupConfig.Target t = current.targets().get(targetId);
        if (t == null || refreshToken == null || refreshToken.isEmpty()) {
            return;
        }
        Map<String, String> options = new LinkedHashMap<>(t.options());
        options.put("refresh-token", refreshToken);
        if (account != null && !account.isEmpty()) {
            options.put("account", account);
        }
        BackupConfig next = copy(current);
        next.targets().put(targetId, new BackupConfig.Target(t.id(), t.name(), t.type(), options, t.maxBytes()));
        try {
            save(next);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not store the sign-in of backup target " + targetId + ": " + e.getMessage());
        }
    }

    /** A copy of the settings to change. */
    public static BackupConfig copy(BackupConfig c) {
        BackupConfig n = new BackupConfig();
        n.targets().putAll(c.targets());
        n.jobs().putAll(c.jobs());
        return n;
    }

    /** Runs a connection test in the background; gets null or the problem (and the SFTP key to confirm). */
    public void test(BackupConfig.Target t, java.util.function.BiConsumer<String, String[]> result) {
        Thread.ofVirtual().name("MRadmin backup test").start(() -> {
            try {
                Target target = target(t);
                String info = target.test();
                long free = target.free();
                result.accept(null, new String[]{info, String.valueOf(free)});
            } catch (IOException | RuntimeException e) {
                String key = Target.unknownHostKey(e);
                result.accept(key != null ? "host-key" : String.valueOf(e.getMessage()), new String[]{key == null ? "" : key, "-1"});
            }
        });
    }

    /** Size and free space of a target when it was last asked; -1 where unknown. */
    public record SpaceInfo(long total, long free, long checked) {
    }

    private final Map<String, SpaceInfo> space = new java.util.concurrent.ConcurrentHashMap<>();
    // first daily space check five minutes after the start
    private volatile long lastSpaceCheck = System.currentTimeMillis() - SPACE_CHECK_MS + 5 * 60_000L;
    private static final long SPACE_CHECK_MS = 24 * 3_600_000L;

    /** What the targets said about their space last time. */
    public Map<String, SpaceInfo> space() {
        return Map.copyOf(space);
    }

    /** Asks every target for its space, all at once, and waits at most {@code waitMs}. */
    public Map<String, SpaceInfo> refreshSpace(long waitMs) {
        List<Thread> threads = new ArrayList<>();
        for (BackupConfig.Target t : config.targets().values()) {
            threads.add(Thread.ofVirtual().name("MRadmin backup space").start(() -> {
                Target.Space s = target(t).space();
                space.put(t.id(), new SpaceInfo(s.total(), s.free(), System.currentTimeMillis()));
            }));
        }
        long end = System.currentTimeMillis() + waitMs;
        for (Thread th : threads) {
            try {
                th.join(Math.max(1, end - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        space.keySet().retainAll(config.targets().keySet());
        return space();
    }

    /**
     * Once a day: is there room for the next backup on every target? The next backup is as big as the newest complete
     * backup of each job that goes there. Too little room (free space or the size limit of the target) is a team
     * notice of the level high; it resolves itself when there is room again.
     */
    private void checkSpace() {
        refreshSpace(120_000);
        Map<String, Long> used = usage();
        for (BackupConfig.Target t : config.targets().values()) {
            long need = 0;
            for (BackupConfig.Job j : config.jobs().values()) {
                if (!j.enabled() || !j.targets().contains(t.id())) {
                    continue;
                }
                need = Math.max(need, index.all().stream().filter(b -> b.job().equals(j.id()) && !b.incremental())
                        .mapToLong(BackupIndex.Backup::size).findFirst().orElse(0));
            }
            if (need <= 0) {
                continue;
            }
            SpaceInfo s = space.get(t.id());
            long room = s == null ? -1 : s.free();
            if (t.maxBytes() > 0) {
                long left = t.maxBytes() - used.getOrDefault(t.id(), 0L);
                room = room < 0 ? left : Math.min(room, left);
            }
            String ref = "backup-space:" + t.id();
            if (room < 0) {
                continue;
            }
            if (room < need) {
                plugin.getLogger().warning("Backup target '" + t.id() + "' is running out of space: " + size(room)
                        + " left, the next backup needs about " + size(need) + ".");
                notice(PushService.HIGH, ref, "backup-space-low", "target", t.name(), "free", size(room), "need", size(need));
            } else {
                plugin.notices().resolve(ref);
            }
        }
    }

    /** Bytes used per target by all backups in the list. */
    public Map<String, Long> usage() {
        Map<String, Long> used = new LinkedHashMap<>();
        for (BackupIndex.Backup b : index.all()) {
            for (String t : b.copies().keySet()) {
                used.merge(t, b.size(), Long::sum);
            }
        }
        return used;
    }

    private void saveIndex() {
        YamlConfiguration y = index.save();
        y.set("state.played", played);
        slots.forEach((k, v) -> y.set("state.slots." + k, v));
        started.forEach((k, v) -> y.set("state.started." + k, v));
        lastRuns.forEach((k, v) -> {
            y.set("state.last." + k + ".time", v.time());
            y.set("state.last." + k + ".ok", v.ok());
            y.set("state.last." + k + ".error", v.error());
        });
        plugin.storage().saveYaml(INDEX, y);
    }

    /** 1.2 GB, 340 MB ... for console and Discord. */
    public static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int u = -1;
        while (v >= 1024 && u < units.length - 1) {
            v /= 1024;
            u++;
        }
        return String.format(java.util.Locale.ROOT, v >= 100 ? "%.0f %s" : "%.1f %s", v, units[u]);
    }
}
