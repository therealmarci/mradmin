package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.FoodProperties;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.Skull;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Christmas items of the festive events: player heads with a picture; with the resource pack of MRadmin
 * ({@link FestivePack}) they show their own pixel art instead. The foods (gingerbread,
 * candy cane, Christmas cookie, chocolate Santa, mandarin, peanuts) are eaten like a golden carrot, the punch is drunk
 * (effects set in the web, the empty bottle stays); none of them can be placed (they would turn into a plain head).
 * The decoration can be placed and gives exactly itself back when broken. Each item carries its
 * id ({@code mradmin:festive_item}); pictures can be changed in the web (storage "festive-items") - items players
 * already have are brought up to date when they join. Names and lines in the server language. Main thread only.
 */
public final class FestiveItems implements Listener {

    /** How an item is used. */
    public enum Use { FOOD, DRINK, DECO }

    /** One item: id, default picture (hash on Mojang's texture server), how it is used. */
    public record Kind(String id, String texture, Use use) {
        /** eaten or drunk (cannot be placed) */
        public boolean food() {
            return use != Use.DECO;
        }

        public boolean drink() {
            return use == Use.DRINK;
        }
    }

    /** One effect of a drink. */
    public record Effect(String type, int level, int seconds) {
    }

    public static final int MAX_EFFECTS = 6;
    /** the effects of the punch until changed in the web */
    public static final List<Effect> DEFAULT_EFFECTS = List.of(
            new Effect("minecraft:regeneration", 1, 10), new Effect("minecraft:speed", 1, 60));

    public static final List<Kind> KINDS = List.of(
            new Kind("lebkuchen", "9012d8efb125cef68861f1f50ca6f4df8122c3cfe9a24a4a53131fcf66569c47", Use.FOOD),
            new Kind("zuckerstange", "ff0b5b03fe186220d1e8cf31cb15800b324434fe31c86d426004b7ce01de805", Use.FOOD),
            new Kind("weihnachtskeks", "a180c74229690a59f950dd282325d389fd88a13db669ab29bb500b8bd346e9ef", Use.FOOD),
            new Kind("schokonikolaus", "a7989fd3a59b6cc9e8337f5c2e67132fa0b2eb18bac7bbbfa52eb931b0e419fe", Use.FOOD),
            new Kind("mandarine", "b29751d12c4ee6e0d949105682b2e78dd86898d3de30d7f196dbf632cb6be91d", Use.FOOD),
            new Kind("erdnuesse", "126d62f7b57d3026a0fe0916615e7396f3a4b0ef0a5a99ce759c9cc117e38f9d", Use.FOOD),
            new Kind("punsch", "929644137c409ea1de72e6577c010a74ad2e423746f6d825bc7d15c5f786f79e", Use.DRINK),
            new Kind("deko", "54f05be62e6d925ff236da81eab4e4e73eb954a8226f35e2f8bcf7d0ced59681", Use.DECO));

    private static final String STORE = "festive-items";
    /** like a golden carrot */
    private static final int NUTRITION = 6;
    private static final float SATURATION = 14.4f;
    /** a drink fills little, but can always be drunk */
    private static final int DRINK_NUTRITION = 2;
    private static final float DRINK_SATURATION = 2.4f;

    private final MRAdmin plugin;
    private final NamespacedKey key;
    /** the Christmas year a decoration was given out in (stays on the item - a collectible of that year) */
    private final NamespacedKey yearKey;
    private final Map<String, String> textures = new LinkedHashMap<>();
    /** drink id -> its effects (only the ones changed in the web) */
    private final Map<String, List<Effect>> effects = new LinkedHashMap<>();
    private boolean loaded;

