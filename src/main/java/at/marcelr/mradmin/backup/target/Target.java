package at.marcelr.mradmin.backup.target;

import at.marcelr.mradmin.backup.BackupConfig;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;

/**
 * Where backups go: a folder, an SFTP server, an S3 bucket or a cloud drive. Every call blocks and runs in the
 * background (never on the server thread).
 */
public interface Target {

    /** The file to store: its size and how to read it (throttled and counted by MRadmin). */
    interface Source {
        long size();

        InputStream open() throws IOException;
    }

    /**
     * Writes and deletes a small test file.
     *
     * @return what is worth knowing (free space, account), may be empty
     */
    String test() throws IOException;

    /** Stores a backup under {@code name}; returns how to find it again (path or id). */
    String upload(Source file, String name) throws IOException;

    void delete(String ref) throws IOException;

    /** Writes the stored backup to {@code out}. */
    void download(String ref, OutputStream out) throws IOException;

    /** The file on this machine (local targets), otherwise null. */
    default Path localFile(String ref) {
        return null;
    }

    /** Size of the storage and what is left of it, in bytes; -1 where unknown. */
    record Space(long total, long free) {
        public static final Space UNKNOWN = new Space(-1, -1);
    }

    /** How big the storage is and how much is free (one request to the target). */
    default Space space() {
        return Space.UNKNOWN;
    }

    /** Free space in bytes, -1 if unknown. */
    default long free() {
        return space().free();
    }

    /** SFTP: the fingerprint of a server key not confirmed yet, if that is why it failed; otherwise null. */
    static String unknownHostKey(Throwable e) {
        return SftpTarget.unknownKey(e);
    }

    /** The target described by {@code t}; cloud targets get a fresh access token through {@code tokens}. */
    static Target of(BackupConfig.Target t, Path server, CloudLogin tokens) {
        return switch (t.type()) {
            case "sftp" -> new SftpTarget(t);
            case "s3" -> new S3Target(t);
            case "gdrive" -> new GoogleDriveTarget(t, tokens);
            case "onedrive" -> new OneDriveTarget(t, tokens);
            case "dropbox" -> new DropboxTarget(t, tokens);
            default -> new LocalTarget(t, server);
        };
    }
}
