package at.marcelr.mradmin.backup.target;

import at.marcelr.mradmin.backup.BackupConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

/**
 * Google Drive with the server's own Google app, scope {@code drive.file}: MRadmin only sees the files it made itself
 * (the folder "MRadmin Backups" and the backups in it), nothing else of the drive. Resumable uploads in pieces.
 */
final class GoogleDriveTarget implements Target {

    private static final String API = "https://www.googleapis.com/drive/v3/files";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";

    private final BackupConfig.Target t;
    private final CloudLogin login;
    /** The folder made on first use (kept in memory; MRadmin stores it as folder-id once known). */
    private volatile String folder;

    GoogleDriveTarget(BackupConfig.Target t, CloudLogin login) {
        this.t = t;
        this.login = login;
        this.folder = t.option("folder-id");
    }

    private HttpRequest.Builder authed(String url) throws IOException {
        return Net.request(url).header("Authorization", "Bearer " + login.accessToken(t));
    }

    /** The backup folder: the stored one, otherwise one named "MRadmin Backups" made by MRadmin, otherwise a new one. */
    String folder() throws IOException {
        if (folder != null && !folder.isBlank()) {
            return folder;
        }
        String q = URLEncoder.encode("name = 'MRadmin Backups' and mimeType = 'application/vnd.google-apps.folder' and trashed = false",
                StandardCharsets.UTF_8);
        JsonObject found = Net.ok(Net.send(authed(API + "?q=" + q + "&fields=files(id)").GET().build()));
        JsonArray files = found.getAsJsonArray("files");
        if (files != null && !files.isEmpty()) {
            folder = Net.str(files.get(0).getAsJsonObject(), "id");
            return folder;
        }
        JsonObject meta = new JsonObject();
        meta.addProperty("name", "MRadmin Backups");
        meta.addProperty("mimeType", "application/vnd.google-apps.folder");
        JsonObject made = Net.ok(Net.send(authed(API + "?fields=id").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(meta.toString())).build()));
        folder = Net.str(made, "id");
        return folder;
    }

    @Override
    public String test() throws IOException {
        String id = upload(new Source() {
            @Override
            public long size() {
                return 4;
            }

            @Override
            public InputStream open() {
                return new java.io.ByteArrayInputStream("test".getBytes(StandardCharsets.UTF_8));
            }
        }, ".mradmin-test");
        delete(id);
        return t.option("account");
    }

    @Override
    public String upload(Source file, String name) throws IOException {
        JsonObject meta = new JsonObject();
        meta.addProperty("name", name);
        JsonArray parents = new JsonArray();
        parents.add(folder());
        meta.add("parents", parents);
        HttpResponse<String> start = Net.send(authed(UPLOAD + "?uploadType=resumable&fields=id")
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("X-Upload-Content-Type", "application/zip")
                .header("X-Upload-Content-Length", String.valueOf(file.size()))
                .POST(HttpRequest.BodyPublishers.ofString(meta.toString())).build());
        Net.ok(start);
        String session = start.headers().firstValue("Location").orElseThrow(() -> new IOException("Google Drive: no upload address"));
        long size = file.size();
        try (InputStream in = file.open()) {
            byte[] buffer = new byte[Net.CHUNK];
            long offset = 0;
            if (size == 0) {
                return Net.str(Net.ok(Net.send(Net.request(session).header("Content-Range", "bytes */0")
                        .PUT(HttpRequest.BodyPublishers.noBody()).build())), "id");
            }
            while (offset < size) {
                int n = Net.fill(in, buffer);
                if (n <= 0) {
                    throw new IOException("Google Drive: file ended early");
                }
                byte[] part = n == buffer.length ? buffer : java.util.Arrays.copyOf(buffer, n);
                HttpResponse<String> r = Net.send(Net.request(session)
                        .header("Content-Range", "bytes " + offset + "-" + (offset + n - 1) + "/" + size)
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(part)).build());
                offset += n;
                if (r.statusCode() == 308) {
                    continue;
                }
                JsonObject done = Net.ok(r);
                if (offset >= size) {
                    return Net.str(done, "id");
                }
            }
        }
        throw new IOException("Google Drive: upload did not finish");
    }

    @Override
    public void delete(String ref) throws IOException {
        HttpResponse<String> r = Net.send(authed(API + "/" + URLEncoder.encode(ref, StandardCharsets.UTF_8)).DELETE().build());
        if (r.statusCode() != 404) {
            Net.ok(r);
        }
    }

    @Override
    public void download(String ref, OutputStream out) throws IOException {
        HttpResponse<InputStream> r = Net.stream(authed(API + "/" + URLEncoder.encode(ref, StandardCharsets.UTF_8) + "?alt=media").GET().build());
        try (InputStream in = r.body()) {
            if (r.statusCode() / 100 != 2) {
                throw new IOException("Google Drive: HTTP " + r.statusCode() + ": " + Net.error(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
            in.transferTo(out);
        }
    }

    @Override
    public Space space() {
        try {
            JsonObject o = Net.ok(Net.send(authed("https://www.googleapis.com/drive/v3/about?fields=storageQuota").GET().build()));
            JsonObject q = o.getAsJsonObject("storageQuota");
            if (q == null || !q.has("limit")) {
                return Space.UNKNOWN;
            }
            long limit = q.get("limit").getAsLong();
            return new Space(limit, limit - q.get("usage").getAsLong());
        } catch (IOException | RuntimeException e) {
            return Space.UNKNOWN;
        }
    }
}
