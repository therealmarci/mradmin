package at.marcelr.mradmin;

import at.marcelr.mradmin.util.DurationUtil;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

/** All values from config.yml, parsed and validated once per (re)load. */
public record Settings(
        ZoneId zone,
        MaintenanceSettings maintenance,
        KumaSettings kuma,
        AnnounceSettings announce,
        AdminModeSettings adminMode,
        UpdateSettings update,
        GuiSettings gui,
        TicketSettings tickets,
        Set<Feature> features,
        StorageSettings storage,
        WebSettings web,
        HealthSettings health,
        MailSettings mail,
        RequestSettings requests,
        VersionsSettings versions,
        PlayerWebSettings playerWeb,
        DeckSettings deck,
        BrandingSettings branding,
        EventSettings events,
        LootboxSettings lootbox
) {

    /**
     * Loot boxes (section lootbox).
     *
     * @param enabled     boxes can be opened
     * @param animation   a short animation in a small menu when a box opens
     * @param burstCount  this many openings of one player within burstMinutes are reported to the team (0 = never)
     * @param logDays     how long the evaluation keeps handing out and opening
     */
    public record LootboxSettings(boolean enabled, boolean animation, int burstCount, int burstMinutes, int logDays) {
    }

    /**
     * Festive events (section events, edited in the web under Content -> Festive events).
     *
     * @param winterMode "none", "auto" (1st Sunday of Advent - 6th January) or "winter" (always)
     * @param greeting   greet players in the chat when they join on special days
     * @param snow       real snow in game from the 23rd of December to the 2nd of January
     * @param fireworks  fireworks in the sky on the 31st of December and the 1st of January (Minecraft nights)
     */
    public record EventSettings(String winterMode, boolean greeting, boolean snow, int snowingMinutes, int clearMinutes,
            boolean fireworks, boolean resourcePack) {
    }

    /**
     * The look of the web interface for players (section branding, edited in the web under Server -> Appearance).
     *
     * @param name       name of the server instead of "MRadmin" (empty = the text mail-server-name of the language file)
     * @param tagline    short line under the name (sign-in page)
     * @param accent     accent colour #rrggbb
     * @param footerText text in the footer of the page and the mails
     * @param links      up to 4 links in the footer (only with label and http(s) address)
     */
    public record BrandingSettings(String name, String tagline, String accent, String footerText, List<Link> links) {

        /** A link in the footer. */
        public record Link(String label, String url) {
        }
    }

    /**
     * The version page of the web interface: MRtechnology plugins, their updates and the restart button.
     *
     * @param restartMethod "none" (no restart button - a server cannot start itself again), "stop" (a start script,
     *                      watchdog or panel brings the server back) or "script" (restart-script from spigot.yml)
     * @param restartDelays   countdown choices in ms of a normal restart (0 = now)
     * @param emergencyDelays short countdown choices for an emergency (web: red area, reason required)
     */
    public record VersionsSettings(boolean enabled, int checkHours, at.marcelr.mradmin.versions.ReleasePicker.Auto autoDownload,
                                   String channel, String devToken, String restartMethod, List<Long> restartDelays,
                                   List<Long> emergencyDelays) {

        /** Whether the default channel offers betas. */
        public boolean includePrereleases() {
            return channel.equals("beta");
        }

        public boolean hasDevToken() {
            return !devToken.isBlank();
        }
    }

    /**
     * Outgoing mail (SMTP) for answers to unban and contact requests. {@code security}: "ssl" (465), "starttls" (587)
     * or "none" (only for a relay on the same machine).
     */
    public record MailSettings(boolean enabled, String host, int port, String security, String username, String password,
                               String from, String fromName, String replyTo) {
    }

    /**
     * The public forms of the web interface: unban requests (with the code from the ban message, needs LibertyBans) and
     * the contact form below the imprint. Spam protection: at most {@code perIpPerHour} requests per address, at most
     * {@code maxOpenContact} open contact requests, a small proof of work ({@code powBits}) in the browser.
     */
    /** ... {@code application}: whitelist applications from the start page, {@code applicationAddress}: the server address for the acceptance mail. */
    public record RequestSettings(boolean unban, boolean kickMessage, boolean contact, int perIpPerHour, int maxOpenContact,
                                  int powBits, int minTextLength, int maxTextLength, boolean notifyByMail,
                                  boolean application, String applicationAddress) {
    }

    /**
     * Health dashboard: {@code history} in ms (24h, 7d or 30d); a warning (Discord, team in game) when the TPS has been
     * below {@code alertTps} for {@code alertMinutes}.
     */
    public record HealthSettings(long history, boolean alert, double alertTps, int alertMinutes) {
    }

    /**
     * The web interface. {@code publicUrl} without trailing slash (empty = not set up yet); {@code roles} maps a role to
     * its permissions and {@code players} a player (name or UUID, lower case) to a role - only used without LuckPerms.
     * {@code pushContact} is the contact sent to the push services (mailto:... or https:..., empty = from publicUrl).
     */
    public record WebSettings(boolean enabled, String bind, int port, String publicUrl, Set<String> trustedProxies,
                              boolean require2fa, boolean passkeys, boolean password,
                              java.util.Map<String, List<String>> roles, java.util.Map<String, String> players,
                              String imprintUrl, String privacyUrl, long auditRetention, boolean maskIp,
                              String pushContact, boolean itemIcons) {

        /** Cookies only over HTTPS when the public address is HTTPS (plain http is only for local tests). */
        public boolean secure() {
            return publicUrl.startsWith("https://");
        }
    }

    /**
     * Where the data is kept: {@code type} is "yaml", "sqlite" or "mysql" (MySQL/MariaDB). Changes need a restart.
     *
     * @param serverId    stored with every row, so several servers can share a database later
     * @param tablePrefix in front of every table name (letters, digits, _)
     */
    public record StorageSettings(String type, String host, int port, String database, String username, String password,
                                  int poolSize, String serverId, String tablePrefix) {
    }

    /** Whether a feature is switched on under {@code features} (all are by default). */
    public boolean enabled(Feature feature) {
        return features.contains(feature);
    }

    /** Durations in ms; {@code reminders} sorted from the earliest (largest) to the last one. {@code sound} may be null. */
    public record MaintenanceSettings(long warnBefore, boolean bossbar, BossBar.Color color, BossBar.Color finalColor,
                                      int finalSeconds, BossBar.Overlay overlay, boolean showDuring,
                                      BossBar.Color duringColor, List<Long> reminders, int titleCountdownSeconds,
                                      Key sound, boolean kickOnStart, int kickDelaySeconds, boolean motd,
                                      boolean replaceVersion) {
    }

    /**
     * {@code url} without trailing slash; empty id sets mean "every maintenance". {@code statusPages}: slugs of status
     * pages whose incidents become warnings on the player page and in game ({@code incidents}, read every
     * {@code incidentSeconds}).
     */
    public record KumaSettings(boolean enabled, String url, String username, String password, String token,
                               Set<Integer> monitorIds, Set<Integer> maintenanceIds, int refreshSeconds,
                               int reconnectSeconds, boolean keepWhenOffline, List<String> statusPages,
                               boolean incidents, int incidentSeconds) {

        public boolean hasLogin() {
            return !token.isEmpty() || (!username.isEmpty() && !password.isEmpty());
        }
    }

    /** Title times in ticks; {@code sound} may be null. */
    public record AnnounceSettings(int fadeIn, int stay, int fadeOut, boolean chat, Key sound, float volume,
                                   float pitch) {
    }

    /** {@code buttons} = plugin buttons of the compass menu, in config order. */
    public record AdminModeSettings(GameMode gameMode, boolean returnToStart, Material compass, int compassSlot,
                                    boolean preventDrop, boolean preventPickup, boolean endOnQuit,
                                    List<HubButton> buttons) {
    }

    /**
     * A button in the compass menu that runs a command as the player, e.g. "mrchunks gui".
     *
     * @param plugin     only shown if this plugin is installed and enabled ("" = always)
     * @param permission only shown with this permission ("" = everyone in admin mode)
     */
    public record HubButton(String id, String plugin, Material material, String command, String permission) {
    }

    public record UpdateSettings(boolean enabled, String source, boolean includePrereleases,
                                 int intervalHours, boolean notifyOnJoin) {
    }

    public record GuiSettings(int refreshTicks, boolean sounds) {
    }

    /**
     * Durations in ms. {@code sound} (may be null) plays for notifications about new tickets and answers.
     *
     * @param icon       item of every ticket in the menus
     * @param categories the categories offered when creating a ticket, in config order (never empty)
     * @param moduleReports open a ticket when a plugin reports a problem of a player (e.g. MRchunks: a loader locked
     *                      because of lag), see tickets.plugin-reports
     */
    public record TicketSettings(long cooldown, long replyCooldown, int maxOpenPerPlayer,
                                 int minSubjectLength, int maxSubjectLength, int minTextLength, int maxTextLength,
                                 boolean notifyCreator, boolean showStaffNames, boolean autoClaim, int shownMessages,
                                 long keepClosed, Key sound, Material icon, Material teamIcon,
                                 List<TicketCategory> categories, boolean moduleReports, int reopenDays,
                                 List<String> forwardCategories, AttachLog attachLog) {

        /** The category with this id, or null if it is not (or no longer) configured. */
        public TicketCategory category(String id) {
            return categories.stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
        }
    }

    /**
     * tickets.attach-log (since 1.7): a snapshot of the last minutes (server log, events, performance, server and
     * player surroundings) saved with every new ticket - its category may still change later.
     */
    public record AttachLog(boolean enabled, int minutes, int radius, int maxMegabytes, java.util.Set<String> hiddenCommands) {
    }

    /**
     * A ticket category from tickets.categories.
     *
     * @param name       display name; empty = text from the language file (ticket-categories.&lt;id&gt;)
     * @param player     a player report: asks which player it is about
     * @param permission needed to choose it ("" = everyone who may open tickets)
     */
    public record TicketCategory(String id, String name, boolean player, String permission) {
    }

    public static Settings from(FileConfiguration c, Logger log) {
        List<Long> reminders = new ArrayList<>();
        for (String raw : c.getStringList("maintenance.reminders")) {
            long ms = DurationUtil.parse(raw);
            if (ms > 0) {
                reminders.add(ms);
            } else {
                log.warning("maintenance.reminders: '" + raw + "' is not a valid duration, ignored.");
            }
        }
        reminders.sort(Comparator.reverseOrder());
        MaintenanceSettings maintenance = new MaintenanceSettings(
                duration(c, "maintenance.warn-before", 15 * 60_000L, log),
                c.getBoolean("maintenance.bossbar.enabled", true),
                parseEnum(c.getString("maintenance.bossbar.color"), BossBar.Color.YELLOW, "maintenance.bossbar.color", log),
                parseEnum(c.getString("maintenance.bossbar.final-color"), BossBar.Color.RED, "maintenance.bossbar.final-color", log),
                Math.max(0, c.getInt("maintenance.bossbar.final-seconds", 60)),
                parseEnum(c.getString("maintenance.bossbar.overlay"), BossBar.Overlay.NOTCHED_10, "maintenance.bossbar.overlay", log),
                c.getBoolean("maintenance.bossbar.show-during-maintenance", true),
                parseEnum(c.getString("maintenance.bossbar.during-color"), BossBar.Color.PURPLE, "maintenance.bossbar.during-color", log),
                List.copyOf(reminders),
                Math.clamp(c.getInt("maintenance.title-countdown-seconds", 10), 0, 60),
                sound(c.getString("maintenance.sound", ""), "maintenance.sound", log),
                c.getBoolean("maintenance.kick-on-start", true),
                Math.clamp(c.getInt("maintenance.kick-delay-seconds", 5), 0, 300),
                c.getBoolean("maintenance.motd.enabled", true),
                c.getBoolean("maintenance.motd.replace-version", true));

        String url = c.getString("uptime-kuma.url", "").trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        KumaSettings kuma = new KumaSettings(
                c.getBoolean("uptime-kuma.enabled", false),
                url,
                c.getString("uptime-kuma.username", "").trim(),
                c.getString("uptime-kuma.password", ""),
                c.getString("uptime-kuma.token", "").trim(),
                ids(c.getStringList("uptime-kuma.monitor-ids"), "uptime-kuma.monitor-ids", log),
                ids(c.getStringList("uptime-kuma.maintenance-ids"), "uptime-kuma.maintenance-ids", log),
                Math.clamp(c.getInt("uptime-kuma.refresh-seconds", 60), 10, 3600),
                Math.clamp(c.getInt("uptime-kuma.reconnect-seconds", 30), 5, 3600),
                c.getBoolean("uptime-kuma.keep-schedule-when-offline", true),
                c.getStringList("uptime-kuma.status-pages").stream().map(String::trim)
                        .filter(s -> s.matches("[A-Za-z0-9_-]{1,64}")).distinct().toList(),
                c.getBoolean("uptime-kuma.incidents", true),
                Math.clamp(c.getInt("uptime-kuma.incident-seconds", 15), 5, 600));

        AnnounceSettings announce = new AnnounceSettings(
                ticks(c.getDouble("announce.fade-in", 0.5)),
                Math.max(1, ticks(c.getDouble("announce.stay", 6))),
                ticks(c.getDouble("announce.fade-out", 1)),
                c.getBoolean("announce.chat", true),
                sound(c.getString("announce.sound", ""), "announce.sound", log),
                (float) Math.clamp(c.getDouble("announce.volume", 1.0), 0.0, 10.0),
                (float) Math.clamp(c.getDouble("announce.pitch", 1.0), 0.5, 2.0));

        GameMode gameMode = parseEnum(c.getString("admin-mode.gamemode"), GameMode.CREATIVE, "admin-mode.gamemode", log);
        if (gameMode != GameMode.CREATIVE && gameMode != GameMode.SPECTATOR) {
            log.warning("admin-mode.gamemode must be CREATIVE or SPECTATOR, using CREATIVE.");
            gameMode = GameMode.CREATIVE;
        }
        Material compass = Material.matchMaterial(c.getString("admin-mode.compass-material", "STRUCTURE_VOID"));
        if (compass == null || !compass.isItem() || compass.isAir()) {
            log.warning("admin-mode.compass-material '" + c.getString("admin-mode.compass-material")
                    + "' is not an item, using STRUCTURE_VOID.");
            compass = Material.STRUCTURE_VOID;
        }
        AdminModeSettings adminMode = new AdminModeSettings(
                gameMode,
                c.getBoolean("admin-mode.return-to-start", true),
                compass,
                Math.clamp(c.getInt("admin-mode.compass-slot", 4), 0, 8),
                c.getBoolean("admin-mode.prevent-drop", true),
                c.getBoolean("admin-mode.prevent-pickup", true),
                c.getBoolean("admin-mode.end-on-quit", false),
                hubButtons(c, log));

        String source = c.getString("updates.source", "github").toLowerCase(Locale.ROOT);
        if (!source.equals("github") && !source.equals("modrinth")) {
            log.warning("updates.source '" + source + "' is unknown, using github.");
            source = "github";
        }
        UpdateSettings update = new UpdateSettings(
                c.getBoolean("updates.enabled", true),
                source,
                c.getBoolean("updates.include-prereleases", false),
                Math.max(1, c.getInt("updates.interval-hours", 6)),
                c.getBoolean("updates.notify-on-join", true));

        GuiSettings gui = new GuiSettings(
                Math.clamp(c.getInt("gui.refresh-ticks", 20), 5, 200),
                c.getBoolean("gui.sounds", true));

        String zoneName = c.getString("general.timezone", "").trim();
        ZoneId zone = ZoneId.systemDefault();
        if (!zoneName.isEmpty()) {
            try {
                zone = ZoneId.of(zoneName);
            } catch (DateTimeException e) {
                log.warning("timezone '" + zoneName + "' is unknown, using the server timezone " + zone + ".");
            }
        }

        int minSubject = Math.clamp(c.getInt("tickets.min-subject-length", 3), 1, 50);
        int minText = Math.clamp(c.getInt("tickets.min-text-length", 10), 0, 500);
        TicketSettings tickets = new TicketSettings(
                duration(c, "tickets.cooldown", 60_000L, log),
                duration(c, "tickets.reply-cooldown", 3_000L, log),
                Math.clamp(c.getInt("tickets.max-open-per-player", 3), 1, 100),
                minSubject,
                Math.clamp(c.getInt("tickets.max-subject-length", 50), minSubject, 100),
                minText,
                Math.clamp(c.getInt("tickets.max-text-length", 500), Math.max(10, minText), 2000),
                c.getBoolean("tickets.notify-creator", true),
                c.getBoolean("tickets.show-staff-names", true),
                c.getBoolean("tickets.auto-claim", true),
                Math.clamp(c.getInt("tickets.shown-messages", 20), 1, 100),
                duration(c, "tickets.keep-closed", 7 * 86_400_000L, log),
                sound(c.getString("tickets.sound", ""), "tickets.sound", log),
                item(c, "tickets.icon", Material.NAME_TAG, log),
                item(c, "tickets.team-icon", Material.NETHER_STAR, log),
                ticketCategories(c, log),
                c.getBoolean("tickets.plugin-reports", true),
                Math.clamp(c.getInt("tickets.reopen-days", 30), 0, 365),
                c.getStringList("tickets.forward-categories").stream().map(String::trim).filter(x -> !x.isEmpty()).toList(),
                new AttachLog(c.getBoolean("tickets.attach-log.enabled", true),
                        Math.clamp(c.getInt("tickets.attach-log.minutes", 30), 1, 120),
                        Math.clamp(c.getInt("tickets.attach-log.radius", 32), 8, 128),
                        Math.clamp(c.getInt("tickets.attach-log.max-megabytes", 100), 1, 100),
                        c.getStringList("tickets.attach-log.hidden-commands").stream().map(x -> x.trim().toLowerCase(java.util.Locale.ROOT))
                                .map(x -> x.startsWith("/") ? x.substring(1) : x).filter(x -> !x.isEmpty())
                                .collect(java.util.stream.Collectors.toUnmodifiableSet())));

        Set<Feature> features = java.util.EnumSet.noneOf(Feature.class);
        for (Feature feature : Feature.values()) {
            if (c.getBoolean("features." + feature.key(), true)) {
                features.add(feature);
            }
        }

        return new Settings(zone, maintenance, kuma, announce, adminMode, update, gui, tickets, Set.copyOf(features),
                storage(c, log), web(c, log), health(c, log), mail(c, log), requests(c), versions(c, log), playerWeb(c),
                new DeckSettings(c.getBoolean("stream-deck.enabled", true), Math.clamp(c.getInt("stream-deck.max-devices", 5), 1, 20),
                        c.getBoolean("stream-deck.team", true), c.getBoolean("stream-deck.allow-control", false)),
                branding(c, log),
                new EventSettings(season(c.getString("events.winter.mode", "none")), c.getBoolean("events.winter.greeting", true),
                        c.getBoolean("events.winter.snow", true),
                        Math.clamp(c.getInt("events.winter.snowing-minutes", 20), 1, 600),
                        Math.clamp(c.getInt("events.winter.clear-minutes", 40), 0, 600),
                        c.getBoolean("events.winter.fireworks", true),
                        c.getBoolean("events.resource-pack", true)),
                new LootboxSettings(c.getBoolean("lootbox.enabled", true), c.getBoolean("lootbox.animation", true),
                        Math.clamp(c.getInt("lootbox.burst-count", 10), 0, 1000), Math.clamp(c.getInt("lootbox.burst-minutes", 10), 1, 1440),
                        Math.clamp(c.getInt("lootbox.log-days", 90), 1, 3650)));
    }

    private static BrandingSettings branding(FileConfiguration c, Logger log) {
        String accent = c.getString("branding.accent", "#2f6fed").trim();
        if (!accent.matches("#[0-9a-fA-F]{6}")) {
            log.warning("branding.accent '" + accent + "' is not a colour like #2f6fed, using #2f6fed.");
            accent = "#2f6fed";
        }
        List<BrandingSettings.Link> links = new ArrayList<>();
        var section = c.getConfigurationSection("branding.links");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                String label = section.getString(key + ".label", "").trim();
                String url = section.getString(key + ".url", "").trim();
                if (!label.isEmpty() && url.matches("https?://\\S+") && links.size() < 4) {
                    links.add(new BrandingSettings.Link(cut(label, 40), cut(url, 300)));
                }
            }
        }
        return new BrandingSettings(cut(c.getString("branding.name", "").trim(), 40),
                cut(c.getString("branding.tagline", "").trim(), 120), accent.toLowerCase(Locale.ROOT),
                cut(c.getString("branding.footer-text", "").trim(), 300), List.copyOf(links));
    }

    /** The winter look: none, auto or winter ("christmas" of config-version 72 means winter). */
    public static String season(String value) {
        String v = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        return switch (v) {
            case "auto" -> "auto";
            case "winter", "christmas" -> "winter";
            default -> "none";
        };
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    /**
     * The Stream Deck plugins of MRadmin (section stream-deck): whether players may connect a Stream Deck (with
     * mradmin.deck), how many per player, whether the team plugin ("MRadmin Team") gets data, and whether "may switch"
     * is ticked by default when a Stream Deck is confirmed in the browser or a key is made.
     */
    public record DeckSettings(boolean enabled, int maxDevices, boolean team, boolean allowControl) {
    }

    /**
     * The player area of the web interface (/web): on/off, how long a browser stays signed in after the code from /web
     * (days at most, and days without use), how long that code works (seconds) and how many browsers a player may have; the
     * statistics page (rankings: on/off, how many places, which of the game's statistics); the slideshow of the start
     * page (news: on/off, seconds per slide, how many posts, maintenance, restarts, plugin warnings and ticket answers in
     * it); the own statistics on the start page (personal-stats); new posts once as a preview in the chat
     * (chat-preview: on/off, at most how many, not older than days) and warnings in game (chat, title).
     */
    public record PlayerWebSettings(boolean enabled, int sessionDays, int idleDays, int codeSeconds, int maxDevices,
                                    boolean rankings, int rankingTop, List<String> rankingKinds,
                                    boolean news, int newsSeconds, boolean newsMaintenance,
                                    boolean newsRestart, boolean newsPluginNotices, boolean newsTickets,
                                    List<String> personalStats, boolean chatPreview, int chatPreviewMax,
                                    int chatPreviewDays, boolean alertChat, boolean alertTitle) {
    }

    private static PlayerWebSettings playerWeb(FileConfiguration c) {
        return new PlayerWebSettings(
                c.getBoolean("player-web.enabled", false),
                Math.clamp(c.getInt("player-web.session-days", 14), 1, 365),
                Math.clamp(c.getInt("player-web.idle-days", 7), 1, 365),
                Math.clamp(c.getInt("player-web.code-seconds", 120), 30, 600),
                Math.clamp(c.getInt("player-web.max-devices", 5), 1, 20),
                c.getBoolean("player-web.rankings.enabled", true),
                Math.clamp(c.getInt("player-web.rankings.top", 10), 3, 100),
                List.copyOf(c.getStringList("player-web.rankings.statistics")),
                c.getBoolean("player-web.news.enabled", true),
                Math.clamp(c.getInt("player-web.news.seconds", 8), 0, 120),
                c.getBoolean("player-web.news.show-maintenance", true),
                c.getBoolean("player-web.news.show-restart", true),
                c.getBoolean("player-web.news.show-plugin-notices", true),
                c.getBoolean("player-web.news.show-tickets", true),
                List.copyOf(c.getStringList("player-web.personal-stats")),
                c.getBoolean("player-web.news.chat-preview.enabled", true),
                Math.clamp(c.getInt("player-web.news.chat-preview.max", 3), 1, 10),
                Math.clamp(c.getInt("player-web.news.chat-preview.max-age-days", 14), 1, 365),
                c.getBoolean("player-web.news.alerts.chat", true),
                c.getBoolean("player-web.news.alerts.title", true));
    }

    private static VersionsSettings versions(FileConfiguration c, Logger log) {
        String channel = c.getString("versions.channel", "stable").trim().toLowerCase(Locale.ROOT);
        if (!channel.equals("stable") && !channel.equals("beta")) {
            log.warning("versions.channel '" + channel + "' is unknown (stable, beta - dev only per plugin), using stable.");
            channel = "stable";
        }
        // "off" without quotes is a boolean in YAML - false counts as off.
        String auto = c.getString("versions.auto-download", "off").trim().toUpperCase(Locale.ROOT);
        at.marcelr.mradmin.versions.ReleasePicker.Auto mode;
        try {
            mode = auto.equals("FALSE") ? at.marcelr.mradmin.versions.ReleasePicker.Auto.OFF
                    : at.marcelr.mradmin.versions.ReleasePicker.Auto.valueOf(auto);
        } catch (IllegalArgumentException e) {
            log.warning("versions.auto-download '" + auto.toLowerCase(Locale.ROOT) + "' is unknown (off, patch, minor, all), using off.");
            mode = at.marcelr.mradmin.versions.ReleasePicker.Auto.OFF;
        }
        // Off unless the owner says something brings the server back - otherwise the button would only stop it.
        String method = c.getString("versions.restart-method", "none").trim().toLowerCase(Locale.ROOT);
        if (!method.equals("none") && !method.equals("stop") && !method.equals("script")) {
            log.warning("versions.restart-method '" + method + "' is unknown (none, stop, script), using none.");
            method = "none";
        }
        List<Long> delays = delays(c, "versions.restart-delays", List.of(900_000L, 1_800_000L, 3_600_000L), log);
        List<Long> emergency = delays(c, "versions.emergency-delays", List.of(300_000L, 60_000L, 0L), log);
        return new VersionsSettings(c.getBoolean("versions.enabled", true),
                Math.clamp(c.getInt("versions.check-interval-hours", 6), 1, 168), mode,
                channel, c.getString("versions.dev-token", "").trim(), method, delays, emergency);
    }

    /** Countdown choices of the restart button in ms (0 = now), up to 1h; empty or all invalid = the defaults. */
    private static List<Long> delays(FileConfiguration c, String key, List<Long> defaults, Logger log) {
        List<Long> delays = new ArrayList<>();
        for (String raw : c.getStringList(key)) {
            String value = raw.trim().toLowerCase(Locale.ROOT);
            long ms = value.equals("now") || value.equals("0") ? 0 : DurationUtil.parse(value);
            if (ms < 0 || ms > 3_600_000L) {
                log.warning(key + ": '" + raw + "' is not a duration up to 1h (e.g. 5m, now), skipped.");
                continue;
            }
            delays.add(ms);
        }
        return delays.isEmpty() ? defaults : List.copyOf(delays);
    }

    private static MailSettings mail(FileConfiguration c, Logger log) {
        String security = c.getString("mail.security", "starttls").trim().toLowerCase(Locale.ROOT);
        if (!security.equals("ssl") && !security.equals("starttls") && !security.equals("none")) {
            log.warning("mail.security '" + security + "' is unknown (ssl, starttls, none), using starttls.");
            security = "starttls";
        }
        int defaultPort = security.equals("ssl") ? 465 : security.equals("starttls") ? 587 : 25;
        return new MailSettings(c.getBoolean("mail.enabled", false), c.getString("mail.host", "").trim(),
                Math.clamp(c.getInt("mail.port", defaultPort), 1, 65535), security,
                c.getString("mail.username", "").trim(), c.getString("mail.password", ""),
                c.getString("mail.from", "").trim(), c.getString("mail.from-name", "").trim(),
                c.getString("mail.reply-to", "").trim());
    }

    private static RequestSettings requests(FileConfiguration c) {
        return new RequestSettings(c.getBoolean("web.requests.unban.enabled", true),
                c.getBoolean("web.requests.unban.kick-message", true),
                c.getBoolean("web.requests.contact.enabled", true),
                Math.clamp(c.getInt("web.requests.spam.per-ip-per-hour", 5), 1, 1000),
                Math.clamp(c.getInt("web.requests.spam.max-open-contact", 50), 1, 10_000),
                Math.clamp(c.getInt("web.requests.spam.proof-of-work", 16), 0, 24),
                Math.clamp(c.getInt("web.requests.min-text-length", 20), 1, 1000),
                Math.clamp(c.getInt("web.requests.max-text-length", 3000), 100, 4000),
                c.getBoolean("web.requests.notify-by-mail", true),
                c.getBoolean("web.requests.application.enabled", false),
                c.getString("web.requests.application.server-address", "").trim());
    }

    private static HealthSettings health(FileConfiguration c, Logger log) {
        String raw = c.getString("health.history", "7d").trim().toLowerCase(Locale.ROOT);
        long history = switch (raw) {
            case "24h", "1d" -> 86_400_000L;
            case "30d", "1mo", "1m", "month" -> 30 * 86_400_000L;
            case "7d", "1w" -> 7 * 86_400_000L;
            default -> {
                log.warning("health.history '" + raw + "' is unknown (24h, 7d, 30d), using 7d.");
                yield 7 * 86_400_000L;
            }
        };
        return new HealthSettings(history,
                c.getBoolean("health.alert.enabled", true),
                Math.clamp(c.getDouble("health.alert.below-tps", 15), 1, 19.9),
                Math.clamp(c.getInt("health.alert.minutes", 5), 1, 120));
    }

    private static WebSettings web(FileConfiguration c, Logger log) {
        String url = c.getString("web.public-url", "").trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        if (!url.isEmpty() && !url.startsWith("https://") && !url.startsWith("http://")) {
            log.warning("web.public-url must start with https:// (e.g. https://admin.yourserver.com), ignored.");
            url = "";
        }
        java.util.Map<String, List<String>> roles = new java.util.LinkedHashMap<>();
        var roleSection = c.getConfigurationSection("web.roles");
        if (roleSection != null) {
            for (String role : roleSection.getKeys(false)) {
                roles.put(role.toLowerCase(Locale.ROOT), List.copyOf(c.getStringList("web.roles." + role)));
            }
        }
        java.util.Map<String, String> players = new java.util.HashMap<>();
        var playerSection = c.getConfigurationSection("web.players");
        if (playerSection != null) {
            for (String player : playerSection.getKeys(false)) {
                players.put(player.toLowerCase(Locale.ROOT), c.getString("web.players." + player, "").toLowerCase(Locale.ROOT));
            }
        }
        return new WebSettings(
                c.getBoolean("web.enabled", false),
                c.getString("web.bind", "127.0.0.1").trim(),
                Math.clamp(c.getInt("web.port", 8125), 1, 65535),
                url,
                Set.copyOf(c.getStringList("web.trusted-proxies")),
                c.getBoolean("web.login.require-2fa", false),
                c.getBoolean("web.login.passkeys", true),
                c.getBoolean("web.login.password", true),
                java.util.Map.copyOf(roles),
                java.util.Map.copyOf(players),
                c.getString("web.legal.imprint-url", "").trim(),
                c.getString("web.legal.privacy-url", "").trim(),
                duration(c, "web.privacy.audit-retention", 90 * 86_400_000L, log),
                c.getBoolean("web.privacy.mask-ip", false),
                c.getString("web.push.contact", "").trim(),
                c.getBoolean("web.item-icons", true));
    }

    private static StorageSettings storage(FileConfiguration c, Logger log) {
        String type = c.getString("storage.type", "yaml").trim().toLowerCase(Locale.ROOT);
        if (type.equals("mariadb")) {
            type = "mysql";
        }
        if (!type.equals("yaml") && !type.equals("sqlite") && !type.equals("mysql")) {
            log.warning("storage.type '" + type + "' is unknown (yaml, sqlite, mysql), using yaml.");
            type = "yaml";
        }
        String prefix = c.getString("storage.table-prefix", "mradmin_").trim();
        if (!prefix.matches("[A-Za-z0-9_]{0,32}")) {
            log.warning("storage.table-prefix may only contain letters, digits and _, using mradmin_.");
            prefix = "mradmin_";
        }
        String serverId = c.getString("storage.server-id", "main").trim();
        if (serverId.isEmpty() || serverId.length() > 64) {
            serverId = "main";
        }
        return new StorageSettings(type,
                c.getString("storage.mysql.host", "localhost").trim(),
                Math.clamp(c.getInt("storage.mysql.port", 3306), 1, 65535),
                c.getString("storage.mysql.database", "mradmin").trim(),
                c.getString("storage.mysql.username", ""),
                c.getString("storage.mysql.password", ""),
                Math.clamp(c.getInt("storage.mysql.pool-size", 4), 1, 20),
                serverId,
                prefix);
    }

    private static Material item(FileConfiguration c, String path, Material fallback, Logger log) {
        Material item = Material.matchMaterial(c.getString(path, fallback.name()));
        if (item == null || !item.isItem() || item.isAir()) {
            log.warning(path + " '" + c.getString(path) + "' is not an item, using " + fallback + ".");
            return fallback;
        }
        return item;
    }

    private static List<TicketCategory> ticketCategories(FileConfiguration c, Logger log) {
        List<TicketCategory> categories = new ArrayList<>();
        var section = c.getConfigurationSection("tickets.categories");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                String path = "tickets.categories." + key;
                if (!c.isConfigurationSection(path)) {
                    log.warning(path + " is not a section (name, player ...), ignored.");
                    continue;
                }
                if (!c.getBoolean(path + ".enabled", true)) {
                    continue;
                }
                categories.add(new TicketCategory(key.toLowerCase(Locale.ROOT), c.getString(path + ".name", "").trim(),
                        c.getBoolean(path + ".player", false), c.getString(path + ".permission", "").trim()));
            }
        }
        if (categories.isEmpty()) {
            log.warning("tickets.categories is empty, using a single category 'other'.");
            categories.add(new TicketCategory("other", "", false, ""));
        }
        return List.copyOf(categories);
    }

    /**
     * The owner's own buttons (admin-mode.menu.buttons). The buttons of connected plugins come from their modules
     * and are put in front ({@link at.marcelr.mradmin.module.Modules#buttons()}) - at most 6 together.
     */
    private static List<HubButton> hubButtons(FileConfiguration c, Logger log) {
        List<HubButton> buttons = new ArrayList<>();
        var section = c.getConfigurationSection("admin-mode.menu.buttons");
        if (section == null) {
            return List.copyOf(buttons);
        }
        for (String id : section.getKeys(false)) {
            String path = "admin-mode.menu.buttons." + id;
            if (!c.getBoolean(path + ".enabled", true)) {
                continue;
            }
            var builtIn = at.marcelr.mradmin.hook.Integration.byPlugin(c.getString(path + ".plugin", "").trim());
            if (builtIn != null && builtIn.id().equals(id)) {
                // Old config: MRsleep/MRchunks ... are built in now (integrations), no second button.
                continue;
            }
            String command = c.getString(path + ".command", "").trim();
            while (command.startsWith("/")) {
                command = command.substring(1);
            }
            if (command.isEmpty()) {
                log.warning(path + ".command is empty, button ignored.");
                continue;
            }
            Material material = Material.matchMaterial(c.getString(path + ".material", "COMMAND_BLOCK"));
            if (material == null || !material.isItem() || material.isAir()) {
                log.warning(path + ".material '" + c.getString(path + ".material") + "' is not an item, using COMMAND_BLOCK.");
                material = Material.COMMAND_BLOCK;
            }
            if (buttons.size() == 6) {
                log.warning("admin-mode.menu.buttons: only 6 buttons fit into the menu, '" + id + "' and the rest are ignored.");
                break;
            }
            buttons.add(new HubButton(id, c.getString(path + ".plugin", "").trim(), material, command,
                    c.getString(path + ".permission", "").trim()));
        }
        return List.copyOf(buttons);
    }

    private static long duration(FileConfiguration c, String path, long fallback, Logger log) {
        String raw = c.getString(path, "");
        long ms = DurationUtil.parse(raw);
        if (ms < 0) {
            log.warning(path + " '" + raw + "' is not a valid duration, using " + DurationUtil.format(fallback) + ".");
            return fallback;
        }
        return ms;
    }

    private static int ticks(double seconds) {
        return (int) Math.round(Math.clamp(seconds, 0, 600) * 20);
    }

    /** Numbers from a list like {@code [12, 15]} (read as strings, so "12" and 12 both work). */
    private static Set<Integer> ids(List<String> raw, String path, Logger log) {
        Set<Integer> ids = new LinkedHashSet<>();
        for (String value : raw) {
            try {
                ids.add(Integer.parseInt(value.trim()));
            } catch (NumberFormatException e) {
                log.warning(path + ": '" + value + "' is not a number, ignored.");
            }
        }
        return Set.copyOf(ids);
    }

    /**
     * A sound from its Bukkit name ("BLOCK_NOTE_BLOCK_PLING") or key ("minecraft:block.note_block.pling",
     * also for sounds of resource packs). Empty = no sound (null).
     */
    public static Key sound(String raw, String path, Logger log) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        if (value.contains(".") || value.contains(":")) {
            try {
                return Key.key(value.toLowerCase(Locale.ROOT));
            } catch (InvalidKeyException e) {
                log.warning(path + " '" + raw + "' is not a valid sound key, no sound.");
                return null;
            }
        }
        try {
            Object sound = org.bukkit.Sound.class.getField(value.toUpperCase(Locale.ROOT)).get(null);
            return org.bukkit.Registry.SOUND_EVENT.getKey((org.bukkit.Sound) sound);
        } catch (ReflectiveOperationException | ClassCastException e) {
            log.warning(path + " '" + raw + "' is not a known sound, no sound.");
            return null;
        }
    }

    static <E extends Enum<E>> E parseEnum(String raw, E fallback, String path, Logger log) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), raw.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            log.warning(path + " '" + raw + "' is invalid, using " + fallback.name().toLowerCase(Locale.ROOT) + ".");
            return fallback;
        }
    }
}
