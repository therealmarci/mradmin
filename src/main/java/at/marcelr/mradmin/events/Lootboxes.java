package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Messages;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.api.WebItems;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Loot boxes (Content -> Loot boxes, all year round): admins create boxes in the web; three standard boxes (ids 1-3,
 * common/rare/epic, filled with useful survival items) are always there and cannot be deleted. Each box has a rarity
 * (colour and default picture: wooden, iron, golden chest), its own pool of items with weights - also Christmas items
 * and other loot boxes - and draws {@code draws} items per opening (chance = weight / sum of weights).
 *
 * <p>Protection against abuse: every box that MRadmin hands out (team command, Advent calendar, a box drawn from
 * another box, a replacement) gets a serial number ({@code mradmin:lootbox_serial}) that MRadmin writes down with its
 * owner. A serial opens only once; a box with an unknown or already used serial (copied in creative mode, duplicated
 * with a bug) is refused, taken away and reported to the team. Boxes cannot be opened in creative or spectator mode or
 * in admin mode. Handing out, opening (with what came out), replacing and refused copies go into MRadmin's log (Discord
 * events lootbox-given, -opened, -copy) and into the history of the web page (storage "lootbox-log").
 *
 * <p>Lost boxes: a dropped box takes no damage (fire, lava, cactus, explosions) and never despawns. If one is gone
 * anyway (void, removed), MRadmin notes its serial as lost; the player gets a new box with /lootbox - the old serial
 * stops working (should it turn up again it counts as a copy).
 *
 * <p>Storage: "lootboxes" (the boxes, items as Paper's item bytes), "lootbox-serials" (open, used and lost serials).
 * Main thread only.
 */
public final class Lootboxes implements Listener {

    public static final int RARITIES = 3;
    public static final int MAX_BOXES = 30;
    public static final int MAX_POOL = 45;
    public static final int MAX_DRAWS = 9;
    public static final int MAX_WEIGHT = 100_000;
    /** the standard boxes - always there, cannot be deleted */
    public static final List<String> STANDARD = List.of("1", "2", "3");
    private static final String STORE = "lootboxes";
    private static final String SERIALS = "lootbox-serials";
    private static final String LOG = "lootbox-log";
    /** most rows kept in the history, whatever lootbox.log-days says */
    private static final int MAX_LOG = 50_000;
    /** default head pictures per rarity (wooden, iron, golden chest) - used without the resource pack */
    private static final String[] TEXTURES = {
            "8a362506d054f5ad9635d4dc389bfbf5fcd66c3ca3313f5e4ffbe2bc269dbfe1",
            "7284dc0984f4fe5dd54fcbb38bddf6f1848f0ef612176754f975abc8c97e1249",
            "d1d0c7b40510b154b7464dfb2ccf0bd3f791bb2de3f3e0425bf0bb963f84b033"};
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
    /** ways a dropped box can be gone for good */
    private static final Set<EntityRemoveEvent.Cause> GONE = Set.of(EntityRemoveEvent.Cause.DEATH, EntityRemoveEvent.Cause.DESPAWN,
            EntityRemoveEvent.Cause.OUT_OF_WORLD, EntityRemoveEvent.Cause.EXPLODE, EntityRemoveEvent.Cause.ENTER_BLOCK,
            EntityRemoveEvent.Cause.HIT);

    /** One possible prize: the item and its weight. */
    public record Entry(ItemStack item, int weight) {
    }

    /** A box: id, own name (empty = default text of the rarity), description, rarity 1-3, on/off, items per opening, pool. */
    public record Box(String id, String name, String description, int rarity, boolean enabled, int draws, List<Entry> pool) {
        public int totalWeight() {
            return pool.stream().mapToInt(Entry::weight).sum();
        }

        public boolean standard() {
            return STANDARD.contains(id);
        }
    }

    /** A row of the history: give, open, copy, lost or replace. */
    public record LogRow(long at, String kind, String box, String serial, UUID player, String playerName, String by,
                         List<String> items) {
    }

    /** A serial that is out there: its box and the player it belongs to. */
    private record Issued(String box, UUID owner, String ownerName) {
    }

    private final MRAdmin plugin;
    /** old items (before boxes had ids): the tier 1-3 */
    private final NamespacedKey tierKey;
    private final NamespacedKey idKey;
    private final NamespacedKey serialKey;
    private final Map<String, Box> boxes = new LinkedHashMap<>();
    /** serial -> box and owner (handed out, not opened yet) */
    private final Map<String, Issued> open = new HashMap<>();
    /** serial -> time it was opened or replaced (kept lootbox.log-days, then forgotten - an old copy is still unknown) */
    private final Map<String, Long> used = new HashMap<>();
    /** serial -> lost box (still open - /lootbox replaces it) */
    private final Map<String, Issued> lost = new LinkedHashMap<>();
    private final List<LogRow> log = new ArrayList<>();
    /** player -> time of the last notice about many openings */
    private final Map<UUID, Long> burstNoticed = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    /** player -> the opening that is still rolling (prizes not handed out yet) */
    private final Map<UUID, at.marcelr.mradmin.gui.LootboxMenu> rolling = new HashMap<>();
    private boolean dirtyLog;

    public Lootboxes(MRAdmin plugin) {
        this.plugin = plugin;
        this.tierKey = new NamespacedKey(plugin, "lootbox");
        this.idKey = new NamespacedKey(plugin, "lootbox_id");
        this.serialKey = new NamespacedKey(plugin, "lootbox_serial");
    }

    /** The id of a box's picture in the resource pack. */
    public static String spriteId(String box) {
        return "lootbox_" + box;
    }

    /** The picture of the plugin for a box's picture id (by its rarity), or null if it is no loot box. */
    public @Nullable String defaultSprite(String spriteId) {
        if (!spriteId.startsWith("lootbox_")) {
            return null;
        }
        Box box = boxes.get(spriteId.substring(8));
        return "festive/lootbox_" + (box == null ? 1 : box.rarity()) + ".png";
    }

    /** The picture ids of all boxes (for the resource pack). */
    public List<String> spriteIds() {
        return boxes.keySet().stream().map(Lootboxes::spriteId).toList();
    }

    // ------------------------------------------------------------------ storage

    /** Reads the stores (while enabling); missing standard boxes are created with their items. */
    public void load() {
        try {
            String text = plugin.storage().loadState(STORE);
            if (text != null && !text.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(text);
                ConfigurationSection all = y.getConfigurationSection("boxes");
                if (all != null) {
                    for (String id : all.getKeys(false)) {
                        ConfigurationSection s = all.getConfigurationSection(id);
                        if (s == null || !ID.matcher(id).matches()) {
                            continue;
                        }
                        List<Entry> pool = new ArrayList<>();
                        for (Map<?, ?> m : s.getMapList("pool")) {
                            try {
                                ItemStack item = ItemStack.deserializeBytes(Base64.getDecoder().decode(String.valueOf(m.get("item"))));
                                int weight = m.get("weight") instanceof Number n ? n.intValue() : 1;
                                pool.add(new Entry(item, Math.clamp(weight, 1, MAX_WEIGHT)));
                            } catch (RuntimeException e) {
                                plugin.getLogger().warning("Loot box " + id + ": an item of the pool cannot be read, skipped.");
                            }
                        }
                        int rarity = s.getInt("rarity", STANDARD.contains(id) ? Integer.parseInt(id) : 1);
                        boxes.put(id, new Box(id, s.getString("name", ""), s.getString("description", ""),
                                Math.clamp(rarity, 1, RARITIES), s.getBoolean("enabled", true),
                                Math.clamp(s.getInt("draws", 1), 1, MAX_DRAWS), List.copyOf(pool)));
                    }
                }
            }
            String serials = plugin.storage().loadState(SERIALS);
            if (serials != null && !serials.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(serials);
                readIssued(y.getConfigurationSection("open"), open);
                readIssued(y.getConfigurationSection("lost"), lost);
                ConfigurationSection u = y.getConfigurationSection("used");
                if (u != null) {
                    u.getKeys(false).forEach(k -> used.put(k, u.getLong(k)));
                }
            }
            String rows = plugin.storage().loadState(LOG);
            if (rows != null && !rows.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(rows);
                for (Map<?, ?> m : y.getMapList("rows")) {
                    try {
                        List<String> items = new ArrayList<>();
                        if (m.get("items") instanceof List<?> l) {
                            l.forEach(i -> items.add(String.valueOf(i)));
                        }
                        // rows from before boxes had ids name their tier
                        Object box = m.containsKey("box") ? m.get("box") : m.get("tier");
                        log.add(new LogRow(((Number) m.get("at")).longValue(), String.valueOf(m.get("kind")), String.valueOf(box),
                                String.valueOf(m.get("serial")), UUID.fromString(String.valueOf(m.get("player"))),
                                String.valueOf(m.get("name")), String.valueOf(m.get("by")), List.copyOf(items)));
                    } catch (RuntimeException e) {
                        // a broken row is skipped
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not read the loot boxes: " + e.getMessage());
        }
        boolean seeded = false;
        for (String id : STANDARD) {
            if (!boxes.containsKey(id)) {
                boxes.put(id, standardBox(id));
                seeded = true;
            }
        }
        if (seeded) {
            // standard boxes first
            Map<String, Box> ordered = new LinkedHashMap<>();
            STANDARD.forEach(id -> ordered.put(id, boxes.get(id)));
            boxes.forEach(ordered::putIfAbsent);
            boxes.clear();
            boxes.putAll(ordered);
            saveBoxes();
        }
        prune();
        // the pack has a picture per box
        plugin.festivePack().rebuild();
        Bukkit.getScheduler().runTaskTimer(plugin, this::flush, 20L * 60, 20L * 60);
    }

    private static void readIssued(@Nullable ConfigurationSection s, Map<String, Issued> into) {
        if (s == null) {
            return;
        }
        for (String serial : s.getKeys(false)) {
            try {
                if (s.isConfigurationSection(serial)) {
                    ConfigurationSection e = s.getConfigurationSection(serial);
                    into.put(serial, new Issued(e.getString("box", "1"), UUID.fromString(e.getString("owner")), e.getString("name", "?")));
                } else {
                    // before owners were noted: only the tier
                    into.put(serial, new Issued(String.valueOf(s.get(serial)), new UUID(0, 0), "?"));
                }
            } catch (RuntimeException ex) {
                // a broken entry is skipped
            }
        }
    }

    /** Saves what is not saved yet (also when MRadmin stops). */
    public void flush() {
        if (!dirtyLog) {
            return;
        }
        dirtyLog = false;
        prune();
        YamlConfiguration y = new YamlConfiguration();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LogRow r : log) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("at", r.at());
            m.put("kind", r.kind());
            m.put("box", r.box());
            m.put("serial", r.serial());
            m.put("player", r.player().toString());
            m.put("name", r.playerName());
            m.put("by", r.by());
            m.put("items", r.items());
            rows.add(m);
        }
        y.set("rows", rows);
        plugin.storage().saveState(LOG, y.saveToString());
        saveSerials();
    }

    private void saveSerials() {
        YamlConfiguration y = new YamlConfiguration();
        writeIssued(y, "open", open);
        writeIssued(y, "lost", lost);
        used.forEach((k, v) -> y.set("used." + k, v));
        plugin.storage().saveState(SERIALS, y.saveToString());
    }

    private static void writeIssued(YamlConfiguration y, String section, Map<String, Issued> map) {
        map.forEach((serial, i) -> {
            y.set(section + "." + serial + ".box", i.box());
            y.set(section + "." + serial + ".owner", i.owner().toString());
            y.set(section + "." + serial + ".name", i.ownerName());
        });
    }

    private void saveBoxes() {
        YamlConfiguration y = new YamlConfiguration();
        for (Box box : boxes.values()) {
            String p = "boxes." + box.id() + ".";
            y.set(p + "name", box.name());
            y.set(p + "description", box.description());
            y.set(p + "rarity", box.rarity());
            y.set(p + "enabled", box.enabled());
            y.set(p + "draws", box.draws());
            y.set(p + "pool", box.pool().stream().map(e -> Map.of("item",
                    Base64.getEncoder().encodeToString(e.item().serializeAsBytes()), "weight", e.weight())).toList());
        }
        plugin.storage().saveState(STORE, y.saveToString());
    }

    private void prune() {
        long limit = System.currentTimeMillis() - plugin.settings().lootbox().logDays() * 86_400_000L;
        log.removeIf(r -> r.at() < limit);
        while (log.size() > MAX_LOG) {
            log.removeFirst();
        }
        used.values().removeIf(t -> t < limit);
    }

    // ------------------------------------------------------------------ the standard boxes

    private Box standardBox(String id) {
        List<Entry> pool = new ArrayList<>();
        switch (id) {
            case "1" -> {
                pool.add(entry(Material.COOKED_BEEF, 16, 20));
                pool.add(entry(Material.BREAD, 24, 14));
                pool.add(entry(Material.COAL, 32, 16));
                pool.add(entry(Material.TORCH, 32, 14));
                pool.add(entry(Material.IRON_INGOT, 12, 14));
                pool.add(entry(Material.EXPERIENCE_BOTTLE, 8, 10));
                pool.add(entry(Material.ARROW, 32, 8));
                pool.add(entry(Material.REDSTONE, 24, 7));
                pool.add(entry(Material.GOLDEN_CARROT, 8, 6));
                pool.add(entry(Material.DIAMOND, 1, 2));
                pool.add(new Entry(templateOf("2", 2), 2));
                return new Box(id, "", "", 1, true, 2, List.copyOf(pool));
            }
            case "2" -> {
                pool.add(entry(Material.DIAMOND, 4, 15));
                pool.add(entry(Material.GOLD_INGOT, 12, 14));
                pool.add(entry(Material.EMERALD, 8, 12));
                pool.add(entry(Material.GOLDEN_APPLE, 2, 12));
                pool.add(entry(Material.ENDER_PEARL, 4, 12));
                pool.add(entry(Material.EXPERIENCE_BOTTLE, 16, 9));
                pool.add(book(Enchantment.EFFICIENCY, 4, 7));
                pool.add(book(Enchantment.UNBREAKING, 3, 7));
                pool.add(book(Enchantment.PROTECTION, 4, 7));
                pool.add(entry(Material.NAME_TAG, 1, 5));
                pool.add(new Entry(templateOf("3", 3), 2));
                return new Box(id, "", "", 2, true, 2, List.copyOf(pool));
            }
            default -> {
                pool.add(entry(Material.NETHERITE_INGOT, 1, 12));
                pool.add(entry(Material.DIAMOND, 8, 14));
                pool.add(entry(Material.ENCHANTED_GOLDEN_APPLE, 1, 10));
                pool.add(entry(Material.TOTEM_OF_UNDYING, 1, 12));
                pool.add(book(Enchantment.MENDING, 1, 12));
                pool.add(entry(Material.SHULKER_BOX, 1, 10));
                pool.add(entry(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 1, 8));
                pool.add(entry(Material.HEART_OF_THE_SEA, 1, 5));
                pool.add(entry(Material.NETHER_STAR, 1, 4));
                pool.add(entry(Material.ELYTRA, 1, 3));
                return new Box(id, "", "", 3, true, 1, List.copyOf(pool));
            }
        }
    }

    /** A box as prize in a pool (only the id - name and lines come when it is handed out). */
    private ItemStack templateOf(String id, int rarity) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        item.editMeta(meta -> meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id));
        if (!boxes.containsKey(id)) {
            // the box is created right after this one - until then the default name of its rarity
            boxes.put(id, new Box(id, "", "", rarity, true, 1, List.of()));
            apply(item, id);
            boxes.remove(id);
        } else {
            apply(item, id);
        }
        return item;
    }

    private static Entry entry(Material type, int amount, int weight) {
        return new Entry(new ItemStack(type, amount), weight);
    }

    private static Entry book(Enchantment enchantment, int level, int weight) {
        ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
        book.editMeta(EnchantmentStorageMeta.class, m -> m.addStoredEnchant(enchantment, level, true));
        return new Entry(book, weight);
    }

    // ------------------------------------------------------------------ boxes

    public @Nullable Box box(String id) {
        return boxes.get(id);
    }

    public List<Box> boxes() {
        return List.copyOf(boxes.values());
    }

    /** One box for the web editor: name, description, rarity, on/off, draws and the pool as the item editor knows it. */
    public Map<String, Object> editorView(Box b) {
        WebItems codec = plugin.modules().items();
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", b.id());
        o.put("name", b.name());
        o.put("title", plain(nameOf(b.id())));
        o.put("defaultName", plain(defaultName(b.rarity())));
        o.put("description", b.description());
        o.put("rarity", b.rarity());
        o.put("enabled", b.enabled());
        o.put("draws", b.draws());
        o.put("standard", b.standard());
        o.put("pool", b.pool().stream().map(e -> {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("item", codec.describe(e.item()));
            p.put("weight", e.weight());
            p.put("label", describe(e.item()));
            return p;
        }).toList());
        o.put("item", codec.describe(create(b.id())));
        o.put("customSprite", plugin.festivePack().customSprite(spriteId(b.id())));
        o.put("sprite", Integer.toHexString(java.util.Arrays.hashCode(plugin.festivePack().sprite(spriteId(b.id())))));
        return o;
    }

    /** Creates a new box (empty pool, closed until filled). @return its id @throws IllegalArgumentException with an error key */
    public String createBox(String name, int rarity) {
        if (boxes.size() >= MAX_BOXES) {
            throw new IllegalArgumentException("lootbox-too-many");
        }
        if (name.isBlank() || name.length() > 80 || rarity < 1 || rarity > RARITIES) {
            throw new IllegalArgumentException("lootbox-invalid");
        }
        String base = plain(plugin.messages().parse(name)).toLowerCase(Locale.ROOT)
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        if (base.isEmpty() || STANDARD.contains(base) || base.equals("types")) {
            base = "box";
        }
        base = base.substring(0, Math.min(24, base.length()));
        String id = base;
        for (int n = 2; boxes.containsKey(id); n++) {
            id = base + "-" + n;
        }
        boxes.put(id, new Box(id, name.strip(), "", rarity, false, 1, List.of()));
        changed();
        return id;
    }

    /** Deletes a box (not a standard box); boxes players still have can no longer be opened. */
    public void deleteBox(String id) {
        Box box = boxes.get(id);
        if (box == null) {
            throw new IllegalArgumentException("not-found");
        }
        if (box.standard()) {
            throw new IllegalArgumentException("lootbox-standard");
        }
        boxes.remove(id);
        plugin.festivePack().setSprite(spriteId(id), null);
        changed();
    }

    /**
     * Saves one box from the editor ({name, description, rarity, enabled, draws, pool: [{item, weight}]}).
     * @throws IllegalArgumentException with an error key if something is not valid
     */
    @SuppressWarnings("unchecked")
    public void save(String id, Map<String, Object> b) {
        Box old = boxes.get(id);
        if (old == null) {
            throw new IllegalArgumentException("not-found");
        }
        WebItems codec = plugin.modules().items();
        String name = b.get("name") instanceof String s ? s.strip() : "";
        String description = b.get("description") instanceof String s ? s.replace("\r\n", "\n").strip() : "";
        if (name.length() > 80 || description.length() > 300) {
            throw new IllegalArgumentException("lootbox-invalid");
        }
        int rarity = b.get("rarity") instanceof Number n ? n.intValue() : old.rarity();
        int draws = b.get("draws") instanceof Number n ? n.intValue() : 1;
        if (draws < 1 || draws > MAX_DRAWS || rarity < 1 || rarity > RARITIES) {
            throw new IllegalArgumentException("lootbox-invalid");
        }
        List<Entry> pool = new ArrayList<>();
        if (b.get("pool") instanceof List<?> list) {
            if (list.size() > MAX_POOL) {
                throw new IllegalArgumentException("lootbox-pool-full");
            }
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> m) || !(m.get("item") instanceof Map<?, ?> item)
                        || !(m.get("weight") instanceof Number weight) || weight.intValue() < 1 || weight.intValue() > MAX_WEIGHT) {
                    throw new IllegalArgumentException("lootbox-invalid");
                }
                ItemStack built = codec.build((Map<String, Object>) item);
                // a loot box in the pool is a template - the serial comes when it is drawn
                if (isBox(built)) {
                    built.editMeta(meta -> meta.getPersistentDataContainer().remove(serialKey));
                }
                pool.add(new Entry(built, weight.intValue()));
            }
        }
        boxes.put(id, new Box(id, name, description, rarity, !Boolean.FALSE.equals(b.get("enabled")), draws, List.copyOf(pool)));
        changed();
    }

    /** After a change: save, new pictures for the pack (a new box or rarity), boxes of online players up to date. */
    private void changed() {
        saveBoxes();
        String before = plugin.festivePack().hash();
        plugin.festivePack().rebuild();
        boolean newPack = !before.equals(plugin.festivePack().hash());
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (newPack) {
                plugin.festivePack().send(player);
            }
            refresh(player);
        }
    }

    // ------------------------------------------------------------------ items

    /** The box id of a loot box item, or null (old items carry their tier 1-3, which is the id of a standard box). */
    public @Nullable String idOf(@Nullable ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD || !item.hasItemMeta()) {
            return null;
        }
        var pdc = item.getItemMeta().getPersistentDataContainer();
        String id = pdc.get(idKey, PersistentDataType.STRING);
        if (id != null) {
            return id;
        }
        Integer tier = pdc.get(tierKey, PersistentDataType.INTEGER);
        return tier == null ? null : String.valueOf(tier);
    }

    public boolean isBox(@Nullable ItemStack item) {
        return idOf(item) != null;
    }

    public @Nullable String serialOf(@Nullable ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(serialKey, PersistentDataType.STRING);
    }

    /** A box without a serial (a template: for the web, the Advent calendar, a pool). */
    public ItemStack create(String id) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        apply(item, id);
        return item;
    }

    private Component defaultName(int rarity) {
        return plugin.messages().server(() -> plugin.messages().item("lootbox-name-" + rarity));
    }

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    public Component nameOf(String id) {
        Box box = boxes.get(id);
        if (box == null) {
            return plugin.messages().server(() -> plugin.messages().item("lootbox-name-gone"));
        }
        return box.name().isBlank() ? defaultName(box.rarity()) : plugin.messages().server(() -> plugin.messages().parse(box.name()));
    }

    /** Picture, name, lines and id onto an item (the serial stays). A deleted box keeps its look, but says so. */
    private void apply(ItemStack item, String id) {
        Box box = boxes.get(id);
        var messages = plugin.messages();
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        int rarity = box == null ? 1 : box.rarity();
        String hash = TEXTURES[rarity - 1];
        PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(("mradmin-lootbox:" + rarity + ":" + hash)
                .getBytes(StandardCharsets.UTF_8)), "MRadmin");
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + hash + "\"}}}";
        profile.setProperty(new ProfileProperty("textures", Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8))));
        meta.setPlayerProfile(profile);
        Component name = nameOf(id);
        meta.itemName(name);
        // a player head shows "<profile name>'s Head" instead of its item name - only a custom name wins over that
        meta.customName(name.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        List<Component> lore = new ArrayList<>();
        if (box != null) {
            Component gray = Component.empty().color(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
            for (String line : box.description().split("\n")) {
                if (!line.isBlank()) {
                    lore.add(gray.append(Component.text(line)));
                }
            }
            lore.addAll(messages.server(() -> messages.lore("lootbox-lore", Messages.tag("n", box.draws()),
                    Messages.tag("rarity", messages.item("lootbox-rarity-" + box.rarity())))));
            int total = box.totalWeight();
            int shown = 0;
            for (Entry e : box.pool()) {
                if (shown++ >= 8) {
                    lore.add(messages.server(() -> messages.item("lootbox-lore-more", Messages.tag("n", box.pool().size() - 8))));
                    break;
                }
                String chance = percent(e.weight(), total);
                lore.add(messages.server(() -> messages.item("lootbox-lore-entry", Messages.tag("chance", chance),
                        Messages.tag("item", nameComponent(e.item())))));
            }
        }
        meta.lore(lore);
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id);
        meta.getPersistentDataContainer().remove(tierKey);
        item.setItemMeta(meta);
        if (plugin.festivePack().active() && box != null) {
            item.setData(DataComponentTypes.ITEM_MODEL, net.kyori.adventure.key.Key.key("mradmin", FestivePack.model(spriteId(id))));
        } else {
            item.resetData(DataComponentTypes.ITEM_MODEL);
        }
        // every box is unique (its serial) - one per slot
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
    }

    /** The name of an item as the game shows it (Minecraft names in the language of each player), with the amount. */
    private Component nameComponent(ItemStack item) {
        Component name;
        String box = idOf(item);
        if (box != null) {
            name = nameOf(box);
        } else if (item.hasItemMeta() && item.getItemMeta().hasCustomName()) {
            name = item.getItemMeta().customName();
        } else {
            name = item.effectiveName();
        }
        if (name == null) {
            name = Component.translatable(item.translationKey());
        }
        return item.getAmount() > 1 ? Component.text(item.getAmount() + "× ").append(name) : name;
    }

    /** "2× Diamond" - for the history and the log (plain text, English names of Minecraft). */
    public String describe(ItemStack item) {
        String box = idOf(item);
        Component name = box != null ? nameOf(box)
                : item.hasItemMeta() && item.getItemMeta().hasCustomName() ? item.getItemMeta().customName() : item.effectiveName();
        String plain = name == null ? item.getType().name() : plain(name);
        return item.getAmount() > 1 ? item.getAmount() + "× " + plain : plain;
    }

    static String percent(int weight, int total) {
        if (total <= 0) {
            return "0 %";
        }
        double p = weight * 100.0 / total;
        String s = p >= 10 ? String.format(Locale.ROOT, "%.0f", p)
                : p >= 1 ? String.format(Locale.ROOT, "%.1f", p) : String.format(Locale.ROOT, "%.2f", p);
        return s.replace('.', ',') + " %";
    }

    /** Brings the boxes of a player up to date (name, lines, picture changed in the meantime). */
    public void refresh(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            String id = idOf(item);
            if (id != null) {
                apply(item, id);
            }
        }
    }

    // ------------------------------------------------------------------ handing out

    private String newSerial() {
        String serial;
        do {
            StringBuilder b = new StringBuilder(10);
            for (int i = 0; i < 10; i++) {
                b.append(ALPHABET[random.nextInt(ALPHABET.length)]);
            }
            serial = b.toString();
        } while (open.containsKey(serial) || used.containsKey(serial));
        return serial;
    }

    /**
     * Turns a loot box template into a real box for a player: a new serial, written down with the owner and logged
     * ({@code by}: who gave it - a team member, "advent 3", "lootbox &lt;serial&gt;"). Other items come back unchanged.
     */
    public ItemStack issue(ItemStack template, UUID to, String toName, String by) {
        return issue(template, to, toName, by, "give");
    }

    private ItemStack issue(ItemStack template, UUID to, String toName, String by, String kind) {
        String id = idOf(template);
        if (id == null) {
            return template;
        }
        ItemStack item = template.clone();
        item.setAmount(1);
        String serial = newSerial();
        item.editMeta(meta -> meta.getPersistentDataContainer().set(serialKey, PersistentDataType.STRING, serial));
        apply(item, id);
        open.put(serial, new Issued(id, to, toName));
        saveSerials();
        record(new LogRow(System.currentTimeMillis(), kind, id, serial, to, toName, by, List.of()));
        plugin.discord().log("lootbox-given", "player", toName, "box", plain(nameOf(id)), "by", by, "serial", serial);
        return item;
    }

    /** Hands out items to a player: loot boxes one by one with a serial, the rest as they are. */
    public List<ItemStack> handOut(List<ItemStack> items, Player to, String by) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack item : items) {
            if (isBox(item)) {
                for (int i = 0; i < Math.max(1, item.getAmount()); i++) {
                    out.add(issue(item, to.getUniqueId(), to.getName(), by));
                }
            } else {
                out.add(item.clone());
            }
        }
        return out;
    }

    /** /mradmin lootbox give: boxes for a player (into the inventory, the rest falls to the ground). */
    public void give(Player to, String id, int amount, String by) {
        for (int i = 0; i < amount; i++) {
            ItemStack box = issue(create(id), to.getUniqueId(), to.getName(), by);
            to.getInventory().addItem(box).values().forEach(rest -> to.getWorld().dropItemNaturally(to.getLocation(), rest));
        }
    }

    private void record(LogRow row) {
        log.add(row);
        dirtyLog = true;
    }

    // ------------------------------------------------------------------ lost boxes

    /** A dropped box takes no damage and stays until someone picks it up. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (isBox(event.getEntity().getItemStack())) {
            event.getEntity().setInvulnerable(true);
            event.getEntity().setUnlimitedLifetime(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Item item && isBox(item.getItemStack())
                && event.getCause() != EntityDamageEvent.DamageCause.VOID) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDespawn(ItemDespawnEvent event) {
        if (isBox(event.getEntity().getItemStack())) {
            event.setCancelled(true);
        }
    }

    /** A dropped box is gone for good (void, removed): its serial is noted as lost - /lootbox replaces it. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRemove(EntityRemoveEvent event) {
        if (!(event.getEntity() instanceof Item item) || !GONE.contains(event.getCause())) {
            return;
        }
        String serial = serialOf(item.getItemStack());
        Issued issued = serial == null ? null : open.get(serial);
        if (issued == null) {
            return;
        }
        // the one who dropped it gets it back (it may have changed hands), otherwise the one it was given to
        UUID thrower = item.getThrower();
        UUID owner = thrower != null ? thrower : issued.owner();
        String name = thrower != null ? java.util.Objects.requireNonNullElse(Bukkit.getOfflinePlayer(thrower).getName(), "?") : issued.ownerName();
        lost.put(serial, new Issued(issued.box(), owner, name));
        record(new LogRow(System.currentTimeMillis(), "lost", issued.box(), serial, owner, name,
                event.getCause().name().toLowerCase(Locale.ROOT), List.of()));
        saveSerials();
        Player online = Bukkit.getPlayer(owner);
        if (online != null) {
            plugin.messages().send(online, "lootbox-lost", Messages.tag("box", nameOf(issued.box())));
        }
    }

    /** How many lost boxes a player can get back with /lootbox. */
    public int lostCount(UUID player) {
        return (int) lost.values().stream().filter(i -> i.owner().equals(player)).count();
    }

    /**
     * /lootbox: new boxes for the lost ones of a player (as many as fit); the old serials stop working.
     * @return boxes replaced, or -1 if there is no space for any
     */
    public int replaceLost(Player player) {
        int replaced = 0;
        var it = lost.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (!e.getValue().owner().equals(player.getUniqueId())) {
                continue;
            }
            if (player.getInventory().firstEmpty() < 0) {
                return replaced == 0 ? -1 : replaced;
            }
            String oldSerial = e.getKey();
            it.remove();
            open.remove(oldSerial);
            used.put(oldSerial, System.currentTimeMillis());
            ItemStack box = issue(create(e.getValue().box()), player.getUniqueId(), player.getName(), "replace " + oldSerial, "replace");
            player.getInventory().addItem(box);
            replaced++;
        }
        saveSerials();
        return replaced;
    }

    // ------------------------------------------------------------------ opening

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        String id = idOf(event.getItem());
        if (id == null) {
            return;
        }
        event.setCancelled(true);
        event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        open(event.getPlayer(), event.getHand() == EquipmentSlot.OFF_HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND, id);
    }

    /** A box cannot be placed (it would turn into a plain head). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (isBox(event.getItemInHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
        int n = lostCount(event.getPlayer().getUniqueId());
        if (n > 0) {
            plugin.messages().send(event.getPlayer(), "lootbox-lost-join", Messages.tag("n", n));
        }
    }

    private void open(Player player, EquipmentSlot hand, String id) {
        var messages = plugin.messages();
        if (!plugin.settings().lootbox().enabled()) {
            messages.send(player, "lootbox-off");
            return;
        }
        if (!player.hasPermission(Perms.LOOTBOX_OPEN)) {
            messages.send(player, "no-permission");
            return;
        }
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                || plugin.adminMode().active(player)) {
            messages.send(player, "lootbox-no-creative");
            return;
        }
        Box box = boxes.get(id);
        if (box == null || !box.enabled() || box.pool().isEmpty()) {
            messages.send(player, "lootbox-closed");
            return;
        }
        ItemStack inHand = player.getInventory().getItem(hand);
        String serial = serialOf(inHand);
        if (serial == null || !open.containsKey(serial)) {
            // never handed out, opened or replaced already: a copy - take it away and tell the team
            player.getInventory().setItem(hand, null);
            String known = serial == null ? "-" : serial;
            record(new LogRow(System.currentTimeMillis(), "copy", id, known, player.getUniqueId(), player.getName(), "", List.of()));
            plugin.discord().log("lootbox-copy", "player", player.getName(), "box", plain(nameOf(id)), "serial", known);
            plugin.push("lootbox", "lootbox-copy:" + player.getUniqueId(), "lootbox-copy", "/admin/content/lootboxes/" + id, null,
                    "player", player.getName(), "box", plain(nameOf(id)), "serial", known);
            plugin.getLogger().warning(player.getName() + " tried to open a copied loot box (" + id + ", serial " + known + ") - taken away.");
            messages.send(player, "lootbox-copy");
            return;
        }
        if (free(player) < box.draws()) {
            messages.send(player, "lootbox-full", Messages.tag("n", box.draws()));
            return;
        }
        // used up first, then the prizes - even if anything below fails, the serial cannot open twice
        open.remove(serial);
        // it turned up again - no replacement needed any more
        lost.remove(serial);
        used.put(serial, System.currentTimeMillis());
        saveSerials();
        if (inHand.getAmount() > 1) {
            inHand.setAmount(inHand.getAmount() - 1);
        } else {
            player.getInventory().setItem(hand, null);
        }
        List<ItemStack> prizes = new ArrayList<>();
        for (int i = 0; i < box.draws(); i++) {
            prizes.add(pick(box).item().clone());
        }
        List<ItemStack> given = handOut(prizes, player, "lootbox " + serial);
        List<String> names = given.stream().map(this::describe).toList();
        record(new LogRow(System.currentTimeMillis(), "open", id, serial, player.getUniqueId(), player.getName(), "", names));
        plugin.discord().log("lootbox-opened", "player", player.getName(), "box", plain(nameOf(id)), "items",
                String.join(", ", names), "serial", serial);
        checkBurst(player);
        if (plugin.settings().lootbox().animation()) {
            // the prizes go into the inventory when the roll stops (or the menu is closed, or the player leaves) -
            // otherwise they would show below the menu before the end
            var menu = new at.marcelr.mradmin.gui.LootboxMenu(plugin, player, nameOf(id), box.pool().stream().map(Entry::item).toList(),
                    given, () -> deliver(player, given));
            rolling.put(player.getUniqueId(), menu);
            menu.start();
        } else {
            deliver(player, given);
            messages.send(player, "lootbox-opened", Messages.tag("items", String.join(", ", names)));
        }
    }

    /** Puts prizes into the inventory, what does not fit falls to the ground. */
    private void deliver(Player player, List<ItemStack> prizes) {
        rolling.remove(player.getUniqueId());
        prizes.forEach(p -> player.getInventory().addItem(p.clone()).values()
                .forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest)));
    }

    /** Leaving during the roll: the prizes now. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        var menu = rolling.get(event.getPlayer().getUniqueId());
        if (menu != null) {
            menu.finish();
        }
    }

    /** When MRadmin stops: every roll that is still going hands out its prizes. */
    public void finishRolls() {
        new ArrayList<>(rolling.values()).forEach(at.marcelr.mradmin.gui.LootboxMenu::finish);
    }

    private Entry pick(Box box) {
        int roll = ThreadLocalRandom.current().nextInt(box.totalWeight());
        for (Entry e : box.pool()) {
            roll -= e.weight();
            if (roll < 0) {
                return e;
            }
        }
        return box.pool().getLast();
    }

    /** Many openings in a short time: a notice to the team (once per window and player). */
    private void checkBurst(Player player) {
        var s = plugin.settings().lootbox();
        if (s.burstCount() <= 0) {
            return;
        }
        long since = System.currentTimeMillis() - s.burstMinutes() * 60_000L;
        long count = log.stream().filter(r -> r.kind().equals("open") && r.player().equals(player.getUniqueId()) && r.at() >= since).count();
        Long last = burstNoticed.get(player.getUniqueId());
        if (count >= s.burstCount() && (last == null || last < since)) {
            burstNoticed.put(player.getUniqueId(), System.currentTimeMillis());
            plugin.push("lootbox", null, "lootbox-burst", "/admin/content/lootboxes", null,
                    "player", player.getName(), "count", count, "minutes", s.burstMinutes());
        }
    }

    private static int free(Player player) {
        int free = 0;
        for (ItemStack slot : player.getInventory().getStorageContents()) {
            if (slot == null || slot.isEmpty()) {
                free++;
            }
        }
        return free;
    }

    // ------------------------------------------------------------------ history

    /** The rows of the history, newest first (filtered in the web). */
    public List<LogRow> rows() {
        List<LogRow> copy = new ArrayList<>(log);
        java.util.Collections.reverse(copy);
        return copy;
    }

    /** Boxes handed out and not opened yet, per box id. */
    public Map<String, Integer> unopened() {
        Map<String, Integer> n = new HashMap<>();
        open.values().forEach(i -> n.merge(i.box(), 1, Integer::sum));
        return n;
    }

    /**
     * The loot boxes of a player for the log of a ticket: every box they were given, opened, lost or tried to copy, with
     * its whole history (newest first, at most 100 boxes). Null if the player never had one.
     */
    public @Nullable Map<String, Object> ticketPart(UUID player) {
        // oldest first, grouped by serial; every serial the player had a part in
        java.util.Set<String> mine = new java.util.HashSet<>();
        for (LogRow r : log) {
            if (r.player().equals(player) && !r.serial().equals("-")) {
                mine.add(r.serial());
            }
        }
        if (mine.isEmpty()) {
            return null;
        }
        Map<String, List<LogRow>> bySerial = new LinkedHashMap<>();
        Map<String, String> replacedBy = new HashMap<>();
        for (LogRow r : log) {
            if (r.kind().equals("replace")) {
                replacedBy.put(r.by().replaceFirst("^replace ", ""), r.serial());
            }
            if (mine.contains(r.serial())) {
                bySerial.computeIfAbsent(r.serial(), k -> new ArrayList<>()).add(r);
            }
        }
        List<Map<String, Object>> boxesOut = new ArrayList<>();
        int[] counts = new int[4];
        List<String> serials = new ArrayList<>(bySerial.keySet());
        serials.sort((a, b) -> Long.compare(bySerial.get(b).getLast().at(), bySerial.get(a).getLast().at()));
        for (String serial : serials) {
            List<LogRow> rows = bySerial.get(serial);
            Map<String, Object> o = new LinkedHashMap<>();
            String box = rows.getFirst().box();
            Box b = boxes.get(box);
            o.put("serial", serial);
            o.put("box", box);
            o.put("boxTitle", plain(nameOf(box)));
            o.put("rarity", b == null ? 1 : b.rarity());
            boolean opened = rows.stream().anyMatch(r -> r.kind().equals("open"));
            String status = status(serial);
            String state = replacedBy.containsKey(serial) ? "replaced" : opened ? "opened" : status.equals("lost") ? "lost"
                    : status.equals("open") ? "open" : "old";
            o.put("state", state);
            o.put("replacedBy", replacedBy.getOrDefault(serial, ""));
            long copies = rows.stream().filter(r -> r.kind().equals("copy")).count();
            o.put("copies", copies);
            switch (state) {
                case "open" -> counts[0]++;
                case "opened" -> counts[1]++;
                case "lost" -> counts[2]++;
                default -> {
                }
            }
            if (copies > 0) {
                counts[3]++;
            }
            List<Map<String, Object>> events = new ArrayList<>();
            for (LogRow r : rows) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("at", r.at());
                e.put("kind", r.kind());
                e.put("name", r.playerName());
                e.put("by", r.by());
                e.put("items", r.items());
                events.add(e);
            }
            o.put("events", events);
            boxesOut.add(o);
            if (boxesOut.size() >= 100) {
                break;
            }
        }
        Map<String, Object> part = new LinkedHashMap<>();
        part.put("counts", Map.of("open", counts[0], "opened", counts[1], "lost", counts[2], "copies", counts[3]));
        part.put("boxes", boxesOut);
        return part;
    }

    /** Where a serial stands now: "lost" (waits for /lootbox), "open" (out there), "used" (opened or replaced) or "unknown". */
    public String status(String serial) {
        if (lost.containsKey(serial)) {
            return "lost";
        }
        if (open.containsKey(serial)) {
            return "open";
        }
        return used.containsKey(serial) ? "used" : "unknown";
    }

    /** Lost boxes not replaced yet, per box id. */
    public Map<String, Integer> lostPerBox() {
        Map<String, Integer> n = new HashMap<>();
        lost.values().forEach(i -> n.merge(i.box(), 1, Integer::sum));
        return n;
    }
}
