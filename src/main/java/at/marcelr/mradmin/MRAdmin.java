package at.marcelr.mradmin;

import at.marcelr.mradmin.announce.Announcer;
import at.marcelr.mradmin.command.MRAdminCommand;
import at.marcelr.mradmin.command.ReportCommand;
import at.marcelr.mradmin.command.StaffChat;
import at.marcelr.mradmin.module.Modules;
import at.marcelr.mradmin.player.FreezeListener;
import at.marcelr.mradmin.player.FreezeManager;
import at.marcelr.mradmin.player.Npcs;
import at.marcelr.mradmin.ticket.TicketManager;
import at.marcelr.mradmin.discord.DiscordAnnouncer;
import at.marcelr.mradmin.gui.MenuListener;
import at.marcelr.mradmin.maintenance.MaintenanceListener;
import at.marcelr.mradmin.maintenance.MaintenanceManager;
import at.marcelr.mradmin.mode.AdminModeListener;
import at.marcelr.mradmin.mode.CreativeClearGuard;
import at.marcelr.mradmin.mode.AdminModeManager;
import at.marcelr.mradmin.hook.Integration;
import at.marcelr.mradmin.storage.Storage;
import at.marcelr.mradmin.health.HealthMonitor;
import at.marcelr.mradmin.web.AuthRoutes;
import at.marcelr.mradmin.web.WebServer;
import at.marcelr.mradmin.web.auth.WebAuth;
import at.marcelr.mradmin.web.auth.WebPermissions;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Main class of MRadmin: loads config and texts, starts the features (maintenance, tickets, admin mode, web
 * interface ...) and offers the module API other plugins use through the Bukkit ServicesManager.
 */
public final class MRAdmin extends JavaPlugin implements Listener {

