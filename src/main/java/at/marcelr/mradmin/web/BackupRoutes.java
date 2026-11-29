package at.marcelr.mradmin.web;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.backup.BackupConfig;
import at.marcelr.mradmin.backup.BackupIndex;
import at.marcelr.mradmin.backup.BackupManager;
import at.marcelr.mradmin.backup.Collector;
import at.marcelr.mradmin.backup.Retention;
import at.marcelr.mradmin.backup.target.CloudLogin;
import at.marcelr.mradmin.storage.Storage;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Server -> Backups of the web interface.
 * <pre>
 *  GET  /api/backups                                    everything for the page             mradmin.backup.view
 *  POST /api/backups/run {job} | /api/backups/cancel    start a job now, stop                mradmin.backup.run
 *  POST /api/backups/jobs {job...} | /jobs/delete {id}  save / delete a job                  mradmin.backup.manage
 *  POST /api/backups/targets {target...} | /targets/delete {id}
 *  POST /api/backups/targets/test {id}                  test; SFTP: {error: host-key, fingerprint}
 *  POST /api/backups/targets/hostkey {id, fingerprint}  confirm the SFTP server's key
 *  POST /api/backups/targets/connect {id}               cloud sign-in: code + link (Dropbox: link)
 *  GET  /api/backups/targets/connect?id=                state of the sign-in
 *  POST /api/backups/targets/connect/code {id, code}    Dropbox: the copied code
 *  POST /api/backups/targets/disconnect {id}
 *  POST /api/backups/item/{id}/pin {on, label} | /verify | /delete
 *  GET  /api/backups/item/{id}/download?target=         the ZIP                              mradmin.backup.download
 *  POST /api/backups/item/{id}/restore {parts, delay, code|password|credential...}           mradmin.backup.restore
 *  POST /api/backups/restore/cancel                     take back a waiting restore
 * </pre>
 * Secrets of the targets never leave the server: the page only learns whether one is set.
 */
public final class BackupRoutes {

    private static final int MAX_FAILURES = 5;
    private static final long FAILURE_LOCK_MILLIS = 15 * 60_000L;

    private final WebServer server;
    private final MRAdmin plugin;
    private final Map<java.util.UUID, int[]> failures = new ConcurrentHashMap<>();
    private final Map<java.util.UUID, Long> lockedUntil = new ConcurrentHashMap<>();

    private BackupRoutes(WebServer server) {
        this.server = server;
        this.plugin = server.plugin();
    }

    public static void register(WebServer server) {
        BackupRoutes r = new BackupRoutes(server);
        server.route("GET", "/api/backups", r::state);
        server.route("POST", "/api/backups/run", r::run);
        server.route("POST", "/api/backups/cancel", r::cancel);
        server.route("POST", "/api/backups/jobs", r::saveJob);
        server.route("POST", "/api/backups/jobs/delete", r::deleteJob);
        server.route("POST", "/api/backups/targets", r::saveTarget);
        server.route("POST", "/api/backups/targets/delete", r::deleteTarget);
        server.route("POST", "/api/backups/targets/test", r::test);
        server.route("GET", "/api/backups/space", r::space);
        server.route("POST", "/api/backups/targets/hostkey", r::hostKey);
        server.route("POST", "/api/backups/targets/connect", r::connect);
        server.route("GET", "/api/backups/targets/connect", r::connectState);
        server.route("POST", "/api/backups/targets/connect/code", r::connectCode);
        server.route("POST", "/api/backups/targets/disconnect", r::disconnect);
        server.route("POST", "/api/backups/item/{id}/pin", r::pin);
        server.route("POST", "/api/backups/item/{id}/verify", r::verify);
        server.route("POST", "/api/backups/item/{id}/delete", r::delete);
        server.route("GET", "/api/backups/item/{id}/download", r::download);
        server.route("GET", "/api/backups/item/{id}/tree", r::tree);
        server.route("POST", "/api/backups/item/{id}/restore", r::restore);
        server.route("POST", "/api/backups/restore/cancel", r::cancelRestore);
    }

    private BackupManager backups() {
        return plugin.backups();
    }

    private boolean may(Http http, String permission) {
        return server.permissions().has(http.account().id(), permission);
    }

    private void require(Http http, String permission) throws Http.WebException {
        if (!may(http, permission)) {
            throw new Http.WebException(403, "no-permission");
        }
    }

