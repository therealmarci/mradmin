package at.marcelr.mradmin.command;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Messages;
import at.marcelr.mradmin.Perms;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * /lootbox - gives a player new boxes for the loot boxes they lost (a dropped box fell into the void or was removed);
 * the old serial numbers stop working. Permission mradmin.lootbox.open.
 */
public final class LootboxCommand implements TabExecutor {

    private final MRAdmin plugin;

    public LootboxCommand(MRAdmin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "players-only");
            return true;
        }
        if (!player.hasPermission(Perms.LOOTBOX_OPEN)) {
            plugin.messages().send(player, "no-permission");
            return true;
        }
        int replaced = plugin.lootboxes().replaceLost(player);
        int left = plugin.lootboxes().lostCount(player.getUniqueId());
        if (replaced < 0) {
            plugin.messages().send(player, "lootbox-replace-full");
        } else if (replaced == 0) {
            plugin.messages().send(player, "lootbox-replace-none");
        } else {
            plugin.messages().send(player, left > 0 ? "lootbox-replaced-more" : "lootbox-replaced",
                    Messages.tag("n", replaced), Messages.tag("left", left));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
