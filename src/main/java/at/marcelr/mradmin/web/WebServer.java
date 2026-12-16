package at.marcelr.mradmin.web;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Settings;
import at.marcelr.mradmin.web.auth.WebAuth;
import at.marcelr.mradmin.web.auth.WebPermissions;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/**
 * The web interface: a small HTTP server built into Java, every request on its own virtual thread - nothing runs on
 * the server thread. It listens only locally by default; HTTPS and the domain come from the reverse proxy in front.
 * <p>
 * Serves the interface (web/ in the plugin JAR, built from the Svelte project) and the JSON API under /api. API
 * routes need a valid session and the permission mradmin.web unless they are public (sign-in, setup). Requests that
 * change something must carry the header {@code X-MRadmin: 1} and, if the browser sends one, the right Origin - a
 * foreign page cannot trigger actions with the visitor's cookie.
 */
public final class WebServer {

    /** Name of the session cookie. */
    public static final String COOKIE = "mradmin_session";
    /** Name of the cookie of the player area (/web) - separate from the team's session. */
    public static final String PLAYER_COOKIE = "mradmin_player";
    private static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; connect-src 'self'; font-src 'self'; object-src 'none'; "
            + "base-uri 'none'; form-action 'self'; frame-ancestors 'none'; "
            // Frames only for the Embed block of the player area (e.g. a live map of a plugin), http(s) only.
            + "frame-src http: https:";

    /** A route handler; throw {@link Http.WebException} to answer with an error. */
    public interface Handler {
        void handle(Http http) throws Exception;
    }

    private record Route(String method, String[] parts, Handler handler, boolean open, boolean self, boolean account,
                         boolean deck) {
    }

    private final MRAdmin plugin;
    private final WebAuth auth;
    private final WebPermissions permissions;
    private final List<Route> routes = new ArrayList<>();
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private HttpServer server;
    /** Address the running server listens on (to see whether a reload must restart it). */
    private String boundBind;
    private int boundPort;
    private ExecutorService executor;
    private final WebEvents events = new WebEvents();
    private volatile Map<String, Object> snapshot = Map.of();
    private org.bukkit.scheduler.BukkitTask snapshotTask;
    /** Started with the web interface and stopped with it (e.g. the console log reader). */
    private final java.util.List<Runnable[]> lifecycle = new java.util.ArrayList<>();
    private org.bukkit.scheduler.BukkitTask pruneTask;

    public WebServer(MRAdmin plugin, WebAuth auth, WebPermissions permissions) {
        this.plugin = plugin;
        this.auth = auth;
        this.permissions = permissions;
        this.passkeys = new at.marcelr.mradmin.web.auth.Passkeys(plugin, auth);
        this.push = new at.marcelr.mradmin.web.push.PushService(plugin, auth, permissions);
        this.discord = new at.marcelr.mradmin.web.auth.DiscordLogin(plugin);
        this.requests = new PublicRequests(plugin, this);
        this.applications = new Applications(plugin, this);
        this.playerSessions = new at.marcelr.mradmin.web.self.PlayerSessions(plugin);
        this.deckDevices = new at.marcelr.mradmin.web.deck.DeckDevices(plugin);
        auth.useSessions(playerSessions);
        this.news = new at.marcelr.mradmin.news.News(plugin);
    }

    private final PublicRequests requests;
    private final Applications applications;

    /** Whitelist applications from the start page (public, become tickets once the address is confirmed). */
    public Applications applications() {
        return applications;
    }

    /** Unban requests and the contact form (public, without sign-in). */
    public PublicRequests requests() {
        return requests;
    }

    private final at.marcelr.mradmin.web.auth.DiscordLogin discord;
    /** session id -> until when a Discord confirmation counts (once) */
    private final Map<String, Long> discordConfirmed = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long DISCORD_CONFIRM_MILLIS = 2 * 60_000L;

    public at.marcelr.mradmin.web.auth.DiscordLogin discord() {
        return discord;
    }

    /** After a Discord check for this session: the next sensitive step within 2 minutes is confirmed. */
    public void discordConfirmed(String session) {
        discordConfirmed.put(session, System.currentTimeMillis() + DISCORD_CONFIRM_MILLIS);
    }

    private final at.marcelr.mradmin.web.push.PushService push;

    /** Push notifications - also used by tickets, health, maintenance to notify the team. */
    public at.marcelr.mradmin.web.push.PushService push() {
        return push;
    }

