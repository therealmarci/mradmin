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
 *  GET  /api/festive/advent                           the 24 doors (text, items)          mradmin.events
 *  POST /api/festive/advent {doors}                   save the doors                     mradmin.events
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
        server.route("GET", "/api/festive/advent", r::advent);
        server.route("POST", "/api/festive/advent", r::adventSave);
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
        http.json(200, result);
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
