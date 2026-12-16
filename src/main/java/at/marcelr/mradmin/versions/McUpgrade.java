package at.marcelr.mradmin.versions;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.network.RemotePlugins;
import at.marcelr.mradmin.starter.Paper;
import at.marcelr.mradmin.starter.StarterFiles;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * The upgrade to the next Minecraft version (e.g. 26.3 -&gt; 26.4) - offered, never forced. MRadmin looks every few
 * hours at what Paper, the MRtechnology releases and the release file of the website say:
 * <ul>
 *   <li><b>none</b> - Paper has no build of a newer Minecraft version yet,</li>
 *   <li><b>working</b> - Paper has one, but not everything is there (Paper only alpha, a plugin missing, not released
 *   by MRtechnology, Java too old): the admins hear it once,</li>
 *   <li><b>ready</b> - everything is there (beta if Paper or a plugin is only beta): the button on Server -&gt; Control.</li>
 * </ul>
 * Independently: if Paper no longer supports the running version (end of support), the admins hear it once and the
 * Discord admin log gets it. The upgrade itself: MRadmin downloads Paper and every MRtechnology plugin of the new
 * version (checksums checked), leaves the order for the starter ({@link at.marcelr.mradmin.starter.Upgrade}) and
 * restarts with a countdown; the starter copies the whole server folder first. The way back: {@link #rollback}.
 */
public final class McUpgrade {

    public enum State { NONE, WORKING, READY }

    /** MRtechnology's release of upgrades: only these may be offered. */
    private static final String RELEASE_FILE = "https://mrtechnology.marcelr.at/api/upgrades.json";
    private static final String RELEASE_FEED = "https://mrtechnology.marcelr.at/api/releases.json";
    private static final String STATE = "mc-upgrade";
    private static final long PERIOD_TICKS = 6 * 72_000L;
    /** The marker of a fresh upgrade goes once the server ran this long on the new version. */
    private static final long FRESH_TICKS = 5 * 60 * 20L;

    /** One line of the check list: ok | beta | warn | bad | unknown, with values for the texts. */
    public record Check(String key, String state, Map<String, Object> values) {
    }

    /** What the last check found. */
    public record Snapshot(long checked, State state, boolean beta, String current, String target, String paperVersion,
                           String paperBuild, String paperChannel, boolean released, Map<String, String> note,
                           List<Check> missing, List<Check> checks, List<Map<String, Object>> plugins,
                           List<Map<String, Object>> foreign, String eolEnd, boolean eol, long folderBytes,
                           long freeBytes, String error) {
    }

    private final MRAdmin plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private volatile Snapshot snapshot;
    private volatile boolean checking;
    private volatile String preparing;
    private volatile String prepareError;
    private BukkitTask task;
    private BukkitTask roomTask;
    /** "<room version>-><this version>" the waiting room was asked to follow (once per run, no loop on failure). */
    private volatile String roomOrdered;

    public McUpgrade(MRAdmin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ settings

    public boolean enabled() {
        return plugin.getConfig().getBoolean("server.upgrade.enabled", true);
    }

    private String proxyAddress() {
        return plugin.getConfig().getString("server.upgrade.proxy-address", "").strip();
    }

    /** Only for tests on a test server: Paper alpha builds count (never on a real server). */
    private boolean allowAlpha() {
        return plugin.getConfig().getBoolean("server.upgrade.allow-alpha", false);
    }

    /** Where the release file comes from - a file path only for tests. */
    private String releaseFile() {
        String s = plugin.getConfig().getString("server.upgrade.release-file", "").strip();
        return s.isEmpty() ? RELEASE_FILE : s;
    }

    // ------------------------------------------------------------------ lifecycle

    public void start() {
        stop();
        if (!enabled()) {
            snapshot = null;
            return;
        }
        // first look 2 minutes after the start (all plugins are there and the start has settled), then every 6 hours
        task = Bukkit.getScheduler().runTaskTimer(plugin, () -> check(false), 2400L, PERIOD_TICKS);
        Bukkit.getScheduler().runTaskLater(plugin, this::settleFresh, FRESH_TICKS);
        roomTask = Bukkit.getScheduler().runTaskTimer(plugin, this::followRoom, 1800L, 1200L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (roomTask != null) {
            roomTask.cancel();
            roomTask = null;
        }
    }

    public Snapshot snapshot() {
        return snapshot;
    }

    public boolean checking() {
        return checking;
    }

    /** What is being prepared right now ("download:Paper" ...), null if nothing. */
    public String preparing() {
        return preparing;
    }

    public String prepareError() {
        return prepareError;
    }

    /** The copy of the last upgrade (copy, from, to, bytes, time), empty if there is none. */
    public Properties copy() {
        StarterFiles files = files();
        Properties p = StarterFiles.read(files.upgradeCopy());
        String copy = p.getProperty("copy", "");
        if (!copy.isEmpty() && !Files.isDirectory(Path.of(copy))) {
            p.setProperty("missing", "true");
        }
        return p;
    }

    private StarterFiles files() {
        return new StarterFiles(plugin.getServer().getWorldContainer().toPath());
    }

    // ------------------------------------------------------------------ check

    /** Looks again (background). @return false if a check runs already */
    public boolean check(boolean byHand) {
        if (!enabled() || checking) {
            return false;
        }
        checking = true;
        String current = Bukkit.getMinecraftVersion();
        List<VersionManager.Entry> entries = plugin.versions() == null ? List.of() : plugin.versions().list();
        Map<String, Object[]> foreignLocal = plugin.foreignPlugins() == null ? Map.of() : plugin.foreignPlugins().local();
        RemotePlugins.Report room = plugin.waitingRoom().active() ? plugin.waitingRoom().remote().report("MRwaitroom") : null;
        List<String> exclude = plugin.backups() == null ? List.of() : plugin.backups().localFolders();
        Thread.ofVirtual().name("MRadmin-McUpgrade").start(() -> {
            try {
                Snapshot s = compute(current, entries, foreignLocal, room, exclude);
                snapshot = s;
                Bukkit.getScheduler().runTask(plugin, () -> notifyOnce(s));
            } catch (Exception e) {
                plugin.getLogger().fine("Minecraft upgrade check failed: " + e.getMessage());
                Snapshot old = snapshot;
                snapshot = new Snapshot(System.currentTimeMillis(), old == null ? State.NONE : old.state(),
                        old != null && old.beta(), current, old == null ? null : old.target(),
                        old == null ? null : old.paperVersion(), old == null ? null : old.paperBuild(),
                        old == null ? null : old.paperChannel(), old != null && old.released(),
                        old == null ? Map.of() : old.note(), old == null ? List.of() : old.missing(),
                        old == null ? List.of() : old.checks(), old == null ? List.of() : old.plugins(),
                        old == null ? List.of() : old.foreign(), old == null ? "" : old.eolEnd(), old != null && old.eol(),
                        old == null ? -1 : old.folderBytes(), old == null ? -1 : old.freeBytes(),
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            } finally {
                checking = false;
            }
        });
        return true;
    }

    private Snapshot compute(String current, List<VersionManager.Entry> entries, Map<String, Object[]> foreignLocal,
                             RemotePlugins.Report room, List<String> exclude) throws Exception {
        Paper paper = new Paper(at.marcelr.mradmin.starter.Main.userAgent());
        String family = family(current);
        Path sim = simulateFolder();
        Paper.VersionInfo own = paper.version(current);
        boolean eol = own != null && own.unsupported();
        String eolEnd = own == null ? "" : own.end();
        List<String> versions = paper.versions();
        // test run: "the next version" is the running one, with the newest Paper build of it
        String target = sim != null ? family : nextFamily(family, versions);
        String paperVersion = sim != null ? current : target == null ? null : newestIn(target, versions);
        Paper.Build build = paperVersion == null ? null
                : paper.latest(paperVersion, allowAlpha() ? Set.of("STABLE", "BETA", "ALPHA") : Set.of("STABLE", "BETA"));
        Paper.Build anyBuild = build != null || paperVersion == null ? build
                : paper.latest(paperVersion, Set.of("STABLE", "BETA", "ALPHA"));
        long now = System.currentTimeMillis();
        if (paperVersion == null || anyBuild == null) {
            return new Snapshot(now, State.NONE, false, current, target, paperVersion, null, null, false, Map.of(),
                    List.of(), List.of(), List.of(), List.of(), eolEnd, eol, -1, -1, null);
        }
        List<Check> missing = new ArrayList<>();
        if (build == null) {
            missing.add(new Check("paper-alpha", "bad", Map.of("version", paperVersion)));
        }
        // MRtechnology's release
        boolean released = false;
        Map<String, String> note = Map.of();
        JsonObject entry = sim != null ? null : releaseEntry(family, target);
        if (sim != null) {
            released = true;
            note = Map.of("de", "Probelauf: gleiche Minecraft-Version, Plugins aus " + sim + ". Die Welten werden nicht umgewandelt.",
                    "en", "Test run: same Minecraft version, plugins from " + sim + ". The worlds are not converted.");
        } else if (entry != null) {
            released = entry.has("released") && entry.get("released").getAsBoolean();
            note = notes(entry);
        }
        if (!released) {
            missing.add(new Check("not-released", "bad", Map.of("version", target)));
        }
        // Java
        Paper.VersionInfo targetInfo = paper.version(paperVersion);
        int javaNeed = targetInfo == null ? 0 : targetInfo.java();
        int javaHave = Runtime.version().feature();
        if (javaNeed > javaHave) {
            missing.add(new Check("java", "bad", Map.of("need", javaNeed, "have", javaHave)));
        }
        // the MRtechnology plugins of this server and of the waiting room
        JsonObject feed = feed();
        List<Map<String, Object>> plugins = new ArrayList<>();
        boolean beta = build != null && !"STABLE".equals(build.channel());
        for (VersionManager.Entry e : entries) {
            if (!e.isInstalled() || e.remote) {
                continue;
            }
            beta |= sim != null ? localLine(plugins, missing, e.name, e.installed, sim, "main")
                    : pluginLine(plugins, missing, e.name, e.installed, e.repository, target, feed, "main");
        }
        if (room != null && room.online()) {
            beta |= sim != null ? localLine(plugins, missing, room.name(), room.version(), sim, "room")
                    : pluginLine(plugins, missing, room.name(), room.version(), room.repository(), target, feed, "room");
        }
        State state = missing.isEmpty() ? State.READY : State.WORKING;

        // What the admin needs for the button (shown in the dialog; starter and space block it).
        List<Check> checks = new ArrayList<>();
        checks.add(new Check("starter", plugin.starter().active() ? "ok" : "bad", Map.of()));
        checks.add(new Check("java", javaNeed > javaHave ? "bad" : "ok", Map.of("need", javaNeed, "have", javaHave)));
        Path server = plugin.getServer().getWorldContainer().toPath().toAbsolutePath().normalize();
        long bytes = folderSize(server, exclude);
        long free = server.getParent() == null ? -1 : Files.getFileStore(server.getParent()).getUsableSpace();
        checks.add(new Check("space", free < 0 ? "unknown" : free >= bytes + bytes / 10 ? "ok" : "bad",
                Map.of("need", bytes + bytes / 10, "free", free)));
        checks.add(proxyCheck(target));
        if (room != null) {
            Object starter = room.host().get("starter");
            checks.add(new Check("room", !room.online() ? "warn" : Boolean.TRUE.equals(starter) ? "ok" : "warn",
                    Map.of("online", room.online())));
        }
        List<Map<String, Object>> foreign = foreign(foreignLocal, paperVersion);
        for (Map<String, Object> f : foreign) {
            if (!"ok".equals(f.get("state"))) {
                checks.add(new Check("foreign", "warn", Map.of("plugin", f.get("name"))));
            }
        }
        return new Snapshot(now, state, beta, current, target, paperVersion, build == null ? String.valueOf(anyBuild.id())
                : String.valueOf(build.id()), build == null ? anyBuild.channel() : build.channel(), released, note,
                missing, checks, plugins, foreign, eolEnd, eol, bytes, free, null);
    }

    /** Test run: the plugin's JAR comes from the local folder. @return false (never a beta) */
    private boolean localLine(List<Map<String, Object>> plugins, List<Check> missing, String name, String installed,
                              Path folder, String server) {
        Path jar = localJar(folder, name);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("server", server);
        m.put("installed", installed);
        m.put("version", jar == null ? null : jar.getFileName().toString());
        m.put("beta", false);
        plugins.add(m);
        if (jar == null) {
            missing.add(new Check("plugin", "bad", Map.of("plugin", name, "version", folder.toString())));
        }
        return false;
    }

    /** The JAR in the folder whose plugin.yml has this name, or null. */
    static Path localJar(Path folder, String name) {
        try (var list = Files.list(folder)) {
            return list.filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .filter(p -> name.equals(at.marcelr.mradmin.starter.Upgrade.pluginName(p)))
                    .findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Only for test servers: a test run of the whole upgrade on the running Minecraft version. The plugins come from
     * this folder (relative to MRadmin's folder or absolute) instead of their GitHub releases. Null = off.
     */
    private Path simulateFolder() {
        String v = plugin.getConfig().getString("server.upgrade.simulate", "").strip();
        if (v.isEmpty()) {
            return null;
        }
        Path p = plugin.getDataFolder().toPath().resolve(v).toAbsolutePath().normalize();
        return Files.isDirectory(p) ? p : null;
    }

    /** Whether a test run is set up (shown in the web interface). */
    public boolean simulating() {
        return simulateFolder() != null;
    }

    /** @return true if the plugin's newest release for the target is a beta */
    private boolean pluginLine(List<Map<String, Object>> plugins, List<Check> missing, String name, String installed,
                               String repository, String target, JsonObject feed, String server) throws Exception {
        ReleasePicker.Release r = ReleasePicker.pick(releases(feed, repository), name, target, false, true);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("server", server);
        m.put("installed", installed);
        m.put("version", r == null ? null : r.version());
        m.put("beta", r != null && r.prerelease());
        plugins.add(m);
        if (r == null) {
            missing.add(new Check("plugin", "bad", Map.of("plugin", name, "version", target)));
            return false;
        }
        return r.prerelease();
    }

    private Check proxyCheck(String target) {
        String address = proxyAddress();
        if (address.isEmpty()) {
            return new Check("proxy", plugin.waitingRoom().active() ? "unknown" : "none", Map.of());
        }
        try {
            String host = address;
            int port = 25565;
            int colon = address.lastIndexOf(':');
            if (colon > 0 && address.indexOf(':') == colon) {
                host = address.substring(0, colon);
                port = Integer.parseInt(address.substring(colon + 1));
            }
            String name = ProxyPing.versionName(host, port);
            ProxyPing.Range range = ProxyPing.parse(name);
            if (range == null) {
                return new Check("proxy", "unknown", Map.of("name", name));
            }
            boolean ok = compare(family(range.newest()), target) >= 0;
            return new Check("proxy", ok ? "ok" : "bad", Map.of("software", range.software(), "newest", range.newest()));
        } catch (IOException | RuntimeException e) {
            return new Check("proxy", "unknown", Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    /** Foreign plugins: is there a version for the target (Modrinth / GitHub through ForeignPlugins)? */
    private List<Map<String, Object>> foreign(Map<String, Object[]> local, String minecraft) {
        var fp = plugin.foreignPlugins();
        if (fp == null || local.isEmpty()) {
            return List.of();
        }
        var infos = fp.withHashes(local);
        List<Map<String, Object>> view = fp.view("main", infos, minecraft);
        // the lookups run in the background - ask again for a few seconds
        for (int i = 0; i < 20 && view.stream().anyMatch(m -> "checking".equals(m.get("state"))); i++) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            view = fp.view("main", infos, minecraft);
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> m : view) {
            String s = String.valueOf(m.get("state"));
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("name", m.get("name"));
            f.put("state", s.equals("current") || s.equals("newer") ? "ok" : s.equals("no-version") ? "missing" : "unknown");
            if (m.get("latest") instanceof Map<?, ?> latest) {
                f.put("version", latest.get("version"));
            }
            list.add(f);
        }
        return list;
    }

    // ------------------------------------------------------------------ waiting room

    /**
     * Server thread, every minute: this server runs a newer Minecraft version than the waiting room (it was upgraded) -
     * the waiting room follows. MRadmin only looks up what to download (Paper, MRwaitroom, MRadmin as its starter);
     * MRwaitroom downloads and checks it itself, asks waiting players to reconnect with the new version and lets its
     * starter switch over once nobody waits. Once per run and room version - a failure is not repeated in a loop.
     */
    private void followRoom() {
        if (!enabled() || !plugin.waitingRoom().active()) {
            return;
        }
        RemotePlugins remote = plugin.waitingRoom().remote();
        RemotePlugins.Report room = remote.report("MRwaitroom");
        if (room == null || !room.online() || !Boolean.TRUE.equals(room.host().get("starter"))) {
            return;
        }
        String roomVersion = String.valueOf(room.host().getOrDefault("minecraft", ""));
        String current = Bukkit.getMinecraftVersion();
        if (simulating()) {
            followRoomTestRun(remote, room, roomVersion, current);
            return;
        }
        if (roomVersion.isEmpty() || compare(family(roomVersion), family(current)) >= 0
                || (roomVersion + "->" + current).equals(roomOrdered) || remote.openOrder("MRwaitroom", "mc-upgrade") != null) {
            return;
        }
        roomOrdered = roomVersion + "->" + current;
        String repository = room.repository();
        String own = plugin.versions() == null ? null : plugin.versions().list().stream()
                .filter(e -> e.name.equals("MRadmin")).map(e -> e.repository).findFirst().orElse(null);
        Thread.ofVirtual().name("MRadmin-McUpgrade-room").start(() -> {
            try {
                Paper.Build build = new Paper(at.marcelr.mradmin.starter.Main.userAgent()).latest(current,
                        allowAlpha() ? Set.of("STABLE", "BETA", "ALPHA") : Set.of("STABLE", "BETA"));
                if (build == null) {
                    throw new IOException("no Paper build for " + current);
                }
                JsonObject feed = feed();
                ReleasePicker.Release room2 = ReleasePicker.pick(releases(feed, repository), "MRwaitroom", family(current), false, true);
                ReleasePicker.Release starter = own == null ? null
                        : ReleasePicker.pick(releases(feed, own), "MRadmin", family(current), false, true);
                if (room2 == null || room2.sha256() == null || starter == null || starter.sha256() == null) {
                    throw new IOException("no MRwaitroom or MRadmin release for Minecraft " + family(current));
                }
                String error = remote.orderMcUpgrade("MRwaitroom", roomVersion, current, build, room2, starter);
                if (error != null) {
                    throw new IOException(error);
                }
                plugin.getLogger().info("The waiting room runs Minecraft " + roomVersion + " - asked it to follow to "
                        + current + " (Paper build " + build.id() + ", it switches over once nobody waits).");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                plugin.getLogger().warning("Could not ask the waiting room to follow to Minecraft " + current + ": "
                        + e.getMessage() + " - it is tried again after the next restart.");
            }
        });
    }

    /**
     * Test run: after this server was switched (copy newer than the start of the waiting room), the waiting room does
     * the same once - with its own local JARs (it only takes part if it has its own test folder set).
     */
    private void followRoomTestRun(RemotePlugins remote, RemotePlugins.Report room, String roomVersion, String current) {
        // the result of the last switch stays (the copy may already be deleted)
        Properties result = new Properties();
        try (var in = Files.newBufferedReader(files().upgradeResult())) {
            result.load(in);
        } catch (IOException e) {
            return;
        }
        long copied = "true".equals(result.getProperty("ok")) ? longNumber(result.getProperty("time")) : 0;
        Object started = room.host().get("startedAt");
        long roomStarted = started instanceof Number n ? n.longValue() : 0;
        if (copied == 0 || roomStarted == 0 || roomStarted > copied || ("test:" + copied).equals(roomOrdered)
                || remote.openOrder("MRwaitroom", "mc-upgrade") != null) {
            return;
        }
        roomOrdered = "test:" + copied;
        Thread.ofVirtual().name("MRadmin-McUpgrade-room").start(() -> {
            try {
                Paper.Build build = new Paper(at.marcelr.mradmin.starter.Main.userAgent()).latest(current,
                        Set.of("STABLE", "BETA"));
                if (build == null) {
                    throw new IOException("no Paper build for " + current);
                }
                String error = remote.orderMcUpgradeTestRun("MRwaitroom", roomVersion, current, build);
                if (error != null) {
                    throw new IOException(error);
                }
                plugin.getLogger().info("Test run: asked the waiting room to switch over as well (Paper build " + build.id() + ").");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                plugin.getLogger().warning("Test run: could not ask the waiting room: " + e.getMessage());
            }
        });
    }

    // ------------------------------------------------------------------ notices

    /** Once per target / per end of support: the admins hear it (server thread). */
    private void notifyOnce(Snapshot s) {
        YamlConfiguration y = loadState();
        boolean changed = false;
        if (s.state() == State.WORKING && !s.target().equals(y.getString("told.working"))) {
            y.set("told.working", s.target());
            changed = true;
            plugin.push("mc-upgrade", "mc-upgrade:" + s.target(), "mc-upgrade-working", "/admin/server", null,
                    "version", s.target());
        }
        if (s.state() == State.READY && !s.target().equals(y.getString("told.ready"))) {
            y.set("told.ready", s.target());
            changed = true;
            plugin.push("mc-upgrade", "mc-upgrade:" + s.target(), s.beta() ? "mc-upgrade-ready-beta" : "mc-upgrade-ready",
                    "/admin/server", null, "version", s.target());
        }
        if (s.eol() && !s.current().equals(y.getString("told.eol"))) {
            y.set("told.eol", s.current());
            changed = true;
            plugin.push("mc-upgrade", null, "mc-upgrade-eol", "/admin/server", null, "version", s.current());
            plugin.discord().log("paper-eol", "version", s.current(), "end", s.eolEnd().isEmpty() ? "-" : s.eolEnd());
            plugin.getLogger().warning("Paper no longer supports Minecraft " + s.current() + " - there will be no more"
                    + " Paper updates for it." + (s.target() == null ? "" : " Minecraft " + s.target() + " is offered"
                    + " on the page Server (main server)."));
        }
        if (changed) {
            saveState(y);
        }
    }

    private YamlConfiguration loadState() {
        YamlConfiguration y = new YamlConfiguration();
        try {
            String text = plugin.storage().loadState(STATE);
            if (text != null && !text.isBlank()) {
                y.loadFromString(text);
            }
        } catch (Exception e) {
            plugin.getLogger().fine("mc-upgrade state not readable: " + e.getMessage());
        }
        return y;
    }

    private void saveState(YamlConfiguration y) {
        String text = y.saveToString();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> plugin.storage().saveState(STATE, text));
    }

    /** After a fresh upgrade: the server runs on the new version, the marker goes (the starter's crash hint stops). */
    private void settleFresh() {
        try {
            Files.deleteIfExists(files().upgradeFresh());
        } catch (IOException ignored) {
            // Tried again next start.
        }
    }

    // ------------------------------------------------------------------ upgrade

    /**
     * Downloads everything for the upgrade, leaves the order for the starter and starts the countdown (background;
     * the result shows in {@link #preparing()} / {@link #prepareError()}).
     *
     * @param target  folder for the copy, "" = next to the server
     * @param delayMs countdown
     * @return null if started, otherwise an error key
     */
    public String upgrade(String target, long delayMs, String by) {
        Snapshot s = snapshot;
        if (s == null || s.state() != State.READY) {
            return "upgrade-not-ready";
        }
        if (!plugin.starter().active()) {
            return "upgrade-no-starter";
        }
        if (preparing != null || plugin.restarts().running()) {
            return "upgrade-busy";
        }
        if (s.checks().stream().anyMatch(c -> "bad".equals(c.state()))) {
            return "upgrade-checks";
        }
        String copyError = checkTarget(target);
        if (copyError != null) {
            return copyError;
        }
        List<VersionManager.Entry> entries = plugin.versions().list();
        List<String> exclude = plugin.backups() == null ? List.of() : plugin.backups().localFolders();
        preparing = "start";
        prepareError = null;
        Thread.ofVirtual().name("MRadmin-McUpgrade-prepare").start(() -> {
            try {
                prepare(s, target, entries, exclude);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    String reason = plugin.messages().server(() -> plugin.messages().plain("upgrade-reason")
                            .replace("{version}", s.target()));
                    if (!plugin.restarts().start(delayMs, by, true, reason)) {
                        cancelled();
                        prepareError = "upgrade-busy";
                    } else {
                        plugin.discord().log("mc-upgrade-started", "admin", by, "from", s.current(), "to", s.target());
                        plugin.eventLog().add("MRadmin", "mc-upgrade-started", by + ": " + s.current() + " -> " + s.target(), 0x3498DB);
                    }
                    preparing = null;
                });
            } catch (Exception e) {
                cancelled();
                prepareError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                plugin.getLogger().warning("Upgrade to Minecraft " + s.target() + " not started: " + prepareError);
                preparing = null;
            }
        });
        return null;
    }

    /** null if the folder can take the copy, otherwise an error key. */
    String checkTarget(String target) {
        Path server = plugin.getServer().getWorldContainer().toPath().toAbsolutePath().normalize();
        String t = target == null ? "" : target.strip();
        if (t.isEmpty()) {
            return null;
        }
        Path p;
        try {
            p = server.resolve(t).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            return "upgrade-target-invalid";
        }
        if (p.startsWith(server) || server.startsWith(p)) {
            return "upgrade-target-inside";
        }
        if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
            return "upgrade-target-exists";
        }
        Path parent = p.getParent();
        while (parent != null && !Files.isDirectory(parent)) {
            parent = parent.getParent();
        }
        try {
            Snapshot s = snapshot;
            if (parent == null || (s != null && s.folderBytes() > 0
                    && Files.getFileStore(parent).getUsableSpace() < s.folderBytes() + s.folderBytes() / 10)) {
                return "upgrade-target-space";
            }
        } catch (IOException e) {
            return "upgrade-target-invalid";
        }
        return null;
    }

    private void prepare(Snapshot s, String target, List<VersionManager.Entry> entries, List<String> exclude)
            throws Exception {
        StarterFiles files = files();
        Path dir = files.upgradeDir();
        deleteTree(dir);
        Files.createDirectories(dir);
        Properties order = new Properties();
        order.setProperty("from", s.current());
        order.setProperty("to", s.paperVersion());
        order.setProperty("target", target == null ? "" : target.strip());
        order.setProperty("exclude", String.join(",", exclude));
        // Paper
        preparing = "Paper";
        Paper paper = new Paper(at.marcelr.mradmin.starter.Main.userAgent());
        Paper.Build build = paper.latest(s.paperVersion(), allowAlpha() ? Set.of("STABLE", "BETA", "ALPHA")
                : Set.of("STABLE", "BETA"));
        if (build == null) {
            throw new IOException("no Paper build for " + s.paperVersion());
        }
        paper.download(build, dir.resolve(build.file()));
        order.setProperty("paper.file", build.file());
        order.setProperty("paper.sha256", build.sha256());
        order.setProperty("paper.build", String.valueOf(build.id()));
        // the MRtechnology plugins of this server; MRadmin also becomes the next starter
        JsonObject feed = feed();
        for (VersionManager.Entry e : entries) {
            if (!e.isInstalled() || e.remote) {
                continue;
            }
            preparing = e.name;
            Path sim = simulateFolder();
            if (sim != null) {
                Path jar = localJar(sim, e.name);
                if (jar == null) {
                    throw new IOException("no JAR of " + e.name + " in " + sim);
                }
                String file = jar.getFileName().toString();
                Files.copy(jar, dir.resolve(file), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                String sha = sha256(dir.resolve(file));
                order.setProperty("plugin." + e.name + ".file", file);
                order.setProperty("plugin." + e.name + ".sha256", sha);
                if (e.name.equals("MRadmin")) {
                    order.setProperty("starter.file", file);
                    order.setProperty("starter.sha256", sha);
                }
                continue;
            }
            ReleasePicker.Release r = ReleasePicker.pick(releases(feed, e.repository), e.name, s.target(), false, true);
            if (r == null || r.sha256() == null) {
                throw new IOException("no release of " + e.name + " for Minecraft " + s.target());
            }
            download(r, e.repository, dir.resolve(r.asset()));
            order.setProperty("plugin." + e.name + ".file", r.asset());
            order.setProperty("plugin." + e.name + ".sha256", r.sha256());
            if (e.name.equals("MRadmin")) {
                order.setProperty("starter.file", r.asset());
                order.setProperty("starter.sha256", r.sha256());
            }
        }
        if (order.getProperty("starter.file") == null) {
            throw new IOException("no MRadmin release for Minecraft " + s.target());
        }
        StarterFiles.write(dir.resolve("order.properties"), order, "Upgrade ordered in MRadmin - carried out by the starter");
        plugin.getLogger().info("Upgrade to Minecraft " + s.paperVersion() + " prepared (Paper build " + build.id()
                + ") - the starter carries it out on the restart.");
    }

    private static long longNumber(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            for (int n; (n = in.read(buffer)) > 0; ) {
                digest.update(buffer, 0, n);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Downloads a release JAR from the plugin's own GitHub releases and checks its SHA-256. */
    private void download(ReleasePicker.Release r, String repository, Path file) throws Exception {
        if (!r.download().startsWith("https://github.com/" + repository + "/releases/download/")) {
            throw new IOException("download address of " + r.asset() + " is not the official release");
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(r.download())).timeout(Duration.ofMinutes(5))
                .header("User-Agent", "MRadmin/" + plugin.getPluginMeta().getVersion()).GET().build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() / 100 != 2) {
            response.body().close();
            throw new IOException(r.asset() + ": HTTP " + response.statusCode());
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                digest.update(buffer, 0, n);
                out.write(buffer, 0, n);
            }
        }
        if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(r.sha256())) {
            Files.deleteIfExists(file);
            throw new IOException(r.asset() + ": checksum does not match");
        }
    }

    /** The countdown of an upgrade or rollback was cancelled (or not started): the orders go. */
    public void cancelled() {
        StarterFiles files = files();
        deleteTree(files.upgradeDir());
        try {
            Files.deleteIfExists(files.rollbackOrder());
        } catch (IOException ignored) {
            // The starter would find it - checked again on the next cancel.
        }
    }

    /**
     * Back to the copy of the last upgrade: the order for the starter, then a restart with a countdown.
     *
     * @return null if started, otherwise an error key
     */
    public String rollback(long delayMs, String by) {
        Properties copy = copy();
        if (copy.getProperty("copy", "").isEmpty() || copy.containsKey("missing")) {
            return "upgrade-no-copy";
        }
        if (!plugin.starter().active()) {
            return "upgrade-no-starter";
        }
        if (preparing != null || plugin.restarts().running()) {
            return "upgrade-busy";
        }
        try {
            StarterFiles.writeText(files().rollbackOrder(), String.valueOf(System.currentTimeMillis()));
        } catch (IOException e) {
            return "upgrade-io";
        }
        String reason = plugin.messages().server(() -> plugin.messages().plain("rollback-reason")
                .replace("{version}", copy.getProperty("from", "?")));
        if (!plugin.restarts().start(delayMs, by, true, reason)) {
            cancelled();
            return "upgrade-busy";
        }
        plugin.discord().log("mc-rollback-started", "admin", by, "version", copy.getProperty("from", "?"));
        return null;
    }

    /** Deletes the copy of the last upgrade (by hand, after the admin confirmed). */
    public String deleteCopy(String by) {
        Properties copy = copy();
        String folder = copy.getProperty("copy", "");
        if (folder.isEmpty()) {
            return "upgrade-no-copy";
        }
        Thread.ofVirtual().name("MRadmin-McUpgrade-delete").start(() -> {
            deleteTree(Path.of(folder));
            try {
                Files.deleteIfExists(files().upgradeCopy());
            } catch (IOException ignored) {
                // Shown as "missing" then.
            }
            plugin.getLogger().info(by + " deleted the copy from before the Minecraft upgrade (" + folder + ").");
        });
        return null;
    }

    // ------------------------------------------------------------------ helpers

    /** The release entry from -&gt; to of MRtechnology's file, null if there is none. */
    private JsonObject releaseEntry(String from, String to) throws Exception {
        String source = releaseFile();
        String body;
        if (source.startsWith("https://")) {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(source)).timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "MRadmin/" + plugin.getPluginMeta().getVersion()).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 404) {
                return null;
            }
            if (r.statusCode() / 100 != 2) {
                throw new IOException("release file: HTTP " + r.statusCode());
            }
            body = r.body();
        } else {
            body = Files.readString(plugin.getDataFolder().toPath().resolve(source));
        }
        return pickRelease(JsonParser.parseString(body), from, to);
    }

    /** The entry from -&gt; to in the release file (pure logic). */
    static JsonObject pickRelease(JsonElement json, String from, String to) {
        if (json == null || !json.isJsonObject() || !json.getAsJsonObject().has("upgrades")) {
            return null;
        }
        for (JsonElement e : json.getAsJsonObject().getAsJsonArray("upgrades")) {
            if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                if (from.equals(str(o, "from")) && to.equals(str(o, "to"))) {
                    return o;
                }
            }
        }
        return null;
    }

    private static Map<String, String> notes(JsonObject entry) {
        Map<String, String> m = new LinkedHashMap<>();
        if (entry.has("note") && entry.get("note").isJsonObject()) {
            for (var e : entry.getAsJsonObject("note").entrySet()) {
                if (e.getValue().isJsonPrimitive() && e.getKey().matches("[a-z]{2}")) {
                    String text = e.getValue().getAsString();
                    m.put(e.getKey(), text.length() > 1000 ? text.substring(0, 1000) : text);
                }
            }
        }
        return m;
    }

    private JsonObject feed() {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(RELEASE_FEED)).timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "MRadmin/" + plugin.getPluginMeta().getVersion()).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() / 100 == 2) {
                return JsonParser.parseString(r.body()).getAsJsonObject().getAsJsonObject("repos");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            plugin.getLogger().fine("Release file of the website not readable: " + e.getMessage());
        }
        return null;
    }

    private JsonArray releases(JsonObject feed, String repository) throws Exception {
        JsonElement fromFeed = feed == null ? null : feed.get(repository.toLowerCase(Locale.ROOT));
        if (fromFeed != null && fromFeed.isJsonArray()) {
            return fromFeed.getAsJsonArray();
        }
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + repository
                + "/releases?per_page=50")).timeout(Duration.ofSeconds(20)).header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MRadmin/" + plugin.getPluginMeta().getVersion()).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() / 100 != 2) {
            throw new IOException("releases of " + repository + ": HTTP " + r.statusCode());
        }
        return JsonParser.parseString(r.body()).getAsJsonArray();
    }

    /** Size of the server folder without what the copy leaves out. */
    static long folderSize(Path server, List<String> exclude) throws IOException {
        long[] bytes = {0};
        List<String> ex = new ArrayList<>(exclude);
        ex.add("cache/");
        Files.walkFileTree(server, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String rel = server.relativize(dir).toString().replace('\\', '/');
                return !rel.isEmpty() && ex.stream().anyMatch(e -> (rel + "/").startsWith(e))
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                bytes[0] += attrs.size();
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return FileVisitResult.CONTINUE;
            }
        });
        return bytes[0];
    }

    private static void deleteTree(Path dir) {
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
            // Left over.
        }
    }

    /** "26.3.1" -&gt; "26.3", "26.4" -&gt; "26.4" (the plugins are built per family). */
    static String family(String version) {
        String[] p = version.split("[^0-9]+");
        return p.length >= 2 ? p[0] + "." + p[1] : version;
    }

    /** The next family after {@code family} Paper has builds for, null if none. */
    static String nextFamily(String family, List<String> versions) {
        String next = null;
        for (String v : versions) {
            String f = family(v);
            if (compare(f, family) > 0 && (next == null || compare(f, next) < 0)) {
                next = f;
            }
        }
        return next;
    }

    /** The newest version of a family ("26.4.1" before "26.4"). */
    static String newestIn(String family, List<String> versions) {
        String best = null;
        for (String v : versions) {
            if (family(v).equals(family) && (best == null || compare(v, best) > 0)) {
                best = v;
            }
        }
        return best;
    }

    static int compare(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int u = i < x.length ? number(x[i]) : 0;
            int v = i < y.length ? number(y[i]) : 0;
            if (u != v) {
                return Integer.compare(u, v);
            }
        }
        return 0;
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9].*$", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    /** Who may see and start it. */
    public static String permission() {
        return Perms.SERVER_UPGRADE;
    }
}
