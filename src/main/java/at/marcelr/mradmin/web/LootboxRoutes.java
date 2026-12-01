package at.marcelr.mradmin.web;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.events.Lootboxes;
import at.marcelr.mradmin.storage.Storage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Loot boxes (Content -> Loot boxes, permission mradmin.lootbox): the boxes with a short status each, one box to edit,
 * and the history of handing out, opening, losing and replacing - searchable for everything (serial, player, item ...).
 *
 * <pre>
 *  GET    /api/lootboxes                            all boxes with their numbers + settings
 *  POST   /api/lootboxes {name, rarity}             create a box                        -> {id}
 *  GET    /api/lootboxes/box/{id}                   one box for the editor
 *  POST   /api/lootboxes/box/{id} {...}             save it
 *  DELETE /api/lootboxes/box/{id}                   delete it (not the standard boxes)
 *  GET    /api/lootboxes/box/{id}/sprite.png        picture in the resource pack
 *  POST   /api/lootboxes/box/{id}/sprite (raw PNG)  own picture (square, 16-256 px)
 *  DELETE /api/lootboxes/box/{id}/sprite            back to the picture of its rarity
 *  GET    /api/lootboxes/serials?box&amp;q&amp;state&amp;days  every box (serial number) with its status, at most 500
 *  GET    /api/lootboxes/serial/{serial}            one box with its whole history
 *  GET    /api/lootboxes/specials                   Christmas items and loot boxes for the item editor
 *                                                   (mradmin.lootbox or mradmin.events)
 * </pre>
 */
public final class LootboxRoutes {

    private static final int MAX_ROWS = 500;

    private final WebServer server;
    private final MRAdmin plugin;

    private LootboxRoutes(WebServer server) {
        this.server = server;
        this.plugin = server.plugin();
    }

    public static void register(WebServer server) {
        LootboxRoutes r = new LootboxRoutes(server);
        server.route("GET", "/api/lootboxes", r::list);
        server.route("POST", "/api/lootboxes", r::create);
        server.route("GET", "/api/lootboxes/box/{id}", r::box);
        server.route("POST", "/api/lootboxes/box/{id}", r::save);
        server.route("DELETE", "/api/lootboxes/box/{id}", r::delete);
        server.route("GET", "/api/lootboxes/box/{id}/sprite.png", r::sprite);
        server.route("POST", "/api/lootboxes/box/{id}/sprite", r::spriteSave);
        server.route("DELETE", "/api/lootboxes/box/{id}/sprite", r::spriteRemove);
        server.route("GET", "/api/lootboxes/serials", r::serialList);
        server.route("GET", "/api/lootboxes/serial/{serial}", r::serialOne);
        server.route("GET", "/api/lootboxes/specials", r::specials);
    }

    private void require(Http http) throws Http.WebException {
        if (!server.permissions().has(http.account().id(), Perms.LOOTBOX)) {
            throw new Http.WebException(403, "no-permission");
        }
    }

    private String id(Http http) throws Exception {
        String id = http.param("id");
        if (server.sync(() -> plugin.lootboxes().box(id)) == null) {
            throw new Http.WebException(404, "not-found");
        }
        return id;
    }

