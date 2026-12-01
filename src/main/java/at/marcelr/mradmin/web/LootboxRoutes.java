package at.marcelr.mradmin.web;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Perms;
import at.marcelr.mradmin.events.Lootboxes;
import at.marcelr.mradmin.storage.Storage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Loot boxes (Content -> Loot boxes, permission mradmin.lootbox): the three boxes and the evaluation of handing out
 * and opening.
 *
 * <pre>
 *  GET    /api/lootboxes                         the three boxes + state of the resource pack
 *  POST   /api/lootboxes {boxes}                  save the boxes
 *  GET    /api/lootboxes/{tier}/sprite.png        picture in the resource pack
 *  POST   /api/lootboxes/{tier}/sprite (raw PNG)  own picture (square, 16-256 px)
 *  DELETE /api/lootboxes/{tier}/sprite            back to the pixel art of MRadmin
 *  GET    /api/lootboxes/log?days&amp;tier&amp;kind&amp;player  the evaluation (newest first, at most 500 rows)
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
        server.route("GET", "/api/lootboxes", r::state);
        server.route("POST", "/api/lootboxes", r::save);
        server.route("GET", "/api/lootboxes/{tier}/sprite.png", r::sprite);
        server.route("POST", "/api/lootboxes/{tier}/sprite", r::spriteSave);
        server.route("DELETE", "/api/lootboxes/{tier}/sprite", r::spriteRemove);
        server.route("GET", "/api/lootboxes/log", r::log);
    }

    private void require(Http http) throws Http.WebException {
        if (!server.permissions().has(http.account().id(), Perms.LOOTBOX)) {
            throw new Http.WebException(403, "no-permission");
        }
    }

    private int tier(Http http) throws Http.WebException {
        try {
            int tier = Integer.parseInt(http.param("tier"));
            if (tier >= 1 && tier <= Lootboxes.TIERS) {
                return tier;
            }
        } catch (NumberFormatException e) {
            // below
        }
        throw new Http.WebException(404, "not-found");
    }

    private void state(Http http) throws Exception {
        require(http);
        List<Map<String, Object>> boxes = server.sync(() -> plugin.lootboxes().editorView());
        var pack = plugin.festivePack();
        String problem = pack.problem();
        var s = plugin.settings().lootbox();
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("enabled", s.enabled());
        settings.put("animation", s.animation());
        settings.put("burstCount", s.burstCount());
        settings.put("burstMinutes", s.burstMinutes());
        settings.put("logDays", s.logDays());
        http.json(200, Map.of("boxes", boxes, "pack", Map.of("problem", problem == null ? "" : problem),
                "settings", settings, "maxPool", Lootboxes.MAX_POOL, "maxDraws", Lootboxes.MAX_DRAWS));
    }

    @SuppressWarnings("unchecked")
    private void save(Http http) throws Exception {
        require(http);
        if (!(http.bodyTree().get("boxes") instanceof List<?> raw)) {
            throw new Http.WebException(400, "lootbox-invalid");
        }
        List<Map<String, Object>> boxes = new ArrayList<>();
        for (Object o : raw) {
            boxes.add(o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of());
        }
        String error = server.sync(() -> {
            try {
                plugin.lootboxes().save(boxes);
                return null;
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
        });
        if (error != null) {
            throw new Http.WebException(400, error);
        }
        audit(http, "lootbox", boxes.size() + " boxes");
        http.json(200, Map.of("ok", true));
    }

    private void sprite(Http http) throws Exception {
        require(http);
        http.send(200, "image/png", plugin.festivePack().sprite(Lootboxes.spriteId(tier(http))), "private, max-age=60");
    }

    private void spriteSave(Http http) throws Exception {
        require(http);
        int tier = tier(http);
        byte[] png = http.raw(at.marcelr.mradmin.events.FestivePack.MAX_SPRITE + 1);
        String error = server.sync(() -> {
            return plugin.festivePack().setSprite(Lootboxes.spriteId(tier), png);
        });
        if (error != null) {
            throw new Http.WebException(400, error);
        }
        audit(http, "lootbox-sprite", String.valueOf(tier));
        http.json(200, Map.of());
    }

    private void spriteRemove(Http http) throws Exception {
        require(http);
        int tier = tier(http);
        server.sync(() -> plugin.festivePack().setSprite(Lootboxes.spriteId(tier), null));
        audit(http, "lootbox-sprite", tier + " reset");
        http.json(200, Map.of());
    }

    /**
     * The evaluation: rows (newest first, filtered), numbers per tier and conspicuous rows - many openings of one
     * player in a short time ("burst"), refused copies ("copy"), boxes a team member gave themselves ("self").
     */
    private void log(Http http) throws Exception {
        require(http);
        Map<String, String> q = http.query();
        int days = parse(q.get("days"), 7, 1, 3650);
        int tierFilter = parse(q.get("tier"), 0, 0, Lootboxes.TIERS);
        String kind = q.getOrDefault("kind", "");
        String player = q.getOrDefault("player", "").trim().toLowerCase(Locale.ROOT);
        var s = plugin.settings().lootbox();
        List<Lootboxes.LogRow> all = server.sync(() -> plugin.lootboxes().rows());
        int[] unopened = server.sync(() -> plugin.lootboxes().unopened());
        long since = System.currentTimeMillis() - days * 86_400_000L;
        long window = s.burstMinutes() * 60_000L;

        // openings per player in the window before each opening (rows are newest first -> walk oldest first)
        Map<UUID, ArrayDeque<Long>> recent = new HashMap<>();
        Map<Lootboxes.LogRow, Boolean> burst = new java.util.IdentityHashMap<>();
        for (int i = all.size() - 1; i >= 0; i--) {
            Lootboxes.LogRow r = all.get(i);
            if (!r.kind().equals("open")) {
                continue;
            }
            ArrayDeque<Long> times = recent.computeIfAbsent(r.player(), k -> new ArrayDeque<>());
            times.addLast(r.at());
            while (!times.isEmpty() && times.peekFirst() < r.at() - window) {
                times.pollFirst();
            }
            if (s.burstCount() > 0 && times.size() >= s.burstCount()) {
                burst.put(r, true);
            }
        }

        int[][] counts = new int[Lootboxes.TIERS][3];
        List<Map<String, Object>> rows = new ArrayList<>();
        int matched = 0;
        int flagged = 0;
        for (Lootboxes.LogRow r : all) {
            if (r.at() < since) {
                continue;
            }
            int k = switch (r.kind()) {
                case "give" -> 0;
                case "open" -> 1;
                default -> 2;
            };
            counts[r.tier() - 1][k]++;
            String flag = r.kind().equals("copy") ? "copy" : burst.containsKey(r) ? "burst"
                    : r.kind().equals("give") && r.by().equalsIgnoreCase(r.playerName()) ? "self" : "";
            if (!flag.isEmpty()) {
                flagged++;
            }
            if ((tierFilter != 0 && r.tier() != tierFilter)
                    || (kind.equals("flagged") ? flag.isEmpty() : !kind.isEmpty() && !kind.equals(r.kind()))
                    || (!player.isEmpty() && !r.playerName().toLowerCase(Locale.ROOT).contains(player)
                        && !r.by().toLowerCase(Locale.ROOT).contains(player) && !r.serial().toLowerCase(Locale.ROOT).contains(player))) {
                continue;
            }
            matched++;
            if (rows.size() < MAX_ROWS) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("at", r.at());
                o.put("kind", r.kind());
                o.put("tier", r.tier());
                o.put("serial", r.serial());
                o.put("player", r.player().toString());
                o.put("name", r.playerName());
                o.put("by", r.by());
                o.put("items", r.items());
                o.put("flag", flag);
                rows.add(o);
            }
        }
        List<Map<String, Object>> tiers = new ArrayList<>();
        for (int t = 0; t < Lootboxes.TIERS; t++) {
            tiers.add(Map.of("tier", t + 1, "given", counts[t][0], "opened", counts[t][1], "copies", counts[t][2],
                    "unopened", unopened[t]));
        }
        http.json(200, Map.of("rows", rows, "matched", matched, "flagged", flagged, "tiers", tiers));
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
