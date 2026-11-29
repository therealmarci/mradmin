package at.marcelr.mradmin.backup.target;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

/** HTTP for the targets of the backups: one client, forms, JSON, readable errors. */
public final class Net {

    /** Pieces of an upload (fits Google's 256 KiB and OneDrive's 320 KiB rules, below Dropbox's 150 MB). */
    public static final int CHUNK = 320 * 1024 * 50;

    static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    private Net() {
    }

    static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10))
                .header("User-Agent", "MRadmin-Backup");
    }

    static String form(Map<String, String> values) {
        return values.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    static HttpResponse<String> postForm(String url, Map<String, String> values) throws IOException {
        return send(request(url).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(values))).build());
    }

    static HttpResponse<String> send(HttpRequest request) throws IOException {
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    static HttpResponse<InputStream> stream(HttpRequest request) throws IOException {
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    static JsonObject json(HttpResponse<String> response) throws IOException {
        try {
            return JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("unexpected answer (HTTP " + response.statusCode() + ")");
        }
    }

    /** The JSON of a successful answer, otherwise an exception with the service's own error text. */
    static JsonObject ok(HttpResponse<String> response) throws IOException {
        if (response.statusCode() / 100 != 2) {
            throw new IOException("HTTP " + response.statusCode() + ": " + error(response.body()));
        }
        return response.body().isBlank() ? new JsonObject() : json(response);
    }

    static String error(String body) {
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            for (String key : new String[]{"error_description", "error_summary", "message", "error"}) {
                if (o.has(key)) {
                    var v = o.get(key);
                    if (v.isJsonPrimitive()) {
                        return v.getAsString();
                    }
                    if (v.isJsonObject() && v.getAsJsonObject().has("message")) {
                        return v.getAsJsonObject().get("message").getAsString();
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // not JSON (S3 answers XML)
        }
        String b = body.replaceAll("\\s+", " ").strip();
        int m = b.indexOf("<Message>");
        if (m >= 0) {
            int e = b.indexOf("</Message>", m);
            return b.substring(m + 9, e < 0 ? b.length() : e);
        }
        return b.length() > 200 ? b.substring(0, 200) + "…" : b;
    }

    static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    /** Reads up to {@code buffer.length} bytes (fewer only at the end). */
    static int fill(InputStream in, byte[] buffer) throws IOException {
        int total = 0;
        while (total < buffer.length) {
            int n = in.read(buffer, total, buffer.length - total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }
}