    private static String plain(net.kyori.adventure.text.Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    /** All boxes as tiles: name, rarity, picture, on/off, pool size and numbers from the history. */
    private void list(Http http) throws Exception {
        require(http);
        Map<String, Object> out = server.sync(() -> {
            var lb = plugin.lootboxes();
            Map<String, int[]> counts = new HashMap<>();
            Map<String, Long> last = new HashMap<>();
            for (Lootboxes.LogRow r : lb.rows()) {
                int[] c = counts.computeIfAbsent(r.box(), k -> new int[3]);
                switch (r.kind()) {
                    case "give", "replace" -> c[0]++;
                    case "open" -> c[1]++;
                    case "copy" -> c[2]++;
                    default -> {
                    }
                }
                last.merge(r.box(), r.at(), Math::max);
            }
            Map<String, Integer> unopened = lb.unopened();
            Map<String, Integer> lost = lb.lostPerBox();
            List<Map<String, Object>> boxes = new ArrayList<>();
            for (Lootboxes.Box b : lb.boxes()) {
                int[] c = counts.getOrDefault(b.id(), new int[3]);
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", b.id());
                o.put("title", plain(lb.nameOf(b.id())));
                o.put("rarity", b.rarity());
                o.put("enabled", b.enabled());
                o.put("standard", b.standard());
                o.put("pool", b.pool().size());
                o.put("draws", b.draws());
                o.put("sprite", Integer.toHexString(java.util.Arrays.hashCode(plugin.festivePack().sprite(Lootboxes.spriteId(b.id())))));
                o.put("given", c[0]);
                o.put("opened", c[1]);
                o.put("copies", c[2]);
                o.put("unopened", unopened.getOrDefault(b.id(), 0));
                o.put("lost", lost.getOrDefault(b.id(), 0));
                o.put("last", last.getOrDefault(b.id(), 0L));
                boxes.add(o);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("boxes", boxes);
            return result;
        });
        var s = plugin.settings().lootbox();
        String problem = plugin.festivePack().problem();
        out.put("settings", Map.of("enabled", s.enabled(), "logDays", s.logDays(), "burstCount", s.burstCount(),
                "burstMinutes", s.burstMinutes()));
        out.put("pack", Map.of("problem", problem == null ? "" : problem));
        out.put("maxBoxes", Lootboxes.MAX_BOXES);
        out.put("maxPool", Lootboxes.MAX_POOL);
        out.put("maxDraws", Lootboxes.MAX_DRAWS);
        http.json(200, out);
    }

    private void create(Http http) throws Exception {
        require(http);
        var body = http.body();
        String name = body.has("name") ? body.get("name").getAsString() : "";
        int rarity = body.has("rarity") ? body.get("rarity").getAsInt() : 1;
        String result = server.sync(() -> {
            try {
                return "ok:" + plugin.lootboxes().createBox(name, rarity);
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
        });
        if (!result.startsWith("ok:")) {
            throw new Http.WebException(400, result);
        }
        String id = result.substring(3);
        audit(http, "lootbox-create", id);
        http.json(200, Map.of("id", id));
    }

    private void box(Http http) throws Exception {
        require(http);
        String id = id(http);
        http.json(200, server.sync(() -> plugin.lootboxes().editorView(plugin.lootboxes().box(id))));
    }

    private void save(Http http) throws Exception {
        require(http);
        String id = id(http);
        Map<String, Object> body = http.bodyTree();
        String error = server.sync(() -> {
            try {
                plugin.lootboxes().save(id, body);
                return null;
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
        });
        if (error != null) {
            throw new Http.WebException(400, error);
        }
        audit(http, "lootbox", id);
        http.json(200, Map.of("ok", true));
    }

    private void delete(Http http) throws Exception {
        require(http);
        String id = id(http);
        String error = server.sync(() -> {
            try {
                plugin.lootboxes().deleteBox(id);
                return null;
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
        });
        if (error != null) {
            throw new Http.WebException(400, error);
        }
        audit(http, "lootbox-delete", id);
        http.json(200, Map.of("ok", true));
    }

    private void sprite(Http http) throws Exception {
        require(http);
        http.send(200, "image/png", plugin.festivePack().sprite(Lootboxes.spriteId(id(http))), "private, max-age=60");
    }

    private void spriteSave(Http http) throws Exception {
        require(http);
        String id = id(http);
        byte[] png = http.raw(at.marcelr.mradmin.events.FestivePack.MAX_SPRITE + 1);
        String error = server.sync(() -> plugin.festivePack().setSprite(Lootboxes.spriteId(id), png));
        if (error != null) {
            throw new Http.WebException(400, error);
        }
        audit(http, "lootbox-sprite", id);
        http.json(200, Map.of());
    }

    private void spriteRemove(Http http) throws Exception {
        require(http);
        String id = id(http);
        server.sync(() -> plugin.festivePack().setSprite(Lootboxes.spriteId(id), null));
        audit(http, "lootbox-sprite", id + " reset");
        http.json(200, Map.of());
    }

    /** Christmas items and loot boxes as the item editor knows them (quick choice in the Advent calendar and the pools). */
    private void specials(Http http) throws Exception {
        UUID me = http.account().id();
        if (!server.permissions().has(me, Perms.LOOTBOX) && !server.permissions().has(me, Perms.EVENTS)) {
            throw new Http.WebException(403, "no-permission");
        }
        http.json(200, server.sync(() -> {
            var codec = plugin.modules().items();
            List<Map<String, Object>> festive = new ArrayList<>();
            for (var kind : at.marcelr.mradmin.events.FestiveItems.KINDS) {
                festive.add(Map.of("id", kind.id(), "img", dataUrl(plugin.festivePack().sprite(kind)),
                        "item", codec.describe(plugin.festiveItems().create(kind, 1))));
            }
            List<Map<String, Object>> boxes = new ArrayList<>();
            for (var b : plugin.lootboxes().boxes()) {
                boxes.add(Map.of("id", b.id(), "title", plain(plugin.lootboxes().nameOf(b.id())), "rarity", b.rarity(),
                        "img", dataUrl(plugin.festivePack().sprite(Lootboxes.spriteId(b.id()))),
                        "item", codec.describe(plugin.lootboxes().create(b.id()))));
            }
            return Map.of("festive", festive, "lootboxes", boxes);
        }));
    }

    /** One serial number put together from its history: box, owner, status, when given and opened, prizes. */
    private static final class Serial {
        String serial;
        String box;
        String owner = "";
        String ownerName = "";
        String by = "";
        long given;
        long opened;
        long last;
        long first = Long.MAX_VALUE;
        String replacedBy = "";
        String replaces = "";
        String lostHow = "";
        int copies;
        List<String> items = List.of();
        final List<Lootboxes.LogRow> rows = new ArrayList<>();
    }

    /** All rows grouped by serial number (oldest first inside), newest activity first. */
    private Map<String, Serial> serials(List<Lootboxes.LogRow> newestFirst) {
        Map<String, Serial> map = new LinkedHashMap<>();
        for (int i = newestFirst.size() - 1; i >= 0; i--) {
            Lootboxes.LogRow r = newestFirst.get(i);
            if (r.serial().equals("-")) {
                continue;
            }
            Serial sn = map.computeIfAbsent(r.serial(), k -> new Serial());
            sn.serial = r.serial();
            sn.box = r.box();
            sn.rows.add(r);
            sn.first = Math.min(sn.first, r.at());
            sn.last = Math.max(sn.last, r.at());
            switch (r.kind()) {
                case "give", "replace" -> {
                    sn.given = r.at();
                    sn.owner = r.player().toString();
                    sn.ownerName = r.playerName();
                    sn.by = r.by();
                    if (r.kind().equals("replace")) {
                        String old = r.by().replaceFirst("^replace ", "");
                        sn.replaces = old;
                        Serial before = map.get(old);
                        if (before != null) {
                            before.replacedBy = r.serial();
                        }
                    }
                }
                case "open" -> {
                    sn.opened = r.at();
                    sn.items = r.items();
                }
                case "lost" -> sn.lostHow = r.by();
                case "copy" -> sn.copies++;
                default -> {
                }
            }
        }
        return map;
    }

    private Map<String, Object> view(Serial sn, String status, Map<String, String> titles, Map<String, Integer> rarity) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("serial", sn.serial);
        o.put("box", sn.box);
        o.put("boxTitle", titles.getOrDefault(sn.box, sn.box));
        o.put("rarity", rarity.getOrDefault(sn.box, 1));
        o.put("owner", sn.owner);
        o.put("ownerName", sn.ownerName);
        o.put("by", sn.by);
        o.put("given", sn.given);
        o.put("opened", sn.opened);
        o.put("last", sn.last);
        o.put("items", sn.items);
        o.put("copies", sn.copies);
        o.put("replacedBy", sn.replacedBy);
        o.put("replaces", sn.replaces);
        o.put("lostHow", sn.lostHow);
        // opened / replaced / lost / open; a box whose giving is no longer in the history: "old"
        String state = !sn.replacedBy.isEmpty() ? "replaced" : sn.opened > 0 ? "opened"
                : status.equals("lost") ? "lost" : status.equals("open") ? "open" : "old";
        o.put("state", state);
        return o;
    }

    /**
     * Every loot box (serial number) as a row: box, owner, status, given and opened with prizes - searched for
     * everything (serial, player name or UUID, who gave it, prizes, box) and filtered by box, status and time.
     */
    private void serialList(Http http) throws Exception {
        require(http);
        Map<String, String> q = http.query();
        int days = parse(q.get("days"), 3650, 1, 3650);
        String box = q.getOrDefault("box", "");
        String state = q.getOrDefault("state", "");
        String[] words = q.getOrDefault("q", "").trim().toLowerCase(Locale.ROOT).split("\\s+");
        long since = System.currentTimeMillis() - days * 86_400_000L;
        Map<String, Object> out = server.sync(() -> {
            var lb = plugin.lootboxes();
            Map<String, String> titles = new HashMap<>();
            Map<String, Integer> rarity = new HashMap<>();
            lb.boxes().forEach(b -> {
                titles.put(b.id(), plain(lb.nameOf(b.id())));
                rarity.put(b.id(), b.rarity());
            });
            List<Serial> all = new ArrayList<>(serials(lb.rows()).values());
            all.sort((a, b) -> Long.compare(b.last, a.last));
            Map<String, Integer> counts = new LinkedHashMap<>();
            List<Map<String, Object>> rows = new ArrayList<>();
            int matched = 0;
            for (Serial sn : all) {
                if (sn.last < since || (!box.isEmpty() && !box.equals(sn.box))) {
                    continue;
                }
                Map<String, Object> v = view(sn, lb.status(sn.serial), titles, rarity);
                String text = String.join(" ", sn.serial, sn.ownerName, sn.owner, sn.by, String.valueOf(v.get("boxTitle")), sn.box,
                        String.join(" ", sn.items), sn.replacedBy, sn.replaces).toLowerCase(Locale.ROOT);
                boolean hit = true;
                for (String w : words) {
                    if (!w.isEmpty() && !text.contains(w)) {
                        hit = false;
                        break;
                    }
                }
                if (!hit) {
                    continue;
                }
                String st = (String) v.get("state");
                counts.merge(st, 1, Integer::sum);
                if (sn.copies > 0) {
                    counts.merge("copies", 1, Integer::sum);
                }
                if (!state.isEmpty() && !(state.equals("copies") ? sn.copies > 0 : state.equals(st))) {
                    continue;
                }
                matched++;
                if (rows.size() < MAX_ROWS) {
                    rows.add(v);
                }
            }
            return Map.of("rows", rows, "matched", matched, "counts", counts);
        });
        http.json(200, out);
    }

    /** One serial number with its whole history (and the box that replaced it, if any). */
    private void serialOne(Http http) throws Exception {
        require(http);
        String wanted = http.param("serial").toUpperCase(Locale.ROOT);
        Map<String, Object> out = server.sync(() -> {
            var lb = plugin.lootboxes();
            Map<String, Serial> map = serials(lb.rows());
            Serial sn = map.get(wanted);
            if (sn == null) {
                return null;
            }
            Map<String, String> titles = new HashMap<>();
            Map<String, Integer> rarity = new HashMap<>();
            lb.boxes().forEach(b -> {
                titles.put(b.id(), plain(lb.nameOf(b.id())));
                rarity.put(b.id(), b.rarity());
            });
            Map<String, Object> o = view(sn, lb.status(sn.serial), titles, rarity);
            List<Map<String, Object>> events = new ArrayList<>();
            for (Lootboxes.LogRow r : sn.rows) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("at", r.at());
                e.put("kind", r.kind());
                e.put("player", r.player().toString());
                e.put("name", r.playerName());
                e.put("by", r.by());
                e.put("items", r.items());
                events.add(e);
            }
            o.put("events", events);
            return o;
        });
        if (out == null) {
            throw new Http.WebException(404, "not-found");
        }
        http.json(200, out);
    }

    private static String dataUrl(byte[] png) {
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png);
    }

    private static int parse(String value, int fallback, int min, int max) {
        try {
            return Math.clamp(Integer.parseInt(value), min, max);
        } catch (NumberFormatException | NullPointerException e) {
            return fallback;
        }
    }

    private void audit(Http http, String action, String detail) {
        plugin.storage().audit(new Storage.AuditRow(System.currentTimeMillis(), http.account().id(), http.account().name(),
                http.storedIp(), action, detail));
    }
}
