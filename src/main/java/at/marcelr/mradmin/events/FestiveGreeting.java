package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Messages;
import at.marcelr.mradmin.player.Npcs;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Greets a player in the chat when they join on a special day of the Christmas time (Sundays of Advent, 24th-27th
 * December, New Year's Eve, New Year), with a small boss bar for about half a minute - only for them and once a day (kept in the storage "festive-greeted", so a
 * restart on the same day does not greet again). Needs events.winter.mode not "none" and events.winter.greeting.
 */
public final class FestiveGreeting implements Listener {

    private static final String STORE = "festive-greeted";

    private final MRAdmin plugin;
    private LocalDate day;
    private final Set<UUID> greeted = new HashSet<>();

    public FestiveGreeting(MRAdmin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        var settings = plugin.settings().events();
        LocalDate today = plugin.festiveDate().today();
        String kind = WinterCalendar.greeting(today);
        if (kind == null || !settings.greeting() || "none".equals(settings.winterMode()) || Npcs.is(player)) {
            return;
        }
        load(today);
        if (!greeted.add(player.getUniqueId())) {
            return;
        }
        save();
        // a moment later, so it is not lost among the other join lines
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            var messages = plugin.messages();
            int n = WinterCalendar.adventSunday(today);
            long days = WinterCalendar.daysToEve(today);
            var tags = new net.kyori.adventure.text.minimessage.tag.resolver.TagResolver[]{
                    Messages.tag("player", player.getName()),
                    Messages.tag("n", n),
                    Messages.tag("nth", messages.as(player, () -> messages.get("event-ordinal-" + Math.max(1, Math.min(4, n))))),
                    Messages.tag("days", days),
                    Messages.tag("year", today.getYear() + (today.getMonthValue() == 12 ? 1 : 0))};
            messages.send(player, "event-greet-" + kind, tags);
            showBar(player, kind, messages.as(player, () -> messages.get("event-bar-" + kind, tags)));
        }, 40L);
    }

    /** The boss bar of the day: shows for about 30 seconds, running down until it is gone. */
    private void showBar(Player player, String kind, Component text) {
        BossBar.Color color = switch (kind) {
            case "christmas" -> BossBar.Color.RED;
            case "advent" -> BossBar.Color.YELLOW;
            default -> BossBar.Color.PURPLE;
        };
        BossBar bar = BossBar.bossBar(text, 1f, color, BossBar.Overlay.PROGRESS);
        player.showBossBar(bar);
        final int steps = 30;
        new org.bukkit.scheduler.BukkitRunnable() {
            int left = steps;

            @Override
            public void run() {
                left--;
                if (left <= 0 || !player.isOnline()) {
                    player.hideBossBar(bar);
                    cancel();
                    return;
                }
                bar.progress(left / (float) steps);
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    /** The players greeted today (a new day starts empty). */
    private void load(LocalDate today) {
        if (today.equals(day)) {
            return;
        }
        day = today;
        greeted.clear();
        try {
            String text = plugin.storage().loadState(STORE);
            if (text != null && !text.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(text);
                if (today.toString().equals(y.getString("day"))) {
                    for (String id : y.getStringList("players")) {
                        greeted.add(UUID.fromString(id));
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().fine("Could not read " + STORE + ": " + e.getMessage());
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("day", day.toString());
        List<String> ids = greeted.stream().map(UUID::toString).toList();
        y.set("players", ids);
        plugin.storage().saveState(STORE, y.saveToString());
    }
}
