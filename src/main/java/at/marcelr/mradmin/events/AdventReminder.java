package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Messages;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.player.Npcs;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.time.LocalDate;
import java.util.Set;

/**
 * Reminds players of doors of the Advent calendar they have not collected yet (doors with items, from their day on):
 * on every join (a moment after the greeting; not when coming back from the waiting room after a restart) and at midnight, when the next door opens, to everyone online.
 * Only while the calendar runs and for players who may open it. Main thread only.
 */
public final class AdventReminder implements Listener {

    private final MRAdmin plugin;
    private LocalDate day;

    public AdventReminder(MRAdmin plugin) {
        this.plugin = plugin;
    }

    /** Checks every minute whether a new day began (server time zone, or the test date). */
    public void start() {
        day = plugin.festiveDate().today();
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            LocalDate today = plugin.festiveDate().today();
            if (!today.equals(day)) {
                day = today;
                Bukkit.getOnlinePlayers().forEach(this::remind);
            }
        }, 20L * 60, 20L * 60);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // back from the waiting room after a restart is no new arrival
        if (plugin.waitingRoom().quiet(player.getUniqueId())) {
            return;
        }
        // after the greeting (2 s), so both lines stay readable
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                remind(player);
            }
        }, 100L);
    }

    /** How many doors with items the player could collect now. */
    public int waiting(Player player) {
        LocalDate today = plugin.festiveDate().today();
        var advent = plugin.advent();
        if (!advent.open(today)) {
            return 0;
        }
        Set<Integer> taken = advent.claimed(player.getUniqueId(), today);
        int n = 0;
        for (int door = 1; door <= WinterCalendar.openDoors(today); door++) {
            if (!taken.contains(door) && !advent.door(door).items().isEmpty()) {
                n++;
            }
        }
        return n;
    }

    private void remind(Player player) {
        if (Npcs.is(player) || !player.hasPermission(Perms.ADVENT)) {
            return;
        }
        int n = waiting(player);
        if (n > 0) {
            plugin.messages().send(player, n == 1 ? "advent-reminder-one" : "advent-reminder", Messages.tag("n", n));
        }
    }
}
