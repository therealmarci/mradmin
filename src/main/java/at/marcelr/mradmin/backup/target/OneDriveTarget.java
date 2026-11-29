package at.marcelr.mradmin.backup.target;

import at.marcelr.mradmin.backup.BackupConfig;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

/**
 * OneDrive with the server's own Microsoft app, scope {@code Files.ReadWrite.AppFolder}: MRadmin only writes to its
 * app folder ("Apps/&lt;app name&gt;"), nothing else of the drive. Uploads in pieces through an upload session.
 */
final class OneDriveTarget implements Target {

    private static final String GRAPH = "https://graph.microsoft.com/v1.0/me/drive";

    private final BackupConfig.Target t;
    private final CloudLogin login;

    OneDriveTarget(BackupConfig.Target t, CloudLogin login) {
        this.t = t;
        this.login = login;
    }

    private HttpRequest.Builder authed(String url) throws IOException {
        return Net.request(url).header("Authorization", "Bearer " + login.accessToken(t));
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
        }, "mradmin-test.txt");
        delete(id);
        return t.option("account");
    }

    @Override
    public String upload(Source file, String name) throws IOException {
        String path = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        JsonObject body = new JsonObject();
        JsonObject item = new JsonObject();
        item.addProperty("@microsoft.graph.conflictBehavior", "replace");
        body.add("item", item);
        JsonObject session = Net.ok(Net.send(authed(GRAPH + "/special/approot:/" + path + ":/createUploadSession")
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build()));
        String url = Net.str(session, "uploadUrl");
        long size = file.size();
        try (InputStream in = file.open()) {
            byte[] buffer = new byte[Net.CHUNK];
            long offset = 0;
            while (offset < size) {
                int n = Net.fill(in, buffer);
                if (n <= 0) {
                    throw new IOException("OneDrive: file ended early");
                }
                byte[] part = n == buffer.length ? buffer : java.util.Arrays.copyOf(buffer, n);
                // the upload address carries its own authorisation - no token header
                HttpResponse<String> r = Net.send(Net.request(url)
                        .header("Content-Range", "bytes " + offset + "-" + (offset + n - 1) + "/" + size)
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(part)).build());
                offset += n;
                JsonObject o = Net.ok(r);
                if (offset >= size && o.has("id")) {
                    return Net.str(o, "id");
                }
            }
        }
        throw new IOException("OneDrive: upload did not finish");
    }

    @Override
    public void delete(String ref) throws IOException {
        HttpResponse<String> r = Net.send(authed(GRAPH + "/items/" + URLEncoder.encode(ref, StandardCharsets.UTF_8)).DELETE().build());
        if (r.statusCode() != 404) {
            Net.ok(r);
        }
    }

    @Override
    public void download(String ref, OutputStream out) throws IOException {
        HttpResponse<InputStream> r = Net.stream(authed(GRAPH + "/items/" + URLEncoder.encode(ref, StandardCharsets.UTF_8) + "/content").GET().build());
        try (InputStream in = r.body()) {
            if (r.statusCode() / 100 != 2) {
                throw new IOException("OneDrive: HTTP " + r.statusCode() + ": " + Net.error(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
            in.transferTo(out);
        }
    }

    @Override
    public Space space() {
        try {
            JsonObject o = Net.ok(Net.send(authed(GRAPH + "?$select=quota").GET().build()));
            JsonObject q = o.getAsJsonObject("quota");
            if (q == null || !q.has("remaining")) {
                return Space.UNKNOWN;
            }
            return new Space(q.has("total") ? q.get("total").getAsLong() : -1, q.get("remaining").getAsLong());
        } catch (IOException | RuntimeException e) {
            return Space.UNKNOWN;
        }
    }
}
