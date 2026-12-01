package at.marcelr.mradmin.command;

import at.marcelr.mradmin.DiscordWebhook;
import at.marcelr.mradmin.Feature;
import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Messages;
import at.marcelr.mradmin.Texts;
import at.marcelr.mradmin.UpdateChecker;
import at.marcelr.mradmin.announce.AnnounceArgs;
import at.marcelr.mradmin.announce.Announcer;
import at.marcelr.mradmin.discord.DiscordAnnouncer;
import at.marcelr.mradmin.gui.HubMenu;
import at.marcelr.mradmin.gui.PlayerActionMenu;
import at.marcelr.mradmin.gui.TicketDialog;
import at.marcelr.mradmin.gui.TicketsMenu;
import at.marcelr.mradmin.gui.ServerStatusMenu;
import at.marcelr.mradmin.player.Npcs;
import at.marcelr.mradmin.ticket.Ticket;
import at.marcelr.mradmin.maintenance.KumaClient;
import at.marcelr.mradmin.maintenance.MaintenanceManager;
import at.marcelr.mradmin.maintenance.Window;
import at.marcelr.mradmin.mode.AdminModeManager;
import at.marcelr.mradmin.mode.SavedState;
import at.marcelr.mradmin.util.DurationUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static at.marcelr.mradmin.Messages.tag;

/** /mradmin - every sub command checks its own permission. Usable from the console (e.g. restart scripts). */
public final class MRAdminCommand implements TabExecutor {

    public static final String PERM_ANNOUNCE = at.marcelr.mradmin.Perms.ANNOUNCE;
    public static final String PERM_MODE_OTHERS = at.marcelr.mradmin.Perms.MODE_OTHERS;
    public static final String PERM_RELOAD = at.marcelr.mradmin.Perms.ADMIN_RELOAD;
    public static final String PERM_DISCORD = at.marcelr.mradmin.Perms.ADMIN_DISCORD;

    private final MRAdmin plugin;
    private final ServerCommand serverCommand;
    private final BackupCommand backupCommand;

    public MRAdminCommand(MRAdmin plugin) {
        this.plugin = plugin;
        this.serverCommand = new ServerCommand(plugin);
        this.backupCommand = new BackupCommand(plugin);
    }

    private Messages messages() {
        return plugin.messages();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // From the console every text is English, also values built along the way.
        return messages().as(sender, () -> handle(sender, args));
    }

    private boolean handle(CommandSender sender, String[] args) {
        if (args.length == 0 && sender instanceof Player player && sender.hasPermission(at.marcelr.mradmin.Perms.DASHBOARD)) {
            // Players get the dashboard; the command list stays available with /mradmin help.
            new HubMenu(plugin, player).open();
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "announce", "ankuendigung", "broadcast", "bc" -> {
                if (check(sender, PERM_ANNOUNCE) && plugin.feature(sender, Feature.ANNOUNCE)) {
                    announce(sender, args);
                }
            }
            case "mode", "modus", "adminmode" -> mode(sender, args);
            case "maintenance", "wartung", "maint" -> {
                if (check(sender, at.marcelr.mradmin.Perms.MAINTENANCE_VIEW) && plugin.feature(sender, Feature.MAINTENANCE)) {
                    maintenance(sender, args);
                }
            }
            case "discord" -> {
                if (check(sender, PERM_DISCORD)) {
                    discord(sender, args);
                }
            }
            case "reload" -> {
                if (check(sender, PERM_RELOAD)) {
                    String[] problem = plugin.reload();
                    if (problem != null) {
                        messages().send(sender, "reload-invalid", tag("line", problem[1]), tag("error", problem[0]));
                    } else {
                        messages().send(sender, "reloaded");
                        plugin.discord().log("admin-reload", "admin", sender.getName());
                    }
                }
            }
            case "player", "spieler", "p" -> player(sender, args);
            case "status", "server", "tps" -> {
                if (plugin.feature(sender, Feature.SERVER_STATUS)) {
                    withPlayer(sender, ServerStatusMenu.PERM,
                            viewer -> new ServerStatusMenu(plugin, viewer, () -> new HubMenu(plugin, viewer).open()).open());
                }
            }
            case "tickets", "ticket", "reports", "report" -> {
                if (plugin.feature(sender, Feature.TICKETS)) {
                    tickets(sender, args);
                }
            }
            case "tp", "teleport" -> {
                if (plugin.feature(sender, Feature.TELEPORT)) {
                    teleport(sender, args);
                }
            }
            // Everything about the own web account is in /web now.
            case "web" -> messages().send(sender, "web-moved");
            case "mail" -> {
                if (check(sender, at.marcelr.mradmin.Perms.WEB_MANAGE)) {
                    mailTest(sender, args);
                }
            }
            case "storage", "speicher", "db" -> {
                if (check(sender, at.marcelr.mradmin.Perms.ADMIN_STORAGE)) {
                    storage(sender);
                }
            }
            case "map", "karte" -> map(sender, args);
            case "mute", "stumm" -> {
                if (check(sender, at.marcelr.mradmin.Perms.NOTIFY_MUTE)) {
                    mute(sender, args);
                }
            }
            case "restart", "neustart", "stop", "shutdown", "starter" -> serverCommand.handle(sender, args);
            case "backup", "backups", "sicherung" -> backupCommand.handle(sender, args);
            case "events", "event" -> {
                if (args.length >= 2 && args[1].equalsIgnoreCase("give")) {
                    if (check(sender, at.marcelr.mradmin.Perms.EVENTS_GIVE)) {
                        giveFestive(sender, args);
                    }
                } else if (check(sender, at.marcelr.mradmin.Perms.EVENTS)) {
                    events(sender, args);
                }
            }
            case "lootbox", "lootboxes" -> {
                if (check(sender, at.marcelr.mradmin.Perms.LOOTBOX_GIVE)) {
                    giveLootbox(sender, args);
                }
            }
            case "version", "ver" -> {
                // For players too (in mradmin.player).
                if (sender.hasPermission("mradmin.version")) {
                    version(sender);
                } else {
                    messages().send(sender, "no-permission");
                }
            }
            default -> help(sender);
        }
        return true;
    }

