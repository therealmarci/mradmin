package at.marcelr.mradmin.starter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Moves a server to the next Minecraft version - only when an admin asked for it in MRadmin (never by itself). MRadmin
 * downloads everything ahead into {@link StarterFiles#upgradeDir()} and writes the order
 * ({@code order.properties}); the starter carries it out while the server is down, before Paper starts:
 * <ol>
 *   <li>checks every downloaded file against its SHA-256 - nothing happens if one does not match,</li>
 *   <li>copies the whole server folder to {@code target} (a plain folder that can be started as it is) - left out are
 *   MRadmin's backup folders, Paper's {@code cache/} and the starter's own lock and order,</li>
 *   <li>puts the new Paper JAR in place and swaps every MRtechnology plugin for its new version (old JARs found by
 *   their plugin name), the MRadmin JAR also becomes the next starter.</li>
 * </ol>
 * The copy is written down in {@link StarterFiles#upgradeCopy()}; {@link #rollback} puts it back
 * ({@code mrserver rollback} or the button in MRadmin): the current server goes aside as {@code …-discarded-<time>}
 * and the copy takes its place. Never automatic - after the first start on the new version the worlds may already be
 * converted. No Bukkit types - this runs before Paper.
 */
public final class Upgrade {

    /** What happened, also written to {@link StarterFiles#upgradeResult()} for MRadmin. */
    public record Result(boolean ok, String from, String to, String copy, String error) {
    }

    /** Files of the starter that stay where they are on a rollback (the running starter and its wrappers use them). */
    static final Set<String> KEEP_ON_ROLLBACK = Set.of("mrserver.sh", "mrserver.cmd", "mrserver.properties",
            "plugins/MRadmin/starter/starter.lock", "plugins/MRadmin/starter/starter.jar",
            "plugins/MRadmin/starter/starter-new.jar", "plugins/MRadmin/starter/starter.log",
            "plugins/MRadmin/starter/events.log", "plugins/MRadmin/starter/events.reported");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm");

    private Upgrade() {
    }

    // ------------------------------------------------------------------ upgrade

    /** Carries out a waiting order, if there is one; null if there was none. */
    public static Result runPending(StarterFiles files, Consumer<String> say) {
        Path orderFile = files.upgradeDir().resolve("order.properties");
        if (!Files.isRegularFile(orderFile)) {
            return null;
        }
        Properties order = StarterFiles.read(orderFile);
        String from = order.getProperty("from", "?");
        String to = order.getProperty("to", "?");
        Result result;
        Path copy = null;
        try {
            say.accept("Upgrading the server from Minecraft " + from + " to " + to + " (asked for in MRadmin).");
            Map<String, Path> downloads = verify(files, order);
            copy = target(files, order);
            List<String> exclude = new ArrayList<>(StarterFiles.splitList(order.getProperty("exclude", "")));
            exclude.add("cache/");
            exclude.add(rel(files.server(), files.lock()));
            exclude.add(rel(files.server(), files.upgradeDir()) + "/");
            say.accept("Copying the server folder to " + copy + " - this can take a while.");
            long bytes = copyTree(files.server(), copy, exclude);
            say.accept("Copy done (" + (bytes / (1024 * 1024)) + " MB).");
            try {
                swap(files, order, downloads, say);
            } catch (IOException | RuntimeException e) {
                // Nothing has started on the new version yet: put the copy back right away.
                say.accept("ERROR: swapping the files failed (" + e.getMessage() + ") - putting the copy back.");
                writeCopyInfo(files, copy, from, to, bytes);
                rollback(files, say);
                throw e;
            }
            writeCopyInfo(files, copy, from, to, bytes);
            say.accept("The server now runs Minecraft " + to + ". The copy of " + from + " stays in " + copy
                    + " - to go back: mrserver rollback" + (isWaitroom(files) ? "." : " (or the button in MRadmin)."));
            result = new Result(true, from, to, copy.toString(), "");
        } catch (IOException | RuntimeException e) {
            say.accept("ERROR: upgrade to Minecraft " + to + " failed: " + e.getMessage()
                    + " - the server keeps running " + from + ".");
            result = new Result(false, from, to, copy == null ? "" : copy.toString(), String.valueOf(e.getMessage()));
        }
        files.addEvent(result.ok() ? "mc-upgrade" : "mc-upgrade-failed", from + " " + to
                + (result.ok() ? "" : " " + result.error()));
        writeResult(files.upgradeResult(), "upgrade", result);
        deleteTree(files.upgradeDir());
        return result;
    }

    /** Checks the downloaded files: what each is for ("paper", "plugin.NAME", "starter") and the file. */
    static Map<String, Path> verify(StarterFiles files, Properties order) throws IOException {
        Map<String, Path> list = new LinkedHashMap<>();
        for (String key : order.stringPropertyNames().stream().sorted().toList()) {
            if (!key.endsWith(".file")) {
                continue;
            }
            String name = key.substring(0, key.length() - ".file".length());
            String file = order.getProperty(key, "");
            if (!file.matches("[A-Za-z0-9._+\\-]+\\.jar")) {
                throw new IOException("invalid file name in the order: " + file);
            }
            Path p = files.upgradeDir().resolve(file);
            String want = order.getProperty(name + ".sha256", "");
            if (!Files.isRegularFile(p) || want.isEmpty() || !Paper.sha256Of(p).equalsIgnoreCase(want)) {
                throw new IOException(file + " is missing or its checksum does not match");
            }
            list.put(name, p);
        }
        if (!list.containsKey("paper")) {
            throw new IOException("no Paper JAR in the order");
        }
        return list;
    }

    /** The folder for the copy: given in the order or next to the server; must not exist yet, not inside the server. */
    static Path target(StarterFiles files, Properties order) throws IOException {
        String given = order.getProperty("target", "").strip();
        Path server = files.server();
        Path t = given.isEmpty()
                ? server.resolveSibling(server.getFileName() + "-mc" + order.getProperty("from", "old") + "-"
                + LocalDateTime.now().format(STAMP))
                : server.resolve(given).toAbsolutePath().normalize();
        if (t.startsWith(server) || server.startsWith(t)) {
            throw new IOException("the copy must not be inside the server folder: " + t);
        }
        if (Files.exists(t, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("the folder for the copy exists already: " + t);
        }
        Files.createDirectories(t.getParent());
        return t;
    }

    /** Puts the new Paper JAR and plugins in place. */
    private static void swap(StarterFiles files, Properties order, Map<String, Path> downloads, Consumer<String> say)
            throws IOException {
        Path plugins = files.server().resolve("plugins");
        Files.createDirectories(plugins);
        for (var e : downloads.entrySet()) {
            Path file = e.getValue();
            String what = e.getKey();
            if (what.equals("paper")) {
                Path jar = files.server().resolve(LocalSettings.load(files).jar());
                Files.copy(file, jar, StandardCopyOption.REPLACE_EXISTING);
                say.accept("Paper " + order.getProperty("to") + " build " + order.getProperty("paper.build", "?")
                        + " is in place.");
            } else if (what.equals("starter")) {
                Files.copy(file, files.starterJarNew(), StandardCopyOption.REPLACE_EXISTING);
            } else if (what.startsWith("plugin.")) {
                String name = what.substring("plugin.".length());
                for (Path old : jarsOf(plugins, name)) {
                    Files.delete(old);
                }
                Files.copy(file, plugins.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                say.accept(name + " -> " + file.getFileName());
            }
        }
        // The new MC version: the old Paper build must never come back as "previous build".
        Files.deleteIfExists(files.paperPrevious());
        Files.deleteIfExists(files.paperPending());
        Files.deleteIfExists(files.paperPendingInfo());
        Properties launch = StarterFiles.read(files.launch());
        launch.setProperty("minecraft", order.getProperty("to", ""));
        launch.setProperty("paper-build", order.getProperty("paper.build", "-1"));
        StarterFiles.write(files.launch(), launch, "Written by MRadmin - changes are overwritten.");
        Properties state = StarterFiles.read(files.state());
        state.setProperty("paper-build", order.getProperty("paper.build", "-1"));
        state.remove("paper-previous-build");
        state.remove("paper-skip-build");
        StarterFiles.write(files.state(), state, "Written by the MRadmin starter - do not edit.");
        StarterFiles.writeText(files.upgradeFresh(), order.getProperty("to", ""));
    }

    /** JARs in the folder whose plugin.yml / paper-plugin.yml names this plugin. */
    static List<Path> jarsOf(Path plugins, String name) throws IOException {
        List<Path> found = new ArrayList<>();
        try (Stream<Path> list = Files.list(plugins)) {
            for (Path p : list.toList()) {
                if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")
                        && name.equalsIgnoreCase(pluginName(p))) {
                    found.add(p);
                }
            }
        }
        return found;
    }

    /** The plugin name in a JAR, null if it has none. */
    /** The waiting room has no MRadmin (no button there). */
    private static boolean isWaitroom(StarterFiles files) {
        try {
            return Files.isRegularFile(files.role()) && Files.readString(files.role()).strip().equals("waitroom");
        } catch (IOException e) {
            return false;
        }
    }

    public static String pluginName(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (String yml : List.of("paper-plugin.yml", "plugin.yml")) {
                ZipEntry entry = zip.getEntry(yml);
                if (entry == null) {
                    continue;
                }
                try (BufferedReader r = new BufferedReader(new InputStreamReader(zip.getInputStream(entry),
                        StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (line.startsWith("name:")) {
                            return line.substring(5).strip().replaceAll("^['\"]|['\"]$", "");
                        }
                    }
                }
            }
        } catch (IOException ignored) {
            // Not a plugin JAR.
        }
        return null;
    }

    // ------------------------------------------------------------------ rollback

    /**
     * Puts the copy of the last upgrade back: the current server goes aside ({@code <folder>-mc<to>-discarded-<time>}
     * next to it), the copy takes its place. The starter's own files stay (the copy's starter becomes the next one).
     */
    public static Result rollback(StarterFiles files, Consumer<String> say) {
        Properties info = StarterFiles.read(files.upgradeCopy());
        String from = info.getProperty("from", "?");
        String to = info.getProperty("to", "?");
        Path copy = info.getProperty("copy", "").isEmpty() ? null : Path.of(info.getProperty("copy"));
        Result result;
        try {
            if (copy == null || !Files.isDirectory(copy)) {
                throw new IOException("there is no copy to go back to" + (copy == null ? "" : " (" + copy + " is gone)"));
            }
            Path server = files.server();
            Path discard = server.resolveSibling(server.getFileName() + "-mc" + to + "-discarded-"
                    + LocalDateTime.now().format(STAMP));
            say.accept("Going back to Minecraft " + from + ": the " + to + " server goes to " + discard
                    + ", the copy " + copy + " takes its place.");
            Files.createDirectories(discard);
            moveOut(server, server, discard);
            moveIn(copy, copy, server, files);
            deleteTree(copy);
            Files.deleteIfExists(files.upgradeCopy());
            say.accept("Back on Minecraft " + from + ". The " + to + " server is kept in " + discard + ".");
            result = new Result(true, to, from, discard.toString(), "");
        } catch (IOException | RuntimeException e) {
            say.accept("ERROR: going back failed: " + e.getMessage());
            result = new Result(false, to, from, copy == null ? "" : copy.toString(), String.valueOf(e.getMessage()));
        }
        files.addEvent(result.ok() ? "mc-rollback" : "mc-rollback-failed", to + " " + from
                + (result.ok() ? "" : " " + result.error()));
        writeResult(files.rollbackResult(), "rollback", result);
        try {
            Files.deleteIfExists(files.rollbackOrder());
        } catch (IOException ignored) {
            // Tried again next start - and fails then, the copy is gone.
        }
        return result;
    }

    /** Moves everything of {@code dir} (inside {@code root}) to the same place below {@code discard}, except the kept files. */
    private static void moveOut(Path root, Path dir, Path discard) throws IOException {
        for (Path child : children(dir)) {
            String rel = rel(root, child);
            if (KEEP_ON_ROLLBACK.contains(rel)) {
                continue;
            }
            if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS) && keepsBelow(rel)) {
                Files.createDirectories(discard.resolve(rel));
                moveOut(root, child, discard);
                continue;
            }
            Files.move(child, discard.resolve(rel));
        }
    }

    /** Moves everything of the copy into the server, except the kept files (the copy's starter becomes the next one). */
    private static void moveIn(Path root, Path dir, Path server, StarterFiles files) throws IOException {
        for (Path child : children(dir)) {
            String rel = rel(root, child);
            if (KEEP_ON_ROLLBACK.contains(rel)) {
                if (rel.equals(rel(files.server(), files.starterJar()))) {
                    Files.copy(child, files.starterJarNew(), StandardCopyOption.REPLACE_EXISTING);
                }
                continue;
            }
            if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS) && keepsBelow(rel)) {
                Files.createDirectories(server.resolve(rel));
                moveIn(root, child, server, files);
                continue;
            }
            moveTree(child, server.resolve(rel));
        }
    }

    private static boolean keepsBelow(String rel) {
        return KEEP_ON_ROLLBACK.stream().anyMatch(k -> k.startsWith(rel + "/"));
    }

    /** A move that also works to another drive (then copy + delete). */
    private static void moveTree(Path from, Path to) throws IOException {
        try {
            Files.move(from, to);
        } catch (IOException e) {
            copyTree(from, to, List.of());
            deleteTree(from);
        }
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Copies a folder with all files (times kept). {@code exclude}: paths relative to {@code from}, folders end in "/".
     *
     * @return bytes copied
     */
    static long copyTree(Path from, Path to, List<String> exclude) throws IOException {
        long[] bytes = {0};
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                String rel = rel(from, dir);
                if (!rel.isEmpty() && excluded(rel + "/", exclude)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                Files.createDirectories(to.resolve(rel));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String rel = rel(from, file);
                if (!excluded(rel, exclude)) {
                    Files.copy(file, to.resolve(rel), StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
                    bytes[0] += attrs.size();
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return bytes[0];
    }

    static boolean excluded(String rel, List<String> exclude) {
        for (String e : exclude) {
            if (e.isEmpty()) {
                continue;
            }
            if (e.endsWith("/") ? (rel + (rel.endsWith("/") ? "" : "/")).startsWith(e) || rel.equals(e) : rel.equals(e)) {
                return true;
            }
        }
        return false;
    }

    /** Path of {@code p} below {@code root} with "/" as separator, "" for the root itself. */
    static String rel(Path root, Path p) {
        return root.relativize(p.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private static List<Path> children(Path dir) throws IOException {
        try (Stream<Path> list = Files.list(dir)) {
            return list.sorted().toList();
        }
    }

    static void deleteTree(Path dir) {
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
            // Left over - harmless.
        }
    }

    private static void writeCopyInfo(StarterFiles files, Path copy, String from, String to, long bytes)
            throws IOException {
        Properties p = new Properties();
        p.setProperty("copy", copy.toString());
        p.setProperty("from", from);
        p.setProperty("to", to);
        p.setProperty("bytes", String.valueOf(bytes));
        p.setProperty("time", String.valueOf(System.currentTimeMillis()));
        StarterFiles.write(files.upgradeCopy(), p, "Copy of the server before the last Minecraft upgrade (read by MRadmin)");
    }

    private static void writeResult(Path file, String what, Result r) {
        Properties p = new Properties();
        p.setProperty("ok", String.valueOf(r.ok()));
        p.setProperty("from", r.from());
        p.setProperty("to", r.to());
        p.setProperty("folder", r.copy());
        p.setProperty("error", r.error());
        p.setProperty("time", String.valueOf(System.currentTimeMillis()));
        try {
            StarterFiles.write(file, p, "Result of the last " + what + " (read by MRadmin)");
        } catch (IOException ignored) {
            // Only a report.
        }
    }
}
