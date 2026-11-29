package at.marcelr.mradmin.backup.target;

import at.marcelr.mradmin.backup.BackupConfig;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A folder on this machine (also a mounted NAS): path relative to the server folder or absolute. */
public final class LocalTarget implements Target {

    private final Path folder;

    LocalTarget(BackupConfig.Target t, Path server) {
        String path = t.option("path").isBlank() ? "backups" : t.option("path").strip();
        this.folder = server.resolve(path).toAbsolutePath().normalize();
    }

    /** The folder (MRadmin leaves it out of backups and packs straight into it). */
    public Path folder() {
        return folder;
    }

    @Override
    public String test() throws IOException {
        Files.createDirectories(folder);
        Path probe = folder.resolve(".mradmin-test");
        Files.writeString(probe, "test");
        Files.delete(probe);
        return folder.toString();
    }

    @Override
    public String upload(Source file, String name) throws IOException {
        Files.createDirectories(folder);
        Path out = folder.resolve(name);
        Path temp = folder.resolve(name + ".mradmin-part");
        try (InputStream in = file.open()) {
            Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
        Files.move(temp, out, StandardCopyOption.REPLACE_EXISTING);
        return name;
    }

    @Override
    public void delete(String ref) throws IOException {
        Files.deleteIfExists(resolve(ref));
    }

    @Override
    public void download(String ref, OutputStream out) throws IOException {
        Files.copy(resolve(ref), out);
    }

    @Override
    public Path localFile(String ref) {
        try {
            Path p = resolve(ref);
            return Files.isRegularFile(p) ? p : null;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public Space space() {
        try {
            Files.createDirectories(folder);
            var store = Files.getFileStore(folder);
            return new Space(store.getTotalSpace(), store.getUsableSpace());
        } catch (IOException e) {
            return Space.UNKNOWN;
        }
    }

    private Path resolve(String ref) throws IOException {
        Path p = folder.resolve(ref).normalize();
        if (!p.getParent().equals(folder)) {
            throw new IOException("not in the backup folder: " + ref);
        }
        return p;
    }
}
