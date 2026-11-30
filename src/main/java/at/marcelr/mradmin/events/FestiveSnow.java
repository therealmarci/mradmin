package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameRules;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Real snow in the overworld from the 23rd of December to the 2nd of January (events.winter.snow).
 * <ul>
 * <li><b>On and off with a restart:</b> Minecraft only lets it snow where the biome is cold - on the server and in the
 * players' games. MRadmin writes a data pack "mradmin-winter" into the main world (all warm overworld biomes cold, with
 * precipitation, without the freezing of the world generation) when the snow time has begun, and removes it after;
 * data packs are only read when the server starts, so it works from the next restart on.</li>
 * <li><b>While it is active:</b> every chunk gets its layer of snow right away the first time it loads (a few chunks
 * per tick, each chunk once per event - removed snow does not come back), so nobody waits for snowfall. Snowfall in
 * phases, so building stays possible (MRadmin runs the weather itself: events.winter.snowing-minutes of snow, then
 * clear-minutes without, no thunder), at most one layer, water never freezes where it would not freeze without the
 * event. The snow on the ground stays.</li>
 * <li><b>Only event snow is ever removed:</b> every layer that forms where the original biome is too warm for snow is
 * written down (per world in plugins/MRadmin/festive-snow/). Only these positions are cleared - in areas kept free
 * (e.g. chunk loaders, {@link #free}) right away, everywhere after the event when the chunks load. A layer a player
 * places on such a position is taken off the list.</li>
 * </ul>
 * Main thread only.
 */
public final class FestiveSnow implements Listener {

    public static final String PACK = "mradmin-winter";
    private static final String STATE = "festive-snow";
    private static final double SNOW_BELOW = 0.15;
    /** chunks that get their snow per tick */
    private static final int LAY_PER_TICK = 4;

    private final MRAdmin plugin;
    private final File folder;
    /** original temperature of the overworld biomes (from the server's own data) */
    private final Map<String, Double> temperatures = new HashMap<>();
    /** world -> chunk key -> packed block positions of event snow */
    private final Map<UUID, Map<Long, Set<Integer>>> snow = new HashMap<>();
    /** world -> chunks that already got their snow in this event */
    private final Map<UUID, Set<Long>> covered = new HashMap<>();
    /** chunks waiting for their snow */
    private final java.util.ArrayDeque<Pending> queue = new java.util.ArrayDeque<>();
    private final Set<Pending> queued = new HashSet<>();
    private BukkitTask layer;
    /** module:area -> area kept free */
    private final Map<String, Area> free = new LinkedHashMap<>();
    private boolean active;
    /** until this day every chunk that loads gets snowy-looking grass without snow repaired (null = not) */
    private LocalDate repairUntil;
    private boolean dirty;
    private BukkitTask saver;
    private BukkitTask weather;
    /** whether it is snowing in the current phase, and when the phase ends */
    private boolean snowing;
    private long phaseEnd;

    private record Pending(UUID world, int x, int z) {
    }

    /** An area kept free of event snow (chunk coordinates, inclusive). */
    public record Area(UUID world, int minX, int minZ, int maxX, int maxZ) {
        boolean contains(UUID w, int cx, int cz) {
            return world.equals(w) && cx >= minX && cx <= maxX && cz >= minZ && cz <= maxZ;
        }
    }

    public FestiveSnow(MRAdmin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "festive-snow");
    }

    /** Whether the snow falls right now (the data pack of MRadmin is loaded). */
    public boolean active() {
        return active;
    }

    // ------------------------------------------------------------------ start and stop

    /** After the worlds are loaded: read what we know, switch the weather, prepare the data pack for the next start. */
    public void start() {
        readTemperatures();
        load();
        var pack = Bukkit.getDatapackManager().getPack("file/" + PACK);
        active = pack != null && pack.isEnabled();
        YamlConfiguration state = state();
        if (active) {
            for (World world : overworlds()) {
                if (!state.contains("weather." + world.getUID())) {
                    Boolean advance = world.getGameRuleValue(GameRules.ADVANCE_WEATHER);
                    Integer height = world.getGameRuleValue(GameRules.MAX_SNOW_ACCUMULATION_HEIGHT);
                    state.set("weather." + world.getUID() + ".advance", advance == null || advance);
                    state.set("weather." + world.getUID() + ".height", height == null ? 1 : height);
                }
                world.setGameRule(GameRules.ADVANCE_WEATHER, false);
                world.setGameRule(GameRules.MAX_SNOW_ACCUMULATION_HEIGHT, 1);
            }
            saveState(state);
            phase(true);
            weather = Bukkit.getScheduler().runTaskTimer(plugin, this::weatherTick, 200L, 200L);
            for (World world : overworlds()) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    queue(chunk);
                }
            }
            layer = Bukkit.getScheduler().runTaskTimer(plugin, this::layTick, 1L, 1L);
            plugin.getLogger().info("Festive snow is falling (data pack " + PACK + " loaded).");
        } else if (state.isConfigurationSection("weather")) {
            // the event is over: the weather goes back to how it was
            for (World world : overworlds()) {
                String base = "weather." + world.getUID();
                if (state.contains(base)) {
                    world.setGameRule(GameRules.ADVANCE_WEATHER, state.getBoolean(base + ".advance", true));
                    world.setGameRule(GameRules.MAX_SNOW_ACCUMULATION_HEIGHT, state.getInt(base + ".height", 1));
                    world.setStorm(false);
                }
            }
            state.set("weather", null);
            // grey grass left from an older MRadmin is repaired when the chunks load
            repairUntil = plugin.festiveDate().today().plusDays(40);
            state.set("repair-grass-until", repairUntil.toString());
            saveState(state);
            plugin.getLogger().info("Festive snow is over - the weather is back to normal, the event snow is removed bit by bit.");
        }
        if (!active) {
            // the event is over: the snow it left goes when the chunks load
            for (World world : Bukkit.getWorlds()) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    clear(world, chunk.getX(), chunk.getZ());
                }
            }
            if (!free.isEmpty()) {
                free.clear();
                dirty = true;
            }
            if (!covered.isEmpty()) {
                covered.clear();
                dirty = true;
            }
        }
        preparePack();
        saver = Bukkit.getScheduler().runTaskTimer(plugin, this::save, 6000L, 6000L);
    }

    /** While shutting down: save, and set up or take away the data pack for the next start. */
    public void stop() {
        if (saver != null) {
            saver.cancel();
        }
        if (weather != null) {
            weather.cancel();
        }
        if (layer != null) {
            layer.cancel();
        }
        save();
        preparePack();
    }

    // ------------------------------------------------------------------ snowfall in phases

    /** Starts a phase with or without snowfall. */
    private void phase(boolean snow) {
        var e = plugin.settings().events();
        if (e.clearMinutes() <= 0) {
            snow = true;
        }
        int minutes = snow ? e.snowingMinutes() : e.clearMinutes();
        snowing = snow;
        phaseEnd = System.currentTimeMillis() + minutes * 60_000L;
        for (World world : overworlds()) {
            world.setThundering(false);
            world.setStorm(snow);
            world.setWeatherDuration(Integer.MAX_VALUE / 2);
        }
    }

    private void weatherTick() {
        if (plugin.settings().events().clearMinutes() <= 0) {
            if (!snowing) {
                phase(true);
            }
            return;
        }
        if (System.currentTimeMillis() >= phaseEnd) {
            phase(!snowing);
        }
    }

    /** Whether it is snowing right now (false between the phases). */
    public boolean snowing() {
        return active && snowing;
    }

    private boolean wanted() {
        var e = plugin.settings().events();
        return e.snow() && !"none".equals(e.winterMode()) && WinterCalendar.snowTime(plugin.festiveDate().today());
    }

    // ------------------------------------------------------------------ the data pack

    private File packFolder() {
        World main = Bukkit.getWorlds().getFirst();
        return new File(new File(Bukkit.getWorldContainer(), main.getName()), "datapacks/" + PACK);
    }

    /** Writes the data pack if the snow time has begun, deletes it if not (both take effect with the next start). */
    private void preparePack() {
        File pack = packFolder();
        try {
            if (wanted()) {
                if (!pack.isDirectory()) {
                    writePack(pack);
                    plugin.getLogger().info("Festive snow: data pack " + PACK + " written - it snows from the next restart on.");
                }
            } else if (pack.exists()) {
                deleteTree(pack.toPath());
                plugin.getLogger().info("Festive snow: data pack " + PACK + " removed - the snow ends with the next restart.");
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Festive snow: could not change the data pack " + pack + ": " + e.getMessage());
        }
    }

    private void writePack(File pack) throws IOException {
        JsonObject version = JsonParser.parseString(resource("version.json")).getAsJsonObject();
        int format = version.getAsJsonObject("pack_version").get("data_major").getAsInt();
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        File tmp = new File(pack.getParentFile(), PACK + ".tmp");
        deleteTree(tmp.toPath());
        File biomes = new File(tmp, "data/minecraft/worldgen/biome");
        Files.createDirectories(biomes.toPath());
        JsonObject meta = new JsonObject();
        JsonObject p = new JsonObject();
        p.addProperty("description", "MRadmin: festive snow in every overworld biome (removed again after the 2nd of January)");
        p.addProperty("min_format", format);
        p.addProperty("max_format", format);
        meta.add("pack", p);
        Files.writeString(new File(tmp, "pack.mcmeta").toPath(), gson.toJson(meta), StandardCharsets.UTF_8);
        int written = 0;
        for (String key : overworldBiomes()) {
            String name = key.substring(key.indexOf(':') + 1);
            JsonObject biome = JsonParser.parseString(resource("data/minecraft/worldgen/biome/" + name + ".json")).getAsJsonObject();
            if (biome.get("temperature").getAsDouble() < SNOW_BELOW) {
                continue;
            }
            biome.addProperty("temperature", 0.0);
            biome.addProperty("has_precipitation", true);
            // the world generation must not freeze water or put snow into new chunks - only the weather snows
            if (biome.has("features") && biome.get("features").isJsonArray()) {
                for (JsonElement step : biome.getAsJsonArray("features")) {
                    if (step.isJsonArray()) {
                        Iterator<JsonElement> it = step.getAsJsonArray().iterator();
                        while (it.hasNext()) {
                            if ("minecraft:freeze_top_layer".equals(it.next().getAsString())) {
                                it.remove();
                            }
                        }
                    }
                }
            }
            Files.writeString(new File(biomes, name + ".json").toPath(), gson.toJson(biome), StandardCharsets.UTF_8);
            written++;
        }
        Files.move(tmp.toPath(), pack.toPath(), StandardCopyOption.ATOMIC_MOVE);
        plugin.getLogger().fine("Festive snow: " + written + " biomes made cold.");
    }

    /** The overworld biomes of the server's own data (tag minecraft:is_overworld). */
    private Set<String> overworldBiomes() throws IOException {
        Set<String> out = new HashSet<>();
        JsonArray values = JsonParser.parseString(resource("data/minecraft/tags/worldgen/biome/is_overworld.json"))
                .getAsJsonObject().getAsJsonArray("values");
        for (JsonElement v : values) {
            String key = v.getAsString();
            if (key.startsWith("minecraft:")) {
                out.add(key);
            }
        }
        return out;
    }

    private static String resource(String path) throws IOException {
        try (InputStream in = Bukkit.getServer().getClass().getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("not in the server: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void readTemperatures() {
        try {
            for (String key : overworldBiomes()) {
                String name = key.substring(key.indexOf(':') + 1);
                JsonObject biome = JsonParser.parseString(resource("data/minecraft/worldgen/biome/" + name + ".json")).getAsJsonObject();
                temperatures.put(key, biome.get("temperature").getAsDouble());
            }
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("Festive snow: could not read the biomes of the server: " + e.getMessage());
        }
    }

    private static void deleteTree(java.nio.file.Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<java.nio.file.Path> walk = Files.walk(path)) {
            for (java.nio.file.Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    // ------------------------------------------------------------------ while it snows

    /** Whether vanilla Minecraft would let it snow here (snowy biomes, high mountains) - then it is not event snow. */
    private boolean naturallyCold(Block block) {
        NamespacedKey biome = block.getWorld().getBiome(block.getX(), block.getY(), block.getZ()).getKey();
        Double t = temperatures.get(biome.toString());
        if (t == null) {
            return true; // unknown (e.g. from another data pack): never touch it
        }
        double adjusted = block.getY() > 80 ? t - (block.getY() - 80) * 0.05 / 40 : t;
        return adjusted < SNOW_BELOW;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        if (!active || event instanceof EntityBlockFormEvent) {
            return; // snow golems and frost walker stay as they are
        }
        Block block = event.getBlock();
        Material type = event.getNewState().getType();
        if (type != Material.ICE && type != Material.SNOW) {
            return;
        }
        if (naturallyCold(block) || !overworld(block.getWorld())) {
            return;
        }
        if (type == Material.ICE) {
            event.setCancelled(true); // water does not freeze because of the event
            return;
        }
        if (inFreeArea(block)) {
            event.setCancelled(true);
            return;
        }
        add(block);
    }

    /** A player places snow on a position of event snow: from now on it is theirs. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        remove(event.getBlockPlaced());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunk(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        UUID world = chunk.getWorld().getUID();
        if (!active || inFreeArea(world, chunk.getX(), chunk.getZ())) {
            clear(chunk.getWorld(), chunk.getX(), chunk.getZ());
        } else {
            queue(chunk);
        }
        if (!active && repairUntil != null && !event.isNewChunk() && overworld(chunk.getWorld())
                && !plugin.festiveDate().today().isAfter(repairUntil)) {
            repairChunk(chunk);
        }
    }

    // ------------------------------------------------------------------ snow at once

    /** A chunk of an overworld that has not got its snow in this event waits for it. */
    private void queue(Chunk chunk) {
        World world = chunk.getWorld();
        if (!overworld(world)) {
            return;
        }
        Set<Long> done = covered.get(world.getUID());
        if (done != null && done.contains(chunkKey(chunk.getX(), chunk.getZ()))) {
            return;
        }
        Pending p = new Pending(world.getUID(), chunk.getX(), chunk.getZ());
        if (queued.add(p)) {
            queue.add(p);
        }
    }

    private void layTick() {
        for (int i = 0; i < LAY_PER_TICK && !queue.isEmpty(); i++) {
            Pending p = queue.poll();
            queued.remove(p);
            World world = Bukkit.getWorld(p.world());
            // an unloaded chunk waits for its next load
            if (world != null && world.isChunkLoaded(p.x(), p.z()) && !inFreeArea(p.world(), p.x(), p.z())) {
                lay(world, p.x(), p.z());
            }
        }
    }

    /**
     * Puts one layer of snow on every open spot of a chunk where vanilla would not have snow (the spots the snowfall
     * of the event would cover) and writes them down as event snow. @return layers put down
     */
    private int lay(World world, int cx, int cz) {
        if (!covered.computeIfAbsent(world.getUID(), k -> new HashSet<>()).add(chunkKey(cx, cz))) {
            return 0;
        }
        dirty = true;
        org.bukkit.block.data.BlockData snowLayer = Material.SNOW.createBlockData();
        int bx = cx << 4;
        int bz = cz << 4;
        int laid = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                Block top = world.getHighestBlockAt(bx + x, bz + z, org.bukkit.HeightMap.MOTION_BLOCKING);
                Block spot = top.getRelative(org.bukkit.block.BlockFace.UP);
                if (spot.getY() >= world.getMaxHeight() || !spot.getType().isAir() || spot.getLightFromBlocks() >= 10
                        || naturallyCold(spot) || !snowLayer.isSupported(spot)) {
                    continue;
                }
                spot.setBlockData(snowLayer, false);
                add(spot);
                laid++;
                // without physics grass, mycelium and podzol below would not get their snowy look
                if (top.getBlockData() instanceof org.bukkit.block.data.Snowable snowable && !snowable.isSnowy()) {
                    snowable.setSnowy(true);
                    top.setBlockData(snowable, false);
                }
            }
        }
        return laid;
    }

    /** How many chunks still wait for their snow (for /mradmin events). */
    public int waiting() {
        return queue.size();
    }

    // ------------------------------------------------------------------ areas kept free

    /** Keeps an area free (removes its event snow) or lets it snow there again. @return layers removed */
    public int free(String key, World world, int minX, int minZ, int maxX, int maxZ, boolean on) {
        if (!on) {
            if (free.remove(key) != null) {
                dirty = true;
            }
            return 0;
        }
        Area area = new Area(world.getUID(), Math.min(minX, maxX), Math.min(minZ, maxZ), Math.max(minX, maxX), Math.max(minZ, maxZ));
        free.put(key, area);
        dirty = true;
        int removed = 0;
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (world.isChunkLoaded(x, z)) {
                    removed += clear(world, x, z);
                }
            }
        }
        return removed;
    }

    public boolean isFree(String key) {
        return free.containsKey(key);
    }

    private boolean inFreeArea(Block block) {
        return inFreeArea(block.getWorld().getUID(), block.getX() >> 4, block.getZ() >> 4);
    }

    private boolean inFreeArea(UUID world, int cx, int cz) {
        for (Area a : free.values()) {
            if (a.contains(world, cx, cz)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ the list of event snow

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    private static int pack(Block b) {
        return (b.getX() & 15) | (b.getZ() & 15) << 4 | (b.getY() + 2048) << 8;
    }

    private void add(Block block) {
        snow.computeIfAbsent(block.getWorld().getUID(), k -> new HashMap<>())
                .computeIfAbsent(chunkKey(block.getX() >> 4, block.getZ() >> 4), k -> new HashSet<>()).add(pack(block));
        dirty = true;
    }

    private void remove(Block block) {
        Map<Long, Set<Integer>> chunks = snow.get(block.getWorld().getUID());
        Set<Integer> list = chunks == null ? null : chunks.get(chunkKey(block.getX() >> 4, block.getZ() >> 4));
        if (list != null && list.remove(pack(block))) {
            dirty = true;
        }
    }

    /** Removes the event snow of one loaded chunk (only layers that are still there). @return layers removed */
    private int clear(World world, int cx, int cz) {
        Map<Long, Set<Integer>> chunks = snow.get(world.getUID());
        Set<Integer> list = chunks == null ? null : chunks.remove(chunkKey(cx, cz));
        if (list == null) {
            return 0;
        }
        dirty = true;
        int removed = 0;
        for (int packed : list) {
            Block b = world.getBlockAt((cx << 4) | (packed & 15), (packed >>> 8) - 2048, (cz << 4) | ((packed >> 4) & 15));
            if (b.getType() == Material.SNOW) {
                b.setType(Material.AIR, false);
                // without physics the block below (grass, mycelium, podzol) would keep its snowy look
                unsnow(b.getRelative(org.bukkit.block.BlockFace.DOWN));
                removed++;
            }
        }
        return removed;
    }

    /** A block that shows snow on top (grass, mycelium, podzol) without snow above gets its normal look back. */
    private static boolean unsnow(Block block) {
        if (block.getBlockData() instanceof org.bukkit.block.data.Snowable snowable && snowable.isSnowy()) {
            Material above = block.getRelative(org.bukkit.block.BlockFace.UP).getType();
            if (above != Material.SNOW && above != Material.SNOW_BLOCK && above != Material.POWDER_SNOW) {
                snowable.setSnowy(false);
                block.setBlockData(snowable, false);
                return true;
            }
        }
        return false;
    }

    /**
     * Repairs grass, mycelium and podzol that still look snowy although no snow lies on them (left from removing the
     * event snow before this was fixed) - in all loaded chunks of the overworlds. @return blocks repaired
     */
    public int repairGrass() {
        repairFor(40);
        int repaired = 0;
        for (World world : overworlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                repaired += repairChunk(chunk);
            }
        }
        return repaired;
    }

    /** One chunk: surface blocks that look snowy without snow on them get their normal look back. */
    private int repairChunk(Chunk chunk) {
        World world = chunk.getWorld();
        int bx = chunk.getX() << 4;
        int bz = chunk.getZ() << 4;
        int repaired = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                Block top = world.getHighestBlockAt(bx + x, bz + z);
                if (unsnow(top) || unsnow(top.getRelative(org.bukkit.block.BlockFace.DOWN))) {
                    repaired++;
                }
            }
        }
        return repaired;
    }

    /** From now on (for some days) every chunk that loads is repaired - nobody has to fly over the whole map. */
    private void repairFor(int days) {
        repairUntil = plugin.festiveDate().today().plusDays(days);
        YamlConfiguration state = state();
        state.set("repair-grass-until", repairUntil.toString());
        saveState(state);
    }

    // ------------------------------------------------------------------ worlds

    private boolean overworld(World world) {
        return world.getEnvironment() == World.Environment.NORMAL && plugin.modules().worldOwner(world) == null;
    }

    private Iterable<World> overworlds() {
        return Bukkit.getWorlds().stream().filter(this::overworld).toList();
    }

    // ------------------------------------------------------------------ saving

    private YamlConfiguration state() {
        YamlConfiguration y = new YamlConfiguration();
        try {
            String text = plugin.storage().loadState(STATE);
            if (text != null) {
                y.loadFromString(text);
            }
        } catch (Exception e) {
            plugin.getLogger().fine("Could not read " + STATE + ": " + e.getMessage());
        }
        return y;
    }

    private void saveState(YamlConfiguration y) {
        y.set("free", null);
        free.forEach((key, a) -> {
            String base = "free." + key.replace('.', '_');
            y.set(base + ".key", key);
            y.set(base + ".world", a.world().toString());
            y.set(base + ".area", java.util.List.of(a.minX(), a.minZ(), a.maxX(), a.maxZ()));
        });
        plugin.storage().saveState(STATE, y.saveToString());
    }

    private void load() {
        YamlConfiguration y = state();
        String until = y.getString("repair-grass-until");
        try {
            repairUntil = until == null ? null : LocalDate.parse(until);
        } catch (RuntimeException e) {
            repairUntil = null;
        }
        var section = y.getConfigurationSection("free");
        if (section != null) {
            for (String k : section.getKeys(false)) {
                var a = section.getIntegerList(k + ".area");
                if (a.size() == 4) {
                    free.put(section.getString(k + ".key", k), new Area(UUID.fromString(section.getString(k + ".world")),
                            a.get(0), a.get(1), a.get(2), a.get(3)));
                }
            }
        }
        File[] chunkFiles = folder.listFiles((dir, name) -> name.endsWith(".chunks"));
        if (chunkFiles != null) {
            for (File file : chunkFiles) {
                try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file.toPath())))) {
                    UUID world = UUID.fromString(file.getName().substring(0, file.getName().length() - 7));
                    int count = in.readInt();
                    Set<Long> set = new HashSet<>(count);
                    for (int i = 0; i < count; i++) {
                        set.add(in.readLong());
                    }
                    covered.put(world, set);
                } catch (IOException | RuntimeException e) {
                    plugin.getLogger().warning("Festive snow: could not read " + file + ": " + e.getMessage());
                }
            }
        }
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".dat"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file.toPath())))) {
                UUID world = UUID.fromString(file.getName().substring(0, file.getName().length() - 4));
                Map<Long, Set<Integer>> chunks = new HashMap<>();
                int count = in.readInt();
                for (int i = 0; i < count; i++) {
                    long key = in.readLong();
                    int n = in.readInt();
                    Set<Integer> set = new HashSet<>(n);
                    for (int j = 0; j < n; j++) {
                        set.add(in.readInt());
                    }
                    chunks.put(key, set);
                }
                snow.put(world, chunks);
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().warning("Festive snow: could not read " + file + ": " + e.getMessage());
            }
        }
    }

    /** Writes what changed (every 5 minutes and when stopping). */
    public void save() {
        if (!dirty) {
            return;
        }
        dirty = false;
        saveState(state());
        try {
            Files.createDirectories(folder.toPath());
            for (var entry : snow.entrySet()) {
                File file = new File(folder, entry.getKey() + ".dat");
                entry.getValue().values().removeIf(Set::isEmpty);
                if (entry.getValue().isEmpty()) {
                    Files.deleteIfExists(file.toPath());
                    continue;
                }
                File tmp = new File(folder, entry.getKey() + ".tmp");
                try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp.toPath())))) {
                    out.writeInt(entry.getValue().size());
                    for (var chunk : entry.getValue().entrySet()) {
                        out.writeLong(chunk.getKey());
                        out.writeInt(chunk.getValue().size());
                        for (int p : chunk.getValue()) {
                            out.writeInt(p);
                        }
                    }
                }
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            // the chunks that already got their snow (gone when the event is over)
            File[] old = folder.listFiles((dir, name) -> name.endsWith(".chunks"));
            if (old != null) {
                for (File file : old) {
                    String id = file.getName().substring(0, file.getName().length() - 7);
                    if (covered.keySet().stream().noneMatch(w -> w.toString().equals(id))) {
                        Files.deleteIfExists(file.toPath());
                    }
                }
            }
            for (var entry : covered.entrySet()) {
                File file = new File(folder, entry.getKey() + ".chunks");
                File tmp = new File(folder, entry.getKey() + ".chunks.tmp");
                try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp.toPath())))) {
                    out.writeInt(entry.getValue().size());
                    for (long key : entry.getValue()) {
                        out.writeLong(key);
                    }
                }
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Festive snow: could not save the snow list: " + e.getMessage());
        }
    }
}