    private final at.marcelr.mradmin.web.auth.Passkeys passkeys;

    public WebAuth auth() {
        return auth;
    }

    public at.marcelr.mradmin.web.auth.Passkeys passkeys() {
        return passkeys;
    }

    /**
     * A sensitive step is confirmed by the member with one of their own sign-ins: a fresh 2FA code ({code}), a passkey
     * ({request, credential}, after POST /api/confirm/passkey), Discord ({discord: true}, after the round trip) or
     * their password ({password}).
     */
    public boolean confirmed(Http http) throws java.io.IOException {
        if ("true".equals(http.string("discord"))) {
            Long until = discordConfirmed.remove(http.session().id());
            return until != null && until >= System.currentTimeMillis();
        }
        var credential = http.body().get("credential");
        if (credential != null && !credential.isJsonNull()) {
            return passkeys.finishConfirm(http.account().id(), http.string("request"), credential.toString());
        }
        String password = http.string("password");
        if (password != null && !password.isEmpty()) {
            return auth.checkPassword(http.account().id(), password);
        }
        return auth.confirmCode(http.account().id(), http.string("code"));
    }

    public WebPermissions permissions() {
        return permissions;
    }

    public MRAdmin plugin() {
        return plugin;
    }

    /** A route of the administration: a session, the team permission and an own sign-in; {name} parts allowed. */
    public void route(String method, String path, Handler handler) {
        routes.add(new Route(method, path.split("/"), handler, false, false, false, false));
    }

    /** A route of the own account (sign-ins, browsers): any signed-in browser, also without the team permission. */
    public void account(String method, String path, Handler handler) {
        routes.add(new Route(method, path.split("/"), handler, false, false, true, false));
    }

    /** A route anyone may call (sign-in, setup). */
    public void open(String method, String path, Handler handler) {
        routes.add(new Route(method, path.split("/"), handler, true, false, false, false));
    }

    /**
     * A route of the player area: needs a player session (cookie {@link #PLAYER_COOKIE}, see
     * {@link at.marcelr.mradmin.web.self.PlayerSessions}) and player-web.enabled. {@link Http#player()} is the player.
     */
    public void self(String method, String path, Handler handler) {
        routes.add(new Route(method, path.split("/"), handler, false, true, false, false));
    }

    /**
     * A route of the Stream Deck: the device's own key in the header {@code Authorization: Bearer <key>} (see
     * {@link at.marcelr.mradmin.web.deck.DeckDevices}), stream-deck.enabled and mradmin.deck. {@link Http#player()} is
     * the player the Stream Deck belongs to; its id is the device's.
     */
    public void deck(String method, String path, Handler handler) {
        routes.add(new Route(method, path.split("/"), handler, false, false, false, true));
    }

    private final at.marcelr.mradmin.web.deck.DeckDevices deckDevices;

    /** Connected Stream Decks. */
    public at.marcelr.mradmin.web.deck.DeckDevices deckDevices() {
        return deckDevices;
    }

    private final at.marcelr.mradmin.web.self.PlayerSessions playerSessions;
    private final at.marcelr.mradmin.news.News news;

    /** News and changelogs of the team for the players' own page. */
    public at.marcelr.mradmin.news.News news() {
        return news;
    }

    public at.marcelr.mradmin.web.self.PlayerSessions playerSessions() {
        return playerSessions;
    }

    public boolean running() {
        return server != null;
    }

    public WebEvents events() {
        return events;
    }

    /** The server state of the last second (TPS, players, maintenance, ticket counts) - see {@link WebSnapshot}. */
    public Map<String, Object> snapshot() {
        return snapshot;
    }

    /**
     * Runs {@code action} on the server thread and waits for the result - for the few things that must happen there
     * (Bukkit, the ticket data). Never call it from the server thread itself.
     */
    public <T> T sync(java.util.concurrent.Callable<T> action) throws Exception {
        if (!plugin.isEnabled()) {
            // shutting down: no more tasks on the server thread - the page simply asks again later
            throw new Http.WebException(503, "busy");
        }
        try {
            return org.bukkit.Bukkit.getScheduler().callSyncMethod(plugin, action).get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException | org.bukkit.plugin.IllegalPluginAccessException e) {
            throw new Http.WebException(503, "busy");
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
    }

    // --------------------------------------------------------------- lifecycle

    /** Starts (or restarts) with the current settings; does nothing if web.enabled is false. */
    /**
     * On enable and after every reload. A running server is only restarted if its address changes or it is switched
     * off - and then a moment later: a restart ends all running requests, among them the one that caused the reload
     * (saving the config in the browser), which would never get its answer.
     */
    public void start() {
        Settings.WebSettings s = plugin.settings().web();
        if (server != null) {
            if (s.enabled() && s.bind().equals(boundBind) && s.port() == boundPort) {
                return;
            }
            org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, this::restart, 40L);
            return;
        }
        restart();
    }

