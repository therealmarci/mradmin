package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.jspecify.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The resource pack of the special items - the Christmas items and the loot boxes (events.resource-pack): MRadmin
 * builds it itself (only own files under the
 * namespace "mradmin" - players' own resource packs keep working, nothing of vanilla is replaced), serves it at
 * {@code <web.public-url>/api/festive/pack/<sha1>} and sends it to every player on join as a required pack (declining
 * means no playing). The pictures are 16x16 pixel art in the plugin; an admin can replace each in the web (saved in
 * plugins/MRadmin/festive-items/&lt;id&gt;.png). Needs the web interface with a public address - without, the items
 * stay plain heads with a picture. Main thread except {@link #bytes()} / {@link #hash()}.
 */
public final class FestivePack implements Listener {

    public static final UUID PACK_ID = UUID.nameUUIDFromBytes("mradmin-festive-pack".getBytes(StandardCharsets.UTF_8));
    /** largest upload in bytes */
    public static final int MAX_SPRITE = 64 * 1024;

    private final MRAdmin plugin;
    private final File folder;
    private volatile byte[] zip;
    private volatile String hash;
    private long lastWarning;

    public FestivePack(MRAdmin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "festive-items");
    }

    /** The model id of an item in the pack. */
    public static String model(FestiveItems.Kind kind) {
        return model(kind.id());
    }

    /** The model id of a picture in the pack (Christmas item id or lootbox_&lt;tier&gt;). */
    public static String model(String id) {
        return "festive_" + id;
    }

    /** All pictures in the pack: the Christmas items and the three loot boxes. */
    public static java.util.List<String> ids() {
        java.util.List<String> ids = new java.util.ArrayList<>();
        FestiveItems.KINDS.forEach(k -> ids.add(k.id()));
        for (int tier = 1; tier <= at.marcelr.mradmin.events.Lootboxes.TIERS; tier++) {
            ids.add(at.marcelr.mradmin.events.Lootboxes.spriteId(tier));
        }
        return ids;
    }

    /** Whether the pack is switched on and can be delivered (web interface with a public address). */
    public boolean active() {
        var web = plugin.settings().web();
        return plugin.settings().events().resourcePack() && web.enabled() && !web.publicUrl().isBlank();
    }

    /** Why the pack cannot be delivered: "off", "no-web", "no-url" or null when it works. */
    public @Nullable String problem() {
        var web = plugin.settings().web();
        if (!plugin.settings().events().resourcePack()) {
            return "off";
        }
        if (!web.enabled()) {
            return "no-web";
        }
        return web.publicUrl().isBlank() ? "no-url" : null;
    }

    // ------------------------------------------------------------------ pictures

    private File custom(String id) {
        return new File(folder, id + ".png");
    }

    public boolean customSprite(FestiveItems.Kind kind) {
        return customSprite(kind.id());
    }

    public boolean customSprite(String id) {
        return custom(id).isFile();
    }

    public byte[] sprite(FestiveItems.Kind kind) {
        return sprite(kind.id());
    }

    /** The picture of an item: the uploaded one or the pixel art of the plugin. */
    public byte[] sprite(String id) {
        File file = custom(id);
        try {
            if (file.isFile()) {
                return Files.readAllBytes(file.toPath());
            }
            try (InputStream in = plugin.getResource("festive/" + id + ".png")) {
                return in == null ? new byte[0] : in.readAllBytes();
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not read the picture of " + id + ": " + e.getMessage());
            return new byte[0];
        }
    }

    /**
     * Sets the picture of an item (null = back to the pixel art of the plugin) and sends the new pack to everyone
     * online. @return an error key, or null
     */
    public @Nullable String setSprite(String id, byte @Nullable [] png) {
        File file = custom(id);
        try {
            if (png == null) {
                Files.deleteIfExists(file.toPath());
            } else {
                String error = check(png);
                if (error != null) {
                    return error;
                }
                Files.createDirectories(folder.toPath());
                Files.write(file.toPath(), png);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save the picture of " + id + ": " + e.getMessage());
            return "server";
        }
        rebuild();
        for (Player player : Bukkit.getOnlinePlayers()) {
            send(player);
        }
        return null;
    }

    /** A picture must be a square PNG of 16, 32, 64, 128 or 256 pixels. */
    static @Nullable String check(byte[] png) {
        if (png.length > MAX_SPRITE) {
            return "festive-sprite-too-large";
        }
        if (png.length < 8 || (png[0] & 0xFF) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G') {
            return "festive-sprite-invalid";
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            if (image == null) {
                return "festive-sprite-invalid";
            }
            int w = image.getWidth();
            if (w != image.getHeight() || w < 16 || w > 256 || Integer.bitCount(w) != 1) {
                return "festive-sprite-size";
            }
        } catch (IOException e) {
            return "festive-sprite-invalid";
        }
        return null;
    }

    // ------------------------------------------------------------------ the pack

    /** The pack as a zip file (built on first use). */
    public byte[] bytes() {
        if (zip == null) {
            rebuild();
        }
        return zip;
    }

    /** SHA-1 of the pack, as the game wants it. */
    public String hash() {
        if (hash == null) {
            rebuild();
        }
        return hash;
    }

    /** Builds the pack anew (after a picture changed or when MRadmin starts). */
    public synchronized void rebuild() {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream z = new ZipOutputStream(out)) {
                int format = format();
                JsonObject p = new JsonObject();
                p.addProperty("description", "Special items of the server (MRadmin)");
                p.addProperty("min_format", format);
                p.addProperty("max_format", format);
                JsonObject meta = new JsonObject();
                meta.add("pack", p);
                put(z, "pack.mcmeta", meta.toString().getBytes(StandardCharsets.UTF_8));
                for (String id : ids()) {
                    String name = model(id);
                    put(z, "assets/mradmin/items/" + name + ".json", ("{\"model\":{\"type\":\"minecraft:model\",\"model\":\"mradmin:item/"
                            + name + "\"}}").getBytes(StandardCharsets.UTF_8));
                    put(z, "assets/mradmin/models/item/" + name + ".json", ("{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"mradmin:item/"
                            + name + "\"}}").getBytes(StandardCharsets.UTF_8));
                    put(z, "assets/mradmin/textures/item/" + name + ".png", sprite(id));
                }
            }
            byte[] bytes = out.toByteArray();
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
            zip = bytes;
        } catch (Exception e) {
            plugin.getLogger().warning("Could not build the resource pack of the special items: " + e.getMessage());
            zip = new byte[0];
            hash = "";
        }
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        // a fixed time, so the same pictures always give the same pack (and hash - players keep it cached)
        entry.setTime(0);
        z.putNextEntry(entry);
        z.write(data);
        z.closeEntry();
    }

    /** The resource pack format of this Minecraft version (from the server's own version.json). */
    private static int format() throws IOException {
        try (InputStream in = Bukkit.getServer().getClass().getClassLoader().getResourceAsStream("version.json")) {
            if (in == null) {
                throw new IOException("version.json not in the server");
            }
            JsonObject version = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            return version.getAsJsonObject("pack_version").get("resource_major").getAsInt();
        }
    }

    // ------------------------------------------------------------------ players

    /** The address of the pack, or null when it cannot be delivered. */
    public @Nullable String url() {
        return active() ? plugin.settings().web().publicUrl() + "/api/festive/pack/" + hash() : null;
    }

    /** Sends the pack to a player (required - declining means no playing). */
    public void send(Player player) {
        String url = url();
        if (url == null || hash().isEmpty()) {
            return;
        }
        var messages = plugin.messages();
        var request = ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(PACK_ID, URI.create(url), hash()))
                .required(true)
                .replace(false)
                .prompt(messages.as(player, () -> messages.get("festive-pack-prompt")))
                .build();
        player.sendResourcePacks(request);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        send(event.getPlayer());
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!PACK_ID.equals(event.getID())) {
            return;
        }
        Player player = event.getPlayer();
        switch (event.getStatus()) {
            case DECLINED -> player.kick(plugin.messages().as(player, () -> plugin.messages().get("festive-pack-declined")));
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> {
                long now = System.currentTimeMillis();
                if (now - lastWarning > 60_000) {
                    lastWarning = now;
                    plugin.getLogger().warning("Player " + player.getName() + " could not load the resource pack of the special items ("
                            + event.getStatus() + ") - can players reach " + url() + "? (web.public-url, reverse proxy)");
                }
            }
            default -> {
            }
        }
    }
}