    private FileConfiguration config;
    private Settings settings;
    /**
     * lang-version 2: maintenance topic as its own line, MOTD with countdown; 3: Discord announcements (help, usage);
     * 4: MOTD colours, countdown with hours; 5: compass opens the admin menu (hub);
     * 6: player menu, reports, staff chat, server health; 7: help text of the admin mode;
     * 8: dashboard (/mradmin opens it); 9: ticket categories, archive (texts of the unreleased ticket system);
     * 10: shift-click hint of the player list and right-click hint of the ticket list as their own texts (hidden while teleporting is switched off).
     * Raise it and list the keys whenever a default text changes.
     */
    private final Messages messages = new Messages(30, Map.ofEntries(
            // 27: the Advent greeting names the Sunday (also in English), /mradmin events without testdate.
            Map.entry(27, Set.of("event-greet-advent", "events-usage")),
            Map.entry(28, Set.of("festive-pack-prompt", "festive-pack-declined")),
            Map.entry(29, Set.of("lootbox-lore", "lootbox-give-usage", "help-lootbox")),
            // 30: the message of an upgrade in the works no longer points to a list.
            Map.entry(30, Set.of("push-mc-upgrade-working-body")),
            // 26: connecting a Stream Deck asks view only or view and switch.
            Map.entry(26, Set.of("web-deck-ask")),
            // 25: /web link connects a Stream Deck.
            Map.entry(25, Set.of("help-web")),
            // 24: /mradmin web is gone - the own account is managed with /web.
            Map.entry(24, Set.of("help-web")),
            // 23: "now" needs no waiting room hint - the waiting room greets right after.
            Map.entry(23, Set.of("announce-presets.restart-now.chat", "announce-presets.stop-now.chat")),
            // 22: restart and maintenance messages say that nobody needs to leave (waiting room, <stay>).
            Map.entry(22, Set.of("announce-presets.restart.chat", "announce-presets.restart-now.chat",
                    "announce-presets.stop.chat", "announce-presets.stop-now.chat", "maintenance-announced",
                    "maintenance-reminder", "maintenance-started")),
            // 20: restarts and stops name their reason.
            Map.entry(20, Set.of("discord.server-restart", "discord.server-stop", "server-usage")),
            // 21: one sign-in for everyone - no setup links, /mradmin web reset.
            Map.entry(21, Set.of("web-usage", "web-status")),
            // 19: the map is shown by MRadmin (player page), squaremap only renders.
            Map.entry(19, Set.of("help-map", "help-map-admin", "map-link", "map-unavailable", "map-status-on", "map-status-off")),
            // 18: only a short warning fills the screen, the text comes in the chat.
            Map.entry(18, Set.of("alert-title", "alert-subtitle")),
            // 17: the admin item is no compass any more.
            Map.entry(17, Set.of("help-mode", "mode-on", "mode-compass-name", "gui-switch-admin-off-lore")),
            Map.entry(2, Set.of("maintenance-title-line", "maintenance-announced", "maintenance-started", "maintenance-kick",
                    "maintenance-motd")),
            Map.entry(3, Set.of("help-discord", "announce-usage", "discord-test-hint", "announce-presets.update.subtitle",
                    "announce-presets.update.chat")),
            Map.entry(4, Set.of("maintenance-motd", "maintenance-motd-open")),
            Map.entry(5, Set.of("mode-on", "mode-compass-name", "mode-compass-lore")),
            Map.entry(6, Set.of("gui-teleport-player-lore")),
            Map.entry(7, Set.of("help-mode")),
            Map.entry(8, Set.of("help-menu", "gui-title-hub")),
            Map.entry(9, Set.of("ticket-categories.cheating", "ticket-categories.chat", "ticket-categories.griefing",
                    "ticket-categories.scam", "ticket-categories.other", "gui-my-tickets-head-lore", "gui-my-tickets-empty",
                    "gui-my-tickets-empty-lore", "gui-ticket-lore", "gui-ticket-lore-staff", "gui-tickets-filter-type",
                    "gui-tickets-filter-type-lore", "ticket-form-player-hint", "ticket-form-other-hint",
                    "ticket-chat-header-player", "ticket-chat-header-other", "gui-new-ticket-none")),
            Map.entry(10, Set.of("gui-teleport-player-lore", "gui-ticket-lore-staff")),
            // 11: /mradmin announce for scripts (parts and named values).
            Map.entry(11, Set.of("announce-usage")),
            // 12: "Website | GitHub" in /mradmin version.
            Map.entry(12, Set.of("version-links")),
            // 13: one Discord message per maintenance with the actual begin and end.
            Map.entry(13, Set.of("discord-announce.maintenance-started", "discord-announce.maintenance-ended")),
            Map.entry(14, Set.of("web-self-link")),
            Map.entry(15, Set.of("discord-announce.kuma-status-link")),
            Map.entry(16, Set.of(
                    "reload-invalid", "storage-pending", "health-alert", "health-recovered", "web-status", "web-off",
                    "web-self-link", "web-self-no-url", "web-self-devices",
                    "announce-invalid-part", "mode-on", "mode-off",
                    "mode-off-no-world", "mode-resumed", "mode-save-failed", "mode-load-failed", "freeze-frozen",
                    "gui-hub-announce-lore", "gui-switch-admin-on-lore", "gui-switch-admin-off-lore",
                    "gui-switch-staffchat-on-lore", "gui-switch-staffchat-off-lore", "gui-status-activity-none-lore",
                    "maintenance-rescheduled", "maintenance-join-staff", "maintenance-ended",
                    "maintenance-cmd-extend-failed", "maintenance-cmd-off-kuma", "gui-ticket-archive-lore",
                    "ticket-report-notify", "ticket-too-many", "ticket-created", "ticket-answer", "ticket-notify-new",
                    "ticket-notify-message", "ticket-closed-creator", "ticket-reopened-creator", "ticket-claimed-from",
                    "ticket-join-staff", "staffchat-on", "discord-status-active", "discord-test-hint",
                    "discord-announce-status-active", "mail-test-off"))));
    private final DiscordWebhook discord = new DiscordWebhook(this);
    private DiscordAnnouncer discordAnnounce;
    private at.marcelr.mradmin.news.NewsDelivery newsDelivery;
    private at.marcelr.mradmin.web.self.XpPeaks xpPeaks;
    private at.marcelr.mradmin.notify.TeamNotices notices;
    private final Announcer announcer = new Announcer(this);
    private MaintenanceManager maintenance;
    private AdminModeManager adminMode;
    private UpdateChecker updateChecker;
    private at.marcelr.mradmin.versions.VersionManager versions;
    private final at.marcelr.mradmin.config.ConfigEditor configEditor = new at.marcelr.mradmin.config.ConfigEditor(this);
    private final at.marcelr.mradmin.log.EventLog eventLog = new at.marcelr.mradmin.log.EventLog(
            new java.io.File(getDataFolder(), "logs").toPath(), getLogger());
    private at.marcelr.mradmin.versions.RestartManager restarts;
    private at.marcelr.mradmin.versions.McUpgrade mcUpgrade;
    private final at.marcelr.mradmin.network.WaitingRoom waitingRoom = new at.marcelr.mradmin.network.WaitingRoom(this);
    private at.marcelr.mradmin.versions.StarterLink starter;
    private at.marcelr.mradmin.backup.BackupManager backups;
    private at.marcelr.mradmin.items.ItemAssets items;
    private FreezeManager freeze;
    private TicketManager tickets;
    private Modules modules;
    private at.marcelr.mradmin.map.MapService map;
    private Storage storage;
    private WebServer web;
    private final at.marcelr.mradmin.branding.Branding branding = new at.marcelr.mradmin.branding.Branding(this);
    private final at.marcelr.mradmin.branding.Landing landing = new at.marcelr.mradmin.branding.Landing(this);
    private final at.marcelr.mradmin.events.AdventCalendar advent = new at.marcelr.mradmin.events.AdventCalendar(this);
    private final at.marcelr.mradmin.events.GameFireworks gameFireworks = new at.marcelr.mradmin.events.GameFireworks(this);
    private final at.marcelr.mradmin.events.FestiveSnow festiveSnow = new at.marcelr.mradmin.events.FestiveSnow(this);
    private final at.marcelr.mradmin.events.FestiveDate festiveDate = new at.marcelr.mradmin.events.FestiveDate(this);
    private final at.marcelr.mradmin.events.FestiveItems festiveItems = new at.marcelr.mradmin.events.FestiveItems(this);
    private final at.marcelr.mradmin.events.Lootboxes lootboxes = new at.marcelr.mradmin.events.Lootboxes(this);
    private final at.marcelr.mradmin.events.FestivePack festivePack = new at.marcelr.mradmin.events.FestivePack(this);
    private HealthMonitor health;
    /** The waiting room server read through its agent (performance, since 1.6). */
    private at.marcelr.mradmin.network.RoomAgent roomAgent;
    /** Plugins not from MRtechnology, watched per server (GitHub releases). */
    private at.marcelr.mradmin.versions.ForeignPlugins foreignPlugins;
    private StaffChat staffChat;
    private MenuListener menuListener;