    private void restart() {
        stop();
        Settings.WebSettings s = plugin.settings().web();
        if (!s.enabled()) {
            return;
        }
        try {
            server = HttpServer.create(new InetSocketAddress(s.bind(), s.port()), 0);
            executor = Executors.newVirtualThreadPerTaskExecutor();
            server.setExecutor(executor);
            server.createContext("/", this::handle);
            server.start();
            boundBind = s.bind();
            boundPort = s.port();
            snapshotTask = org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, () -> snapshot = WebSnapshot.build(plugin), 1L, 20L);
            // Retention period of the log (web.privacy.audit-retention): now and every 6 hours.
            pruneTask = org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, () -> plugin.storage().pruneAudit(
                    System.currentTimeMillis() - plugin.settings().web().auditRetention()), 20L, 6 * 72_000L);
            lifecycle.forEach(l -> l[0].run());
            plugin.getLogger().info("Web interface listening on " + s.bind() + ":" + s.port()
                    + (s.publicUrl().isEmpty() ? " (set web.public-url to the address of your reverse proxy)" : " for " + s.publicUrl()) + ".");
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().severe("Could not start the web interface on " + s.bind() + ":" + s.port() + ": " + e.getMessage());
            server = null;
        }
    }

    /** {@code start} runs whenever the web interface starts, {@code stop} when it stops. */
    public void lifecycle(Runnable start, Runnable stop) {
        lifecycle.add(new Runnable[] {start, stop});
    }

    public void stop() {
        lifecycle.forEach(l -> l[1].run());
        if (snapshotTask != null) {
            snapshotTask.cancel();
            snapshotTask = null;
        }
        if (pruneTask != null) {
            pruneTask.cancel();
            pruneTask = null;
        }
        if (server != null) {
            server.stop(1);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    // ---------------------------------------------------------------- requests

    private void handle(HttpExchange exchange) {
        Settings.WebSettings s = plugin.settings().web();
        Http http = new Http(exchange, s.trustedProxies(), s.maskIp());
        try {
            securityHeaders(exchange);
            String path = http.path();
            if (path.startsWith("/api/")) {
                api(http, s);
            } else if (http.method().equals("GET") || http.method().equals("HEAD")) {
                staticFile(http, path);
            } else {
                http.error(405, "method");
            }
        } catch (Http.WebException e) {
            answer(http, e.status, e.key);
        } catch (Exception e) {
            if (e instanceof java.io.IOException && exchange.getResponseCode() != -1) {
                // The answer was already on its way: the browser went away (page changed, tab closed) - nothing to report.
                plugin.getLogger().fine("Web request " + http.method() + " " + http.path() + " - the browser went away: " + e.getMessage());
                return;
            }
            plugin.getLogger().log(Level.WARNING, "Web request " + http.method() + " " + http.path() + " failed", e);
            answer(http, 500, "server");
        } finally {
            exchange.close();
        }
    }

    private void answer(Http http, int status, String key) {
        try {
            http.error(status, key);
        } catch (IOException ignored) {
            // the browser is gone
        }
    }

    private void api(Http http, Settings.WebSettings s) throws Exception {
        boolean change = !http.method().equals("GET") && !http.method().equals("HEAD");
        if (!allow("api:" + http.ip(), 900)) {
            throw new Http.WebException(429, "rate-limit");
        }
        if (change && (!"1".equals(http.header("X-MRadmin")) || !sameOrigin(http, s))) {
            throw new Http.WebException(403, "origin");
        }
        for (Route route : routes) {
            Map<String, String> params = match(route, http);
            if (params == null) {
                continue;
            }
            http.params(params);
            if (route.deck()) {
                if (!plugin.settings().deck().enabled()) {
                    throw new Http.WebException(404, "deck-off");
                }
                String header = http.header("Authorization");
                String token = header != null && header.regionMatches(true, 0, "Bearer ", 0, 7) ? header.substring(7) : null;
                var device = token == null ? null : deckDevices.device(token, http.storedIp());
                if (device == null) {
                    // A wrong key: few tries per address, then a pause (keys are long - this only stops floods).
                    if (!allow("deck-wrong:" + http.ip(), 20)) {
                        throw new Http.WebException(429, "rate-limit");
                    }
                    throw new Http.WebException(401, "deck-signed-out");
                }
                if (!permissions.has(device.player(), at.marcelr.mradmin.Perms.DECK)) {
                    throw new Http.WebException(403, "no-deck-permission");
                }
                var session = new at.marcelr.mradmin.web.self.PlayerSessions.Session(device.id(), device.hash(),
                        device.player(), device.playerName(), device.created(), device.created(), device.lastSeen(),
                        Long.MAX_VALUE, device.ip(), "Stream Deck");
                http.player = session;
                http.session = session;
                http.account = auth.ensure(device.player(), device.playerName());
            } else if (route.self()) {
                if (!plugin.settings().playerWeb().enabled()) {
                    throw new Http.WebException(404, "player-web-off");
                }
                var player = session(http);
                if (player == null) {
                    throw new Http.WebException(401, "player-signed-out");
                }
                http.player = player;
                http.session = player;
                http.account = auth.ensure(player.player(), player.name());
            } else if (!route.open()) {
                var session = session(http);
                if (session == null) {
                    throw new Http.WebException(401, "signed-out");
                }
                http.session = session;
                http.player = session;
                http.account = auth.ensure(session.player(), session.name());
                // The administration: the team permission plus an own sign-in (password, passkey or Discord; with
                // web.login.require-2fa also 2FA). Without, only the own account and its sign-ins are open.
                if (!route.account()) {
                    if (!permissions.has(session.player(), WebPermissions.PERM_WEB)) {
                        throw new Http.WebException(403, "no-web-permission");
                    }
                    if (!auth.teamReady(session.player())) {
                        throw new Http.WebException(403, "team-login-missing");
                    }
                }
            }
            route.handler().handle(http);
            if (!http.answered()) {
                http.json(200, Map.of("ok", true));
            }
            return;
        }
        throw new Http.WebException(404, "not-found");
    }

    /** The signed-in browser: the cookie of 1.5 or - until it is renewed - the one of the old player page. */
    private at.marcelr.mradmin.web.self.PlayerSessions.Session session(Http http) {
        var session = playerSessions.session(http.cookie(COOKIE), http.storedIp());
        return session != null ? session : playerSessions.session(http.cookie(PLAYER_COOKIE), http.storedIp());
    }

    private static Map<String, String> match(Route route, Http http) {
        if (!route.method().equals(http.method())) {
            return null;
        }
        String[] parts = http.path().split("/");
        if (parts.length != route.parts().length) {
            return null;
        }
        Map<String, String> params = new HashMap<>();
        for (int i = 0; i < parts.length; i++) {
            String expected = route.parts()[i];
            if (expected.startsWith("{") && expected.endsWith("}")) {
                params.put(expected.substring(1, expected.length() - 1), parts[i]);
            } else if (!expected.equals(parts[i])) {
                return null;
            }
        }
        return params;
    }

    /** No Origin header (old browsers, curl) is fine thanks to the custom header; a foreign Origin is not. */
    private static boolean sameOrigin(Http http, Settings.WebSettings s) {
        String origin = http.header("Origin");
        if (origin == null) {
            return true;
        }
        if (!s.publicUrl().isEmpty()) {
            URI url = URI.create(s.publicUrl());
            if (origin.equalsIgnoreCase(url.getScheme() + "://" + url.getRawAuthority())) {
                return true;
            }
            // localhost, 127.0.0.1 and [::1] are the same machine: a public-url on one of them also allows the
            // others (same scheme and port). A foreign page (also with DNS rebinding) never has such an origin.
            try {
                URI from = URI.create(origin);
                return loopback(url.getHost()) && loopback(from.getHost())
                        && url.getScheme().equalsIgnoreCase(from.getScheme()) && port(url) == port(from);
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        String host = http.header("Host");
        return host != null && (origin.equalsIgnoreCase("http://" + host) || origin.equalsIgnoreCase("https://" + host));
    }

    private static boolean loopback(String host) {
        return host != null && (host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1")
                || host.equals("[::1]") || host.equals("::1"));
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static void securityHeaders(HttpExchange exchange) {
        var h = exchange.getResponseHeaders();
        h.set("Content-Security-Policy", CSP);
        h.set("X-Content-Type-Options", "nosniff");
        h.set("X-Frame-Options", "DENY");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        h.set("Cross-Origin-Opener-Policy", "same-origin");
    }

    // ------------------------------------------------------------ static files

    /** web/ in the JAR; unknown paths without a file extension get index.html (the interface routes itself). */
    private void staticFile(Http http, String path) throws IOException {
        String file = path.equals("/") ? "index.html" : path.substring(1);
        if (file.contains("..") || file.contains("\\")) {
            throw new Http.WebException(404, "not-found");
        }
        // The look of the server: own logo and icon, the app manifest with name and colour.
        if (file.equals("branding/logo") || file.equals("branding/icon")) {
            var image = plugin.branding().image(file.substring(9));
            if (image == null && file.equals("branding/icon")) {
                image = plugin.branding().image("logo");
            }
            if (image == null) {
                byte[] fallback = resource("web/icon.svg");
                http.send(200, "image/svg+xml", fallback == null ? new byte[0] : fallback, "no-cache");
            } else {
                // ?v=<time saved> in the address - it can be cached for long.
                http.send(200, image.type(), image.data(), "public, max-age=604800");
            }
            return;
        }
        if (file.startsWith("branding/landing/")) {
            var image = plugin.branding().landingImage(file.substring(17));
            if (image == null) {
                throw new Http.WebException(404, "not-found");
            }
            // The id is new for every upload - the picture never changes.
            http.send(200, image.type(), image.data(), "public, max-age=31536000, immutable");
            return;
        }
        if (file.equals("manifest.webmanifest")) {
            http.send(200, "application/manifest+json", plugin.branding().manifest().getBytes(StandardCharsets.UTF_8), "no-cache");
            return;
        }
        byte[] data = resource("web/" + file);
        if (data == null && !file.contains(".")) {
            file = "index.html";
            data = resource("web/index.html");
        }
        if (data == null) {
            if (file.equals("index.html")) {
                // Built without the interface (e.g. a test build) - say so instead of a blank page.
                http.send(503, "text/plain; charset=utf-8",
                        "MRadmin web interface is not included in this build.".getBytes(StandardCharsets.UTF_8), "no-store");
                return;
            }
            throw new Http.WebException(404, "not-found");
        }
        if (file.equals("index.html")) {
            // Name, icon and accent colour of the server - in the page before the first paint.
            data = plugin.branding().index(new String(data, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        }
        // Files under assets/ have a hash in their name - they can be cached for good.
        String cache = file.startsWith("assets/") ? "public, max-age=31536000, immutable" : "no-cache";
        http.send(200, type(file), data, cache);
    }

    private byte[] resource(String name) throws IOException {
        try (InputStream in = plugin.getResource(name)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    private static String type(String file) {
        String ext = file.substring(file.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return switch (ext) {
            case "html" -> "text/html; charset=utf-8";
            case "js" -> "text/javascript; charset=utf-8";
            case "css" -> "text/css; charset=utf-8";
            case "json", "webmanifest" -> "application/manifest+json";
            case "svg" -> "image/svg+xml";
            case "png" -> "image/png";
            case "ico" -> "image/x-icon";
            case "woff2" -> "font/woff2";
            default -> "application/octet-stream";
        };
    }

    // ------------------------------------------------------------- rate limits

    /** A simple bucket: {@code perMinute} requests, refilled continuously. */
    private static final class Bucket {
        double tokens;
        long last;
    }

    /** Whether one more request under {@code key} is allowed (e.g. "login:1.2.3.4"). */
    public boolean allow(String key, int perMinute) {
        long now = System.nanoTime();
        Bucket bucket = buckets.computeIfAbsent(key, k -> {
            Bucket b = new Bucket();
            b.tokens = perMinute;
            b.last = now;
            return b;
        });
        synchronized (bucket) {
            bucket.tokens = Math.min(perMinute, bucket.tokens + (now - bucket.last) / 60e9 * perMinute);
            bucket.last = now;
            if (bucket.tokens < 1) {
                return false;
            }
            bucket.tokens--;
        }
        if (buckets.size() > 10_000) {
            buckets.clear();
        }
        return true;
    }
}
