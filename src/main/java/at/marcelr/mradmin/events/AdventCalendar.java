package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.api.WebItems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Advent calendar: 24 doors, each with a text and up to {@link #MAX_ITEMS} items (edited in the web under
 * Content -> Festive events -> Advent calendar). The web only shows them; players collect the items in game with
 * /adventkalender - from the day of the door, catching up until the 6th of January, each door once per player.
 * Doors in the storage "advent" (items as Paper's item bytes), collected doors in "advent-claimed" (per Christmas
 * year, so the next year starts fresh). Main thread only.
 */
public final class AdventCalendar {

    public static final int DOORS = 24;
    public static final int MAX_ITEMS = 9;
    private static final String STORE = "advent";
    private static final String CLAIMED = "advent-claimed";

    /** A door: text (MiniMessage-free Markdown for the web, plain in game) and items. */
    public record Door(String text, List<ItemStack> items) {
    }

    /** Result of collecting a door. */
    public enum Claim { OK, CLOSED, TAKEN, EMPTY, FULL, OFF }

    private final MRAdmin plugin;
    private final Door[] doors = new Door[DOORS];
    private int claimedYear;
    private final Map<UUID, Set<Integer>> claimed = new HashMap<>();

    public AdventCalendar(MRAdmin plugin) {
        this.plugin = plugin;
        for (int i = 0; i < DOORS; i++) {
            doors[i] = new Door("", List.of());
        }
    }

    /** Reads both stores (while enabling). */
    public void load() {
        try {
            String text = plugin.storage().loadState(STORE);
            if (text != null && !text.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(text);
                for (int i = 0; i < DOORS; i++) {
                    ConfigurationSection s = y.getConfigurationSection("doors." + (i + 1));
                    if (s == null) {
                        continue;
                    }
                    List<ItemStack> items = new ArrayList<>();
                    for (String encoded : s.getStringList("items")) {
                        try {
                            items.add(ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded)));
                        } catch (RuntimeException e) {
                            plugin.getLogger().warning("Advent calendar: an item of door " + (i + 1) + " cannot be read, skipped.");
                        }
                    }
                    doors[i] = new Door(s.getString("text", ""), List.copyOf(items));
                }
            }
            String c = plugin.storage().loadState(CLAIMED);
            if (c != null && !c.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(c);
                claimedYear = y.getInt("year");
                ConfigurationSection players = y.getConfigurationSection("players");
                if (players != null) {
                    for (String id : players.getKeys(false)) {
                        claimed.put(UUID.fromString(id), new HashSet<>(players.getIntegerList(id)));
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not read the Advent calendar: " + e.getMessage());
        }
    }

    public Door door(int n) {
        return doors[n - 1];
    }

    /** The doors for the web editor: text and items as the item editor knows them. */
    public List<Map<String, Object>> editorView() {
        WebItems codec = plugin.modules().items();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Door d : doors) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("text", d.text());
            o.put("items", d.items().stream().map(codec::describe).toList());
            out.add(o);
        }
        return out;
    }

    /** What the open start page may show: open doors with text and items, closed doors empty. */
    public List<Map<String, Object>> publicView(LocalDate today) {
        int open = WinterCalendar.openDoors(today);
        WebItems codec = plugin.modules().items();
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < DOORS; i++) {
            Map<String, Object> o = new LinkedHashMap<>();
            boolean visible = i < open;
            o.put("text", visible ? doors[i].text() : "");
            o.put("items", visible ? doors[i].items().stream().map(codec::describe).toList() : List.of());
            out.add(o);
        }
        return out;
    }

    /**
     * Saves all doors from the editor (24 entries {text, items}); items are built and checked by the item codec.
     * @throws IllegalArgumentException with an error key if an item is not valid
     */
    @SuppressWarnings("unchecked")
    public void save(List<Map<String, Object>> raw) {
        WebItems codec = plugin.modules().items();
        Door[] next = new Door[DOORS];
        for (int i = 0; i < DOORS; i++) {
            Map<String, Object> d = i < raw.size() ? raw.get(i) : Map.of();
            String text = d.get("text") instanceof String s ? s.replace("\r\n", "\n").strip() : "";
            if (text.length() > 600) {
                text = text.substring(0, 600);
            }
            List<ItemStack> items = new ArrayList<>();
            if (d.get("items") instanceof List<?> list) {
                for (Object o : list) {
                    if (o instanceof Map<?, ?> m && items.size() < MAX_ITEMS) {
                        items.add(codec.build((Map<String, Object>) m));
                    }
                }
            }
            next[i] = new Door(text, List.copyOf(items));
        }
        System.arraycopy(next, 0, doors, 0, DOORS);
        YamlConfiguration y = new YamlConfiguration();
        for (int i = 0; i < DOORS; i++) {
            y.set("doors." + (i + 1) + ".text", doors[i].text());
            y.set("doors." + (i + 1) + ".items", doors[i].items().stream()
                    .map(item -> Base64.getEncoder().encodeToString(item.serializeAsBytes())).toList());
        }
        plugin.storage().saveState(STORE, y.saveToString());
    }

    /** Whether the calendar runs today (winter look not off, in the time of the doors). */
    public boolean open(LocalDate today) {
        return !"none".equals(plugin.settings().events().winterMode()) && WinterCalendar.openDoors(today) > 0;
    }

    /** Doors the player has collected this Christmas. */
    public Set<Integer> claimed(UUID player, LocalDate today) {
        rollYear(today);
        return Set.copyOf(claimed.getOrDefault(player, Set.of()));
    }

    /** Collects a door: all items into the inventory or nothing (never dropped). */
    public Claim claim(Player player, int n, LocalDate today) {
        if (!open(today)) {
            return Claim.OFF;
        }
        if (n < 1 || n > WinterCalendar.openDoors(today)) {
            return Claim.CLOSED;
        }
        rollYear(today);
        Set<Integer> mine = claimed.computeIfAbsent(player.getUniqueId(), k -> new HashSet<>());
        if (mine.contains(n)) {
            return Claim.TAKEN;
        }
        List<ItemStack> items = doors[n - 1].items();
        if (items.isEmpty()) {
            return Claim.EMPTY;
        }
        // a loot box needs a slot of its own (each has its own serial)
        int needed = items.stream().mapToInt(i -> plugin.lootboxes().tierOf(i) > 0 ? Math.max(1, i.getAmount()) : 1).sum();
        if (free(player) < needed) {
            return Claim.FULL;
        }
        // loot boxes get their serial now
        for (ItemStack item : plugin.lootboxes().handOut(items, player, "advent " + n)) {
            player.getInventory().addItem(item);
        }
        mine.add(n);
        saveClaimed();
        return Claim.OK;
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

    private void rollYear(LocalDate today) {
        int year = WinterCalendar.christmasYear(today);
        if (year != claimedYear) {
            claimedYear = year;
            claimed.clear();
        }
    }

    private void saveClaimed() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("year", claimedYear);
        claimed.forEach((id, doorsTaken) -> y.set("players." + id, doorsTaken.stream().sorted().toList()));
        plugin.storage().saveState(CLAIMED, y.saveToString());
    }
}
