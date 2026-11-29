package at.marcelr.mradmin.backup.target;

import at.marcelr.mradmin.backup.BackupConfig;
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpException;
import com.jcraft.jsch.UserInfo;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * An SFTP server (e.g. a Hetzner Storage Box). The host key is pinned: the first test shows its fingerprint and the
 * admin confirms it (stored as {@code host-key}); a different key later stops every connection - before the password
 * is sent.
 */
final class SftpTarget implements Target {

    /** The server's key is not confirmed yet - the web interface asks the admin. */
    static final class UnknownHostKey extends IOException {
        final String fingerprint;

        UnknownHostKey(String fingerprint) {
            super("unknown host key " + fingerprint);
            this.fingerprint = fingerprint;
        }
    }

    private final BackupConfig.Target t;

    SftpTarget(BackupConfig.Target t) {
        this.t = t;
    }

    /** The fingerprint the server showed, if the connection failed because it is not confirmed yet; otherwise null. */
    static String unknownKey(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof UnknownHostKey u) {
                return u.fingerprint;
            }
        }
        return null;
    }

    private interface Work<T> {
        T run(ChannelSftp sftp, String dir) throws SftpException, IOException;
    }

    private <T> T session(Work<T> work) throws IOException {
        Pinned keys = new Pinned(t.option("host-key").strip());
        Session session = null;
        ChannelSftp sftp = null;
        try {
            JSch jsch = new JSch();
            jsch.setHostKeyRepository(keys);
            String key = t.option("private-key").strip();
            if (!key.isEmpty()) {
                String pass = t.option("passphrase");
                jsch.addIdentity("mradmin", key.getBytes(StandardCharsets.UTF_8), null,
                        pass.isEmpty() ? null : pass.getBytes(StandardCharsets.UTF_8));
            }
            int port = 22;
            try {
                port = Integer.parseInt(t.option("port").strip());
            } catch (NumberFormatException ignored) {
                // default port
            }
            session = jsch.getSession(t.option("user").strip(), t.option("host").strip(), port);
            if (!t.option("password").isEmpty()) {
                session.setPassword(t.option("password").getBytes(StandardCharsets.UTF_8));
            }
            session.setConfig("StrictHostKeyChecking", "yes");
            session.setConfig("PreferredAuthentications", "publickey,password,keyboard-interactive");
            session.setUserInfo(new NoPrompts());
            session.setServerAliveInterval(30_000);
            session.connect(20_000);
            sftp = (ChannelSftp) session.openChannel("sftp");
            sftp.connect(20_000);
            String dir = t.option("path").strip();
            if (dir.isEmpty()) {
                dir = ".";
            }
            mkdirs(sftp, dir);
            return work.run(sftp, dir);
        } catch (JSchException e) {
            if (keys.seen != null && keys.pinned.isEmpty()) {
                throw new UnknownHostKey(keys.seen);
            }
            if (keys.seen != null && !keys.pinned.equals(keys.seen)) {
                throw new IOException("the server's key changed (now " + keys.seen + ") - confirm it again only if you know why");
            }
            throw new IOException(e.getMessage(), e);
        } catch (SftpException e) {
            throw new IOException("SFTP: " + e.getMessage(), e);
        } finally {
            if (sftp != null) {
                sftp.disconnect();
            }
            if (session != null) {
                session.disconnect();
            }
        }
    }

    private static void mkdirs(ChannelSftp sftp, String dir) throws SftpException {
        if (dir.equals(".")) {
            return;
        }
        String path = dir.startsWith("/") ? "/" : "";
        for (String part : dir.split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            path = path.isEmpty() || path.endsWith("/") ? path + part : path + "/" + part;
            try {
                sftp.stat(path);
            } catch (SftpException missing) {
                sftp.mkdir(path);
            }
        }
    }

    @Override
    public String test() throws IOException {
        return session((sftp, dir) -> {
            String probe = dir + "/.mradmin-test";
            sftp.put(new java.io.ByteArrayInputStream("test".getBytes(StandardCharsets.UTF_8)), probe);
            sftp.rm(probe);
            return t.option("user") + "@" + t.option("host") + ":" + dir;
        });
    }

    @Override
    public String upload(Source file, String name) throws IOException {
        return session((sftp, dir) -> {
            String part = dir + "/" + name + ".mradmin-part";
            try (InputStream in = file.open()) {
                sftp.put(in, part);
            }
            try {
                sftp.rm(dir + "/" + name);
            } catch (SftpException notThere) {
                // nothing to replace
            }
            sftp.rename(part, dir + "/" + name);
            return name;
        });
    }

    @Override
    public void delete(String ref) throws IOException {
        session((sftp, dir) -> {
            try {
                sftp.rm(dir + "/" + safe(ref));
            } catch (SftpException e) {
                if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) {
                    throw e;
                }
            }
            return null;
        });
    }

    @Override
    public void download(String ref, OutputStream out) throws IOException {
        session((sftp, dir) -> {
            sftp.get(dir + "/" + safe(ref), out);
            return null;
        });
    }

    @Override
    public Space space() {
        try {
            return session((sftp, dir) -> {
                var stat = sftp.statVFS(dir);
                return new Space(stat.getSize() * 1024, stat.getAvailForNonRoot() * 1024);
            });
        } catch (IOException | RuntimeException e) {
            return Space.UNKNOWN;
        }
    }

    private static String safe(String ref) throws IOException {
        if (ref.contains("/") || ref.contains("\\") || ref.startsWith(".")) {
            throw new IOException("invalid name: " + ref);
        }
        return ref;
    }

    static String fingerprint(byte[] key) {
        try {
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(key));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Accepts exactly the confirmed key and remembers the one the server showed. */
    private static final class Pinned implements HostKeyRepository {
        final String pinned;
        volatile String seen;

        Pinned(String pinned) {
            this.pinned = pinned;
        }

        @Override
        public int check(String host, byte[] key) {
            seen = fingerprint(key);
            if (pinned.isEmpty()) {
                return NOT_INCLUDED;
            }
            return pinned.equals(seen) ? OK : CHANGED;
        }

        @Override
        public void add(HostKey hostkey, UserInfo ui) {
            // never stored by JSch - MRadmin keeps the confirmed key in backups.yml
        }

        @Override
        public void remove(String host, String type) {
        }

        @Override
        public void remove(String host, String type, byte[] key) {
        }

        @Override
        public String getKnownHostsRepositoryID() {
            return "mradmin";
        }

        @Override
        public HostKey[] getHostKey() {
            return new HostKey[0];
        }

        @Override
        public HostKey[] getHostKey(String host, String type) {
            return new HostKey[0];
        }
    }

    /** No questions on a console nobody watches. */
    private static final class NoPrompts implements UserInfo {
        @Override
        public String getPassphrase() {
            return null;
        }

        @Override
        public String getPassword() {
            return null;
        }

        @Override
        public boolean promptPassword(String message) {
            return false;
        }

        @Override
        public boolean promptPassphrase(String message) {
            return false;
        }

        @Override
        public boolean promptYesNo(String message) {
            return false;
        }

        @Override
        public void showMessage(String message) {
        }
    }
}