    @Override
    public void onEnable() {
        discordAnnounce = new DiscordAnnouncer(this);
        ConfigUpdater.update(this);
        // Answers of the installer (mrserver setup), once on the very first start - before storage and web start.
        at.marcelr.mradmin.versions.StarterLink.applySeed(this);
        loadConfiguration();
        storage = Storage.create(this);
        eventLog.load(getConfig().getInt("logging.keep-days", 14));
        eventLog.onAdd(this::logChanged);
        // Old days go at midnight - checked every hour.
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, eventLog::prune, 72_000L, 72_000L);
        getLogger().info("Storage: " + storage.type() + " (" + storage.describe() + ").");
        WebAuth webAuth = new WebAuth(this);
        webAuth.load();
        web = new WebServer(this, webAuth, new WebPermissions(this));
        AuthRoutes.register(web);
        at.marcelr.mradmin.web.PanelRoutes.register(web);
        at.marcelr.mradmin.web.SiteRoutes.register(web);
        at.marcelr.mradmin.web.HealthRoutes.register(web);
        at.marcelr.mradmin.web.ModuleRoutes.register(web);
        at.marcelr.mradmin.web.PlayerRoutes.register(web);
        at.marcelr.mradmin.web.ConsoleRoutes.register(web);
        at.marcelr.mradmin.web.MaintenanceRoutes.register(web);
        at.marcelr.mradmin.web.NewsRoutes.register(web);
        at.marcelr.mradmin.web.VersionRoutes.register(web);
        at.marcelr.mradmin.web.MapRoutes.register(web);
        at.marcelr.mradmin.web.ConfigRoutes.register(web);
        at.marcelr.mradmin.web.LogRoutes.register(web);
        at.marcelr.mradmin.web.PushRoutes.register(web);
        at.marcelr.mradmin.web.DiscordRoutes.register(web);
        at.marcelr.mradmin.web.PublicRoutes.register(web);
        at.marcelr.mradmin.web.ItemRoutes.register(web);
        var selfRoutes = at.marcelr.mradmin.web.self.SelfRoutes.register(web);
        at.marcelr.mradmin.web.deck.DeckRoutes.register(web, selfRoutes);
        at.marcelr.mradmin.web.BrandingRoutes.register(web);
        at.marcelr.mradmin.web.EventRoutes.register(web);
        at.marcelr.mradmin.web.LootboxRoutes.register(web);
        at.marcelr.mradmin.web.BackupRoutes.register(web);
        at.marcelr.mradmin.web.UpgradeRoutes.register(web);
        // Every mail also as HTML in the look of the server.
        web.requests().mailer().useHtml(branding::mail);
        web.playerSessions().load();
        web.deckDevices().load();
        webAuth.takeOverOldSessions();
        landing.load();
        advent.load();
        lootboxes.load();
        newsDelivery = new at.marcelr.mradmin.news.NewsDelivery(this, web.news());
        items = new at.marcelr.mradmin.items.ItemAssets(this);
        web.push().load();
        notices = new at.marcelr.mradmin.notify.TeamNotices(this);
        notices.start();
        web.requests().load();
        health = new HealthMonitor(this);
        roomAgent = new at.marcelr.mradmin.network.RoomAgent(this);
        foreignPlugins = new at.marcelr.mradmin.versions.ForeignPlugins(this);

