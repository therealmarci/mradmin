package at.marcelr.mradmin.backup;

import at.marcelr.mradmin.starter.Restore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exclusion patterns, retention, choice of files and restoring - the parts of the backups without a server. */
class BackupLogicTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Vienna");

    // ------------------------------------------------------------ Glob

    @Test
    void globs() {
        Glob g = new Glob(List.of("logs/", "*.lck", "plugins/squaremap/web/", "plugins/*.jar", "**/cache/**", "  "));
        assertTrue(g.matches("logs"));
        assertTrue(g.matches("logs/latest.log"));
        assertTrue(g.matches("plugins/LibertyBans/hypersql/db.lck"));
        assertTrue(g.matches("plugins/squaremap/web/tiles/a.png"));
        assertFalse(g.matches("plugins/squaremap/config.yml"));
        assertTrue(g.matches("plugins/MRchunks.jar"));
        assertFalse(g.matches("plugins/MRchunks/lib.jar"));
        assertTrue(g.matches("plugins/x/cache/y.bin"));
        assertFalse(g.matches("world/level.dat"));
        assertFalse(new Glob(List.of()).matches("anything"));
        // a name without "/" matches in every folder, but not as part of a name
        Glob name = new Glob(List.of("session.lock"));
        assertTrue(name.matches("world/session.lock"));
        assertFalse(name.matches("world/session.lock.old"));
    }

    // ------------------------------------------------------------ Retention

    private static long at(String text) {
        return ZonedDateTime.parse(text + "+01:00[Europe/Vienna]").toInstant().toEpochMilli();
    }

    @Test
    void retentionKeepsNewestPerBucket() {
        List<Retention.Item> items = new ArrayList<>();
        // two a day for 10 days
        for (int d = 1; d <= 10; d++) {
            String day = String.format("2026-11-%02d", d);
            items.add(new Retention.Item(day + "a", at(day + "T04:00"), 100, false));
            items.add(new Retention.Item(day + "b", at(day + "T16:00"), 100, false));
        }
        Set<String> gone = Retention.remove(items, Retention.Policy.rules(0, 0, 3, 0, 0, 0, 0), 0, ZONE, at("2026-11-10T17:00"));
        Set<String> kept = items.stream().map(Retention.Item::id).filter(i -> !gone.contains(i)).collect(Collectors.toSet());
        assertEquals(Set.of("2026-11-10b", "2026-11-09b", "2026-11-08b"), kept);
    }

    @Test
    void retentionNeverRemovesPinnedOrNewest() {
        List<Retention.Item> items = List.of(
                new Retention.Item("new", at("2026-11-10T04:00"), 100, false),
                new Retention.Item("old", at("2026-01-01T04:00"), 100, true),
                new Retention.Item("mid", at("2026-06-01T04:00"), 100, false));
        Set<String> gone = Retention.remove(items, Retention.Policy.rules(0, 0, 0, 0, 0, 0, 0), 0, ZONE, at("2026-11-10T05:00"));
        assertEquals(Set.of("mid"), gone);
    }

    @Test
    void retentionSizeLimitDropsOldestFirst() {
        List<Retention.Item> items = List.of(
                new Retention.Item("a", at("2026-11-10T04:00"), 400, false),
                new Retention.Item("b", at("2026-11-09T04:00"), 400, false),
                new Retention.Item("c", at("2026-11-08T04:00"), 400, true),
                new Retention.Item("d", at("2026-11-07T04:00"), 400, false));
        Set<String> gone = Retention.remove(items, Retention.Policy.rules(0, 0, 30, 0, 0, 0, 0), 1000, ZONE, at("2026-11-10T05:00"));
        // d (oldest) goes, then b; c is pinned, a is the newest - 800 is left
        assertEquals(Set.of("d", "b"), gone);
    }

    @Test
    void retentionStaggered() {
        List<Retention.Item> items = new ArrayList<>();
        // every hour for 3 days
        ZonedDateTime t = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, ZONE);
        for (int h = 0; h < 72; h++) {
            items.add(new Retention.Item("h" + h, t.plusHours(h).toInstant().toEpochMilli(), 1, false));
        }
        Set<String> gone = Retention.remove(items, Retention.Policy.rules(0, 6, 3, 0, 0, 0, 0), 0, ZONE, at("2026-11-03T23:30"));
        // the newest 6 hours (66-71) and the newest of each day (23, 47 and 71)
        assertEquals(72 - 8, gone.size());
        assertFalse(gone.contains("h23"));
        assertFalse(gone.contains("h47"));
        assertFalse(gone.contains("h66"));
        assertTrue(gone.contains("h65"));
    }

    @Test
    void retentionModes() {
        List<Retention.Item> items = new ArrayList<>();
        for (int d = 1; d <= 20; d++) {
            items.add(new Retention.Item("d" + d, at(String.format("2026-11-%02dT04:00", d)), 1, false));
        }
        long now = at("2026-11-20T12:00");
        assertTrue(Retention.remove(items, new Retention.Policy(Retention.ALL, 1, 0, 0, 0, 0, 0, 0, 0), 0, ZONE, now).isEmpty());
        Set<String> last = Retention.remove(items, new Retention.Policy(Retention.LAST, 5, 0, 0, 0, 0, 0, 0, 0), 0, ZONE, now);
        assertEquals(15, last.size());
        assertFalse(last.contains("d16"));
        assertTrue(last.contains("d15"));
        // all of the last 3 days (18, 19, 20) + always the newest 5 (16-20)
        Set<String> rules = Retention.remove(items, Retention.Policy.rules(3, 0, 0, 0, 0, 0, 5), 0, ZONE, now);
        assertEquals(15, rules.size());
        assertFalse(rules.contains("d16"));
    }

    @Test
    void retentionWeeksMonthsYears() {
        List<Retention.Item> items = new ArrayList<>();
        ZonedDateTime t = ZonedDateTime.of(2024, 1, 1, 4, 0, 0, 0, ZONE);
        for (int d = 0; d < 1000; d++) {
            items.add(new Retention.Item("x" + d, t.plusDays(d).toInstant().toEpochMilli(), 1, false));
        }
        long now = t.plusDays(999).plusHours(1).toInstant().toEpochMilli();
        int kept = items.size() - Retention.remove(items, Retention.Policy.rules(0, 0, 7, 4, 3, 2, 0), 0, ZONE, now).size();
        // 7 days, up to 4 more weeks, up to 3 more months, up to 2 more years - overlapping buckets count once
        assertTrue(kept >= 12 && kept <= 17, "kept " + kept);
    }

    @Test
    void protectedBackupsStayOutsideTheRules() {
        List<Retention.Item> items = List.of(
                new Retention.Item("new", at("2026-11-10T04:00"), 100, false),
                new Retention.Item("hand", at("2025-01-01T04:00"), 100, true),
                new Retention.Item("old", at("2025-02-01T04:00"), 100, false));
        assertEquals(Set.of("old"), Retention.remove(items, new Retention.Policy(Retention.LAST, 1, 0, 0, 0, 0, 0, 0, 0),
                1, ZONE, at("2026-11-10T05:00")));
    }

    @Test
    void fullBackupIntervalFollowsTheRules() {
        assertEquals(7, Retention.Policy.rules(0, 0, 7, 4, 3, 0, 0).fullEveryDays());
        assertEquals(3, Retention.Policy.rules(0, 0, 7, 0, 0, 0, 0).fullEveryDays());
        assertEquals(1, Retention.Policy.rules(1, 24, 0, 0, 0, 0, 0).fullEveryDays());
        assertEquals(7, new Retention.Policy(Retention.LAST, 10, 0, 0, 0, 0, 0, 0, 0).fullEveryDays());
    }

    // ------------------------------------------------------------ BackupConfig

    @Test
    void times() {
        assertEquals("04:30", BackupConfig.time("4:30"));
        assertEquals("04:30", BackupConfig.time(270));
        assertEquals("23:05", BackupConfig.time("23:05"));
        assertEquals(null, BackupConfig.time("25:00"));
        assertEquals(null, BackupConfig.time("x"));
    }

    @Test
    void configRoundTrip(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("backups.yml");
        BackupConfig made = BackupConfig.load(file);
        assertTrue(Files.isRegularFile(file));
        BackupConfig read = BackupConfig.load(file);
        assertEquals(made.jobs().keySet(), read.jobs().keySet());
        BackupConfig.Job job = read.jobs().get("server");
        assertEquals(List.of("04:00"), job.times());
        assertTrue(job.includesWorld("world"));
        assertFalse(job.includesWorld("mrpvp_arenas"));
        assertEquals("backups", read.targets().get("local").option("path"));
    }

    // ------------------------------------------------------------ Collector

    private static void write(Path p, String text) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    /** A server like Minecraft 26: one save with dimensions inside. */
    private static List<Collector.World> server(Path root) throws IOException {
        write(root.resolve("world/level.dat"), "level");
        write(root.resolve("world/session.lock"), "lock");
        write(root.resolve("world/players/data/a.dat"), "player");
        write(root.resolve("world/dimensions/minecraft/overworld/region/r.0.0.mca"), "o");
        write(root.resolve("world/dimensions/minecraft/the_nether/region/r.0.0.mca"), "n");
        write(root.resolve("world/dimensions/minecraft/mrpvp_arenas/region/r.0.0.mca"), "p");
        write(root.resolve("plugins/MRchunks/data.yml"), "chunks");
        write(root.resolve("plugins/MRchunks.jar"), "jar");
        write(root.resolve("plugins/MRadmin/starter/starter.jar"), "starter");
        write(root.resolve("plugins/MRadmin/config.yml"), "admin");
        write(root.resolve("plugins/squaremap/web/tiles/1.png"), "tile");
        write(root.resolve("server.properties"), "props");
        write(root.resolve("config/paper-global.yml"), "paper");
        write(root.resolve("backups/old.zip"), "zip");
        Path save = root.resolve("world");
        return List.of(new Collector.World("world", save.resolve("dimensions/minecraft/overworld"), save),
                new Collector.World("world_nether", save.resolve("dimensions/minecraft/the_nether"), save),
                new Collector.World("mrpvp_arenas", save.resolve("dimensions/minecraft/mrpvp_arenas"), save));
    }

    private static BackupConfig.Job job(boolean jars) {
        return new BackupConfig.Job("server", "Server", true, List.of("*"), List.of("mrpvp_arenas"), true, List.of("*"), jars, true,
                List.of("*"), BackupConfig.DEFAULT_EXCLUDES, List.of(), 0, false, false, false, List.of("local"), Retention.Policy.DEFAULT,
                false);
    }

    @Test
    void collectsTheRightFiles(@TempDir Path root) throws IOException {
        List<Collector.World> worlds = server(root);
        Collector.Result r = Collector.collect(root, root.resolve("plugins"), worlds, job(false), List.of("backups/"));
        Set<String> names = r.entries().stream().map(Collector.Entry::name).collect(Collectors.toSet());
        assertEquals(Set.of("world/level.dat", "world/players/data/a.dat",
                "world/dimensions/minecraft/overworld/region/r.0.0.mca",
                "world/dimensions/minecraft/the_nether/region/r.0.0.mca",
                "plugins/MRchunks/data.yml", "plugins/MRadmin/config.yml", "server.properties", "config/paper-global.yml"), names);
        Set<String> parts = r.parts().stream().map(Collector.Part::id).collect(Collectors.toSet());
        assertTrue(parts.containsAll(Set.of("world-data:world", "world:world", "world:world_nether", "plugin:MRchunks",
                "plugin:MRadmin", "server")));
        assertFalse(parts.contains("world:mrpvp_arenas"));
        assertFalse(parts.contains("plugin-files"));

        Collector.Result withJars = Collector.collect(root, root.resolve("plugins"), worlds, job(true), List.of("backups/"));
        assertTrue(withJars.entries().stream().anyMatch(e -> e.name().equals("plugins/MRchunks.jar")));
    }

    // ------------------------------------------------------------ Restore

    private static Path zip(Path dir, String... entries) throws IOException {
        Path zip = dir.resolve("b.zip");
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < entries.length; i += 2) {
                z.putNextEntry(new ZipEntry(entries[i]));
                z.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return zip;
    }

    @Test
    void restoresOnlyTheChosenParts(@TempDir Path dir) throws IOException {
        Path root = dir.resolve("server");
        write(root.resolve("world/dimensions/minecraft/overworld/region/r.0.0.mca"), "new");
        write(root.resolve("world/dimensions/minecraft/overworld/region/r.9.9.mca"), "made later");
        write(root.resolve("world/dimensions/minecraft/the_nether/region/r.0.0.mca"), "nether now");
        write(root.resolve("plugins/MRadmin/starter/starter.jar"), "starter");
        write(root.resolve("server.properties"), "now");
        Path zip = zip(dir, "world/dimensions/minecraft/overworld/region/r.0.0.mca", "old",
                "world/dimensions/minecraft/the_nether/region/r.0.0.mca", "nether old",
                "plugins/MRadmin/starter/starter.jar", "evil", "server.properties", "old props");
        int n = Restore.apply(root, zip, Restore.sha256(zip),
                List.of("world/dimensions/minecraft/overworld/", "server.properties", "plugins/MRadmin/"),
                new Glob(List.of("plugins/MRadmin/starter/")));
        assertEquals(2, n);
        assertEquals("old", Files.readString(root.resolve("world/dimensions/minecraft/overworld/region/r.0.0.mca")));
        assertFalse(Files.exists(root.resolve("world/dimensions/minecraft/overworld/region/r.9.9.mca")));
        assertEquals("nether now", Files.readString(root.resolve("world/dimensions/minecraft/the_nether/region/r.0.0.mca")));
        assertEquals("starter", Files.readString(root.resolve("plugins/MRadmin/starter/starter.jar")));
        assertEquals("old props", Files.readString(root.resolve("server.properties")));
    }

    @Test
    void restoresFullPlusChanges(@TempDir Path dir) throws IOException {
        Path root = dir.resolve("server");
        write(root.resolve("plugins/X/a.yml"), "now a");
        write(root.resolve("plugins/X/b.yml"), "now b");
        write(root.resolve("plugins/X/new.yml"), "made later");
        Path fullDir = dir.resolve("full");
        Path changesDir = dir.resolve("changes");
        Files.createDirectories(fullDir);
        Files.createDirectories(changesDir);
        Path full = zip(fullDir, "plugins/X/a.yml", "full a", "plugins/X/b.yml", "full b", "plugins/X/c.yml", "full c");
        Path changes = zip(changesDir, "plugins/X/a.yml", "changed a");
        int n = Restore.apply(root, List.of(full, changes), List.of(Restore.sha256(full), Restore.sha256(changes)),
                List.of("plugins/X/"), new Glob(List.of()), List.of("plugins/X/c.yml"));
        assertEquals(2, n);
        assertEquals("changed a", Files.readString(root.resolve("plugins/X/a.yml")));
        assertEquals("full b", Files.readString(root.resolve("plugins/X/b.yml")));
        assertFalse(Files.exists(root.resolve("plugins/X/c.yml")));
        assertFalse(Files.exists(root.resolve("plugins/X/new.yml")));
    }

    @Test
    void compressedFilesAreKnown() {
        assertFalse(BackupConfig.compressed("world/dimensions/minecraft/overworld/region/r.0.0.mca"));
        assertTrue(BackupConfig.compressed("plugins/Foo.JAR"));
        assertFalse(BackupConfig.compressed("plugins/MRadmin/config.yml"));
    }

    @Test
    void restoreRefusesChangedFilesAndEscapes(@TempDir Path dir) throws IOException {
        Path root = dir.resolve("server");
        write(root.resolve("server.properties"), "now");
        Path zip = zip(dir, "server.properties", "old");
        assertThrows(IOException.class, () -> Restore.apply(root, zip, "00", List.of("server.properties"), new Glob(List.of())));
        assertEquals("now", Files.readString(root.resolve("server.properties")));
        assertThrows(IOException.class, () -> Restore.apply(root, zip, "", List.of("../outside/"), new Glob(List.of())));
        Path evil = dir.resolve("evil");
        Files.createDirectories(evil);
        Path bad = zip(evil, "../escaped.txt", "x");
        assertThrows(IOException.class, () -> Restore.apply(root, bad, "", List.of("../"), new Glob(List.of())));
        assertFalse(Files.exists(dir.resolve("escaped.txt")));
    }
}
