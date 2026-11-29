package at.marcelr.mradmin.backup.target;

import at.marcelr.mradmin.backup.BackupConfig;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

/**
 * Dropbox with the server's own Dropbox app of the kind "App folder": MRadmin only sees "Apps/&lt;app name&gt;".
 * Uploads in pieces through an upload session.
 */
final class DropboxTarget implements Target {

    private static final String CONTENT = "https://content.dropboxapi.com/2/files/";
    private static final String API = "https://api.dropboxapi.com/2/files/";

    private final BackupConfig.Target t;
    private final CloudLogin login;

    DropboxTarget(BackupConfig.Target t, CloudLogin login) {
        this.t = t;
        this.login = login;
    }

    private HttpRequest.Builder authed(String url) throws IOException {
        return Net.request(url).header("Authorization", "Bearer " + login.accessToken(t));
    }

    /** Dropbox wants the JSON of this header in plain ASCII. */
    static String ascii(String json) {
        StringBuilder sb = new StringBuilder();
        for (char c : json.toCharArray()) {
            sb.append(c < 0x7F ? String.valueOf(c) : String.format("\\u%04x", (int) c));
        }
        return sb.toString();
    }

    @Override
    public String test() throws IOException {
        String path = upload(new Source() {
            @Override
            public long size() {
                return 4;
            }

            @Override
            public InputStream open() {
                return new java.io.ByteArrayInputStream("test".getBytes(StandardCharsets.UTF_8));
            }
        }, "mradmin-test.txt");
        delete(path);
        return t.option("account");
    }

    @Override
    public String upload(Source file, String name) throws IOException {
        String path = "/" + name;
        long size = file.size();
        try (InputStream in = file.open()) {
            byte[] buffer = new byte[Net.CHUNK];
            int n = Net.fill(in, buffer);
            JsonObject start = Net.ok(Net.send(authed(CONTENT + "upload_session/start")
                    .header("Content-Type", "application/octet-stream")
                    .header("Dropbox-API-Arg", "{\"close\":false}")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(java.util.Arrays.copyOf(buffer, n))).build()));
            String session = Net.str(start, "session_id");
            long offset = n;
            while (offset < size) {
                n = Net.fill(in, buffer);
                if (n <= 0) {
                    throw new IOException("Dropbox: file ended early");
                }
                JsonObject arg = new JsonObject();
                JsonObject cursor = new JsonObject();
                cursor.addProperty("session_id", session);
                cursor.addProperty("offset", offset);
                arg.add("cursor", cursor);
                arg.addProperty("close", false);
                Net.ok(Net.send(authed(CONTENT + "upload_session/append_v2")
                        .header("Content-Type", "application/octet-stream")
                        .header("Dropbox-API-Arg", ascii(arg.toString()))
                        .POST(HttpRequest.BodyPublishers.ofByteArray(n == buffer.length ? buffer : java.util.Arrays.copyOf(buffer, n))).build()));
                offset += n;
            }
            JsonObject arg = new JsonObject();
            JsonObject cursor = new JsonObject();
            cursor.addProperty("session_id", session);
            cursor.addProperty("offset", offset);
            arg.add("cursor", cursor);
            JsonObject commit = new JsonObject();
            commit.addProperty("path", path);
            commit.addProperty("mode", "overwrite");
            arg.add("commit", commit);
            JsonObject done = Net.ok(Net.send(authed(CONTENT + "upload_session/finish")
                    .header("Content-Type", "application/octet-stream")
                    .header("Dropbox-API-Arg", ascii(arg.toString()))
                    .POST(HttpRequest.BodyPublishers.noBody()).build()));
            String stored = Net.str(done, "path_lower");
            return stored.isEmpty() ? path : stored;
        }
    }

    @Override
    public void delete(String ref) throws IOException {
        JsonObject arg = new JsonObject();
        arg.addProperty("path", ref);
        HttpResponse<String> r = Net.send(authed(API + "delete_v2").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(arg.toString())).build());
        if (r.statusCode() == 409 && r.body().contains("not_found")) {
            return;
        }
        Net.ok(r);
    }

    @Override
    public void download(String ref, OutputStream out) throws IOException {
        JsonObject arg = new JsonObject();
        arg.addProperty("path", ref);
        HttpResponse<InputStream> r = Net.stream(authed(CONTENT + "download").header("Dropbox-API-Arg", ascii(arg.toString()))
                .POST(HttpRequest.BodyPublishers.noBody()).build());
        try (InputStream in = r.body()) {
            if (r.statusCode() / 100 != 2) {
                throw new IOException("Dropbox: HTTP " + r.statusCode() + ": " + Net.error(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
            in.transferTo(out);
        }
    }

    @Override
    public Space space() {
        try {
            JsonObject o = Net.ok(Net.send(authed("https://api.dropboxapi.com/2/users/get_space_usage")
                    .POST(HttpRequest.BodyPublishers.noBody()).build()));
            long used = o.get("used").getAsLong();
            JsonObject alloc = o.getAsJsonObject("allocation");
            if (alloc == null || !alloc.has("allocated")) {
                return Space.UNKNOWN;
            }
            long total = alloc.get("allocated").getAsLong();
            return new Space(total, total - used);
        } catch (IOException | RuntimeException e) {
            return Space.UNKNOWN;
        }
    }
}
