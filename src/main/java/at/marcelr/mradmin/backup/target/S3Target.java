package at.marcelr.mradmin.backup.target;

import at.marcelr.mradmin.backup.BackupConfig;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An S3-compatible bucket (Amazon, Backblaze B2, Wasabi, Cloudflare R2, MinIO, Hetzner Object Storage ...) with plain
 * HTTPS requests signed with AWS Signature V4 - no SDK. Large files go up in parts (multipart upload).
 */
final class S3Target implements Target {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final long SINGLE_LIMIT = 64L * 1024 * 1024;
    private static final String UNSIGNED = "UNSIGNED-PAYLOAD";

    private final BackupConfig.Target t;

    S3Target(BackupConfig.Target t) {
        this.t = t;
    }

    private String key(String name) {
        String prefix = t.option("prefix").strip().replaceAll("^/+", "");
        if (!prefix.isEmpty() && !prefix.endsWith("/")) {
            prefix += "/";
        }
        return prefix + name;
    }

    private URI uri(String key, Map<String, String> query) {
        String endpoint = t.option("endpoint").strip().replaceAll("/+$", "");
        if (!endpoint.contains("://")) {
            endpoint = "https://" + endpoint;
        }
        URI base = URI.create(endpoint);
        String bucket = t.option("bucket").strip();
        boolean pathStyle = Boolean.parseBoolean(t.option("path-style"));
        String host = pathStyle ? base.getRawAuthority() : bucket + "." + base.getRawAuthority();
        String path = (pathStyle ? "/" + encode(bucket) : "") + "/" + encodePath(key);
        String q = canonicalQuery(query);
        return URI.create(base.getScheme() + "://" + host + path + (q.isEmpty() ? "" : "?" + q));
    }

    private HttpRequest.Builder signed(String method, String key, Map<String, String> query, String payloadHash,
                                       HttpRequest.BodyPublisher body) throws IOException {
        URI uri = uri(key, query);
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        String amzDate = STAMP.format(now);
        String day = amzDate.substring(0, 8);
        String region = t.option("region").isBlank() ? "us-east-1" : t.option("region").strip();
        String host = uri.getRawAuthority();
        String canonical = method + "\n" + uri.getRawPath() + "\n" + canonicalQuery(query) + "\n"
                + "host:" + host + "\n" + "x-amz-content-sha256:" + payloadHash + "\n" + "x-amz-date:" + amzDate + "\n\n"
                + "host;x-amz-content-sha256;x-amz-date\n" + payloadHash;
        String scope = day + "/" + region + "/s3/aws4_request";
        String toSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n" + scope + "\n" + hex(sha256(canonical.getBytes(StandardCharsets.UTF_8)));
        byte[] k = hmac(("AWS4" + t.option("secret-key")).getBytes(StandardCharsets.UTF_8), day);
        k = hmac(k, region);
        k = hmac(k, "s3");
        k = hmac(k, "aws4_request");
        String signature = hex(hmac(k, toSign));
        String auth = "AWS4-HMAC-SHA256 Credential=" + t.option("access-key").strip() + "/" + scope
                + ", SignedHeaders=host;x-amz-content-sha256;x-amz-date, Signature=" + signature;
        return Net.request(uri.toString()).header("x-amz-date", amzDate).header("x-amz-content-sha256", payloadHash)
                .header("Authorization", auth).method(method, body);
    }