    public FestiveItems(MRAdmin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "festive_item");
        this.yearKey = new NamespacedKey(plugin, "festive_year");
    }

    public static @Nullable Kind kind(String id) {
        for (Kind k : KINDS) {
            if (k.id().equalsIgnoreCase(id)) {
                return k;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ pictures

    /** The picture of an item (hash on textures.minecraft.net): the one set in the web or the default. */
    public String texture(Kind kind) {
        load();
        return textures.getOrDefault(kind.id(), kind.texture());
    }

    /** Sets the picture of an item (null = back to the default). */
    public void setTexture(Kind kind, @Nullable String hash) {
        load();
        if (hash == null || hash.equals(kind.texture())) {
            textures.remove(kind.id());
        } else {
            textures.put(kind.id(), hash);
        }
        store();
    }

    /** The effects of a drink: the ones set in the web or the default. */
    public List<Effect> effects(Kind kind) {
        load();
        return effects.getOrDefault(kind.id(), DEFAULT_EFFECTS);
    }

    /**
     * Sets the effects of a drink (null = back to the default). @throws IllegalArgumentException with an error key
     * if an effect is not valid
     */
    public void setEffects(Kind kind, @Nullable List<Effect> list) {
        load();
        if (list == null) {
            effects.remove(kind.id());
        } else {
            if (list.size() > MAX_EFFECTS) {
                throw new IllegalArgumentException("festive-effect-invalid");
            }
            for (Effect e : list) {
                if (effectType(e.type()) == null || e.level() < 1 || e.level() > 10 || e.seconds() < 1 || e.seconds() > 600) {
                    throw new IllegalArgumentException("festive-effect-invalid");
                }
            }
            effects.put(kind.id(), List.copyOf(list));
        }
        store();
    }

    private static org.bukkit.potion.@Nullable PotionEffectType effectType(String id) {
        net.kyori.adventure.key.Key key;
        try {
            key = net.kyori.adventure.key.Key.key(id);
        } catch (RuntimeException e) {
            return null;
        }
        return io.papermc.paper.registry.RegistryAccess.registryAccess()
                .getRegistry(io.papermc.paper.registry.RegistryKey.MOB_EFFECT).get(key);
    }

    private void store() {
        YamlConfiguration y = new YamlConfiguration();
        textures.forEach((id, h) -> y.set("textures." + id, h));
        effects.forEach((id, list) -> y.set("effects." + id, list.stream()
                .map(e -> Map.of("type", e.type(), "level", e.level(), "seconds", e.seconds())).toList()));
        plugin.storage().saveState(STORE, y.saveToString());
        for (Player player : Bukkit.getOnlinePlayers()) {
            refresh(player);
        }
    }

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            String text = plugin.storage().loadState(STORE);
            if (text != null && !text.isBlank()) {
                YamlConfiguration y = new YamlConfiguration();
                y.loadFromString(text);
                var section = y.getConfigurationSection("textures");
                if (section != null) {
                    for (String id : section.getKeys(false)) {
                        textures.put(id, section.getString(id));
                    }
                }
                var drinks = y.getConfigurationSection("effects");
                if (drinks != null) {
                    for (String id : drinks.getKeys(false)) {
                        List<Effect> list = new java.util.ArrayList<>();
                        for (Map<?, ?> m : drinks.getMapList(id)) {
                            list.add(new Effect(String.valueOf(m.get("type")), m.get("level") instanceof Number n ? n.intValue() : 1,
                                    m.get("seconds") instanceof Number n ? n.intValue() : 10));
                        }
                        effects.put(id, List.copyOf(list));
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not read the festive items: " + e.getMessage());
        }
    }

    /**
     * Reads a picture from what an admin pasted: a texture URL (…/texture/&lt;hash&gt;), the hash itself or the
     * base64 "value" of a head. @return the hash, or null if none is in it
     */
    public static @Nullable String parseTexture(String input) {
        String text = input == null ? "" : input.trim();
        if (text.startsWith("ey")) {
            try {
                text = new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        var m = java.util.regex.Pattern.compile("(?:texture/)?([0-9a-f]{40,80})").matcher(text.toLowerCase(java.util.Locale.ROOT));
        return m.find() ? m.group(1) : null;
    }

    // ------------------------------------------------------------------ items

    /** A new stack of an item. */
    public ItemStack create(Kind kind, int amount) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD, Math.clamp(amount, 1, 64));
        if (!kind.food()) {
            int year = WinterCalendar.christmasYear(plugin.festiveDate().today());
            item.editMeta(meta -> meta.getPersistentDataContainer().set(yearKey, PersistentDataType.INTEGER, year));
        }
        apply(item, kind);
        return item;
    }

    /** The id of a Christmas item, or null. */
    public @Nullable String idOf(@Nullable ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    /** Picture, name, lines, id and (for foods) the eating of a kind onto an item. */
    private void apply(ItemStack item, Kind kind) {
        String hash = texture(kind);
        var messages = plugin.messages();
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        // the same profile for the same picture, so the items stack
        PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(("mradmin-festive:" + kind.id() + ":" + hash)
                .getBytes(StandardCharsets.UTF_8)), "MRadmin");
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + hash + "\"}}}";
        profile.setProperty(new ProfileProperty("textures", Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8))));
        meta.setPlayerProfile(profile);
        Integer year = meta.getPersistentDataContainer().get(yearKey, PersistentDataType.INTEGER);
        String server = plugin.settings().branding().name();
        var tags = net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.resolver(
                at.marcelr.mradmin.Messages.tag("year", year != null ? year : WinterCalendar.christmasYear(plugin.festiveDate().today())),
                at.marcelr.mradmin.Messages.tag("server", server.isBlank() ? "Minecraft" : server));
        net.kyori.adventure.text.Component name = messages.server(() -> messages.item("festive-item-" + kind.id(), tags));
        meta.itemName(name);
        // a player head shows "<profile name>'s Head" instead of its item name - only a custom name wins over that
        meta.customName(name.decorationIfAbsent(net.kyori.adventure.text.format.TextDecoration.ITALIC,
                net.kyori.adventure.text.format.TextDecoration.State.FALSE));
        meta.lore(messages.server(() -> messages.lore("festive-item-" + kind.id() + "-lore", tags)));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, kind.id());
        item.setItemMeta(meta);
        // own picture from the resource pack of MRadmin - without it the head with its picture
        if (plugin.festivePack().active()) {
            item.setData(DataComponentTypes.ITEM_MODEL, net.kyori.adventure.key.Key.key("mradmin", FestivePack.model(kind)));
        } else {
            item.resetData(DataComponentTypes.ITEM_MODEL);
        }
        if (kind.drink()) {
            List<org.bukkit.potion.PotionEffect> potions = new java.util.ArrayList<>();
            for (Effect e : effects(kind)) {
                var type = effectType(e.type());
                if (type != null) {
                    potions.add(new org.bukkit.potion.PotionEffect(type, e.seconds() * 20, e.level() - 1));
                }
            }
            item.setData(DataComponentTypes.FOOD, FoodProperties.food().nutrition(DRINK_NUTRITION).saturation(DRINK_SATURATION)
                    .canAlwaysEat(true).build());
            item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable()
                    .animation(io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation.DRINK)
                    .sound(net.kyori.adventure.key.Key.key("minecraft:entity.generic.drink"))
                    .hasConsumeParticles(false)
                    .effects(potions.isEmpty() ? List.of() : List.of(
                            io.papermc.paper.datacomponent.item.consumable.ConsumeEffect.applyStatusEffects(potions, 1f)))
                    .build());
            item.setData(DataComponentTypes.USE_REMAINDER,
                    io.papermc.paper.datacomponent.item.UseRemainder.useRemainder(new ItemStack(Material.GLASS_BOTTLE)));
        } else if (kind.food()) {
            item.setData(DataComponentTypes.FOOD, FoodProperties.food().nutrition(NUTRITION).saturation(SATURATION).build());
            item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable().build());
        }
    }

    /** Brings the Christmas items of a player up to date (picture or texts changed in the meantime). */
    public void refresh(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            String id = idOf(item);
            Kind kind = id == null ? null : kind(id);
            if (kind != null) {
                apply(item, kind);
            }
        }
    }

    // ------------------------------------------------------------------ in the world

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
    }

    /** Foods cannot be placed; the decoration remembers what it is. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        String id = idOf(event.getItemInHand());
        Kind kind = id == null ? null : kind(id);
        if (kind == null) {
            return;
        }
        if (kind.food()) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "festive-item-no-place");
            return;
        }
        if (event.getBlockPlaced().getState() instanceof Skull skull) {
            skull.getPersistentDataContainer().set(key, PersistentDataType.STRING, kind.id());
            Integer year = event.getItemInHand().getItemMeta().getPersistentDataContainer().get(yearKey, PersistentDataType.INTEGER);
            if (year != null) {
                skull.getPersistentDataContainer().set(yearKey, PersistentDataType.INTEGER, year);
            }
            skull.update(true, false);
        }
    }

    /** A placed decoration gives exactly itself back. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent event) {
        if (!(event.getBlockState() instanceof Skull skull)) {
            return;
        }
        String id = skull.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        Kind kind = id == null ? null : kind(id);
        if (kind == null) {
            return;
        }
        Integer year = skull.getPersistentDataContainer().get(yearKey, PersistentDataType.INTEGER);
        for (Item drop : event.getItems()) {
            if (drop.getItemStack().getType() == Material.PLAYER_HEAD) {
                ItemStack item = new ItemStack(Material.PLAYER_HEAD, drop.getItemStack().getAmount());
                if (year != null) {
                    item.editMeta(meta -> meta.getPersistentDataContainer().set(yearKey, PersistentDataType.INTEGER, year));
                }
                apply(item, kind);
                drop.setItemStack(item);
            }
        }
    }

    /** Whether a block is a placed Christmas decoration. */
    public boolean isDecoration(Block block) {
        return block.getState() instanceof Skull skull && skull.getPersistentDataContainer().has(key);
    }
}
