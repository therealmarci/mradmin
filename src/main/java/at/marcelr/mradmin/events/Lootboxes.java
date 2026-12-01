package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Messages;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.api.WebItems;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Loot boxes (Content -> Loot boxes, all year round): three boxes - tier 1 (common) to tier 3 (epic) - each with its
 * own pool of items with weights; a right click opens a box and draws {@code draws} items from its pool (with
 * repeats, chance = weight / sum of weights).
 *
 * <p>Protection against abuse: every box that MRadmin hands out (team command, Advent calendar, a box drawn from
 * another box) gets a serial number ({@code mradmin:lootbox_serial}) that MRadmin writes down. A serial opens only
 * once; a box with an unknown or already used serial (copied in creative mode, duplicated with a bug) is refused, taken
 * away and reported to the team. Boxes cannot be opened in creative or spectator mode or in admin mode. Handing out,
 * opening (with what came out) and refused copies go into MRadmin's log (Discord events lootbox-given, -opened,
 * -copy) and into the evaluation of the web page (storage "lootbox-log", kept lootbox.log-days).
 *
 * <p>Storage: "lootboxes" (the three boxes, items as Paper's item bytes), "lootbox-serials" (issued serials:
 * tier, opened). Main thread only.
 */
public final class Lootboxes implements Listener {

    public static final int TIERS = 3;
    public static final int MAX_POOL = 45;
    public static final int MAX_DRAWS = 9;
    public static final int MAX_WEIGHT = 100_000;
    private static final String STORE = "lootboxes";
    private static final String SERIALS = "lootbox-serials";
    private static final String LOG = "lootbox-log";
    /** most rows kept in the evaluation, whatever lootbox.log-days says */
    private static final int MAX_LOG = 20_000;
    /** default head pictures per tier (wooden, iron, golden chest) - used without the resource pack */
    private static final String[] TEXTURES = {
            "8a362506d054f5ad9635d4dc389bfbf5fcd66c3ca3313f5e4ffbe2bc269dbfe1",
            "7284dc0984f4fe5dd54fcbb38bddf6f1848f0ef612176754f975abc8c97e1249",
            "d1d0c7b40510b154b7464dfb2ccf0bd3f791bb2de3f3e0425bf0bb963f84b033"};
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    /** One possible prize: the item and its weight. */
    public record Entry(ItemStack item, int weight) {
    }

    /** A box: own name (empty = default text), description, on/off, items per opening, pool. */
    public record Box(String name, String description, boolean enabled, int draws, List<Entry> pool) {
        public int totalWeight() {
            return pool.stream().mapToInt(Entry::weight).sum();
        }
    }

    /** A row of the evaluation: give, open or copy. */
    public record LogRow(long at, String kind, int tier, String serial, UUID player, String playerName, String by,
                         List<String> items) {
    }

    private final MRAdmin plugin;
    private final NamespacedKey tierKey;
    private final NamespacedKey serialKey;
    private final Box[] boxes = new Box[TIERS];
    /** serial -> tier (issued, not opened yet) */
    private final Map<String, Integer> open = new HashMap<>();
    /** serial -> time it was opened (kept lootbox.log-days, then forgotten - an old copy is still unknown) */
    private final Map<String, Long> used = new HashMap<>();
    private final List<LogRow> log = new ArrayList<>();
    /** player -> time of the last notice about many openings */
    private final Map<UUID, Long> burstNoticed = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    private boolean dirtyLog;

    public Lootboxes(MRAdmin plugin) {
        this.plugin = plugin;
        this.tierKey = new NamespacedKey(plugin, "lootbox");
        this.serialKey = new NamespacedKey(plugin, "lootbox_serial");
        for (int i = 0; i < TIERS; i++) {
            boxes[i] = new Box("", "", true, 1, List.of());
        }
    }

    /** The id of a tier's picture in the resource pack. */
    public static String spriteId(int tier) {
        return "lootbox_" + tier;
    }

