package at.marcelr.mradmin.starter;

import at.marcelr.mradmin.backup.Glob;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Puts parts of a backup back while the server is down: MRadmin writes the order ({@link StarterFiles#restore()}), the
 * starter carries it out before it starts Paper. Each part is a path of the ZIP (a folder ends in "/", e.g.
 * {@code world/dimensions/minecraft/overworld/}, or a file, e.g. {@code server.properties}); what is there now is
 * deleted first and then filled from the ZIP. Paths matching {@code keep} are never touched (the starter's own files,
 * MRadmin's backup settings and list). Nothing happens if the ZIP is not the one MRadmin checked (SHA-256).
 */
public final class Restore {

    /** What happened, written to {@link StarterFiles#restoreResult()} for MRadmin. */
    public record Result(boolean ok, String id, int files, String error) {
    }

    private Restore() {
    }

    /** Carries out a waiting order, if there is one; null if there was none. */
    public static Result runPending(StarterFiles files, java.util.function.Consumer<String> say) {
        Path order = files.restore();
        if (!Files.isRegularFile(order)) {
            return null;
        }
        Properties p = StarterFiles.read(order);
        String id = p.getProperty("id", "");
        Result result;
        try {
            Path zip = Path.of(p.getProperty("zip", ""));
            List<String> parts = list(p.getProperty("parts", ""));
            List<String> keep = list(p.getProperty("keep", ""));
            say.accept("Restoring backup " + id + " (" + parts.size() + " parts) - this can take a while.");
            int count = apply(files.server(), zip, p.getProperty("sha256", ""), parts, new Glob(keep));
            say.accept("Backup " + id + " restored (" + count + " files).");
            result = new Result(true, id, count, "");
        } catch (IOException | RuntimeException e) {
            say.accept("ERROR: restoring backup " + id + " failed: " + e.getMessage());
            result = new Result(false, id, 0, String.valueOf(e.getMessage()));
        }
        Properties r = new Properties();
        r.setProperty("id", id);
        r.setProperty("ok", String.valueOf(result.ok()));
        r.setProperty("files", String.valueOf(result.files()));
        r.setProperty("error", result.error());
        r.setProperty("time", String.valueOf(System.currentTimeMillis()));
        try {
            StarterFiles.write(files.restoreResult(), r, "Result of the last restore (read by MRadmin)");
            Files.deleteIfExists(order);
        } catch (IOException e) {
            say.accept("ERROR: could not write the restore result: " + e.getMessage());
        }
        return result;
    }

    static List<String> list(String value) {
        return Arrays.stream(value.split("\n|,")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    /**
     * Deletes the parts in {@code server} and fills them from the ZIP.
     *
     * @return number of files written
     */
    public static int apply(Path server, Path zip, String sha256, List<String> parts, Glob keep) throws IOException {
        Path root = server.toAbsolutePath().normalize();
        if (!Files.isRegularFile(zip)) {
            throw new IOException("backup file not found: " + zip);
        }
        if (!sha256.isEmpty() && !sha256.equalsIgnoreCase(sha256(zip))) {
            throw new IOException("the backup file changed (checksum) - nothing was touched");
        }
        if (parts.isEmpty()) {
            throw new IOException("nothing selected");
        }
        List<String> clean = new ArrayList<>();
        for (String part : parts) {
            String c = part.replace('\\', '/');
            if (c.startsWith("/") || c.isBlank()) {
                throw new IOException("invalid part: " + part);
            }
            inside(root, c);
            clean.add(c);
        }
        for (String part : clean) {
            Path target = inside(root, part);
            if (part.endsWith("/")) {
                deleteTree(root, target, keep);
            } else if (!keep.matches(part)) {
                Files.deleteIfExists(target);
            }
        }
        int count = 0;
        byte[] buffer = new byte[1 << 16];
        try (InputStream in = Files.newInputStream(zip); ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                String name = e.getName();
                if (e.isDirectory() || !selected(name, clean) || keep.matches(name)) {
                    continue;
                }
                Path out = inside(root, name);
                Files.createDirectories(out.getParent());
                Path temp = out.resolveSibling(out.getFileName() + ".restoring");
                try (var o = Files.newOutputStream(temp)) {
                    int n;
                    while ((n = z.read(buffer)) > 0) {
                        o.write(buffer, 0, n);
                    }
                }
                Files.move(temp, out, StandardCopyOption.REPLACE_EXISTING);
                if (e.getLastModifiedTime() != null) {
                    Files.setLastModifiedTime(out, e.getLastModifiedTime());
                }
                count++;
            }
        }
        return count;
    }

    static boolean selected(String name, List<String> parts) {
        for (String part : parts) {
            if (part.endsWith("/") ? name.startsWith(part) : name.equals(part)) {
                return true;
            }
        }
        return false;
    }

    /** The path below the server folder - never outside (a ZIP could name "../"). */
    static Path inside(Path root, String relative) throws IOException {
        Path p = root.resolve(relative).normalize();
        if (!p.startsWith(root) || p.equals(root)) {
            throw new IOException("path outside the server folder: " + relative);
        }
        return p;
    }

    private static void deleteTree(Path root, Path dir, Glob keep) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (!keep.matches(root.relativize(file).toString().replace('\\', '/'))) {
                    Files.delete(file);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                try {
                    Files.delete(d);
                } catch (DirectoryNotEmptyException kept) {
                    // something to keep is inside
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    public static String sha256(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            try (InputStream in = Files.newInputStream(file)) {
                int n;
                while ((n = in.read(buffer)) > 0) {
                    md.update(buffer, 0, n);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
