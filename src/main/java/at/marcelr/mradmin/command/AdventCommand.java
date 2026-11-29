package at.marcelr.mradmin.command;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.gui.AdventMenu;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.time.LocalDate;
import java.util.List;

/** /adventkalender - opens the Advent calendar (collect the items of the doors). Permission mradmin.advent. */
public final class AdventCommand implements TabExecutor {

    private final MRAdmin plugin;

    public AdventCommand(MRAdmin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "players-only");
            return true;
        }
        if (!player.hasPermission(Perms.ADVENT)) {
            plugin.messages().send(player, "no-permission");
            return true;
        }
        if (!plugin.advent().open(LocalDate.now(plugin.settings().zone()))) {
            plugin.messages().send(player, "advent-closed");
            return true;
        }
        new AdventMenu(plugin, player).open();
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
