package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.player.Npcs;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Fireworks in game on the 31st of December and the 1st of January (events.winter.fireworks): in the overworlds, only
 * at night in Minecraft, now and then a rocket rises 50-90 blocks away from a player and bursts high up - far enough to
 * be quiet. Never in worlds of other plugins (e.g. MRpvp's arena world). These rockets never hurt anyone.
 */
public final class GameFireworks implements Listener {

    private static final Color[] COLORS = {Color.RED, Color.YELLOW, Color.LIME, Color.AQUA, Color.FUCHSIA, Color.ORANGE,
            Color.WHITE, Color.fromRGB(0x4da3ff)};
    private static final FireworkEffect.Type[] TYPES = {FireworkEffect.Type.BALL_LARGE, FireworkEffect.Type.BALL,
            FireworkEffect.Type.STAR, FireworkEffect.Type.BURST};

    private final MRAdmin plugin;
    private final NamespacedKey key;
    private BukkitTask task;

    public GameFireworks(MRAdmin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "festive-firework");
    }

    /** Every 3 seconds: maybe a rocket. */
    public void start() {
        stop();
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 200L, 60L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void tick() {
        var settings = plugin.settings().events();
        LocalDate today = LocalDate.now(plugin.settings().zone());
        if (!settings.fireworks() || "none".equals(settings.winterMode()) || !WinterCalendar.fireworkTime(today)) {
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (World world : plugin.getServer().getWorlds()) {
            long time = world.getTime();
            if (world.getEnvironment() != World.Environment.NORMAL || time < 13_000 || time > 23_000
                    || plugin.modules().worldOwner(world) != null) {
                continue;
            }
            List<Player> players = new ArrayList<>();
            for (Player p : world.getPlayers()) {
                if (!Npcs.is(p)) {
                    players.add(p);
                }
            }
            // about one rocket every 6 seconds per world, a few more with many players (at most two at once)
            int rockets = players.isEmpty() ? 0 : random.nextDouble() < 0.5 ? Math.min(2, 1 + players.size() / 15) : 0;
            for (int i = 0; i < rockets; i++) {
                launch(players.get(random.nextInt(players.size())), random);
            }
        }
    }

    private void launch(Player near, ThreadLocalRandom random) {
        double angle = random.nextDouble(Math.PI * 2);
        double distance = 50 + random.nextDouble(40);
        Location at = near.getLocation().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
        World world = near.getWorld();
        if (!world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return;
        }
        at.setY(Math.max(world.getHighestBlockYAt(at), near.getLocation().getY()) + 8);
        world.spawn(at, Firework.class, rocket -> {
            FireworkMeta meta = rocket.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder()
                    .with(TYPES[random.nextInt(TYPES.length)])
                    .withColor(COLORS[random.nextInt(COLORS.length)], COLORS[random.nextInt(COLORS.length)])
                    .withFade(COLORS[random.nextInt(COLORS.length)])
                    .flicker(random.nextBoolean())
                    .trail(random.nextBoolean())
                    .build());
            meta.setPower(2 + random.nextInt(2));
            rocket.setFireworkMeta(meta);
            rocket.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            rocket.setPersistent(false);
        });
    }

    /** Our rockets never hurt anyone. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Firework rocket && rocket.getPersistentDataContainer().has(key)) {
            event.setCancelled(true);
        }
    }
}