    private HttpResponse<String> call(String method, String key, Map<String, String> query, byte[] body) throws IOException {
        HttpResponse<String> r = Net.send(signed(method, key, query, body == null ? hex(sha256(new byte[0])) : UNSIGNED,
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body)).build());
        if (r.statusCode() / 100 != 2 && !(method.equals("DELETE") && r.statusCode() == 404)) {
            throw new IOException("S3: HTTP " + r.statusCode() + ": " + Net.error(r.body()));
        }
        return r;
    }

    @Override
    public String test() throws IOException {
        String probe = key(".mradmin-test");
        call("PUT", probe, Map.of(), "test".getBytes(StandardCharsets.UTF_8));
        call("DELETE", probe, Map.of(), null);
        return t.option("bucket") + "/" + key("");
    }

    @Override
    public String upload(Source file, String name) throws IOException {
        String key = key(name);
        try (InputStream in = file.open()) {
            if (file.size() <= SINGLE_LIMIT) {
                call("PUT", key, Map.of(), in.readAllBytes());
                return key;
            }
            // parts of at least 16 MiB, at most 10,000 of them
            int partSize = (int) Math.max(16L * 1024 * 1024, (file.size() + 9_999) / 10_000);
            String uploadId = tag(call("POST", key, Map.of("uploads", ""), new byte[0]).body(), "UploadId");
            List<String> etags = new ArrayList<>();
            try {
                byte[] buffer = new byte[partSize];
                int n;
                while ((n = Net.fill(in, buffer)) > 0) {
                    byte[] part = n == buffer.length ? buffer : java.util.Arrays.copyOf(buffer, n);
                    HttpResponse<String> r = call("PUT", key, Map.of("partNumber", String.valueOf(etags.size() + 1),
                            "uploadId", uploadId), part);
                    etags.add(r.headers().firstValue("ETag").orElseThrow(() -> new IOException("S3: no ETag for a part")));
                }
                StringBuilder xml = new StringBuilder("<CompleteMultipartUpload>");
                for (int i = 0; i < etags.size(); i++) {
                    xml.append("<Part><PartNumber>").append(i + 1).append("</PartNumber><ETag>")
                            .append(etags.get(i).replace("&", "&amp;").replace("<", "&lt;")).append("</ETag></Part>");
                }
                xml.append("</CompleteMultipartUpload>");
                HttpResponse<String> done = call("POST", key, Map.of("uploadId", uploadId), xml.toString().getBytes(StandardCharsets.UTF_8));
                if (done.body().contains("<Error>")) {
                    throw new IOException("S3: " + Net.error(done.body()));
                }
            } catch (IOException | RuntimeException e) {
                try {
                    call("DELETE", key, Map.of("uploadId", uploadId), null);
                } catch (IOException ignored) {
                    // the bucket's lifecycle rules clean up what is left
                }
                throw e;
            }
            return key;
        }
    }

    @Override
    public void delete(String ref) throws IOException {
        call("DELETE", ref, Map.of(), null);
    }

    @Override
    public void download(String ref, OutputStream out) throws IOException {
        HttpResponse<InputStream> r = Net.stream(signed("GET", ref, Map.of(), hex(sha256(new byte[0])),
                HttpRequest.BodyPublishers.noBody()).build());
        try (InputStream in = r.body()) {
            if (r.statusCode() / 100 != 2) {
                throw new IOException("S3: HTTP " + r.statusCode() + ": " + Net.error(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
            in.transferTo(out);
        }
    }

    // ------------------------------------------------------------ signing helpers

    static String canonicalQuery(Map<String, String> query) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(query).entrySet()) {
            if (!sb.isEmpty()) {
                sb.append('&');
            }
            sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        }
        return sb.toString();
    }

    static String encodePath(String key) {
        StringBuilder sb = new StringBuilder();
        for (String part : key.split("/", -1)) {
            if (!sb.isEmpty()) {
                sb.append('/');
            }
            sb.append(encode(part));
        }
        return key.isEmpty() ? "" : sb.toString();
    }

    /** RFC 3986 encoding as S3 wants it. */
    static String encode(String s) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xFF);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_'
                    || c == '.' || c == '~') {
                sb.append(c);
            } else {
                sb.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return sb.toString();
    }

    private static String tag(String xml, String tag) throws IOException {
        Matcher m = Pattern.compile("<" + tag + ">([^<]*)</" + tag + ">").matcher(xml);
        if (!m.find()) {
            throw new IOException("S3: unexpected answer");
        }
        return m.group(1);
    }

    static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] b) {
        return HexFormat.of().formatHex(b);
    }
}
