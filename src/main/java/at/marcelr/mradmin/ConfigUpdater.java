package at.marcelr.mradmin;

import at.marcelr.mradmin.util.YamlErrors;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * Brings an existing config.yml up to the layout of the bundled one: the bundled file (with its comments and order)
 * is taken as template and every value the server owner had set is carried over. The old file is kept as backup.
 * <p>
 * Files are always written as UTF-8 <b>with BOM</b>, so editors like Notepad++, WinSCP or FileZilla
 * recognise the encoding and show umlauts correctly.
 */
public final class ConfigUpdater {

    /**
     * 5: reports became tickets (section "tickets", Discord events ticket*); 6: free ticket categories;
     * 7: feature switches (features), MRsleep/MRchunks built in (integrations instead of menu buttons);
     * 8: storage (yaml, sqlite, mysql); 9: web interface (web, Discord events web-login/web-setup);
     * 10: web.legal (imprint, privacy policy), web.privacy (retention, shortened IPs); 11: health (history, alert);
 * 22: web.item-icons (item pictures from the game client).
 * 23: tickets.chunkloader-locks became tickets.plugin-reports (automatic tickets of all plugins).
 * 24: player-web (the players' own page, /web).
 * 25: player-web.rankings (statistics page).
 * 26: player-web.news (slideshow with news and changelogs of the team).
 * 27: player-web.personal-stats (own statistics as a tile on the start page).
 * 28: player-web.news.show-plugin-notices and show-tickets (warnings and ticket answers in the slideshow).
 * 29: player-web sign-in with a 6-digit code: session-days 90 -> 14 (only the old default), idle-days, code-seconds
 * instead of link-minutes.
 * 30: news, changelogs and warnings: uptime-kuma.status-pages/incidents, player-web.news.chat-preview and alerts,
 * discord-announce.news/alerts and colors.news/changelog/alert.
 * 31: discord-announce.kuma (Uptime Kuma incidents in the community Discord).
 * 32: uptime-kuma.incident-seconds (incidents read more often than the maintenance list).
 * 33: the statistic player-kills is gone, xp-level instead (in player-web.rankings.statistics).
 * 34: new statistics blocks-placed, totems, times-slept, distance-swum, distance-flown (added to the rankings).
 * 35: every statistic of the personal tab also as a ranking (items-crafted, jumps, fish-caught added).
 * 36: admin item STRUCTURE_VOID instead of a compass.
 * 37: the web map (map) moved from MRchunks to MRadmin - MRchunks' squaremap settings are taken over.
 * 38: squaremap only renders, MRadmin shows the map (player page): map.squaremap (auto-install, auto-update,
 * check-hours); the settings of squaremap's own page (address, reverse-proxy, chunk-grid, layers ...) are gone.
 * 39: map.squaremap.full-render (render every world completely after squaremap was installed or updated).
 * 40: map.player-page (players on the map, chunk grid, open at the player, follow).
 * 51: versions.emergency-delays; server.countdown 5m -> 15m and restart-delays 5m/1m/now -> 15m/30m/60m (old defaults).
 * 52: one sign-in for everyone: web.session-days is gone (player-web.session-days / idle-days for all browsers),
 * web.login.require-2fa (team needs 2FA, default off); new comments of web.login.
 * 53: branding (name, tagline, accent, footer-text, links) - the look of the web interface.
 * 72: branding.season (festive look of the player area).
 * 73: branding.season is none / auto / winter ("christmas" becomes winter).
 * 74: events.winter (mode from branding.season, greeting, snow, fireworks) - festive events in game.
 * 75: events.winter.snowing-minutes, clear-minutes - snowfall in phases so building stays possible.
 * 76: events.resource-pack - own pictures for the Christmas items.
 * 77: events.winter.clear-minutes 40 (20 minutes of snow an hour), snow lies at once, greeting with a boss bar.
     */
    public static final int CURRENT_VERSION = 79;

