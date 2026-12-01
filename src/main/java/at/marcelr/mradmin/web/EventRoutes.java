package at.marcelr.mradmin.web;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.Settings;
import at.marcelr.mradmin.config.ConfigEditor;
import at.marcelr.mradmin.config.ConfigForm;
import at.marcelr.mradmin.storage.Storage;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Festive events (Content -> Festive events, permission mradmin.events): the winter look of the player area and what
 * happens in game (greeting, snow, fireworks). The values live in config.yml (section events) and are written like
 * the browser configuration does it, then MRadmin reloads.
 *
 * <pre>
 *  GET  /api/festive                                  the settings                       mradmin.events
 *  POST /api/festive {winter, greeting, snow, fireworks}  save                            mradmin.events
 *  POST /api/festive/testdate {date}                  test date (yyyy-mm-dd, empty = real)  mradmin.events
 *  GET  /api/festive/advent                           the 24 doors (text, items)          mradmin.events
 *  POST /api/festive/advent {doors}                   save the doors                     mradmin.events
 *  GET  /api/festive/items                            the Christmas items + pack state    mradmin.events
 *  POST /api/festive/items {id, texture}              head picture of an item             mradmin.events
 *  GET  /api/festive/items/{id}/face.png              face of the head picture            mradmin.events
 *  GET  /api/festive/items/{id}/sprite.png            picture in the resource pack        mradmin.events
 *  POST /api/festive/items/{id}/sprite (raw PNG)      own picture (square, 16-256 px)     mradmin.events
 *  DELETE /api/festive/items/{id}/sprite              back to the pixel art of MRadmin    mradmin.events
 *  POST /api/festive/items/{id}/effects {effects|reset}  effects of a drink               mradmin.events
 *  GET  /api/festive/pack/{hash}                      the resource pack (for the game)    open
 * </pre>
 */
public final class EventRoutes {

    private final WebServer server;
    private final MRAdmin plugin;

    private EventRoutes(WebServer server) {
        this.server = server;
        this.plugin = server.plugin();
    }

    public static void register(WebServer server) {
        EventRoutes r = new EventRoutes(server);
        server.route("GET", "/api/festive", r::state);
        server.route("POST", "/api/festive", r::save);
        server.route("POST", "/api/festive/testdate", r::testDate);
        server.route("GET", "/api/festive/advent", r::advent);
        server.route("POST", "/api/festive/advent", r::adventSave);
        server.route("GET", "/api/festive/items", r::items);
        server.route("POST", "/api/festive/items", r::itemSave);
        server.route("GET", "/api/festive/items/{id}/face.png", r::itemFace);
        server.route("GET", "/api/festive/items/{id}/sprite.png", r::sprite);
        server.route("POST", "/api/festive/items/{id}/sprite", r::spriteSave);
        server.route("DELETE", "/api/festive/items/{id}/sprite", r::spriteRemove);
        server.route("POST", "/api/festive/items/{id}/effects", r::effectsSave);
        server.open("GET", "/api/festive/pack/{hash}", r::pack);
    }

    private final Heads heads = new Heads();

