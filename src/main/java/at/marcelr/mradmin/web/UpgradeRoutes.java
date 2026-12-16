package at.marcelr.mradmin.web;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.storage.Storage;
import at.marcelr.mradmin.versions.McUpgrade;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The upgrade to the next Minecraft version (tile on Server -&gt; Control of the main server):
 * <pre>
 *  GET  /api/upgrade                          state, what is missing, checks, copy, progress   mradmin.server.upgrade
 *  POST /api/upgrade/check                    look again now                                    mradmin.server.upgrade
 *  POST /api/upgrade/start {target, delay, code|passkey}  download, order, countdown           mradmin.server.upgrade
 *  POST /api/upgrade/rollback {delay, code|passkey}       back to the copy                     mradmin.server.upgrade
 *  POST /api/upgrade/copy/delete {code|passkey}           delete the copy                      mradmin.server.upgrade
 * </pre>
 * Starting, going back and deleting need a fresh sign-in (2FA code, passkey, Discord or password) like an emergency
 * restart; five wrong codes lock it for 15 minutes. Everything goes into the web log.
 */
public final class UpgradeRoutes {

    private static final int MAX_FAILURES = 5;
    private static final long FAILURE_LOCK_MILLIS = 15 * 60_000L;

    private final WebServer server;
    private final MRAdmin plugin;
    private final Map<UUID, int[]> failures = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lockedUntil = new ConcurrentHashMap<>();

    private UpgradeRoutes(WebServer server) {
        this.server = server;
        this.plugin = server.plugin();
    }

    public static void register(WebServer server) {
        UpgradeRoutes r = new UpgradeRoutes(server);
        server.route("GET", "/api/upgrade", r::state);
        server.route("POST", "/api/upgrade/check", r::check);
        server.route("POST", "/api/upgrade/start", r::start);
        server.route("POST", "/api/upgrade/rollback", r::rollback);
        server.route("POST", "/api/upgrade/copy/delete", r::deleteCopy);
    }

    private McUpgrade upgrade() {
        return plugin.mcUpgrade();
    }

    private void require(Http http) throws Http.WebException {
        if (!server.permissions().has(http.account().id(), Perms.SERVER_UPGRADE)) {
            throw new Http.WebException(403, "no-permission");
        }
        if (!upgrade().enabled()) {
            throw new Http.WebException(404, "feature-disabled");
        }
    }