    /** Aikar's flags (default of server.java-flags since config-version 58). */
    static final String AIKAR_FLAGS = "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:+AlwaysPreTouch -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 -XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90 -XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem -XX:MaxTenuringThreshold=1 -Dusing.aikars.flags=https://mcflags.emc.gs -Daikars.new.flags=true";
    public static final String BOM = "\uFEFF";
    /** Texts whose content changed with new features; the new default replaces the old value. */
    private static final Set<String> REPLACED_KEYS = Set.of();
    /** Keys that were renamed: old path -> new path (the value is carried over). */
    private static final Map<String, String> RENAMED_KEYS = Map.ofEntries(
            Map.entry("reports.cooldown", "tickets.cooldown"),
            Map.entry("reports.max-open-per-player", "tickets.max-open-per-player"),
            Map.entry("reports.tell-reporter", "tickets.notify-creator"),
            Map.entry("reports.keep-closed", "tickets.keep-closed"),
            Map.entry("discord.events.report.enabled", "discord.events.ticket.enabled"),
            Map.entry("discord.events.report.color", "discord.events.ticket.color"),
            Map.entry("discord.events.report-closed.enabled", "discord.events.ticket-closed.enabled"),
            Map.entry("discord.events.report-closed.color", "discord.events.ticket-closed.color"),
            // v23: automatic tickets of all plugins, not only MRchunks' lag locks
            Map.entry("tickets.chunkloader-locks", "tickets.plugin-reports"),
            // v43: same layout as all MRtechnology plugins (general, features, discord, updates, gui)
            Map.entry("language", "general.language"),
            Map.entry("fallback-language", "general.fallback-language"),
            Map.entry("server-language", "general.server-language"),
            Map.entry("timezone", "general.timezone"),
            Map.entry("update-checker.enabled", "updates.enabled"),
            Map.entry("update-checker.source", "updates.source"),
            Map.entry("update-checker.include-prereleases", "updates.include-prereleases"),
            Map.entry("update-checker.interval-hours", "updates.interval-hours"),
            Map.entry("update-checker.notify-on-join", "updates.notify-on-join"));

    /**
     * Sections whose entries are made by the server owner (own menu buttons, ticket categories): their entries are
     * kept even if the template lacks them, and default entries the owner removed do not come back.
     */
    private static final java.util.List<String> USER_SECTIONS = java.util.List.of(
            "admin-mode.menu.buttons.", "tickets.categories.", "web.roles.", "web.players.");

    private ConfigUpdater() {
    }

    private static boolean userSection(String key) {
        return USER_SECTIONS.stream().anyMatch(key::startsWith);
    }

