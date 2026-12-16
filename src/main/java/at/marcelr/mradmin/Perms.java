package at.marcelr.mradmin;

/**
 * Every permission of MRadmin in one place. One permission per function, valid in game and in the web interface
 * alike - whoever may only read tickets in game may only read them in the web. The plugin.yml bundles them
 * (mradmin.support, mradmin.staff, mradmin.admin).
 */
public final class Perms {

    // dashboard and server
    public static final String DASHBOARD = "mradmin.dashboard";
    public static final String STATUS = "mradmin.status";
    public static final String STATUS_HEALTH = "mradmin.status.health";

    // tickets
    public static final String TICKETS_CREATE = "mradmin.tickets.create";
    public static final String TICKETS_NOTIFY = "mradmin.tickets.notify";
    /** /mradmin mute - team notices in the game off for a while. */
    public static final String NOTIFY_MUTE = "mradmin.notify.mute";
    public static final String TICKETS_VIEW = "mradmin.tickets.view";
    public static final String TICKETS_REPLY = "mradmin.tickets.reply";
    public static final String TICKETS_CLAIM = "mradmin.tickets.claim";
    public static final String TICKETS_CLOSE = "mradmin.tickets.close";
    public static final String TICKETS_REOPEN = "mradmin.tickets.reopen";
    /** Forward a ticket to MRtechnology (prefilled GitHub issue) and link the issue. */
    public static final String TICKETS_FORWARD = "mradmin.tickets.forward";
    /** Move a ticket to another category. */
    public static final String TICKETS_CATEGORY = "mradmin.tickets.category";
    /** See the log snapshot saved with a ticket (server log, events, performance, surroundings). */
    public static final String TICKETS_LOG = "mradmin.tickets.log";
    public static final String TICKETS_TELEPORT = "mradmin.tickets.teleport";

    // maintenance
    public static final String MAINTENANCE_VIEW = "mradmin.maintenance.view";
    public static final String MAINTENANCE_MANAGE = "mradmin.maintenance.manage";
    public static final String MAINTENANCE_BYPASS = "mradmin.maintenance.bypass";
    public static final String MAINTENANCE_NOTIFY = "mradmin.maintenance.notify";

    // announcements, admin mode, staff chat
    public static final String ANNOUNCE = "mradmin.announce";
    public static final String ANNOUNCE_TEMPLATES = "mradmin.announce.templates";
    public static final String NEWS = "mradmin.news";
    public static final String MODE = "mradmin.mode";
    public static final String MODE_OTHERS = "mradmin.mode.others";
    public static final String STAFFCHAT = "mradmin.staffchat";

    // players
    public static final String PLAYER_VIEW = "mradmin.player.view";
    public static final String PLAYER_TELEPORT = "mradmin.player.teleport";
    public static final String PLAYER_SUMMON = "mradmin.player.summon";
    public static final String PLAYER_INVENTORY = "mradmin.player.inventory";
    public static final String PLAYER_FREEZE = "mradmin.player.freeze";
    public static final String PLAYER_KICK = "mradmin.player.kick";

    // web interface
    public static final String WEB = "mradmin.web";
    /** /web: the player's own page in the web interface (player area). */
    public static final String WEB_SELF = "mradmin.web.self";
    public static final String DECK = "mradmin.deck";
    public static final String DECK_TEAM = "mradmin.deck.team";
    public static final String WEB_AUDIT = "mradmin.web.audit";
    public static final String WEB_CONSOLE_VIEW = "mradmin.web.console.view";
    public static final String WEB_CONSOLE_EXECUTE = "mradmin.web.console.execute";
    public static final String WEB_MANAGE = "mradmin.web.manage";

    // administration
    public static final String ADMIN_RELOAD = "mradmin.admin.reload";
    public static final String ADMIN_STORAGE = "mradmin.admin.storage";
    public static final String ADMIN_DISCORD = "mradmin.admin.discord";
    public static final String ADMIN_UPDATE = "mradmin.admin.update";

    // versions and restart (web interface)
    public static final String VERSIONS_VIEW = "mradmin.versions.view";
    public static final String VERSIONS_INSTALL = "mradmin.versions.install";
    public static final String SERVER_RESTART = "mradmin.server.restart";
    public static final String SERVER_SETUP = "mradmin.server.setup";
    /** Upgrade to the next Minecraft version and back (copy of the server folder). */
    public static final String SERVER_UPGRADE = "mradmin.server.upgrade";

    // backups
    public static final String BACKUP_VIEW = "mradmin.backup.view";
    public static final String BACKUP_RUN = "mradmin.backup.run";
    public static final String BACKUP_MANAGE = "mradmin.backup.manage";
    public static final String BACKUP_DOWNLOAD = "mradmin.backup.download";
    public static final String BACKUP_RESTORE = "mradmin.backup.restore";

    // web map (squaremap)
    public static final String MAP = "mradmin.map";
    public static final String MAP_ADMIN = "mradmin.map.admin";
    public static final String CONFIG = "mradmin.config";
    /** Look of the web interface: name, logo, colour, footer (Server -> Appearance). */
    public static final String APPEARANCE = "mradmin.appearance";
    /** Festive events: winter look, Advent calendar, greeting, snow and fireworks in game (Content -> Festive events). */
    public static final String EVENTS = "mradmin.events";
    /** Open the Advent calendar in game and collect its items (/adventkalender). */
    public static final String ADVENT = "mradmin.advent";
    /** Give the Christmas items to players (/mradmin events give). */
    public static final String EVENTS_GIVE = "mradmin.events.give";
    /** Loot boxes: edit the three boxes and see the evaluation (Content -> Loot boxes). */
    public static final String LOOTBOX = "mradmin.lootbox";
    /** Give loot boxes to players (/mradmin lootbox give). */
    public static final String LOOTBOX_GIVE = "mradmin.lootbox.give";
    /** Open loot boxes (right click). */
    public static final String LOOTBOX_OPEN = "mradmin.lootbox.open";
    /** Accept or reject whitelist applications (their tickets). */
    public static final String APPLICATIONS = "mradmin.applications";

    private Perms() {
    }
}