    /** Every line only appears if the sender may use that command. */
    private void help(CommandSender sender) {
        messages().send(sender, "help-header");
        if (sender.hasPermission(PERM_ANNOUNCE) && plugin.feature(Feature.ANNOUNCE)) {
            messages().send(sender, "help-announce", tag("presets", String.join(", ", plugin.announcer().presets())));
        }
        if (sender.hasPermission(AdminModeManager.PERM_USE) && plugin.feature(Feature.ADMIN_MODE)) {
            messages().send(sender, "help-mode");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.MAINTENANCE_VIEW) && plugin.feature(Feature.MAINTENANCE)) {
            messages().send(sender, "help-maintenance");
        }
        if (sender.hasPermission(PERM_DISCORD)) {
            messages().send(sender, "help-discord");
        }
        if (sender.hasPermission(PERM_RELOAD)) {
            messages().send(sender, "help-reload");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.NOTIFY_MUTE)) {
            messages().send(sender, "help-mute");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.SERVER_RESTART)) {
            messages().send(sender, "help-server");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.BACKUP_VIEW)) {
            messages().send(sender, "help-backup");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.LOOTBOX_GIVE)) {
            messages().send(sender, "help-lootbox");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.ADMIN_STORAGE)) {
            messages().send(sender, "help-storage");
        }
        if (sender.hasPermission(at.marcelr.mradmin.web.auth.WebPermissions.PERM_WEB)) {
            messages().send(sender, "help-web");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.DASHBOARD)) {
            messages().send(sender, "help-menu");
        }
        if (sender.hasPermission(ServerStatusMenu.PERM) && plugin.feature(Feature.SERVER_STATUS)) {
            messages().send(sender, "help-status");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.TICKETS_VIEW) && plugin.feature(Feature.TICKETS)) {
            messages().send(sender, "help-tickets");
        }
        if (sender.hasPermission(StaffChat.PERM) && plugin.feature(Feature.STAFF_CHAT)) {
            messages().send(sender, "help-staffchat");
        }
        if (sender.hasPermission(at.marcelr.mradmin.Perms.MAP_ADMIN)) {
            messages().send(sender, "help-map-admin");
        } else if (sender.hasPermission(at.marcelr.mradmin.Perms.MAP)) {
            messages().send(sender, "help-map");
        }
        messages().send(sender, "help-version");
    }

    /**
     * /mradmin map - link to the map of the player page (players); with mradmin.map.admin also the state of squaremap
     * (version, waiting update, installation problem). /mradmin map setup - apply the recommended squaremap settings again.
     */
    /** /mradmin events [fixgrass]: state of the festive events in game, repair snowy-looking grass (the test date is set in the browser). */
    private void events(CommandSender sender, String[] args) {
        var date = plugin.festiveDate();
        if (args.length >= 2 && args[1].equalsIgnoreCase("fixgrass")) {
            messages().send(sender, "events-fixgrass", tag("n", plugin.festiveSnow().repairGrass()));
            return;
        }
        if (args.length >= 2) {
            messages().send(sender, "events-usage");
            return;
        }
        var e = plugin.settings().events();
        java.time.LocalDate today = date.today();
        String pack = !plugin.festiveSnow().active() ? "off" : plugin.festiveSnow().snowing() ? "on, snowing" : "on, break";
        messages().send(sender, "events-status", tag("mode", e.winterMode()), tag("date", today.toString()),
                tag("test", date.test() != null ? "(test)" : ""), tag("snow", pack),
                tag("advent", at.marcelr.mradmin.events.WinterCalendar.openDoors(today)),
                tag("greeting", String.valueOf(at.marcelr.mradmin.events.WinterCalendar.greeting(today))),
                tag("fireworks", String.valueOf(at.marcelr.mradmin.events.WinterCalendar.fireworkTime(today))));
    }

    /** /mradmin events give <player> <item> [amount]: a Christmas item for a player (events, giveaways). */
    private void giveFestive(CommandSender sender, String[] args) {
        var kind = args.length >= 4 ? at.marcelr.mradmin.events.FestiveItems.kind(args[3]) : null;
        org.bukkit.entity.Player target = args.length >= 3 ? org.bukkit.Bukkit.getPlayerExact(args[2]) : null;
        if (kind == null || target == null) {
            messages().send(sender, "festive-give-usage", tag("items", String.join(", ", at.marcelr.mradmin.events.FestiveItems.KINDS.stream().map(k -> k.id()).toList())));
            return;
        }
        int amount = 1;
        if (args.length >= 5) {
            try {
                amount = Math.clamp(Integer.parseInt(args[4]), 1, 64);
            } catch (NumberFormatException e) {
                messages().send(sender, "festive-give-usage", tag("items", String.join(", ", at.marcelr.mradmin.events.FestiveItems.KINDS.stream().map(k -> k.id()).toList())));
                return;
            }
        }
        var item = plugin.festiveItems().create(kind, amount);
        var left = target.getInventory().addItem(item);
        left.values().forEach(rest -> target.getWorld().dropItemNaturally(target.getLocation(), rest));
        messages().send(sender, "festive-give-done", tag("player", target.getName()), tag("n", amount), tag("item", kind.id()));
    }

    /** /mradmin lootbox give <player> <box> [amount]: loot boxes for a player (each with its own serial, logged). */
    private void giveLootbox(CommandSender sender, String[] args) {
        org.bukkit.entity.Player target = args.length >= 3 && args[1].equalsIgnoreCase("give") ? org.bukkit.Bukkit.getPlayerExact(args[2]) : null;
        String id = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : "";
        int amount = 1;
        try {
            if (args.length >= 5) {
                amount = Integer.parseInt(args[4]);
            }
        } catch (NumberFormatException e) {
            amount = 0;
        }
        String boxes = String.join(", ", plugin.lootboxes().boxes().stream().map(b -> b.id()).toList());
        if (target == null || plugin.lootboxes().box(id) == null || amount < 1 || amount > 36) {
            messages().send(sender, "lootbox-give-usage", tag("boxes", boxes));
            return;
        }
        plugin.lootboxes().give(target, id, amount, sender.getName());
        messages().send(sender, "lootbox-give-done", tag("player", target.getName()), tag("n", amount), tag("box", plugin.lootboxes().nameOf(id)));
    }

    private void map(CommandSender sender, String[] args) {
        var map = plugin.map();
        boolean admin = sender.hasPermission(at.marcelr.mradmin.Perms.MAP_ADMIN);
        if (args.length > 1 && args[1].equalsIgnoreCase("setup")) {
            if (!check(sender, at.marcelr.mradmin.Perms.MAP_ADMIN)) {
                return;
            }
            if (!map.squaremapInstalled()) {
                messages().send(sender, "map-squaremap-missing");
                return;
            }
            map.runSetup(sender, true);
            return;
        }
        if (!admin && !check(sender, at.marcelr.mradmin.Perms.MAP)) {
            return;
        }
        String url = map.url();
        if (!admin) {
            if (url.isEmpty()) {
                messages().send(sender, "map-unavailable");
            } else {
                messages().send(sender, "map-link", tag("link", mapLink(url)));
            }
            return;
        }
        if (!map.active()) {
            messages().send(sender, "map-status-off", tag("status", map.status()));
        } else {
            messages().send(sender, "map-status-on", tag("version", String.valueOf(map.version())),
                    tag("link", url.isEmpty() ? messages().get("map-no-link") : mapLink(url)));
        }
        if (map.staged() != null) {
            messages().send(sender, "map-staged", tag("version", map.staged()));
        }
        if (!map.installError().isEmpty()) {
            messages().send(sender, "map-install-failed", tag("reason", map.installError()));
        }
    }

    private net.kyori.adventure.text.Component mapLink(String url) {
        return messages().get("map-link-label", tag("url", url))
                .clickEvent(net.kyori.adventure.text.event.ClickEvent.openUrl(url));
    }

    // --------------------------------------------------------------- menus

    /** Runs {@code action} for a player sender with {@code permission}. */
    private void withPlayer(CommandSender sender, String permission, java.util.function.Consumer<Player> action) {
        if (!(sender instanceof Player player)) {
            messages().send(sender, "players-only");
        } else if (check(sender, permission)) {
            action.accept(player);
        }
    }

    /** /mradmin player <name> - action menu of an online player. */
    private void player(CommandSender sender, String[] args) {
        withPlayer(sender, at.marcelr.mradmin.Perms.PLAYER_VIEW, viewer -> {
            Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
            if (target == null) {
                messages().send(sender, "player-not-found", tag("player", args.length > 1 ? args[1] : "?"));
            } else {
                new PlayerActionMenu(plugin, viewer, target, () -> new HubMenu(plugin, viewer).open()).open();
            }
        });
    }

    /** /mradmin tp <player> */
    private void teleport(CommandSender sender, String[] args) {
        withPlayer(sender, AdminModeManager.PERM_TELEPORT, viewer -> {
            Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
            if (target == null) {
                messages().send(sender, "player-not-found", tag("player", args.length > 1 ? args[1] : "?"));
            } else {
                viewer.teleport(target.getLocation(), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
                messages().send(viewer, "mode-teleported", tag("player", target.getName()));
            }
        });
    }

    /** /mradmin tickets [view|tp|close <id>] - the team's ticket menu, or the actions of the clickable notices. */
    private void tickets(CommandSender sender, String[] args) {
        withPlayer(sender, at.marcelr.mradmin.Perms.TICKETS_VIEW, viewer -> {
            if (args.length < 3) {
                new TicketsMenu(plugin, viewer, null, null).open();
                return;
            }
            Ticket ticket;
            try {
                ticket = plugin.tickets().getInGame(Integer.parseInt(args[2].replace("#", "")));
            } catch (NumberFormatException e) {
                ticket = null;
            }
            if (ticket == null) {
                messages().send(sender, "ticket-not-found", tag("id", args[2]));
                return;
            }
            switch (args[1].toLowerCase(Locale.ROOT)) {
                case "close" -> plugin.tickets().close(viewer, ticket);
                // the creator opens a solved ticket again, the team any closed one
                case "reopen" -> {
                    if (ticket.isCreator(viewer.getUniqueId()) && !viewer.hasPermission(at.marcelr.mradmin.Perms.TICKETS_REOPEN)) {
                        plugin.tickets().reopenAsCreator(viewer, ticket);
                    } else {
                        plugin.tickets().reopen(viewer, ticket);
                    }
                }
                case "tp", "teleport" -> plugin.tickets().teleport(viewer, ticket);
                default -> TicketDialog.view(plugin, viewer, ticket, null);
            }
        });
    }

    // -------------------------------------------------------------- announce

    /**
     * /mradmin announce [-d|-q] <preset|text...>. Presets with a discord text also go to the community Discord
     * (-q = not this time), own texts only with -d.
     */
    private void announce(CommandSender sender, String[] args) {
        int from = 1;
        boolean toDiscord = false;
        boolean quiet = false;
        while (from < args.length && (args[from].equalsIgnoreCase("-d") || args[from].equalsIgnoreCase("-q"))) {
            if (args[from].equalsIgnoreCase("-d")) {
                toDiscord = true;
            } else {
                quiet = true;
            }
            from++;
        }
        if (args.length <= from) {
            messages().send(sender, "announce-usage", tag("presets", String.join(", ", plugin.announcer().presets())));
            return;
        }
        Announcer announcer = plugin.announcer();
        String raw = String.join(" ", Arrays.copyOfRange(args, from, args.length));
        AnnounceArgs parsed = AnnounceArgs.parse(raw);
        Optional<String> preset = parsed.words().isEmpty() ? Optional.empty() : announcer.preset(parsed.words().getFirst());
        if (preset.isPresent()) {
            // Preset with values by position (restart 5m) and/or by name (restart time="5 Minuten").
            announcer.announcePreset(preset.get(), parsed.words().subList(1, parsed.words().size()),
                    parsed.placeholders(), sender.getName(), !quiet);
        } else if (parsed.hasParts() && parsed.words().isEmpty()) {
            // Built from parts, mainly for scripts: title="..." subtitle="..." chat="..." discord="..." ...
            String invalid = announcer.announceParts(parsed.values(), sender.getName(), !quiet);
            if (invalid != null) {
                messages().send(sender, "announce-invalid-part", tag("part", invalid), tag("value", parsed.values().get(invalid)));
                return;
            }
        } else {
            announcer.announceText(raw, sender.getName(), toDiscord && !quiet);
        }
        if (!(sender instanceof Player)) {
            messages().send(sender, "announce-sent");
        }
    }

    // ------------------------------------------------------------------ mode

    /** /mradmin mode [on|off|toggle|list] [player] */
    private void mode(CommandSender sender, String[] args) {
        if (!check(sender, AdminModeManager.PERM_USE) || !plugin.feature(sender, Feature.ADMIN_MODE)) {
            return;
        }
        AdminModeManager mode = plugin.adminMode();
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "toggle";
        if (action.equals("list")) {
            if (mode.all().isEmpty()) {
                messages().send(sender, "mode-list-empty");
                return;
            }
            messages().send(sender, "mode-list-header");
            for (SavedState state : mode.all()) {
                messages().send(sender, "mode-list-entry", tag("player", state.name()),
                        tag("duration", Texts.duration(Duration.between(state.since(), Instant.now()).toMillis())));
            }
            return;
        }
        Player target;
        if (args.length > 2) {
            if (!check(sender, PERM_MODE_OTHERS)) {
                return;
            }
            target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                messages().send(sender, "player-not-found", tag("player", args[2]));
                return;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            messages().send(sender, "mode-usage");
            return;
        }
        Boolean on = switch (action) {
            case "on", "an", "ein", "enable" -> true;
            case "off", "aus", "disable" -> false;
            case "toggle" -> !mode.active(target);
            default -> null;
        };
        if (on == null) {
            messages().send(sender, "mode-usage");
            return;
        }
        if (on) {
            mode.enable(target);
        } else {
            mode.disable(target, false);
        }
        if (target != sender) {
            messages().send(sender, on ? "mode-on-other" : "mode-off-other", tag("player", target.getName()));
        }
    }

    // ----------------------------------------------------------- maintenance

    /** /mradmin maintenance [status|on|schedule|extend|off|refresh] */
    private void maintenance(CommandSender sender, String[] args) {
        MaintenanceManager manager = plugin.maintenance();
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        // Looking is mradmin.maintenance.view, changing anything mradmin.maintenance.manage.
        if (!action.equals("status") && !action.equals("info") && !check(sender, MaintenanceManager.PERM_MANAGE)) {
            return;
        }
        switch (action) {
            case "on", "start", "an" -> {
                // on [duration] [title...]
                int titleFrom = 2;
                Duration duration = null;
                if (args.length > 2) {
                    long ms = DurationUtil.parse(args[2]);
                    if (ms > 0) {
                        duration = Duration.ofMillis(ms);
                        titleFrom = 3;
                    }
                }
                manager.startNow(duration, join(args, titleFrom), sender.getName());
                messages().send(sender, "maintenance-cmd-on", tag("end", Texts.at(plugin, duration == null ? null : Instant.now().plus(duration))));
            }
            case "schedule", "plan", "planen" -> {
                // schedule <in> [duration] [title...]
                if (args.length < 3 || DurationUtil.parse(args[2]) <= 0) {
                    messages().send(sender, "maintenance-usage");
                    return;
                }
                Duration in = Duration.ofMillis(DurationUtil.parse(args[2]));
                Duration duration = null;
                int titleFrom = 3;
                if (args.length > 3 && DurationUtil.parse(args[3]) > 0) {
                    duration = Duration.ofMillis(DurationUtil.parse(args[3]));
                    titleFrom = 4;
                }
                manager.schedule(in, duration, join(args, titleFrom), sender.getName());
                messages().send(sender, "maintenance-cmd-scheduled", tag("start", Texts.at(plugin, Instant.now().plus(in))));
            }
            case "extend", "verlaengern" -> {
                long ms = args.length > 2 ? DurationUtil.parse(args[2].replace("-", "")) : -1;
                if (ms <= 0) {
                    messages().send(sender, "maintenance-usage");
                    return;
                }
                Duration by = Duration.ofMillis(args[2].startsWith("-") ? -ms : ms);
                if (manager.extendManual(by)) {
                    messages().send(sender, "maintenance-cmd-extended",
                            tag("end", Texts.at(plugin, manager.manual() == null ? null : manager.manual().end())));
                } else {
                    messages().send(sender, "maintenance-cmd-extend-failed");
                }
            }
            case "off", "stop", "aus", "cancel" -> {
                Window current = manager.current();
                if (manager.stopCurrent(sender.getName())) {
                    messages().send(sender, current != null && current.source().equals(Window.KUMA)
                            ? "maintenance-cmd-off-kuma" : "maintenance-cmd-off");
                } else {
                    messages().send(sender, "maintenance-cmd-none");
                }
            }
            case "refresh", "sync" -> {
                manager.refreshKuma();
                messages().send(sender, "maintenance-cmd-refresh");
            }
            case "status", "info" -> maintenanceStatus(sender);
            default -> messages().send(sender, "maintenance-usage");
        }
    }

    private void maintenanceStatus(CommandSender sender) {
        MaintenanceManager manager = plugin.maintenance();
        Window current = manager.current();
        var resolvers = manager.resolvers(current, Instant.now());
        messages().send(sender, "maintenance-status-header");
        String phase = switch (manager.phase()) {
            case NONE -> "maintenance-status-none";
            case PLANNED -> "maintenance-status-planned";
            case UPCOMING -> "maintenance-status-upcoming";
            case ACTIVE -> "maintenance-status-active";
        };
        messages().send(sender, phase, resolvers);
        if (current != null) {
            messages().send(sender, "maintenance-status-source", tag("source", current.source().equals(Window.KUMA)
                    ? "Uptime Kuma #" + current.id() : messages().plain("maintenance-source-manual")));
        }
        KumaClient kuma = manager.kuma();
        String state = switch (kuma.state()) {
            case DISABLED -> "kuma-state-disabled";
            case CONNECTING -> "kuma-state-connecting";
            case CONNECTED -> "kuma-state-connected";
            case LOGIN_FAILED -> "kuma-state-login-failed";
            case OFFLINE -> "kuma-state-offline";
        };
        String problem = kuma.problem();
        messages().send(sender, state,
                tag("count", kuma.lastCount()),
                tag("updated", kuma.lastUpdate() == null ? "-" : Texts.at(plugin, kuma.lastUpdate())),
                tag("reason", problem == null ? "" : problem));
    }

    private static String join(String[] args, int from) {
        return from >= args.length ? "" : String.join(" ", Arrays.copyOfRange(args, from, args.length));
    }

    // ------------------------------------------------------------------ misc

    private void discord(CommandSender sender, String[] args) {
        DiscordWebhook discord = plugin.discord();
        if (discord.enabled()) {
            int[] counts = discord.eventCounts();
            messages().send(sender, "discord-status-active", tag("events", counts[0]), tag("total", counts[1]));
        } else {
            messages().send(sender, "discord-status-inactive", tag("reason", discord.disabledReason()));
        }
        String last = discord.lastResult();
        messages().send(sender, "discord-status-last", tag("result", last == null ? messages().plain("discord-status-never") : last));
        DiscordAnnouncer announce = plugin.discordAnnounce();
        if (announce.enabled()) {
            String tracked = announce.trackedKey();
            messages().send(sender, "discord-announce-status-active", tag("tracked", tracked == null ? "-" : tracked));
        } else {
            messages().send(sender, "discord-announce-status-inactive", tag("reason", announce.disabledReason()));
        }
        if (args.length < 2 || !args[1].equalsIgnoreCase("test")) {
            if (discord.enabled() || announce.enabled()) {
                messages().send(sender, "discord-test-hint");
            }
            return;
        }
        // /mradmin discord test [announce]
        boolean announceTest = args.length > 2 && args[2].equalsIgnoreCase("announce");
        if (announceTest ? !announce.enabled() : !discord.enabled()) {
            return;
        }
        messages().send(sender, "discord-test-sending");
        var test = announceTest ? announce.test(sender) : discord.test(sender);
        test.whenComplete((error, throwable) -> Bukkit.getScheduler().runTask(plugin, () -> {
            String problem = throwable != null ? throwable.getMessage() : error;
            messages().as(sender, () -> {
                if (problem == null) {
                    messages().send(sender, "discord-test-ok");
                } else {
                    messages().send(sender, "discord-test-failed", tag("reason", problem));
                }
                return null;
            });
        }));
    }

    /** /mradmin storage - where the data is kept, and whether a changed setting still waits for a restart. */
    /** /mradmin mail test <address> - sends a test mail right away (off the server thread) and reports the result. */
    private void mailTest(CommandSender sender, String[] args) {
        if (args.length < 3 || !args[1].equalsIgnoreCase("test")) {
            messages().send(sender, "mail-test-usage");
            return;
        }
        var mailer = plugin.web().requests().mailer();
        if (!mailer.enabled()) {
            messages().send(sender, "mail-test-off");
            return;
        }
        String address = args[2];
        messages().send(sender, "mail-test-sending", tag("address", address));
        Thread.ofVirtual().start(() -> {
            String error = null;
            try {
                mailer.sendNow(address, messages().plain("mail-test-subject"), messages().plain("mail-test-body"));
            } catch (Exception e) {
                error = String.valueOf(e.getMessage());
            }
            String result = error;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (result == null) {
                    messages().send(sender, "mail-test-sent");
                } else {
                    messages().send(sender, "mail-test-failed", tag("error", result));
                }
            });
        });
    }

    private void storage(CommandSender sender) {
        var active = plugin.storage();
        messages().send(sender, "storage-status", tag("type", active.type()), tag("target", active.describe()));
        String configured = plugin.settings().storage().type();
        if (!configured.equals(active.type())) {
            messages().send(sender, "storage-pending", tag("type", configured));
        }
    }

    private void version(CommandSender sender) {
        UpdateChecker updates = plugin.updateChecker();
        messages().send(sender, "version",
                tag("version", updates.currentVersion()), tag("mc", updates.minecraftVersion()),
                tag("author", String.join(", ", plugin.getPluginMeta().getAuthors())));
        Runnable links = () -> messages().as(sender, () -> {
            messages().send(sender, "version-links",
                    tag("website", link("Website", updates.websitePage())),
                    tag("modrinth", link("Website", updates.websitePage())),
                    tag("github", link("GitHub", updates.githubPage())));
            return null;
        });
        if (plugin.settings().update().enabled()) {
            updates.checkNow(sender, links);
        } else {
            updates.sendStatus(sender);
            links.run();
        }
    }

    private static Component link(String label, String url) {
        return Component.text(label).color(NamedTextColor.AQUA).decorate(TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.openUrl(url));
    }

    /**
     * /mradmin mute [duration|off]: team notices in the game off (switches without argument, for a time with one);
     * the inbox and push go on.
     */
    private void mute(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages().send(sender, "players-only");
            return;
        }
        var notices = plugin.notices();
        java.util.UUID id = player.getUniqueId();
        String arg = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (arg.equals("off") || arg.equals("aus") || (arg.isEmpty() && notices.muted(id))) {
            notices.mute(id, 0);
            messages().send(player, "notice-unmuted");
            return;
        }
        if (arg.isEmpty()) {
            notices.mute(id, Long.MAX_VALUE);
            messages().send(player, "notice-muted");
            return;
        }
        long millis = at.marcelr.mradmin.util.DurationUtil.parse(arg);
        if (millis <= 0) {
            messages().send(player, "notice-mute-usage");
            return;
        }
        long until = System.currentTimeMillis() + millis;
        notices.mute(id, until);
        messages().send(player, "notice-muted-until", tag("time",
                at.marcelr.mradmin.Texts.at(plugin, java.time.Instant.ofEpochMilli(until))));
    }

    private boolean check(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        messages().send(sender, "no-permission");
        return false;
    }

    // ------------------------------------------------------------------ tab

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            if (sender.hasPermission("mradmin.version")) {
                options.add("version");
            }
            if (sender.hasPermission(at.marcelr.mradmin.Perms.MAP) || sender.hasPermission(at.marcelr.mradmin.Perms.MAP_ADMIN)) {
                options.add("map");
            }
            addIf(sender, PERM_ANNOUNCE, Feature.ANNOUNCE, options, "announce");
            addIf(sender, AdminModeManager.PERM_USE, Feature.ADMIN_MODE, options, "mode");
            addIf(sender, at.marcelr.mradmin.Perms.MAINTENANCE_VIEW, Feature.MAINTENANCE, options, "maintenance");
            addIf(sender, PERM_DISCORD, options, "discord");
            addIf(sender, PERM_RELOAD, options, "reload");
            addIf(sender, at.marcelr.mradmin.Perms.NOTIFY_MUTE, options, "mute");
            addIf(sender, at.marcelr.mradmin.Perms.SERVER_RESTART, options, "restart", "stop", "starter");
            addIf(sender, at.marcelr.mradmin.Perms.BACKUP_VIEW, options, "backup");
            addIf(sender, at.marcelr.mradmin.Perms.EVENTS, options, "events");
            addIf(sender, at.marcelr.mradmin.Perms.LOOTBOX_GIVE, options, "lootbox");
            addIf(sender, at.marcelr.mradmin.Perms.ADMIN_STORAGE, options, "storage");
            addIf(sender, at.marcelr.mradmin.Perms.WEB_MANAGE, options, "mail");
            options.add("help");
            addIf(sender, at.marcelr.mradmin.Perms.PLAYER_VIEW, options, "player");
            addIf(sender, ServerStatusMenu.PERM, Feature.SERVER_STATUS, options, "status");
            addIf(sender, at.marcelr.mradmin.Perms.TICKETS_VIEW, Feature.TICKETS, options, "tickets");
            addIf(sender, AdminModeManager.PERM_TELEPORT, Feature.TELEPORT, options, "tp");
        } else {
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "announce", "ankuendigung", "broadcast", "bc" -> {
                    boolean afterFlags = java.util.stream.IntStream.range(1, args.length - 1)
                            .allMatch(i -> args[i].equalsIgnoreCase("-d") || args[i].equalsIgnoreCase("-q"));
                    if (afterFlags && sender.hasPermission(PERM_ANNOUNCE)) {
                        options.addAll(plugin.announcer().presets());
                        options.addAll(List.of("-d", "-q"));
                    }
                }
                case "mode", "modus", "adminmode" -> {
                    if (args.length == 2) {
                        options.addAll(List.of("on", "off", "list"));
                    } else if (args.length == 3 && sender.hasPermission(PERM_MODE_OTHERS)) {
                        Npcs.online().forEach(p -> options.add(p.getName()));
                    }
                }
                case "maintenance", "wartung", "maint" -> {
                    if (!sender.hasPermission(MaintenanceManager.PERM_MANAGE)) {
                        break;
                    }
                    if (args.length == 2) {
                        options.addAll(List.of("status", "on", "schedule", "extend", "off", "refresh"));
                    } else if (args.length == 3) {
                        switch (args[1].toLowerCase(Locale.ROOT)) {
                            case "on" -> options.addAll(List.of("30m", "1h", "2h"));
                            case "schedule" -> options.addAll(List.of("15m", "30m", "1h"));
                            case "extend" -> options.addAll(List.of("15m", "30m", "1h", "-15m"));
                            default -> {
                            }
                        }
                    } else if (args.length == 4 && args[1].equalsIgnoreCase("schedule")) {
                        options.addAll(List.of("30m", "1h", "2h"));
                    }
                }
                case "player", "spieler", "p", "tp", "teleport" -> {
                    if (args.length == 2) {
                        Npcs.online().forEach(p -> options.add(p.getName()));
                    }
                }
                case "mute", "stumm" -> {
                    if (args.length == 2) {
                        options.addAll(List.of("30m", "1h", "2h", "off"));
                    }
                }
                case "restart", "neustart", "stop", "shutdown", "starter" -> options.addAll(ServerCommand.complete(sender, args));
                case "backup", "backups", "sicherung" -> options.addAll(BackupCommand.complete(plugin, sender, args));
                case "events", "event" -> {
                    if (args.length == 2) {
                        options.addAll(List.of("fixgrass", "give"));
                    } else if (args.length == 3 && args[1].equalsIgnoreCase("give")) {
                        org.bukkit.Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
                    } else if (args.length == 4 && args[1].equalsIgnoreCase("give")) {
                        at.marcelr.mradmin.events.FestiveItems.KINDS.forEach(k -> options.add(k.id()));
                    } else if (args.length == 5 && args[1].equalsIgnoreCase("give")) {
                        options.addAll(List.of("1", "16", "64"));
                    }
                }
                case "lootbox", "lootboxes" -> {
                    if (args.length == 2) {
                        options.add("give");
                    } else if (args.length == 3 && args[1].equalsIgnoreCase("give")) {
                        org.bukkit.Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
                    } else if (args.length == 4 && args[1].equalsIgnoreCase("give")) {
                        plugin.lootboxes().boxes().forEach(b -> options.add(b.id()));
                    } else if (args.length == 5 && args[1].equalsIgnoreCase("give")) {
                        options.addAll(List.of("1", "5", "10"));
                    }
                }
                case "mail" -> {
                    if (args.length == 2) {
                        options.add("test");
                    }
                }
                case "discord" -> {
                    if (args.length == 2) {
                        options.add("test");
                    } else if (args.length == 3 && args[1].equalsIgnoreCase("test")) {
                        options.add("announce");
                    }
                }
                default -> {
                }
            }
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(prefix));
        return options.stream().distinct().toList();
    }

    private static void addIf(CommandSender sender, String permission, List<String> target, String... values) {
        if (sender.hasPermission(permission)) {
            target.addAll(List.of(values));
        }
    }

    private void addIf(CommandSender sender, String permission, Feature feature, List<String> target, String... values) {
        if (plugin.feature(feature)) {
            addIf(sender, permission, target, values);
        }
    }
}
