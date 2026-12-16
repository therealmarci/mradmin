package at.marcelr.mradmin.starter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpgradeTest {

    @TempDir
    Path tmp;

    @Test
    void upgradeCopiesSwapsAndGoesBack() throws IOException {
        Path server = tmp.resolve("Server");
        StarterFiles files = new StarterFiles(server);
        write(server.resolve("paper.jar"), "paper 26.3");
        write(server.resolve("server.properties"), "motd=hi");
        write(server.resolve("world/level.dat"), "world");
        write(server.resolve("cache/mojang.jar"), "cache");
        write(server.resolve("backups/old.zip"), "backup");
        write(server.resolve("mrserver.properties"), "jar=paper.jar\n");
        plugin(server.resolve("plugins/MRsleep-mc26.3-STA-1.4.5-bu001.jar"), "MRsleep");
        plugin(server.resolve("plugins/LuckPerms.jar"), "LuckPerms");
        plugin(server.resolve("plugins/MRadmin-mc26.3.jar"), "MRadmin");
        write(files.starterJar(), "starter 26.3");
        write(files.lock(), "");
        write(files.launch(), "minecraft=26.3\npaper-build=277\n");
        write(files.paperPrevious(), "paper old build");

        Path up = files.upgradeDir();
        write(up.resolve("paper-26.4-80.jar"), "paper 26.4");
        plugin(up.resolve("MRsleep-mc26.4-BET-0.1.0-bu001.jar"), "MRsleep");
        plugin(up.resolve("MRadmin-mc26.4-BET-0.1.0-bu001.jar"), "MRadmin");
        Properties order = new Properties();
        order.setProperty("from", "26.3");
        order.setProperty("to", "26.4");
        order.setProperty("target", tmp.resolve("Copy").toString());
        order.setProperty("exclude", "backups/");
        put(order, up, "paper", "paper-26.4-80.jar");
        order.setProperty("paper.build", "80");
        put(order, up, "plugin.MRsleep", "MRsleep-mc26.4-BET-0.1.0-bu001.jar");
        put(order, up, "plugin.MRadmin", "MRadmin-mc26.4-BET-0.1.0-bu001.jar");
        put(order, up, "starter", "MRadmin-mc26.4-BET-0.1.0-bu001.jar");
        StarterFiles.write(up.resolve("order.properties"), order, null);

        Upgrade.Result r = Upgrade.runPending(files, s -> { });
        assertNotNull(r);
        assertTrue(r.ok(), r.error());
        Path copy = tmp.resolve("Copy");
        // the copy: everything but cache, backups, the lock and the order
        assertEquals("paper 26.3", Files.readString(copy.resolve("paper.jar")));
        assertTrue(Files.isRegularFile(copy.resolve("world/level.dat")));
        assertTrue(Files.isRegularFile(copy.resolve("plugins/MRsleep-mc26.3-STA-1.4.5-bu001.jar")));
        assertFalse(Files.exists(copy.resolve("cache")));
        assertFalse(Files.exists(copy.resolve("backups")));
        assertFalse(Files.exists(copy.resolve("plugins/MRadmin/starter/starter.lock")));
        assertFalse(Files.exists(copy.resolve("plugins/MRadmin/starter/upgrade")));
        // the server: new Paper and MR plugins, foreign plugins untouched, next starter ready
        assertEquals("paper 26.4", Files.readString(server.resolve("paper.jar")));
        assertFalse(Files.exists(server.resolve("plugins/MRsleep-mc26.3-STA-1.4.5-bu001.jar")));
        assertFalse(Files.exists(server.resolve("plugins/MRadmin-mc26.3.jar")));
        assertTrue(Files.isRegularFile(server.resolve("plugins/MRsleep-mc26.4-BET-0.1.0-bu001.jar")));
        assertTrue(Files.isRegularFile(server.resolve("plugins/LuckPerms.jar")));
        assertEquals("MRadmin", Upgrade.pluginName(files.starterJarNew()));
        assertFalse(Files.exists(files.paperPrevious()));
        assertEquals("26.4", StarterFiles.read(files.launch()).getProperty("minecraft"));
        assertEquals("80", StarterFiles.read(files.launch()).getProperty("paper-build"));
        assertFalse(Files.exists(up));
        assertEquals(copy.toString(), StarterFiles.read(files.upgradeCopy()).getProperty("copy"));

        // going back
        Files.delete(files.starterJarNew());
        write(server.resolve("world/level.dat"), "world converted to 26.4");
        Upgrade.Result back = Upgrade.rollback(files, s -> { });
        assertTrue(back.ok(), back.error());
        assertEquals("paper 26.3", Files.readString(server.resolve("paper.jar")));
        assertEquals("world", Files.readString(server.resolve("world/level.dat")));
        assertTrue(Files.isRegularFile(server.resolve("plugins/MRsleep-mc26.3-STA-1.4.5-bu001.jar")));
        assertFalse(Files.exists(server.resolve("plugins/MRsleep-mc26.4-BET-0.1.0-bu001.jar")));
        assertEquals("26.3", StarterFiles.read(files.launch()).getProperty("minecraft"));
        assertEquals("starter 26.3", Files.readString(files.starterJarNew()));
        assertTrue(Files.isRegularFile(files.lock()));
        assertTrue(Files.isRegularFile(server.resolve("mrserver.properties")));
        assertFalse(Files.exists(copy));
        assertFalse(Files.exists(files.upgradeCopy()));
        Path discard = Path.of(back.copy());
        assertEquals("world converted to 26.4", Files.readString(discard.resolve("world/level.dat")));
        // what the copy did not have stays with the server (MRadmin's backups)
        assertTrue(Files.isRegularFile(discard.resolve("backups/old.zip")));
    }

    @Test
    void wrongChecksumLeavesEverythingAsItIs() throws IOException {
        Path server = tmp.resolve("Server");
        StarterFiles files = new StarterFiles(server);
        write(server.resolve("paper.jar"), "paper 26.3");
        write(files.upgradeDir().resolve("paper-26.4-80.jar"), "paper 26.4");
        write(files.upgradeDir().resolve("order.properties"),
                "from=26.3\nto=26.4\npaper.file=paper-26.4-80.jar\npaper.sha256=00\n");
        Upgrade.Result r = Upgrade.runPending(files, s -> { });
        assertFalse(r.ok());
        assertEquals("paper 26.3", Files.readString(server.resolve("paper.jar")));
        assertFalse(Files.exists(files.upgradeCopy()));
        assertNull(Upgrade.runPending(files, s -> { }));
    }

    @Test
    void copyMustNotBeInsideTheServer() throws IOException {
        StarterFiles files = new StarterFiles(tmp.resolve("Server"));
        Properties order = new Properties();
        order.setProperty("target", "inside");
        assertThrows(order, files);
        order.setProperty("target", tmp.toString());
        assertThrows(order, files);
    }

    @Test
    void excludesFoldersAndFiles() {
        List<String> ex = List.of("cache/", "plugins/MRadmin/starter/starter.lock");
        assertTrue(Upgrade.excluded("cache/", ex));
        assertTrue(Upgrade.excluded("cache/a/b.jar", ex));
        assertFalse(Upgrade.excluded("cachex/a", ex));
        assertTrue(Upgrade.excluded("plugins/MRadmin/starter/starter.lock", ex));
        assertFalse(Upgrade.excluded("plugins/MRadmin/starter/starter.log", ex));
    }

    @Test
    void readsPaperVersionInfo() {
        Paper.VersionInfo old = Paper.parseVersion("26.2", Json.parse(
                "{\"version\":{\"id\":\"26.2\",\"support\":{\"status\":\"UNSUPPORTED\",\"end\":\"2026-11-03\"},"
                        + "\"java\":{\"version\":{\"minimum\":25}}}}"));
        assertTrue(old.unsupported());
        assertEquals("2026-11-03", old.end());
        assertEquals(25, old.java());
        assertFalse(Paper.parseVersion("26.3", Json.parse("{\"version\":{\"support\":{\"status\":\"SUPPORTED\"}}}"))
                .unsupported());
        assertEquals(List.of("26.4", "26.3", "1.21.11"), Paper.parseVersions(Json.parse(
                "{\"versions\":{\"26.4\":[\"26.4\",\"26.4-rc-1\"],\"26.3\":[\"26.3\"],\"1.21\":[\"1.21.11\",\"1.21.11-pre5\"]}}")));
    }

    private static void assertThrows(Properties order, StarterFiles files) {
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> Upgrade.target(files, order));
    }

    private static void put(Properties order, Path dir, String name, String file) throws IOException {
        order.setProperty(name + ".file", file);
        order.setProperty(name + ".sha256", Paper.sha256Of(dir.resolve(file)));
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static void plugin(Path jar, String name) throws IOException {
        Files.createDirectories(jar.getParent());
        try (OutputStream out = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write(("name: " + name + "\nversion: 1\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }
}