    private void audit(Http http, String action, String detail) {
        plugin.storage().audit(new Storage.AuditRow(System.currentTimeMillis(), http.account().id(), http.account().name(),
                http.storedIp(), action, detail));
    }

    private String by(Http http) {
        return http.account().name() + " (web)";
    }

    // ------------------------------------------------------------------ state

    private void state(Http http) throws Exception {
        require(http, Perms.BACKUP_VIEW);
        BackupManager b = backups();
        BackupConfig config = b.config();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", b.enabled());
        out.put("configError", b.configError());
        out.put("canRestore", b.canRestore());
        out.put("pendingRestore", b.pendingRestore());
        out.put("restartDelays", plugin.settings().versions().restartDelays());
        out.put("autoKeepDays", BackupManager.AUTO_KEEP_DAYS);
        out.put("tempFolder", plugin.getConfig().getString("backup.temp-folder", "backups/.tmp"));
        BackupManager.Progress p = b.progress();
        out.put("progress", p == null ? null : Map.of("job", p.job(), "jobName", p.jobName(), "trigger", p.trigger(),
                "by", p.by(), "phase", p.phase(), "target", p.target(), "done", p.done(), "total", p.total(),
                "started", p.started()));
        out.put("queue", b.queue().stream().map(r -> Map.of("job", r.job(), "trigger", r.trigger(), "by", r.by())).toList());

        List<Map<String, Object>> jobs = new ArrayList<>();
        for (BackupConfig.Job j : config.jobs().values()) {
            Map<String, Object> m = job(j);
            BackupManager.LastRun last = b.lastRun(j.id());
            m.put("last", last == null ? null : Map.of("time", last.time(), "ok", last.ok(), "error", last.error()));
            m.put("next", b.enabled() ? b.next(j) : 0);
            jobs.add(m);
        }
        out.put("jobs", jobs);

        Map<String, Long> used = b.usage();
        List<Map<String, Object>> targets = new ArrayList<>();
        for (BackupConfig.Target t : config.targets().values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.id());
            m.put("name", t.name());
            m.put("type", t.type());
            Map<String, Object> options = new LinkedHashMap<>();
            for (String key : BackupConfig.OPTIONS.get(t.type())) {
                String v = t.option(key);
                // secrets: only whether one is set
                options.put(key, BackupConfig.SECRETS.contains(key) ? !v.isEmpty() : v);
            }
            m.put("options", options);
            m.put("maxGb", t.maxBytes() / (1024.0 * 1024 * 1024));
            m.put("used", used.getOrDefault(t.id(), 0L));
            CloudLogin.Pending pending = b.login().pending(t.id());
            m.put("signIn", pending == null ? null : pending(pending));
            targets.add(m);
        }
        out.put("targets", targets);

