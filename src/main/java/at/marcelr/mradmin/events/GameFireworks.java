package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.player.Npcs;
import com.destroystokyo.paper.ParticleBuilder;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Fireworks in game on the 31st of December and the 1st of January (events.winter.fireworks): in the overworlds, only
 * at night in Minecraft, fireworks in the sky 40-80 blocks away from the players (about one a second). Made of particles only -
 * seen from far (long-distance particles), but silent (real rockets are only shown within about 64 blocks, while their
 * bang is heard much further), no entities, no damage. Never in worlds of other plugins (e.g. MRpvp's arena world).
 */
public final class GameFireworks implements Listener {

    private static final Color[] COLORS = {Color.RED, Color.YELLOW, Color.LIME, Color.AQUA, Color.FUCHSIA, Color.ORANGE,
            Color.WHITE, Color.fromRGB(0x4da3ff), Color.fromRGB(0xffd23f)};
    /** players within this distance of a burst see it */
    private static final double SEEN_FROM = 192;
    private static final List<Vector> SPHERE = sphere(90);

    private final MRAdmin plugin;
    private BukkitTask task;

    public GameFireworks(MRAdmin plugin) {
        this.plugin = plugin;
    }

    /** Every second: most of the time a firework. */
    public void start() {
        stop();
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 200L, 20L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void tick() {
        var settings = plugin.settings().events();
        LocalDate today = plugin.festiveDate().today();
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
            // about four fireworks every five seconds per world, more with many players
            if (players.isEmpty() || random.nextDouble() >= 0.8) {
                continue;
            }
            int shows = Math.min(3, 1 + players.size() / 8);
            for (int i = 0; i < shows; i++) {
                launch(players.get(random.nextInt(players.size())), random);
            }
        }
    }

    private void launch(Player near, ThreadLocalRandom random) {
        double angle = random.nextDouble(Math.PI * 2);
        double distance = 40 + random.nextDouble(40);
        Location ground = near.getLocation().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
        double top = near.getLocation().getY() + 30 + random.nextDouble(25);
        Color first = COLORS[random.nextInt(COLORS.length)];
        Color second = COLORS[random.nextInt(COLORS.length)];
        double size = 4 + random.nextDouble(4);
        List<Player> viewers = new ArrayList<>();
        for (Player p : near.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(ground) < SEEN_FROM * SEEN_FROM) {
                viewers.add(p);
            }
        }
        new BukkitRunnable() {
            int step;
            final double startY = top - 18;

            @Override
            public void run() {
                if (step < 10) {
                    // the trail rising
                    Location at = ground.clone();
                    at.setY(startY + step * 1.8);
                    new ParticleBuilder(Particle.FIREWORK).location(at).count(2).offset(0.05, 0.2, 0.05).speed(0.01)
                            .force(true).receivers(viewers).spawn();
                } else if (step < 18) {
                    // the burst: a growing ball of coloured dust, sparks flying out at the start
                    Location center = ground.clone();
                    center.setY(top);
                    double radius = size * (step - 9) / 8.0;
                    for (int i = 0; i < SPHERE.size(); i++) {
                        Vector dir = SPHERE.get(i);
                        Location at = center.clone().add(dir.getX() * radius, dir.getY() * radius - (step - 10) * 0.08, dir.getZ() * radius);
                        new ParticleBuilder(Particle.DUST).location(at).count(1).color(i % 3 == 0 ? second : first, 2.2f)
                                .force(true).receivers(viewers).spawn();
                    }
                    if (step == 10) {
                        for (int i = 0; i < SPHERE.size(); i += 2) {
                            Vector dir = SPHERE.get(i);
                            new ParticleBuilder(Particle.FIREWORK).location(center)
                                    .speed(dir.getX() * 0.35, dir.getY() * 0.35, dir.getZ() * 0.35).force(true).receivers(viewers).spawn();
                        }
                    }
                } else {
                    cancel();
                }
                step++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** Evenly spread directions on a sphere (Fibonacci). */
    private static List<Vector> sphere(int n) {
        List<Vector> out = new ArrayList<>(n);
        double golden = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < n; i++) {
            double y = 1 - (i / (double) (n - 1)) * 2;
            double r = Math.sqrt(1 - y * y);
            double theta = golden * i;
            out.add(new Vector(Math.cos(theta) * r, y, Math.sin(theta) * r));
        }
        return List.copyOf(out);
    }
}