    public static String defaultTexture(int tier) {
        return TEXTURES[tier - 1];
    }

    // ------------------------------------------------------------------ storage

    /** Reads the stores (while enabling) and saves the log now and then. */
    public void load() {
        try {
            String text = plugin.storage().loadState(STORE);
            if (text != null && !text.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(text);
                for (int t = 1; t <= TIERS; t++) {
                    ConfigurationSection s = y.getConfigurationSection("boxes." + t);
                    if (s == null) {
                        continue;
                    }
                    List<Entry> pool = new ArrayList<>();
                    for (Map<?, ?> m : s.getMapList("pool")) {
                        try {
                            ItemStack item = ItemStack.deserializeBytes(Base64.getDecoder().decode(String.valueOf(m.get("item"))));
                            int weight = m.get("weight") instanceof Number n ? n.intValue() : 1;
                            pool.add(new Entry(item, Math.clamp(weight, 1, MAX_WEIGHT)));
                        } catch (RuntimeException e) {
                            plugin.getLogger().warning("Loot box " + t + ": an item of the pool cannot be read, skipped.");
                        }
                    }
                    boxes[t - 1] = new Box(s.getString("name", ""), s.getString("description", ""), s.getBoolean("enabled", true),
                            Math.clamp(s.getInt("draws", 1), 1, MAX_DRAWS), List.copyOf(pool));
                }
            }
            String serials = plugin.storage().loadState(SERIALS);
            if (serials != null && !serials.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(serials);
                ConfigurationSection o = y.getConfigurationSection("open");
                if (o != null) {
                    o.getKeys(false).forEach(k -> open.put(k, o.getInt(k)));
                }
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
                        log.add(new LogRow(((Number) m.get("at")).longValue(), String.valueOf(m.get("kind")),
                                ((Number) m.get("tier")).intValue(), String.valueOf(m.get("serial")),
                                UUID.fromString(String.valueOf(m.get("player"))), String.valueOf(m.get("name")),
                                String.valueOf(m.get("by")), List.copyOf(items)));
                    } catch (RuntimeException e) {
                        // a broken row is skipped
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not read the loot boxes: " + e.getMessage());
        }
        prune();
        Bukkit.getScheduler().runTaskTimer(plugin, this::flush, 20L * 60, 20L * 60);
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
            m.put("tier", r.tier());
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
        open.forEach((k, v) -> y.set("open." + k, v));
        used.forEach((k, v) -> y.set("used." + k, v));
        plugin.storage().saveState(SERIALS, y.saveToString());
    }

    private void prune() {
        long limit = System.currentTimeMillis() - plugin.settings().lootbox().logDays() * 86_400_000L;
        log.removeIf(r -> r.at() < limit);
        while (log.size() > MAX_LOG) {
            log.removeFirst();
        }
        used.values().removeIf(t -> t < limit);
    }

    // ------------------------------------------------------------------ boxes

    public Box box(int tier) {
        return boxes[tier - 1];
    }

    /** The boxes for the web editor: name, description, on/off, draws and the pool as the item editor knows it. */
    public List<Map<String, Object>> editorView() {
        WebItems codec = plugin.modules().items();
        List<Map<String, Object>> out = new ArrayList<>();
        for (int t = 1; t <= TIERS; t++) {
            Box b = boxes[t - 1];
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("tier", t);
            o.put("name", b.name());
            o.put("defaultName", plain(defaultName(t)));
            o.put("description", b.description());
            o.put("enabled", b.enabled());
            o.put("draws", b.draws());
            o.put("pool", b.pool().stream().map(e -> {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("item", codec.describe(e.item()));
                p.put("weight", e.weight());
                return p;
            }).toList());
            o.put("item", codec.describe(create(t)));
            o.put("customSprite", plugin.festivePack().customSprite(spriteId(t)));
            o.put("sprite", Integer.toHexString(java.util.Arrays.hashCode(plugin.festivePack().sprite(spriteId(t)))));
            out.add(o);
        }
        return out;
    }

    /**
     * Saves the three boxes from the editor ({tier, name, description, enabled, draws, pool: [{item, weight}]}).
     * @throws IllegalArgumentException with an error key if something is not valid
     */
    @SuppressWarnings("unchecked")
    public void save(List<Map<String, Object>> raw) {
        WebItems codec = plugin.modules().items();
        Box[] next = boxes.clone();
        for (Map<String, Object> b : raw) {
            int tier = b.get("tier") instanceof Number n ? n.intValue() : 0;
            if (tier < 1 || tier > TIERS) {
                throw new IllegalArgumentException("lootbox-invalid");
            }
            String name = b.get("name") instanceof String s ? s.strip() : "";
            String description = b.get("description") instanceof String s ? s.replace("\r\n", "\n").strip() : "";
            if (name.length() > 80 || description.length() > 300) {
                throw new IllegalArgumentException("lootbox-invalid");
            }
            int draws = b.get("draws") instanceof Number n ? n.intValue() : 1;
            if (draws < 1 || draws > MAX_DRAWS) {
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
                    pool.add(new Entry(codec.build((Map<String, Object>) item), weight.intValue()));
                }
            }
            next[tier - 1] = new Box(name, description, !Boolean.FALSE.equals(b.get("enabled")), draws, List.copyOf(pool));
        }
        System.arraycopy(next, 0, boxes, 0, TIERS);
        YamlConfiguration y = new YamlConfiguration();
        for (int t = 1; t <= TIERS; t++) {
            Box box = boxes[t - 1];
            String p = "boxes." + t + ".";
            y.set(p + "name", box.name());
            y.set(p + "description", box.description());
            y.set(p + "enabled", box.enabled());
            y.set(p + "draws", box.draws());
            y.set(p + "pool", box.pool().stream().map(e -> Map.of("item",
                    Base64.getEncoder().encodeToString(e.item().serializeAsBytes()), "weight", e.weight())).toList());
        }
        plugin.storage().saveState(STORE, y.saveToString());
        for (Player player : Bukkit.getOnlinePlayers()) {
            refresh(player);
        }
    }