    private void state(Http http) throws Exception {
        require(http);
        McUpgrade.Snapshot s = upgrade().snapshot();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("checking", upgrade().checking());
        m.put("preparing", upgrade().preparing());
        m.put("prepareError", upgrade().prepareError());
        m.put("starter", plugin.starter().active());
        m.put("simulate", upgrade().simulating());
        m.put("current", org.bukkit.Bukkit.getMinecraftVersion());
        m.put("delays", plugin.settings().versions().restartDelays());
        m.put("countdown", plugin.restarts().running() ? plugin.restarts().endsAt() : 0);
        if (s != null) {
            m.put("checked", s.checked());
            m.put("state", s.state().name().toLowerCase(java.util.Locale.ROOT));
            m.put("beta", s.beta());
            m.put("target", s.target());
            m.put("paperVersion", s.paperVersion());
            m.put("paperBuild", s.paperBuild());
            m.put("paperChannel", s.paperChannel());
            m.put("released", s.released());
            m.put("note", s.note());
            m.put("missing", checks(s.missing()));
            m.put("checks", checks(s.checks()));
            m.put("plugins", s.plugins());
            m.put("foreign", s.foreign());
            m.put("eol", s.eol());
            m.put("eolEnd", s.eolEnd());
            m.put("folderBytes", s.folderBytes());
            m.put("freeBytes", s.freeBytes());
            m.put("error", s.error());
        }
        Properties copy = upgrade().copy();
        if (!copy.getProperty("copy", "").isEmpty()) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("folder", copy.getProperty("copy"));
            c.put("from", copy.getProperty("from", ""));
            c.put("to", copy.getProperty("to", ""));
            c.put("bytes", number(copy.getProperty("bytes")));
            c.put("time", number(copy.getProperty("time")));
            c.put("missing", copy.containsKey("missing"));
            m.put("copy", c);
        }
        http.json(200, m);
    }

    private static List<Map<String, Object>> checks(List<McUpgrade.Check> list) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (McUpgrade.Check c : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", c.key());
            m.put("state", c.state());
            m.put("values", c.values());
            out.add(m);
        }
        return out;
    }

    private void check(Http http) throws Exception {
        require(http);
        http.json(200, Map.of("started", upgrade().check(true)));
    }

    private void start(Http http) throws Exception {
        require(http);
        JsonObject o = http.body();
        long delay = delay(o);
        confirm(http, "mc-upgrade");
        String target = o.has("target") && !o.get("target").isJsonNull() ? o.get("target").getAsString() : "";
        if (target.length() > 500) {
            throw new Http.WebException(400, "upgrade-target-invalid");
        }
        String error = upgrade().upgrade(target, delay, by(http));
        if (error != null) {
            throw new Http.WebException(409, error);
        }
        McUpgrade.Snapshot s = upgrade().snapshot();
        audit(http, "mc-upgrade", (s == null ? "?" : s.current() + " -> " + s.paperVersion())
                + (target.isBlank() ? "" : ", copy " + target));
        http.json(200, Map.of("ok", true));
    }

    private void rollback(Http http) throws Exception {
        require(http);
        long delay = delay(http.body());
        confirm(http, "mc-rollback");
        String error = upgrade().rollback(delay, by(http));
        if (error != null) {
            throw new Http.WebException(409, error);
        }
        audit(http, "mc-rollback", upgrade().copy().getProperty("from", "?"));
        http.json(200, Map.of("ok", true));
    }

    private void deleteCopy(Http http) throws Exception {
        require(http);
        http.body();
        confirm(http, "mc-copy-delete");
        String folder = upgrade().copy().getProperty("copy", "");
        String error = upgrade().deleteCopy(by(http));
        if (error != null) {
            throw new Http.WebException(409, error);
        }
        audit(http, "mc-copy-delete", folder);
        http.json(200, Map.of("ok", true));
    }

    /** 0 = right away, otherwise one of the restart delays. */
    private long delay(JsonObject o) throws Http.WebException {
        long delay;
        try {
            delay = o.has("delay") ? o.get("delay").getAsLong() : 0;
        } catch (NumberFormatException | UnsupportedOperationException e) {
            throw new Http.WebException(400, "invalid-duration");
        }
        if (delay != 0 && !plugin.settings().versions().restartDelays().contains(delay)) {
            throw new Http.WebException(400, "invalid-duration");
        }
        return delay;
    }

    /** A fresh sign-in like an emergency restart: 2FA code, passkey, Discord or password. */
    private void confirm(Http http, String action) throws Exception {
        UUID account = http.account().id();
        long now = System.currentTimeMillis();
        if (lockedUntil.getOrDefault(account, 0L) > now) {
            throw new Http.WebException(429, "console-code-locked");
        }
        if (!server.confirmed(http)) {
            int[] count = failures.computeIfAbsent(account, k -> new int[1]);
            if (++count[0] >= MAX_FAILURES) {
                count[0] = 0;
                lockedUntil.put(account, now + FAILURE_LOCK_MILLIS);
                audit(http, action + "-locked", "5 wrong codes");
            }
            throw new Http.WebException(400, "code-wrong");
        }
        failures.remove(account);
    }

    private void audit(Http http, String action, String detail) {
        plugin.storage().audit(new Storage.AuditRow(System.currentTimeMillis(), http.account().id(), http.account().name(),
                http.storedIp(), action, detail));
    }

    private static String by(Http http) {
        return http.account().name() + " (web)";
    }

    private static long number(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
