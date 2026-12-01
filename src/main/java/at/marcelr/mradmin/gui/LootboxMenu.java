package at.marcelr.mradmin.gui;

import at.marcelr.mradmin.MRAdmin;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The opening of a loot box: the items of the pool roll through the middle row, slow down and stop on the prize
 * (with several prizes they are shown side by side at the end). The prizes are handed out when it stops - or at once
 * when the menu is closed early or the player leaves, so nothing gets lost.
 */
public final class LootboxMenu extends Menu {

    /** ticks between two steps, from fast to slow (about three seconds in all) */
    private static final int[] STEPS = {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2, 3, 3, 3, 4, 4, 5, 6, 8};

    private final List<ItemStack> strip = new ArrayList<>();
    private final List<ItemStack> prizes;
    private int position;
    private int step;
    private int wait;
    private boolean done;
    private BukkitTask task;
    private final Runnable deliver;
    private boolean delivered;

    public LootboxMenu(MRAdmin plugin, Player viewer, Component title, List<ItemStack> pool, List<ItemStack> prizes, Runnable deliver) {
        super(plugin, viewer, 3, title);
        this.prizes = List.copyOf(prizes);
        this.deliver = deliver;
        // a strip of random pool items; the first prize sits where the middle slot ends up after the last step
        int length = STEPS.length + 9;
        for (int i = 0; i < length; i++) {
            strip.add(pool.get(ThreadLocalRandom.current().nextInt(pool.size())).clone());
        }
        strip.set(STEPS.length + 4, prizes.getFirst().clone());
    }

    @Override
    protected void draw() {
        for (int slot = 0; slot < 27; slot++) {
            if (slot < 9 || slot >= 18) {
                set(slot, Items.filler(done ? Material.LIME_STAINED_GLASS_PANE : Material.BLACK_STAINED_GLASS_PANE));
            }
        }
        set(4, Items.filler(Material.YELLOW_STAINED_GLASS_PANE));
        set(22, Items.filler(Material.YELLOW_STAINED_GLASS_PANE));
        if (done && prizes.size() > 1) {
            // all prizes, centred in the middle row
            int start = 9 + (9 - Math.min(9, prizes.size())) / 2;
            for (int i = 0; i < Math.min(9, prizes.size()); i++) {
                set(start + i, prizes.get(i));
            }
            return;
        }
        for (int i = 0; i < 9; i++) {
            set(9 + i, strip.get(position + i));
        }
    }

    /** Opens the menu and starts rolling. */
    public void start() {
        open();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 2L, 1L);
    }

    /** Hands out the prizes (once) and stops rolling. */
    public void finish() {
        if (task != null) {
            task.cancel();
        }
        if (!delivered) {
            delivered = true;
            deliver.run();
        }
    }

    private void tick() {
        if (viewer.getOpenInventory().getTopInventory().getHolder() != this) {
            finish();
            return;
        }
        if (wait-- > 0) {
            return;
        }
        if (step >= STEPS.length) {
            done = true;
            render();
            viewer.playSound(viewer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
            finish();
            return;
        }
        position++;
        wait = STEPS[step++] - 1;
        render();
        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.0f + step / 40f);
    }
}