    public static void update(MRAdmin plugin) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!file.exists()) {
            plugin.saveDefaultConfig();
            return;
        }
        try {
            String current = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            YamlConfiguration existing = new YamlConfiguration();
            existing.loadFromString(stripBom(current));
            int version = existing.getInt("config-version", 1);
            if (version >= CURRENT_VERSION) {
                if (!current.startsWith(BOM)) {
                    // Same content, only add the BOM so editors detect UTF-8.
                    Files.writeString(file.toPath(), BOM + current, StandardCharsets.UTF_8);
                }
                return;
            }

            YamlConfiguration template = new YamlConfiguration();
            try (InputStream in = plugin.getResource("config.yml")) {
                if (in == null) {
                    return;
                }
                template.loadFromString(stripBom(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }

            // v7: the MRsleep/MRchunks buttons became built-in integrations. A button the owner had switched off
            // becomes a switched-off integration; the button entry itself goes.
            for (var integration : at.marcelr.mradmin.hook.Integration.ALL) {
                String button = "admin-mode.menu.buttons." + integration.id();
                if (existing.isConfigurationSection(button)
                        && integration.plugin().equalsIgnoreCase(existing.getString(button + ".plugin", "").trim())) {
                    if (!existing.getBoolean(button + ".enabled", true)) {
                        existing.set("integrations." + integration.id(), false);
                    }
                    existing.set(button, null);
                }
            }
            // Default entries of owner sections that the owner had removed stay removed.
            for (String prefix : USER_SECTIONS) {
                String section = prefix.substring(0, prefix.length() - 1);
                var own = existing.getConfigurationSection(section);
                var defaults = template.getConfigurationSection(section);
                if (own != null && defaults != null) {
                    for (String entry : defaults.getKeys(false)) {
                        if (!own.contains(entry, true)) {
                            template.set(prefix + entry, null);
                        }
                    }
                }
            }
            int carried = 0;
            for (String oldKey : existing.getKeys(true)) {
                String key = RENAMED_KEYS.getOrDefault(oldKey, oldKey);
                if (existing.isConfigurationSection(oldKey) || key.equals("config-version")
                        || REPLACED_KEYS.contains(key) || (!template.contains(key) && !userSection(key))) {
                    continue;
                }
                template.set(key, existing.get(oldKey));
                carried++;
            }
            // v19: every player gets the language of their game; a fixed language so far stays for Discord & co.
            if (version < 19) {
                String old = existing.getString("language", "auto").trim();
                if (!old.isEmpty() && !old.equalsIgnoreCase("auto")) {
                    template.set("general.server-language", old);
                }
                template.set("general.language", "auto");
            }
            // v29: the player page asks for a new code from /web after at most 14 days - the old default of 90 goes.
            if (version < 29 && existing.getInt("player-web.session-days", 90) == 90) {
                template.set("player-web.session-days", 14);
            }
            // v33: the statistic "player-kills" is gone - "xp-level" takes its place in the list.
            if (version < 33) {
                java.util.List<String> list = new java.util.ArrayList<>(template.getStringList("player-web.rankings.statistics"));
                int index = list.indexOf("player-kills");
                if (index >= 0) {
                    list.set(index, list.contains("xp-level") ? null : "xp-level");
                    list.removeIf(java.util.Objects::isNull);
                    template.set("player-web.rankings.statistics", list);
                }
            }
            // v34/35: the new statistics and every one of the personal tab also go into existing ranking lists (an empty
            // list stays empty = none wanted).
            if (version < 35) {
                java.util.List<String> list = new java.util.ArrayList<>(template.getStringList("player-web.rankings.statistics"));
                if (!list.isEmpty()) {
                    for (String added : java.util.List.of("blocks-placed", "totems", "times-slept", "distance-swum",
                            "distance-flown", "items-crafted", "jumps", "fish-caught")) {
                        if (!list.contains(added)) {
                            list.add(added);
                        }
                    }
                    template.set("player-web.rankings.statistics", list);
                }
            }
            // v36: right-clicking a compass triggers other plugins (WorldEdit teleports); only the old default is replaced.
            if (version < 36 && "COMPASS".equalsIgnoreCase(existing.getString("admin-mode.compass-material"))) {
                template.set("admin-mode.compass-material", "STRUCTURE_VOID");
            }
            if (version < 37) {
                takeOverMap(plugin, template);
            }
            // v50: versions.include-prereleases became versions.channel (stable / beta, per plugin also dev).
            if (version < 50 && existing.getBoolean("versions.include-prereleases", false)) {
                template.set("versions.channel", "beta");
            }
            // v51: players get at least 15 minutes warning - only the old defaults are replaced.
            if (version < 51) {
                if ("5m".equalsIgnoreCase(existing.getString("server.countdown", "").trim())) {
                    template.set("server.countdown", "15m");
                }
                List<String> delays = existing.getStringList("versions.restart-delays").stream()
                        .map(d -> d.trim().toLowerCase(java.util.Locale.ROOT)).toList();
                if (delays.equals(List.of("5m", "1m", "now"))) {
                    template.set("versions.restart-delays", List.of("15m", "30m", "60m"));
                }
            }
            // v58: Aikar's flags are the default - only where nothing was set (the old default).
            if (version < 58 && existing.getString("server.java-flags", "").isBlank()) {
                template.set("server.java-flags", AIKAR_FLAGS);
            }
            // v73/74: the festive look is none / auto / winter ("christmas" of v72 becomes winter) and moved from
            // branding.season to events.winter.mode.
            if (version < 74 && existing.contains("branding.season")) {
                template.set("events.winter.mode", Settings.season(existing.getString("branding.season", "none")));
            }
            // v77: 20 minutes of snow an hour - the old break of 30 minutes becomes 40 (only the old default).
            if (version < 77 && existing.getInt("events.winter.clear-minutes", 30) == 30) {
                template.set("events.winter.clear-minutes", 40);
            }
            // v79: new ticket category "lootbox" (added once - an owner who deletes it later keeps it deleted).
            if (version < 79 && !existing.contains("tickets.categories.lootbox")) {
                template.set("tickets.categories.lootbox.name", "");
                template.set("tickets.categories.lootbox.player", false);
            }
            template.set("config-version", CURRENT_VERSION);
            // Keep long messages on one line instead of folding them.
            template.options().width(10_000);

            File backup = new File(plugin.getDataFolder(), "config.v" + version + ".backup.yml");
            Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(file.toPath(), BOM + template.saveToString(), StandardCharsets.UTF_8);
            plugin.getLogger().info("Updated config.yml from version " + version + " to " + CURRENT_VERSION + " ("
                    + carried + " settings carried over, backup: " + backup.getName() + ").");
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.WARNING, "Could not update config.yml: " + e.getMessage());
        }
    }

    /** squaremap settings of MRchunks (until its 1.1) that are still map.* in MRadmin. */
    private static final java.util.List<String> MAP_KEYS = java.util.List.of("enabled", "auto-configure");

    /**
     * v37: the web map moved from MRchunks to MRadmin. Takes over MRchunks' squaremap section - from its config.yml,
     * or, if MRchunks already updated itself and dropped the section, from the newest backup it kept of it.
     */
    private static void takeOverMap(MRAdmin plugin, YamlConfiguration template) {
        File folder = new File(plugin.getDataFolder().getParentFile(), "MRchunks");
        java.util.List<File> candidates = new java.util.ArrayList<>();
        candidates.add(new File(folder, "config.yml"));
        File[] backups = folder.listFiles((dir, name) -> name.matches("config\\.v\\d+\\.backup\\.yml"));
        if (backups != null) {
            java.util.Arrays.sort(backups, java.util.Comparator.comparingInt(
                    (File f) -> Integer.parseInt(f.getName().replaceAll("\\D", ""))).reversed());
            candidates.addAll(java.util.List.of(backups));
        }
        for (File candidate : candidates) {
            if (!candidate.isFile()) {
                continue;
            }
            YamlConfiguration old = new YamlConfiguration();
            try {
                old.loadFromString(stripBom(Files.readString(candidate.toPath(), StandardCharsets.UTF_8)));
            } catch (IOException | InvalidConfigurationException e) {
                continue;
            }
            if (!old.isConfigurationSection("squaremap")) {
                continue;
            }
            int taken = 0;
            for (String key : MAP_KEYS) {
                if (old.contains("squaremap." + key)) {
                    template.set("map." + key, old.get("squaremap." + key));
                    taken++;
                }
            }
            plugin.getLogger().info("Took over " + taken + " web map settings from MRchunks (" + candidate.getName() + ").");
            return;
        }
    }

    /**
     * Checks whether config.yml can be read, without changing anything.
     *
     * @return null if it is fine, otherwise [problem, line] (line "?" if unknown)
     */
    public static String[] validate(MRAdmin plugin) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!file.exists()) {
            return null;
        }
        try {
            new YamlConfiguration().loadFromString(stripBom(Files.readString(file.toPath(), StandardCharsets.UTF_8)));
            return null;
        } catch (IOException e) {
            return new String[]{String.valueOf(e.getMessage()), "?"};
        } catch (InvalidConfigurationException e) {
            return YamlErrors.describe(e.getMessage());
        }
    }

    /** Loads config.yml (tolerating a BOM) with the bundled config as defaults for missing keys. */
    public static YamlConfiguration load(MRAdmin plugin) {
        YamlConfiguration config = new YamlConfiguration();
        File file = new File(plugin.getDataFolder(), "config.yml");
        try {
            if (file.exists()) {
                config.loadFromString(stripBom(Files.readString(file.toPath(), StandardCharsets.UTF_8)));
            }
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "config.yml is invalid, using defaults: " + e.getMessage());
        }
        try (InputStream in = plugin.getResource("config.yml")) {
            if (in != null) {
                YamlConfiguration defaults = new YamlConfiguration();
                defaults.loadFromString(stripBom(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
                config.setDefaults(defaults);
                // Fill in values missing from the file. Bukkit ignores the defaults whenever code passes its own
                // fallback (getString(path, "...")), so missing keys would otherwise get those fallbacks.
                for (String key : defaults.getKeys(true)) {
                    if (!defaults.isConfigurationSection(key) && !config.isSet(key) && !removedByOwner(config, key)) {
                        config.set(key, defaults.get(key));
                    }
                }
            }
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.WARNING, "Could not read the bundled config: " + e.getMessage());
        }
        return config;
    }

    /**
     * Whether {@code key} belongs to a default entry of an owner section (e.g. a ticket category) that the owner
     * removed: the file has the section, but not this entry.
     */
    private static boolean removedByOwner(YamlConfiguration config, String key) {
        for (String prefix : USER_SECTIONS) {
            if (key.startsWith(prefix) && config.contains(prefix.substring(0, prefix.length() - 1), true)) {
                String entry = key.substring(prefix.length()).split("\\.", 2)[0];
                return !config.contains(prefix + entry, true);
            }
        }
        return false;
    }

    public static String stripBom(String text) {
        return text.startsWith(BOM) ? text.substring(1) : text;
    }
}