    // ------------------------------------------------------------------ items

    /** The tier of a loot box item, or 0. */
    public int tierOf(@Nullable ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD || !item.hasItemMeta()) {
            return 0;
        }
        Integer tier = item.getItemMeta().getPersistentDataContainer().get(tierKey, PersistentDataType.INTEGER);
        return tier == null || tier < 1 || tier > TIERS ? 0 : tier;
    }

    public @Nullable String serialOf(@Nullable ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(serialKey, PersistentDataType.STRING);
    }

    /** A box of a tier without a serial (a template: for the web, the Advent calendar, a pool). */
    public ItemStack create(int tier) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        apply(item, tier);
        return item;
    }

    private Component defaultName(int tier) {
        return plugin.messages().server(() -> plugin.messages().item("lootbox-name-" + tier));
    }

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    /** Picture, name, lines and tier onto an item (the serial stays). */
    private void apply(ItemStack item, int tier) {
        Box box = boxes[tier - 1];
        var messages = plugin.messages();
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        String hash = TEXTURES[tier - 1];
        PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(("mradmin-lootbox:" + tier + ":" + hash)
                .getBytes(StandardCharsets.UTF_8)), "MRadmin");
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + hash + "\"}}}";
        profile.setProperty(new ProfileProperty("textures", Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8))));
        meta.setPlayerProfile(profile);
        Component name = box.name().isBlank() ? defaultName(tier)
                : messages.server(() -> messages.parse(box.name()));
        meta.itemName(name);
        // a player head shows "<profile name>'s Head" instead of its item name - only a custom name wins over that
        meta.customName(name.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        List<Component> lore = new ArrayList<>();
        Component gray = Component.empty().color(net.kyori.adventure.text.format.NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false);
        for (String line : box.description().split("\n")) {
            if (!line.isBlank()) {
                lore.add(gray.append(Component.text(line)));
            }
        }
        lore.addAll(messages.server(() -> messages.lore("lootbox-lore", Messages.tag("n", box.draws()))));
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
        meta.lore(lore);
        meta.getPersistentDataContainer().set(tierKey, PersistentDataType.INTEGER, tier);
        item.setItemMeta(meta);
        if (plugin.festivePack().active()) {
            item.setData(DataComponentTypes.ITEM_MODEL, net.kyori.adventure.key.Key.key("mradmin", FestivePack.model(spriteId(tier))));
        } else {
            item.resetData(DataComponentTypes.ITEM_MODEL);
        }
        // every box is unique (its serial) - one per slot
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
    }

    /** The name of an item as the game shows it (Minecraft names in the language of each player), with the amount. */
    private static Component nameComponent(ItemStack item) {
        Component name = item.hasItemMeta() && item.getItemMeta().hasCustomName() ? item.getItemMeta().customName() : item.effectiveName();
        if (name == null) {
            name = Component.translatable(item.translationKey());
        }
        return item.getAmount() > 1 ? Component.text(item.getAmount() + "× ").append(name) : name;
    }

    /** "2× Diamond" - for the evaluation and the log (plain text, English names of Minecraft). */
    public static String describe(ItemStack item) {
        Component name = item.hasItemMeta() && item.getItemMeta().hasCustomName() ? item.getItemMeta().customName()
                : item.effectiveName();
        String plain = name == null ? item.getType().name() : PlainTextComponentSerializer.plainText().serialize(name);
        return item.getAmount() > 1 ? item.getAmount() + "× " + plain : plain;
    }

    static String percent(int weight, int total) {
        if (total <= 0) {
            return "0 %";
        }
        double p = weight * 100.0 / total;
        String s = p >= 10 ? String.format(java.util.Locale.ROOT, "%.0f", p)
                : p >= 1 ? String.format(java.util.Locale.ROOT, "%.1f", p) : String.format(java.util.Locale.ROOT, "%.2f", p);
        return s.replace('.', ',') + " %";
    }

    /** Brings the boxes of a player up to date (name, lines, picture changed in the meantime). */
    public void refresh(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            int tier = tierOf(item);
            if (tier > 0) {
                apply(item, tier);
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
     * Turns a loot box template into a real box for a player: a new serial, written down and logged
     * ({@code by}: who gave it - a team member, "advent", "lootbox"). Other items come back unchanged.
     */
    public ItemStack issue(ItemStack template, UUID to, String toName, String by) {
        int tier = tierOf(template);
        if (tier == 0) {
            return template;
        }
        ItemStack item = template.clone();
        item.setAmount(1);
        String serial = newSerial();
        item.editMeta(meta -> meta.getPersistentDataContainer().set(serialKey, PersistentDataType.STRING, serial));
        apply(item, tier);
        open.put(serial, tier);
        record(new LogRow(System.currentTimeMillis(), "give", tier, serial, to, toName, by, List.of()));
        plugin.discord().log("lootbox-given", "player", toName, "box", plain(nameOf(tier)), "by", by, "serial", serial);
        return item;
    }

    /** Hands out items to a player: loot boxes one by one with a serial, the rest as they are. */
    public List<ItemStack> handOut(List<ItemStack> items, Player to, String by) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack item : items) {
            if (tierOf(item) > 0) {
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
    public void give(Player to, int tier, int amount, String by) {
        for (int i = 0; i < amount; i++) {
            ItemStack box = issue(create(tier), to.getUniqueId(), to.getName(), by);
            to.getInventory().addItem(box).values().forEach(rest -> to.getWorld().dropItemNaturally(to.getLocation(), rest));
        }
    }

    public Component nameOf(int tier) {
        Box box = boxes[tier - 1];
        return box.name().isBlank() ? defaultName(tier) : plugin.messages().server(() -> plugin.messages().parse(box.name()));
    }

    private void record(LogRow row) {
        log.add(row);
        dirtyLog = true;
    }

    // ------------------------------------------------------------------ opening

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        int tier = tierOf(item);
        if (tier == 0) {
            return;
        }
        event.setCancelled(true);
        event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        open(event.getPlayer(), event.getHand() == EquipmentSlot.OFF_HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND, tier);
    }

    /** A box cannot be placed (it would turn into a plain head). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (tierOf(event.getItemInHand()) > 0) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
    }

    private void open(Player player, EquipmentSlot hand, int tier) {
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
        Box box = boxes[tier - 1];
        if (!box.enabled() || box.pool().isEmpty()) {
            messages.send(player, "lootbox-closed");
            return;
        }
        ItemStack inHand = player.getInventory().getItem(hand);
        String serial = serialOf(inHand);
        if (serial == null || !open.containsKey(serial)) {
            // never handed out, or opened already: a copy - take it away and tell the team
            player.getInventory().setItem(hand, null);
            String known = serial == null ? "-" : serial;
            record(new LogRow(System.currentTimeMillis(), "copy", tier, known, player.getUniqueId(), player.getName(), "", List.of()));
            plugin.discord().log("lootbox-copy", "player", player.getName(), "box", plain(nameOf(tier)), "serial", known);
            plugin.push("lootbox", "lootbox-copy:" + player.getUniqueId(), "lootbox-copy", "/admin/content/lootboxes/log", null,
                    "player", player.getName(), "box", plain(nameOf(tier)), "serial", known);
            plugin.getLogger().warning(player.getName() + " tried to open a copied loot box (tier " + tier + ", serial " + known + ") - taken away.");
            messages.send(player, "lootbox-copy");
            return;
        }
        if (free(player) < box.draws()) {
            messages.send(player, "lootbox-full", Messages.tag("n", box.draws()));
            return;
        }
        // used up first, then the prizes - even if anything below fails, the serial cannot open twice
        open.remove(serial);
        used.put(serial, System.currentTimeMillis());
        saveSerials();
        if (inHand.getAmount() > 1) {
            inHand.setAmount(inHand.getAmount() - 1);
        } else {
            player.getInventory().setItem(hand, null);
        }
        List<ItemStack> prizes = new ArrayList<>();
        for (int i = 0; i < box.draws(); i++) {
            prizes.add(draw(box).clone());
        }
        List<ItemStack> given = handOut(prizes, player, "lootbox " + serial);
        given.forEach(p -> player.getInventory().addItem(p).values()
                .forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest)));
        List<String> names = given.stream().map(Lootboxes::describe).toList();
        record(new LogRow(System.currentTimeMillis(), "open", tier, serial, player.getUniqueId(), player.getName(), "", names));
        plugin.discord().log("lootbox-opened", "player", player.getName(), "box", plain(nameOf(tier)), "items",
                String.join(", ", names), "serial", serial);
        checkBurst(player);
        if (plugin.settings().lootbox().animation()) {
            new at.marcelr.mradmin.gui.LootboxMenu(plugin, player, nameOf(tier), box.pool().stream().map(Entry::item).toList(), given).start();
        } else {
            messages.send(player, "lootbox-opened", Messages.tag("items", String.join(", ", names)));
        }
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

    private ItemStack draw(Box box) {
        return pick(box).item();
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
            plugin.push("lootbox", null, "lootbox-burst", "/admin/content/lootboxes/log", null,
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

    // ------------------------------------------------------------------ evaluation

    /** The rows of the evaluation, newest first (filtered in the web). */
    public List<LogRow> rows() {
        List<LogRow> copy = new ArrayList<>(log);
        java.util.Collections.reverse(copy);
        return copy;
    }

    /** Boxes handed out and not opened yet, per tier. */
    public int[] unopened() {
        int[] n = new int[TIERS];
        open.values().forEach(t -> {
            if (t >= 1 && t <= TIERS) {
                n[t - 1]++;
            }
        });
        return n;
    }
}