        freeze = new FreezeManager(this);
        freeze.load();
        tickets = new TicketManager(this);
        tickets.load();
        modules = new Modules(this);
        // Before the other plugins enable (they softdepend on MRadmin) - they register their modules then.
        modules.offer();
        map = new at.marcelr.mradmin.map.MapService(this);
        staffChat = new StaffChat(this);
        maintenance = new MaintenanceManager(this);
        discordAnnounce.loadState();
        maintenance.load();
        adminMode = new AdminModeManager(this);
        updateChecker = new UpdateChecker(this);
        // The join notice follows the member's choice for update notices and /mradmin mute.
        updateChecker.gameFilter(p -> notices == null || notices.wantsGame(p.getUniqueId(), "update-available"));
        versions = new at.marcelr.mradmin.versions.VersionManager(this);
        starter = new at.marcelr.mradmin.versions.StarterLink(this);
        restarts = new at.marcelr.mradmin.versions.RestartManager(this);
        mcUpgrade = new at.marcelr.mradmin.versions.McUpgrade(this);
        backups = new at.marcelr.mradmin.backup.BackupManager(this);
        backups.load();
        menuListener = new MenuListener(this);

        var pm = getServer().getPluginManager();
        xpPeaks = new at.marcelr.mradmin.web.self.XpPeaks(this);
        xpPeaks.start();
        pm.registerEvents(new MaintenanceListener(this), this);
        pm.registerEvents(new AdminModeListener(this), this);
        if (pm.getPlugin("Multiverse-Inventories") != null) {
            try {
                pm.registerEvents(new at.marcelr.mradmin.mode.InventoriesHook(adminMode), this);
            } catch (LinkageError e) {
                getLogger().warning("This version of Multiverse-Inventories is not supported, admin mode ignores it: " + e);
            }
        }
        pm.registerEvents(new CreativeClearGuard(this), this);
        pm.registerEvents(menuListener, this);
        pm.registerEvents(this, this);
        pm.registerEvents(new FreezeListener(this), this);
        pm.registerEvents(staffChat, this);
        pm.registerEvents(web.requests(), this);
        pm.registerEvents(newsDelivery, this);
        pm.registerEvents(new at.marcelr.mradmin.events.FestiveGreeting(this), this);
        var adventReminder = new at.marcelr.mradmin.events.AdventReminder(this);
        pm.registerEvents(adventReminder, this);
        adventReminder.start();
        pm.registerEvents(gameFireworks, this);
        gameFireworks.start();
        pm.registerEvents(festiveSnow, this);
        pm.registerEvents(festiveItems, this);
        pm.registerEvents(lootboxes, this);
        pm.registerEvents(festivePack, this);
        // after the worlds are loaded
        getServer().getScheduler().runTask(this, festiveSnow::start);
        pm.registerEvents(waitingRoom, this);
        // despawns and deaths for the area part of ticket logs, and the logging service (last 30 minutes of play)
        pm.registerEvents(tickets.logs().area(), this);
        pm.registerEvents(tickets.logs().recorder(), this);
        tickets.logs().recorder().start();