    /** The Christmas items: id, name, food or decoration, picture and the item as the item editor knows it. */
    private void items(Http http) throws Exception {
        require(http);
        var festive = plugin.festiveItems();
        List<Map<String, Object>> out = server.sync(() -> {
            List<Map<String, Object>> list = new java.util.ArrayList<>();
            for (var kind : at.marcelr.mradmin.events.FestiveItems.KINDS) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", kind.id());
                o.put("food", kind.food());
                o.put("drink", kind.drink());
                if (kind.drink()) {
                    o.put("effects", festive.effects(kind).stream()
                            .map(e -> Map.of("type", e.type(), "level", e.level(), "seconds", e.seconds())).toList());
                }
                o.put("texture", festive.texture(kind));
                o.put("custom", !festive.texture(kind).equals(kind.texture()));
                o.put("customSprite", plugin.festivePack().customSprite(kind));
                o.put("sprite", Integer.toHexString(java.util.Arrays.hashCode(plugin.festivePack().sprite(kind))));
                o.put("item", plugin.modules().items().describe(festive.create(kind, 1)));
                list.add(o);
            }
            return list;
        });
        var pack = plugin.festivePack();
        Map<String, Object> state = new LinkedHashMap<>();
        String problem = pack.problem();
        state.put("problem", problem == null ? "" : problem);
        state.put("url", problem == null ? pack.url() : "");
        // the loot boxes as templates (for the Advent calendar - they get their serial when collected)
        List<Map<String, Object>> boxes = server.sync(() -> {
            List<Map<String, Object>> list = new java.util.ArrayList<>();
            for (var box : plugin.lootboxes().boxes()) {
                list.add(Map.of("id", box.id(), "title", net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(plugin.lootboxes().nameOf(box.id())), "rarity", box.rarity(),
                        "item", plugin.modules().items().describe(plugin.lootboxes().create(box.id()))));
            }
            return list;
        });
        http.json(200, Map.of("items", out, "pack", state, "lootboxes", boxes));
    }

    /** Changes the picture of an item {id, texture} (texture URL, hash or base64 value; empty = default). */
    private void itemSave(Http http) throws Exception {
        require(http);
        JsonObject body = http.body();
        var kind = at.marcelr.mradmin.events.FestiveItems.kind(body.has("id") ? body.get("id").getAsString() : "");
        if (kind == null) {
            throw new Http.WebException(404, "not-found");
        }
        String raw = body.has("texture") ? body.get("texture").getAsString() : "";
        String hash = raw.isBlank() ? null : at.marcelr.mradmin.events.FestiveItems.parseTexture(raw);
        if (!raw.isBlank() && hash == null) {
            throw new Http.WebException(400, "festive-texture-invalid");
        }
        server.sync(() -> {
            plugin.festiveItems().setTexture(kind, hash);
            return null;
        });
        plugin.storage().audit(new Storage.AuditRow(System.currentTimeMillis(), http.account().id(), http.account().name(),
                http.storedIp(), "festive-item", kind.id() + " " + (hash == null ? "default" : hash)));
        http.json(200, Map.of("ok", true));
    }

    /** The face of an item's picture as PNG (made by MRadmin from Mojang's texture server). */
    private at.marcelr.mradmin.events.FestiveItems.Kind kindOf(Http http) throws Http.WebException {
        var kind = at.marcelr.mradmin.events.FestiveItems.kind(http.param("id"));
        if (kind == null) {
            throw new Http.WebException(404, "not-found");
        }
        return kind;
    }

    private void sprite(Http http) throws Exception {
        require(http);
        http.send(200, "image/png", plugin.festivePack().sprite(kindOf(http)), "private, max-age=60");
    }

    private void spriteSave(Http http) throws Exception {
        require(http);
        var kind = kindOf(http);
        byte[] png = http.raw(at.marcelr.mradmin.events.FestivePack.MAX_SPRITE + 1);
        String error = server.sync(() -> plugin.festivePack().setSprite(kind.id(), png));
        if (error != null) {
            throw new Http.WebException(400, error);
        }
        audit(http, "festive-sprite", kind.id());
        http.json(200, Map.of());
    }

    private void spriteRemove(Http http) throws Exception {
        require(http);
        var kind = kindOf(http);
        server.sync(() -> plugin.festivePack().setSprite(kind.id(), null));
        audit(http, "festive-sprite", kind.id() + " reset");
        http.json(200, Map.of());
    }

    /** Effects of a drink {effects: [{type, level, seconds}]} or {reset: true}. */
    private void effectsSave(Http http) throws Exception {
        require(http);
        var kind = kindOf(http);
        if (!kind.drink()) {
            throw new Http.WebException(404, "not-found");
        }
        Map<String, Object> body = http.bodyTree();
        List<at.marcelr.mradmin.events.FestiveItems.Effect> list = null;
        if (!Boolean.TRUE.equals(body.get("reset"))) {
            if (!(body.get("effects") instanceof List<?> raw)) {
                throw new Http.WebException(400, "festive-effect-invalid");
            }
            list = new java.util.ArrayList<>();
            for (Object o : raw) {
                if (!(o instanceof Map<?, ?> m) || !(m.get("type") instanceof String type)
                        || !(m.get("level") instanceof Number level) || !(m.get("seconds") instanceof Number seconds)) {
                    throw new Http.WebException(400, "festive-effect-invalid");
                }
                list.add(new at.marcelr.mradmin.events.FestiveItems.Effect(type, level.intValue(), seconds.intValue()));
            }
        }
        var chosen = list;
        String error = server.sync(() -> {
            try {
                plugin.festiveItems().setEffects(kind, chosen);
                return null;
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
        });
        if (error != null) {
            throw new Http.WebException(400, error);
        }
        audit(http, "festive-effects", kind.id() + " " + (chosen == null ? "default" : chosen.size() + " effects"));
        http.json(200, Map.of());
    }

    /** The resource pack for the game: only under its current hash (an old address answers 404). */
    private void pack(Http http) throws Exception {
        var pack = plugin.festivePack();
        if (!pack.active() || !pack.hash().equalsIgnoreCase(http.param("hash"))) {
            throw new Http.WebException(404, "not-found");
        }
        http.send(200, "application/zip", pack.bytes(), "public, max-age=86400");
    }

    private void itemFace(Http http) throws Exception {
        require(http);
        var kind = at.marcelr.mradmin.events.FestiveItems.kind(http.param("id"));
        if (kind == null) {
            throw new Http.WebException(404, "not-found");
        }
        String hash = server.sync(() -> plugin.festiveItems().texture(kind));
        http.send(200, "image/png", heads.texture(hash), "private, max-age=3600");
    }

    /** The 24 doors for the editor: text and items (as the item editor knows them). */
    private void advent(Http http) throws Exception {
        require(http);
        http.json(200, Map.of("doors", server.sync(() -> plugin.advent().editorView())));
    }

    @SuppressWarnings("unchecked")
    private void adventSave(Http http) throws Exception {
        require(http);
        if (!(http.bodyTree().get("doors") instanceof List<?> raw)) {
            throw new Http.WebException(400, "config-invalid");
        }
        List<Map<String, Object>> doors = new java.util.ArrayList<>();
        for (Object o : raw) {
            doors.add(o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of());
        }
        String error = server.sync(() -> {
            try {
                plugin.advent().save(doors);
                return null;
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
        });
        if (error != null) {
            throw new Http.WebException(400, error);
        }
        plugin.storage().audit(new Storage.AuditRow(System.currentTimeMillis(), http.account().id(), http.account().name(),
                http.storedIp(), "advent", doors.size() + " doors"));
        http.json(200, Map.of("ok", true));
    }

    private void audit(Http http, String action, String detail) {
        plugin.storage().audit(new Storage.AuditRow(System.currentTimeMillis(), http.account().id(), http.account().name(),
                http.storedIp(), action, detail));
    }

    private void require(Http http) throws Http.WebException {
        if (!server.permissions().has(http.account().id(), Perms.EVENTS)) {
            throw new Http.WebException(403, "no-permission");
        }
    }

    private void state(Http http) throws Exception {
        require(http);
        Settings.EventSettings e = plugin.settings().events();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("winter", e.winterMode());
        result.put("greeting", e.greeting());
        result.put("snow", e.snow());
        result.put("fireworks", e.fireworks());
        var test = plugin.festiveDate().test();
        result.put("testDate", test == null ? "" : test.toString());
        http.json(200, result);
    }

    /** Sets or removes the test date: all festive events act as if it were this day (in game and in the browser). */
    private void testDate(Http http) throws Exception {
        require(http);
        JsonObject body = http.body();
        String raw = body.has("date") && body.get("date").isJsonPrimitive() ? body.get("date").getAsString().trim() : "";
        java.time.LocalDate date = null;
        if (!raw.isEmpty()) {
            try {
                date = java.time.LocalDate.parse(raw);
            } catch (java.time.format.DateTimeParseException e) {
                throw new Http.WebException(400, "config-invalid");
            }
        }
        java.time.LocalDate chosen = date;
        server.sync(() -> {
            plugin.festiveDate().set(chosen);
            return null;
        });
        audit(http, "festive-testdate", chosen == null ? "off" : chosen.toString());
        http.json(200, Map.of("testDate", chosen == null ? "" : chosen.toString()));
    }

    private void save(Http http) throws Exception {
        require(http);
        JsonObject body = http.body();
        Map<String, Object> changes = new LinkedHashMap<>();
        if (body.has("winter")) {
            changes.put("events.winter.mode", Settings.season(body.get("winter").getAsString()));
        }
        for (String key : List.of("greeting", "snow", "fireworks")) {
            if (body.has(key) && body.get(key).isJsonPrimitive()) {
                changes.put("events.winter." + key, body.get(key).getAsBoolean());
            }
        }
        var target = server.sync(() -> new ConfigEditor(plugin).targets().get(plugin.getName()));
        if (target == null) {
            throw new Http.WebException(404, "not-found");
        }
        List<String> changed;
        try {
            changed = ConfigEditor.write(target, ConfigEditor.load(target).version(), changes);
        } catch (ConfigForm.Invalid e) {
            throw new Http.WebException(400, "config-invalid");
        } catch (ConfigEditor.Stale e) {
            throw new Http.WebException(409, "config-changed");
        }
        String by = http.account().name() + " (web)";
        if (!changed.isEmpty()) {
            server.sync(() -> {
                target.reload().accept(by);
                return null;
            });
        }
        plugin.storage().audit(new Storage.AuditRow(System.currentTimeMillis(), http.account().id(), http.account().name(),
                http.storedIp(), "events", String.join(", ", changed)));
        http.json(200, Map.of("changed", changed));
    }
}