        List<Map<String, Object>> list = new ArrayList<>();
        for (BackupIndex.Backup x : b.index().all()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", x.id());
            m.put("job", x.job());
            m.put("jobName", x.jobName());
            m.put("time", x.time());
            m.put("size", x.size());
            m.put("files", x.files());
            m.put("trigger", x.trigger());
            m.put("by", x.by());
            m.put("pinned", x.pinned());
            m.put("label", x.label());
            m.put("copies", new ArrayList<>(x.copies().keySet()));
            m.put("verified", x.verified());
            m.put("verifiedOk", x.verifiedOk());
            m.put("skipped", x.skipped());
            m.put("auto", x.auto());
            m.put("expires", b.expiresAt(x));
            m.put("base", x.base());
            m.put("parts", x.parts().stream().map(part -> Map.of("id", part.id(), "kind", part.kind(), "label", part.label(),
                    "paths", part.paths(), "bytes", part.bytes(), "files", part.files())).toList());
            list.add(m);
        }
        out.put("backups", list);
        List<String> worlds;
        try {
            worlds = server.sync(() -> Bukkit.getWorlds().stream().map(World::getName).toList());
        } catch (Exception e) {
            // the server is shutting down
            throw new Http.WebException(503, "server-stopping");
        }
        out.put("worlds", worlds);
        out.put("pluginFolders", pluginFolders());
        out.put("serverFiles", Collector.SERVER_FILES.stream()
                .filter(f -> f.endsWith("/") ? Files.isDirectory(Path.of(f)) : Files.isRegularFile(Path.of(f))).toList());
        out.put("defaults", Map.of("exclude", BackupConfig.DEFAULT_EXCLUDES, "serverFiles", Collector.SERVER_FILES));
        out.put("may", Map.of("run", may(http, Perms.BACKUP_RUN), "manage", may(http, Perms.BACKUP_MANAGE),
                "download", may(http, Perms.BACKUP_DOWNLOAD), "restore", may(http, Perms.BACKUP_RESTORE)));
        http.json(200, out);
    }

    /** The folders in plugins/ (what "Plugins: choose" lists). */
    private List<String> pluginFolders() {
        Path folder = plugin.getDataFolder().toPath().toAbsolutePath().getParent();
        try (java.util.stream.Stream<Path> list = Files.list(folder)) {
            return list.filter(Files::isDirectory).map(p -> p.getFileName().toString())
                    .filter(n -> !n.startsWith(".") && !n.equals("update"))
                    .sorted(String.CASE_INSENSITIVE_ORDER).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static List<String> allIfEmpty(List<String> list) {
        return list.isEmpty() ? List.of("*") : list;
    }

    private static Map<String, Object> job(BackupConfig.Job j) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", j.id());
        m.put("name", j.name());
        m.put("enabled", j.enabled());
        m.put("worlds", j.worlds());
        m.put("skipWorlds", j.skipWorlds());
        m.put("plugins", j.plugins());
        m.put("pluginFolders", j.pluginFolders());
        m.put("pluginJars", j.pluginJars());
        m.put("serverFiles", j.serverFiles());
        m.put("serverFileList", j.serverFileList());
        m.put("exclude", j.exclude());
        m.put("times", j.times());
        m.put("intervalHours", j.intervalHours());
        m.put("onlyIfPlayed", j.onlyIfPlayed());
        m.put("beforeRestart", j.beforeRestart());
        m.put("beforeUpdates", j.beforeUpdates());
        m.put("targets", j.targets());
        m.put("incremental", j.incremental());
        m.put("fullEveryDays", j.keep().fullEveryDays());
        Retention.Policy k = j.keep();
        Map<String, Object> keep = new LinkedHashMap<>();
        keep.put("mode", k.mode());
        keep.put("last", k.last());
        keep.put("allDays", k.allDays());
        keep.put("hourly", k.hourly());
        keep.put("daily", k.daily());
        keep.put("weekly", k.weekly());
        keep.put("monthly", k.monthly());
        keep.put("yearly", k.yearly());
        keep.put("newest", k.newest());
        m.put("keep", keep);
        return m;
    }

    private static Map<String, Object> pending(CloudLogin.Pending p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("state", p.state());
        m.put("code", p.code());
        m.put("url", p.url());
        m.put("expires", p.expires());
        m.put("error", p.error());
        return m;
    }

    // ------------------------------------------------------------------ running

    private void run(Http http) throws Exception {
        require(http, Perms.BACKUP_RUN);
        String job = String.valueOf(http.string("job"));
        if (!backups().config().jobs().containsKey(job)) {
            throw new Http.WebException(404, "backup-unknown-job");
        }
        if (!backups().run(job, "manual", by(http))) {
            throw new Http.WebException(409, "backup-already");
        }
        audit(http, "backup-run", job);
        http.json(200, Map.of());
    }

    private void cancel(Http http) throws Exception {
        require(http, Perms.BACKUP_RUN);
        if (!backups().cancel()) {
            throw new Http.WebException(409, "backup-none-running");
        }
        audit(http, "backup-cancel", "");
        http.json(200, Map.of());
    }

    // ------------------------------------------------------------------ jobs

    private static List<String> strings(JsonObject o, String key, int max, int maxLength) throws Http.WebException {
        List<String> list = new ArrayList<>();
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            return list;
        }
        if (!e.isJsonArray()) {
            throw new Http.WebException(400, "bad-request");
        }
        for (JsonElement x : e.getAsJsonArray()) {
            String s = x.getAsString().strip();
            if (s.length() > maxLength) {
                throw new Http.WebException(400, "backup-too-long");
            }
            if (!s.isEmpty() && !list.contains(s)) {
                list.add(s);
            }
        }
        if (list.size() > max) {
            throw new Http.WebException(400, "backup-too-many");
        }
        return list;
    }

    private static String text(JsonObject o, String key, int max) throws Http.WebException {
        JsonElement e = o.get(key);
        String s = e == null || e.isJsonNull() ? "" : e.getAsString().strip();
        if (s.length() > max) {
            throw new Http.WebException(400, "backup-too-long");
        }
        return s;
    }

    private static boolean bool(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && !e.isJsonNull() && e.getAsBoolean();
    }

    private static int number(JsonObject o, String key, int min, int max) throws Http.WebException {
        JsonElement e = o.get(key);
        try {
            int v = e == null || e.isJsonNull() ? 0 : e.getAsInt();
            if (v < min || v > max) {
                throw new Http.WebException(400, "backup-invalid-number");
            }
            return v;
        } catch (NumberFormatException | UnsupportedOperationException ex) {
            throw new Http.WebException(400, "backup-invalid-number");
        }
    }

    private void saveJob(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        JsonObject o = http.body();
        String id = text(o, "id", 32).toLowerCase(java.util.Locale.ROOT);
        if (!BackupConfig.ID.matcher(id).matches()) {
            throw new Http.WebException(400, "backup-invalid-id");
        }
        BackupConfig next = BackupManager.copy(backups().config());
        if (bool(o, "isNew") && (next.jobs().containsKey(id))) {
            throw new Http.WebException(409, "backup-id-taken");
        }
        String name = text(o, "name", 60);
        List<String> times = new ArrayList<>();
        for (String t : strings(o, "times", 24, 5)) {
            if (!t.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) {
                throw new Http.WebException(400, "backup-invalid-time");
            }
            times.add(t);
        }
        times.sort(null);
        List<String> targets = strings(o, "targets", 10, 32);
        for (String t : targets) {
            if (!next.targets().containsKey(t)) {
                throw new Http.WebException(400, "backup-unknown-target");
            }
        }
        if (targets.isEmpty()) {
            throw new Http.WebException(400, "backup-no-target");
        }
        JsonObject keep = o.has("keep") && o.get("keep").isJsonObject() ? o.getAsJsonObject("keep") : new JsonObject();
        BackupConfig.Job job = new BackupConfig.Job(id, name.isEmpty() ? id : name, bool(o, "enabled"),
                strings(o, "worlds", 100, 100), strings(o, "skipWorlds", 100, 100), bool(o, "plugins"),
                allIfEmpty(strings(o, "pluginFolders", 300, 100)), bool(o, "pluginJars"), bool(o, "serverFiles"),
                allIfEmpty(strings(o, "serverFileList", 50, 100)), strings(o, "exclude", 50, 200), List.copyOf(times), number(o, "intervalHours", 0, 168),
                bool(o, "onlyIfPlayed"), bool(o, "beforeRestart"), bool(o, "beforeUpdates"), targets,
                new Retention.Policy(keep.has("mode") ? keep.get("mode").getAsString() : Retention.RULES,
                        number(keep, "last", 1, 1000), number(keep, "allDays", 0, 1000), number(keep, "hourly", 0, 1000),
                        number(keep, "daily", 0, 1000), number(keep, "weekly", 0, 1000), number(keep, "monthly", 0, 1000),
                        number(keep, "yearly", 0, 1000), number(keep, "newest", 0, 1000)),
                bool(o, "incremental"));
        next.jobs().put(id, job);
        backups().save(next);
        audit(http, "backup-job-saved", id);
        http.json(200, Map.of());
    }

    private void deleteJob(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        String id = String.valueOf(http.string("id"));
        BackupConfig next = BackupManager.copy(backups().config());
        if (next.jobs().remove(id) == null) {
            throw new Http.WebException(404, "backup-unknown-job");
        }
        backups().save(next);
        audit(http, "backup-job-deleted", id);
        http.json(200, Map.of());
    }

    // ------------------------------------------------------------------ targets

    private BackupConfig.Target target(Http http) throws Exception {
        BackupConfig.Target t = backups().config().targets().get(String.valueOf(http.string("id")));
        if (t == null) {
            throw new Http.WebException(404, "backup-unknown-target");
        }
        return t;
    }

    private void saveTarget(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        JsonObject o = http.body();
        String id = text(o, "id", 32).toLowerCase(java.util.Locale.ROOT);
        if (!BackupConfig.ID.matcher(id).matches()) {
            throw new Http.WebException(400, "backup-invalid-id");
        }
        String type = text(o, "type", 20);
        if (!BackupConfig.TYPES.contains(type)) {
            throw new Http.WebException(400, "bad-request");
        }
        BackupConfig next = BackupManager.copy(backups().config());
        BackupConfig.Target old = next.targets().get(id);
        if (bool(o, "isNew") && old != null) {
            throw new Http.WebException(409, "backup-id-taken");
        }
        if (old != null && !old.type().equals(type)) {
            old = null;
        }
        JsonObject given = o.has("options") && o.get("options").isJsonObject() ? o.getAsJsonObject("options") : new JsonObject();
        Map<String, String> options = new LinkedHashMap<>();
        for (String key : BackupConfig.OPTIONS.get(type)) {
            String v = given.has(key) && given.get(key).isJsonPrimitive() ? given.get(key).getAsString() : "";
            if (v.length() > (key.equals("private-key") ? 16_000 : 500)) {
                throw new Http.WebException(400, "backup-too-long");
            }
            if (BackupConfig.SECRETS.contains(key) || key.equals("account") || key.equals("host-key") || key.equals("folder-id")) {
                // never sent by the page: keep what is stored (secrets only replaced when a new value comes)
                String kept = old == null ? "" : old.option(key);
                options.put(key, BackupConfig.SECRETS.contains(key) && !v.isEmpty() && !key.equals("refresh-token") ? v : kept);
            } else {
                options.put(key, v.strip());
            }
        }
        if (old != null) {
            // another server, another key; another app, another sign-in
            if (type.equals("sftp") && (!old.option("host").equals(options.get("host")) || !old.option("port").equals(options.get("port")))) {
                options.put("host-key", "");
            }
            if (!type.equals("sftp") && !type.equals("s3") && !type.equals("local")
                    && !old.option("client-id").equals(options.get("client-id"))) {
                options.put("refresh-token", "");
                options.put("account", "");
            }
        }
        if (type.equals("local")) {
            checkLocal(options.getOrDefault("path", ""));
        }
        double maxGb;
        try {
            maxGb = o.has("maxGb") && !o.get("maxGb").isJsonNull() ? o.get("maxGb").getAsDouble() : 0;
        } catch (NumberFormatException | UnsupportedOperationException e) {
            throw new Http.WebException(400, "backup-invalid-number");
        }
        if (maxGb < 0 || maxGb > 1_000_000) {
            throw new Http.WebException(400, "backup-invalid-number");
        }
        String name = text(o, "name", 60);
        next.targets().put(id, new BackupConfig.Target(id, name.isEmpty() ? id : name, type, options,
                Math.round(maxGb * 1024 * 1024 * 1024)));
        backups().save(next);
        backups().login().forget(id);
        audit(http, "backup-target-saved", id);
        http.json(200, Map.of());
    }

    /** A local folder must not be the server folder, above it or inside the worlds or plugins it backs up. */
    private void checkLocal(String path) throws Http.WebException {
        Path root = plugin.getServer().getWorldContainer().getAbsoluteFile().toPath().normalize();
        Path p = root.resolve(path.isBlank() ? "backups" : path).toAbsolutePath().normalize();
        Path plugins = plugin.getDataFolder().getParentFile().toPath().toAbsolutePath().normalize();
        if (root.startsWith(p) || p.startsWith(plugins)) {
            throw new Http.WebException(400, "backup-bad-folder");
        }
        for (World w : Bukkit.getWorlds()) {
            Path save = w.getWorldFolder().toPath().toAbsolutePath().normalize();
            for (Path x = save; x != null && x.startsWith(root) && !x.equals(root); x = x.getParent()) {
                if (p.startsWith(x)) {
                    throw new Http.WebException(400, "backup-bad-folder");
                }
            }
        }
    }

    private void deleteTarget(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        String id = String.valueOf(http.string("id"));
        BackupConfig next = BackupManager.copy(backups().config());
        if (next.targets().remove(id) == null) {
            throw new Http.WebException(404, "backup-unknown-target");
        }
        for (BackupConfig.Job j : List.copyOf(next.jobs().values())) {
            if (j.targets().contains(id)) {
                throw new Http.WebException(409, "backup-target-in-use");
            }
        }
        backups().save(next);
        backups().login().forget(id);
        audit(http, "backup-target-deleted", id);
        http.json(200, Map.of());
    }

    /** Asks every target how big it is and how much is free (the page calls it when it opens). */
    private void space(Http http) throws Exception {
        require(http, Perms.BACKUP_VIEW);
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, BackupManager.SpaceInfo> e : backups().refreshSpace(20_000).entrySet()) {
            BackupManager.SpaceInfo s = e.getValue();
            out.put(e.getKey(), Map.of("total", s.total(), "free", s.free(), "checked", s.checked()));
        }
        http.json(200, Map.of("targets", out));
    }

    private void test(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        BackupConfig.Target t = target(http);
        CompletableFuture<Map<String, Object>> result = new CompletableFuture<>();
        backups().test(t, (error, info) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            if (error == null) {
                m.put("ok", true);
                m.put("info", info[0]);
                m.put("free", Long.parseLong(info[1]));
            } else {
                m.put("ok", false);
                m.put("error", error);
                m.put("fingerprint", info[0]);
            }
            result.complete(m);
        });
        Map<String, Object> m;
        try {
            m = result.get(90, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            m = Map.of("ok", false, "error", "timeout");
        }
        http.json(200, m);
    }

    private void hostKey(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        BackupConfig.Target t = target(http);
        String fingerprint = String.valueOf(http.string("fingerprint")).strip();
        if (!t.type().equals("sftp") || !fingerprint.matches("SHA256:[A-Za-z0-9+/]{43}")) {
            throw new Http.WebException(400, "bad-request");
        }
        BackupConfig next = BackupManager.copy(backups().config());
        Map<String, String> options = new LinkedHashMap<>(t.options());
        options.put("host-key", fingerprint);
        next.targets().put(t.id(), new BackupConfig.Target(t.id(), t.name(), t.type(), options, t.maxBytes()));
        backups().save(next);
        audit(http, "backup-target-hostkey", t.id() + " " + fingerprint);
        http.json(200, Map.of());
    }

    private void connect(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        BackupConfig.Target t = target(http);
        try {
            http.json(200, pending(backups().login().start(t)));
        } catch (java.io.IOException e) {
            http.json(200, Map.of("state", "failed", "error", String.valueOf(e.getMessage())));
        }
    }

    private void connectState(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        CloudLogin.Pending p = backups().login().pending(String.valueOf(http.param("id")));
        http.json(200, p == null ? Map.of("state", "none") : pending(p));
    }

    private void connectCode(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        BackupConfig.Target t = target(http);
        String code = text(http.body(), "code", 200);
        try {
            http.json(200, pending(backups().login().finish(t, code)));
        } catch (java.io.IOException e) {
            http.json(200, Map.of("state", "failed", "error", String.valueOf(e.getMessage())));
        }
    }

    private void disconnect(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        BackupConfig.Target t = target(http);
        BackupConfig next = BackupManager.copy(backups().config());
        Map<String, String> options = new LinkedHashMap<>(t.options());
        options.put("refresh-token", "");
        options.put("account", "");
        next.targets().put(t.id(), new BackupConfig.Target(t.id(), t.name(), t.type(), options, t.maxBytes()));
        backups().save(next);
        backups().login().forget(t.id());
        audit(http, "backup-target-disconnected", t.id());
        http.json(200, Map.of());
    }

    // ------------------------------------------------------------------ single backups

    private BackupIndex.Backup backup(Http http) throws Http.WebException {
        BackupIndex.Backup b = backups().index().get(http.param("id"));
        if (b == null) {
            throw new Http.WebException(404, "backup-unknown");
        }
        return b;
    }

    private void pin(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        BackupIndex.Backup b = backup(http);
        backups().pin(b.id(), "true".equals(http.string("on")), text(http.body(), "label", 80));
        http.json(200, Map.of());
    }

    private void verify(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        BackupIndex.Backup b = backup(http);
        backups().verify(b.id(), by(http));
        http.json(200, Map.of());
    }

    private void delete(Http http) throws Exception {
        require(http, Perms.BACKUP_MANAGE);
        BackupIndex.Backup b = backup(http);
        try {
            backups().delete(b.id());
        } catch (java.io.IOException e) {
            throw new Http.WebException(502, "backup-delete-failed");
        }
        audit(http, "backup-deleted", b.id());
        http.json(200, Map.of());
    }

    private void download(Http http) throws Exception {
        require(http, Perms.BACKUP_DOWNLOAD);
        BackupIndex.Backup b = backup(http);
        audit(http, "backup-download", b.id());
        http.exchange().getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + b.id() + ".zip\"");
        try (OutputStream out = http.stream("application/zip")) {
            backups().download(b.id(), http.param("target"), out);
        }
    }

    /**
     * GET /api/backups/item/{id}/tree?path=world/ - the folders and files directly below a path of the ZIP (folders
     * with the size and number of files in them). {available: false} if the backup only lies at remote targets.
     */
    private void tree(Http http) throws Exception {
        require(http, Perms.BACKUP_VIEW);
        BackupIndex.Backup b = backup(http);
        List<BackupManager.FileEntry> entries;
        try {
            entries = backups().entries(b.id());
        } catch (java.io.IOException e) {
            throw new Http.WebException(502, "backup-unreadable");
        }
        if (entries == null) {
            http.json(200, Map.of("available", false));
            return;
        }
        String path = http.param("path") == null ? "" : http.param("path");
        if (!path.isEmpty() && !path.endsWith("/")) {
            path += "/";
        }
        Map<String, long[]> dirs = new java.util.TreeMap<>();
        List<Map<String, Object>> files = new ArrayList<>();
        for (BackupManager.FileEntry e : entries) {
            if (!e.name().startsWith(path)) {
                continue;
            }
            String rest = e.name().substring(path.length());
            int slash = rest.indexOf('/');
            if (slash >= 0) {
                long[] d = dirs.computeIfAbsent(rest.substring(0, slash), k -> new long[3]);
                d[0] += Math.max(0, e.size());
                d[1]++;
                d[2] = Math.max(d[2], e.time());
            } else {
                files.add(Map.of("name", rest, "size", e.size(), "time", e.time()));
            }
        }
        files.sort(java.util.Comparator.comparing(m -> String.valueOf(m.get("name"))));
        List<Map<String, Object>> folders = new ArrayList<>();
        dirs.forEach((name, d) -> folders.add(Map.of("name", name, "size", d[0], "files", d[1], "time", d[2])));
        // at most 2000 files per folder (region folders of big worlds)
        boolean cut = files.size() > 2000;
        http.json(200, Map.of("available", true, "path", path, "dirs", folders,
                "files", cut ? files.subList(0, 2000) : files, "more", cut ? files.size() - 2000 : 0));
    }

    private void restore(Http http) throws Exception {
        require(http, Perms.BACKUP_RESTORE);
        BackupIndex.Backup b = backup(http);
        if (!backups().canRestore()) {
            throw new Http.WebException(409, "backup-no-starter");
        }
        JsonObject o = http.body();
        List<String> parts = strings(o, "parts", 500, 200);
        if (parts.isEmpty()) {
            throw new Http.WebException(400, "backup-nothing-selected");
        }
        long delay;
        try {
            delay = o.has("delay") ? o.get("delay").getAsLong() : 0;
        } catch (NumberFormatException | UnsupportedOperationException e) {
            throw new Http.WebException(400, "invalid-duration");
        }
        if (delay != 0 && !plugin.settings().versions().restartDelays().contains(delay)) {
            throw new Http.WebException(400, "invalid-duration");
        }
        // a fresh sign-in like an emergency restart: 2FA code, passkey, Discord or password
        java.util.UUID account = http.account().id();
        long now = System.currentTimeMillis();
        if (lockedUntil.getOrDefault(account, 0L) > now) {
            throw new Http.WebException(429, "console-code-locked");
        }
        if (!server.confirmed(http)) {
            int[] count = failures.computeIfAbsent(account, k -> new int[1]);
            if (++count[0] >= MAX_FAILURES) {
                count[0] = 0;
                lockedUntil.put(account, now + FAILURE_LOCK_MILLIS);
                audit(http, "backup-restore-locked", "5 wrong codes");
            }
            throw new Http.WebException(400, "code-wrong");
        }
        failures.remove(account);
        if (backups().pendingRestore() != null) {
            throw new Http.WebException(409, "backup-restore-pending");
        }
        audit(http, "backup-restore", b.id() + " " + String.join(",", parts));
        CompletableFuture<String> started = new CompletableFuture<>();
        backups().restore(b.id(), parts, delay, by(http), started::complete);
        // the backup before it can take a while - the page follows the progress
        String error = started.completeOnTimeout("", 5, TimeUnit.SECONDS).get();
        if (error != null && !error.isEmpty()) {
            http.json(200, Map.of("ok", false, "error", error));
        } else {
            http.json(200, Map.of("ok", true));
        }
    }

    private void cancelRestore(Http http) throws Exception {
        require(http, Perms.BACKUP_RESTORE);
        if (!backups().cancelRestore()) {
            throw new Http.WebException(404, "backup-restore-none");
        }
        audit(http, "backup-restore-cancelled", "");
        http.json(200, Map.of());
    }
}
