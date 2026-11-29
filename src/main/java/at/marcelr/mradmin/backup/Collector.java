package at.marcelr.mradmin.backup;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Which files a job backs up, sorted into parts that can be restored on their own (a world, the world data, a plugin
 * folder, the plugin JARs, the server files). Names in the ZIP are the paths below the server folder, so a ZIP can
 * also be unpacked by hand. Without Bukkit: the worlds come in as {@link World} records.
 * <p>
 * Minecraft 26 keeps all worlds of a save in one folder ({@code world/}): {@code level.dat}, {@code players/},
 * {@code data/} for all of them, each world in {@code dimensions/<namespace>/<name>/}. Older layouts (one folder per
 * world) are backed up as a whole per world.
 */
public final class Collector {

    /** Files of the server folder backed up with "server files". */
    public static final List<String> SERVER_FILES = List.of("server.properties", "bukkit.yml", "spigot.yml",
            "commands.yml", "help.yml", "permissions.yml", "eula.txt", "whitelist.json", "ops.json",
            "banned-players.json", "banned-ips.json", "usercache.json", "mrserver.properties", "config/");
    /** Never backed up: MRadmin's starter folder (its copies of MRadmin and Paper, its state) and lock files. */
    public static final List<String> ALWAYS_EXCLUDED = List.of("plugins/MRadmin/starter/", "plugins/MRadmin/backup-state/",
            "session.lock",
            "*.restoring", "*.mradmin-part");

    /** A loaded world: its name, its own folder and the folder of its save (the one with level.dat). */
    public record World(String name, Path folder, Path save) {
    }

    /** A part that can be restored on its own; {@code paths} relative, folders end in "/". */
    public record Part(String id, String kind, String label, List<String> paths) {
    }

    /** One file: where it is and its name in the ZIP. */
    public record Entry(Path source, String name, long size, long time) {
    }

    public record Result(List<Part> parts, List<Entry> entries, long bytes) {
    }

    private Collector() {
    }

    /**
     * @param server      the server folder
     * @param plugins     the plugins folder
     * @param extraExcluded further patterns (folders of local targets, the temporary folder)
     */
    public static Result collect(Path server, Path plugins, List<World> worlds, BackupConfig.Job job,
                                 List<String> extraExcluded) throws IOException {
        Path root = server.toAbsolutePath().normalize();
        List<String> patterns = new ArrayList<>(job.exclude());
        patterns.addAll(ALWAYS_EXCLUDED);
        patterns.addAll(extraExcluded);
        if (!job.pluginJars()) {
            patterns.add(rel(root, plugins) + "/*.jar");
            patterns.add(rel(root, plugins) + "/update/");
        }
        Glob excluded = new Glob(patterns);
        Map<String, Part> parts = new LinkedHashMap<>();

        // worlds: per save the shared data, then each selected world
        Map<Path, List<World>> saves = new LinkedHashMap<>();
        for (World w : worlds) {
            if (job.includesWorld(w.name())) {
                saves.computeIfAbsent(w.save().toAbsolutePath().normalize(), k -> new ArrayList<>()).add(w);
            }
        }
        for (Map.Entry<Path, List<World>> save : saves.entrySet()) {
            Path s = save.getKey();
            String sRel = rel(root, s);
            if (sRel == null) {
                continue;
            }
            boolean nested = Files.isDirectory(s.resolve("dimensions"));
            if (nested) {
                List<String> paths = new ArrayList<>();
                try (Stream<Path> children = Files.list(s)) {
                    for (Path c : children.sorted().toList()) {
                        String name = c.getFileName().toString();
                        if (name.equals("dimensions") || name.equals("session.lock")) {
                            continue;
                        }
                        paths.add(sRel + "/" + name + (Files.isDirectory(c) ? "/" : ""));
                    }
                }
                parts.put("world-data:" + sRel, new Part("world-data:" + sRel, "world-data", sRel, paths));
            }
            for (World w : save.getValue()) {
                String wRel = rel(root, w.folder().toAbsolutePath().normalize());
                if (wRel == null) {
                    continue;
                }
                if (!nested && !wRel.equals(sRel)) {
                    // old layout, but the world lies inside another one's folder (DIM-1 of world_nether): its save counts
                    wRel = sRel;
                }
                parts.putIfAbsent("world:" + w.name(), new Part("world:" + w.name(), "world", w.name(), List.of(wRel + "/")));
            }
        }

        // plugins: one part per folder, files directly in plugins/ (JARs) as one part
        if (job.plugins()) {
            String pRel = rel(root, plugins.toAbsolutePath().normalize());
            if (pRel != null && Files.isDirectory(plugins)) {
                List<String> loose = new ArrayList<>();
                try (Stream<Path> children = Files.list(plugins)) {
                    for (Path c : children.sorted().toList()) {
                        String name = c.getFileName().toString();
                        String path = pRel + "/" + name;
                        if (excluded.matches(path)) {
                            continue;
                        }
                        if (Files.isDirectory(c)) {
                            if (!job.includesPlugin(name)) {
                                continue;
                            }
                            parts.put("plugin:" + name, new Part("plugin:" + name, "plugin", name, List.of(path + "/")));
                        } else {
                            loose.add(path);
                        }
                    }
                }
                if (!loose.isEmpty()) {
                    parts.put("plugin-files", new Part("plugin-files", "plugin-files", pRel, loose));
                }
            }
        }

        if (job.serverFiles()) {
            List<String> paths = new ArrayList<>();
            for (String f : SERVER_FILES) {
                if (!job.includesServerFile(f)) {
                    continue;
                }
                Path p = root.resolve(f);
                if (f.endsWith("/") ? Files.isDirectory(p) : Files.isRegularFile(p)) {
                    paths.add(f);
                }
            }
            if (!paths.isEmpty()) {
                parts.put("server", new Part("server", "server", "", paths));
            }
        }

        // the files of all parts
        List<Entry> entries = new ArrayList<>();
        long[] bytes = {0};
        for (Part part : parts.values()) {
            for (String path : part.paths()) {
                Path p = root.resolve(path);
                if (!path.endsWith("/")) {
                    if (Files.isRegularFile(p) && !excluded.matches(path)) {
                        long size = Files.size(p);
                        entries.add(new Entry(p, path, size, Files.getLastModifiedTime(p).toMillis()));
                        bytes[0] += size;
                    }
                    continue;
                }
                Files.walkFileTree(p, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        String r = rel(root, dir);
                        return r != null && !r.isEmpty() && !dir.equals(p) && excluded.matches(r)
                                ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        String r = rel(root, file);
                        if (r != null && attrs.isRegularFile() && !excluded.matches(r)) {
                            entries.add(new Entry(file, r, attrs.size(), attrs.lastModifiedTime().toMillis()));
                            bytes[0] += attrs.size();
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        // unreadable (locked, gone meanwhile) - the packer reports what it could not read
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
        }
        return new Result(List.copyOf(parts.values()), entries, bytes[0]);
    }

    /** Path below the server folder with "/", "" for the folder itself, null if outside. */
    static String rel(Path root, Path p) {
        Path a = p.toAbsolutePath().normalize();
        if (!a.startsWith(root)) {
            return null;
        }
        return root.relativize(a).toString().replace('\\', '/');
    }
}