        PluginCommand command = Objects.requireNonNull(getCommand("mradmin"), "mradmin");
        MRAdminCommand executor = new MRAdminCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        register("report", new ReportCommand(this));
        register("web", new at.marcelr.mradmin.command.SelfWebCommand(this));
        register("staffchat", staffChat);
        register("adventkalender", new at.marcelr.mradmin.command.AdventCommand(this));
        register("lootbox", new at.marcelr.mradmin.command.LootboxCommand(this));

        startServices();
        // After all plugins are enabled: which of MRsleep/MRchunks are there.
        Bukkit.getScheduler().runTask(this, this::logIntegrations);
        if (pm.getPlugin("LuckPerms") == null) {
            getLogger().info("LuckPerms not found - during maintenance, players without permission are kicked right after joining.");
        }
    }

    @Override
    public void onDisable() {
        // First: tell the starter what comes after the shutdown, even if something below fails.
        if (starter != null) {
            starter.stop();
        }
        festiveSnow.stop();
        lootboxes.finishRolls();
        lootboxes.flush();
        eventLog.shutdown();
        waitingRoom.stop();
        if (backups != null) {
            backups.stop();
        }
        if (xpPeaks != null) {
            xpPeaks.stop();
        }
        if (notices != null) {
            notices.stop();
        }
        if (menuListener != null) {
            menuListener.stop();
            menuListener.closeAll();
        }
        if (maintenance != null) {
            maintenance.stop();
        }
        if (adminMode != null) {
            adminMode.stop();
        }
        if (freeze != null) {
            freeze.stop();
        }
        if (mcUpgrade != null) {
            mcUpgrade.stop();
        }
        if (versions != null) {
            versions.shutdown();
        }
        if (map != null) {
            map.stop();
        }
        if (updateChecker != null) {
            updateChecker.stop();
        }
        if (newsDelivery != null) {
            newsDelivery.incidents().stop();
            newsDelivery.stop();
        }
        if (web != null) {
            web.playerSessions().flush();
            web.deckDevices().flush();
        }
        discord.shutdown();
        if (discordAnnounce != null) {
            discordAnnounce.shutdown();
        }
        if (web != null) {
            web.stop();
            web.auth().flush();
        }
        if (health != null) {
            health.stop();
        }
        if (roomAgent != null) {
            roomAgent.stop();
        }
        // Last: everything above may still save something.
        if (storage != null) {
            storage.close();
        }
    }

    /**
     * Reloads config.yml and the language file and restarts everything that depends on them. A broken config.yml is
     * not applied (the running configuration stays active), so a typo cannot switch off e.g. the maintenance mode.
     *
     * @return null on success, otherwise [problem, line] from {@link ConfigUpdater#validate}
     */
    public String[] reload() {
        String[] problem = ConfigUpdater.validate(this);
        if (problem != null) {
            getLogger().severe("config.yml is invalid near line " + problem[1] + " (" + problem[0]
                    + ") - the current configuration stays active.");
            return problem;
        }
        ConfigUpdater.update(this);
        backups.reloadConfig();
        String storageBefore = settings.storage().toString();
        loadConfiguration();
        if (!settings.storage().toString().equals(storageBefore)) {
            getLogger().warning("storage in config.yml was changed - this takes effect after a server restart.");
        }
        startServices();
        return null;
    }

    private void startServices() {
        web.permissions().clear();
        web.start();
        starter.start();
        items.start();
        if (feature(Feature.SERVER_STATUS)) {
            health.start();
            roomAgent.start();
        } else {
            health.stop();
            roomAgent.stop();
        }
        freeze.start();
        maintenance.start();
        adminMode.start();
        updateChecker.start();
        versions.start();
        menuListener.start();
        newsDelivery.incidents().start();
        newsDelivery.start();
        waitingRoom.start();
        backups.start();
        mcUpgrade.start();
        // After all plugins are enabled: their modules bring the layers of the web map.
        Bukkit.getScheduler().runTask(this, map::start);
    }

    private void loadConfiguration() {
        config = ConfigUpdater.load(this);
        messages.load(this, config.getString("general.language", "auto"), config.getString("general.fallback-language", "en"),
                config.getString("general.server-language", "en"));
        settings = Settings.from(config, getLogger());
        discord.load(config.getConfigurationSection("discord"));
        eventLog.keepDays(config.getInt("logging.keep-days", 14));
        discordAnnounce.load(config.getConfigurationSection("discord-announce"));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        // Back from the waiting room: no new arrival - the notices came already.
        if (Npcs.is(event.getPlayer()) || waitingRoom.quiet(event.getPlayer().getUniqueId())) {
            return;
        }
        updateChecker.notifyIfOutdated(event.getPlayer());
        if (feature(Feature.TICKETS)) {
            tickets.notifyOnJoin(event.getPlayer());
        }
    }

    // ---------------------------------------------------------- features

    /** Whether a feature is switched on (features in config.yml). */
    public boolean feature(Feature feature) {
        return settings.enabled(feature);
    }

    /** Like {@link #feature(Feature)}, but tells the sender if it is switched off. */
    public boolean feature(CommandSender sender, Feature feature) {
        if (settings.enabled(feature)) {
            return true;
        }
        messages.send(sender, "feature-disabled");
        return false;
    }

    // ------------------------------------------------------ integrations

    /**
     * After all plugins are enabled: built-in integrations whose plugin runs but registered no module are an older
     * version from before the module API (connected modules log themselves when they register, see Modules).
     */
    private void logIntegrations() {
        for (Integration integration : Integration.ALL) {
            Plugin other = getServer().getPluginManager().getPlugin(integration.plugin());
            if (other == null || !other.isEnabled()) {
                continue;
            }
            if (!modules.enabled(integration.id())) {
                getLogger().info(integration.plugin() + " found - not connected (integrations." + integration.id() + ": false).");
            } else if (modules.module(integration.id()) == null) {
                getLogger().warning(integration.plugin() + " " + other.getPluginMeta().getVersion()
                        + " is too old for MRadmin's module API - update it to connect it.");
            }
        }
        // LibertyBans: only through its API, for the player page of the web interface.
        Plugin libertyBans = getServer().getPluginManager().getPlugin("LibertyBans");
        if (libertyBans != null && libertyBans.isEnabled()) {
            getLogger().info("LibertyBans found - " + (!getConfig().getBoolean("integrations.libertybans", true)
                    ? "not connected (integrations.libertybans: false)."
                    : at.marcelr.mradmin.hook.Bans.get(this) != null ? "connected (punishments on the player page in the web interface)."
                    : "its API could not be reached."));
        }
    }

    /** A plugin was disabled or removed: its module goes, its button disappears from the menus. */
    /**
     * Another plugin brings its permissions only when it is enabled (MRadmin is often first): forget the default
     * permissions worked out so far - otherwise the player area missed e.g. MRchunks' and MRpvp's areas for a minute
     * after every start.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnable(org.bukkit.event.server.PluginEnableEvent event) {
        if (event.getPlugin() != this && web != null) {
            web.permissions().clear();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginDisable(PluginDisableEvent event) {
        if (event.getPlugin() != this && modules.pluginDisabled(event.getPlugin())) {
            getLogger().info(event.getPlugin().getName() + " was disabled - disconnected.");
        }
    }

    @Override
    public FileConfiguration getConfig() {
        if (config == null) {
            config = ConfigUpdater.load(this);
        }
        return config;
    }

    @Override
    public void reloadConfig() {
        config = ConfigUpdater.load(this);
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public DiscordWebhook discord() {
        return discord;
    }

    /** Brings news, changelogs and warnings to the players (Discord, chat, title). */
    public at.marcelr.mradmin.news.NewsDelivery newsDelivery() {
        return newsDelivery;
    }

    public DiscordAnnouncer discordAnnounce() {
        return discordAnnounce;
    }

    public Announcer announcer() {
        return announcer;
    }

    public MaintenanceManager maintenance() {
        return maintenance;
    }

    public AdminModeManager adminMode() {
        return adminMode;
    }

    public FreezeManager freeze() {
        return freeze;
    }

    public TicketManager tickets() {
        return tickets;
    }

    public at.marcelr.mradmin.web.self.XpPeaks xpPeaks() {
        return xpPeaks;
    }

    public Storage storage() {
        return storage;
    }

    /**
     * A team notice of this kind (texts "push-&lt;text&gt;-title/-body" from the language file, placeholders as
     * name/value pairs): inbox, push and game line as each member chose (see {@link #notices()}).
     */
    public void push(String kind, String text, String url, java.util.function.Predicate<java.util.UUID> who,
                     Object... placeholders) {
        push(kind, null, text, url, who, placeholders);
    }

    /** Like {@link #push(String, String, String, java.util.function.Predicate, Object...)} with what it is about
     * ({@code ref}, e.g. "ticket:12") - the notice counts as done once that is settled. */
    public void push(String kind, String ref, String text, String url, java.util.function.Predicate<java.util.UUID> who,
                     Object... placeholders) {
        if (notices != null) {
            notices.send(kind, ref, text, url, who, placeholders);
        }
    }

    /** A team notice of a kind with levels (backups): PushService.HIGH, MEDIUM or LOW. */
    public void pushLevel(String kind, int level, String ref, String text, String url, Object... placeholders) {
        if (notices != null) {
            notices.sendLevel(kind, level, ref, text, url, placeholders);
        }
    }

    /** Team notices: inbox, push and short lines in the game. */
    public at.marcelr.mradmin.notify.TeamNotices notices() {
        return notices;
    }

    /** The look of the web interface (name, logo, colour) - also for mails, 2FA and passkeys. */
    public at.marcelr.mradmin.branding.Branding branding() {
        return branding;
    }

    /** The public start page in front of the sign-in. */
    public at.marcelr.mradmin.branding.Landing landing() {
        return landing;
    }

    /** "Today" for the festive events (real date or the test date of Content -> Festive events). */
    public at.marcelr.mradmin.events.FestiveDate festiveDate() {
        return festiveDate;
    }

    /** The Christmas items (heads with a picture: foods and the decoration). */
    public at.marcelr.mradmin.events.FestivePack festivePack() {
        return festivePack;
    }

    public at.marcelr.mradmin.events.FestiveItems festiveItems() {
        return festiveItems;
    }

    /** The snow of the festive events in game. */
    public at.marcelr.mradmin.events.FestiveSnow festiveSnow() {
        return festiveSnow;
    }

    /** The Advent calendar (festive events). */
    public at.marcelr.mradmin.events.Lootboxes lootboxes() {
        return lootboxes;
    }

    public at.marcelr.mradmin.events.AdventCalendar advent() {
        return advent;
    }

    public WebServer web() {
        return web;
    }

    /** A new entry in the log or the web log: open pages Log load the new ones (any thread). */
    public void logChanged() {
        WebServer server = web;
        if (server != null) {
            server.events().log();
        }
    }

    public HealthMonitor health() {
        return health;
    }

    /** The waiting room server read through its agent (its health, system info, lag chunks). */
    public at.marcelr.mradmin.network.RoomAgent roomAgent() {
        return roomAgent;
    }

    public at.marcelr.mradmin.versions.ForeignPlugins foreignPlugins() {
        return foreignPlugins;
    }

    /** The plugins MRadmin works with (module API and old hooks). */
    public at.marcelr.mradmin.map.MapService map() {
        return map;
    }

    /** MRadmin's log: events of MRadmin and of the modules, up to 14 days (page "Log"). */
    public at.marcelr.mradmin.log.EventLog eventLog() {
        return eventLog;
    }

    /** The config files the web interface may edit. */
    public at.marcelr.mradmin.config.ConfigEditor configEditor() {
        return configEditor;
    }

    public Modules modules() {
        return modules;
    }

    public StaffChat staffChat() {
        return staffChat;
    }

    private void register(String name, org.bukkit.command.TabExecutor executor) {
        PluginCommand command = Objects.requireNonNull(getCommand(name), name);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    public UpdateChecker updateChecker() {
        return updateChecker;
    }

    public at.marcelr.mradmin.versions.VersionManager versions() {
        return versions;
    }

    /** Item pictures and names for the web interface. */
    public at.marcelr.mradmin.items.ItemAssets items() {
        return items;
    }

    /** The starter (mrserver) - active only if it started this server. */
    public at.marcelr.mradmin.versions.StarterLink starter() {
        return starter;
    }

    /** The JAR MRadmin was loaded from (the starter copies it). */
    public java.io.File jarFile() {
        return getFile();
    }

    /** Backups of worlds, plugins and server files (section backup, plugins/MRadmin/backups.yml). */
    public at.marcelr.mradmin.backup.BackupManager backups() {
        return backups;
    }

    public at.marcelr.mradmin.versions.RestartManager restarts() {
        return restarts;
    }

    /** The upgrade to the next Minecraft version - offered, never forced (Server -> Control). */
    public at.marcelr.mradmin.versions.McUpgrade mcUpgrade() {
        return mcUpgrade;
    }

    /** Optional waiting room behind a proxy (section waiting-room). */
    public at.marcelr.mradmin.network.WaitingRoom waitingRoom() {
        return waitingRoom;
    }
}
