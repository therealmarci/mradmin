package at.marcelr.mradmin.backup.target;

import at.marcelr.mradmin.backup.BackupConfig;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Signing in to the cloud drives with the server's own app (client id from the admin): Google Drive and OneDrive by
 * device code (MRadmin shows a code, the admin enters it on the provider's page), Dropbox by a code the admin copies
 * back. Keeps the access tokens in memory and renews them with the refresh token; the refresh token itself is stored
 * in backups.yml by the caller ({@link Listener}).
 */
public final class CloudLogin {

    /** A refresh token and the account it belongs to, for backups.yml. */
    public interface Listener {
        void connected(String target, String refreshToken, String account);
    }

    /** A sign-in in progress: what the admin enters where, or the link for Dropbox. */
    public record Pending(String target, String state, String code, String url, long expires, String error) {
    }

    private record Token(String value, long until) {
    }

    private static final String GOOGLE_SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String ONEDRIVE_SCOPE = "Files.ReadWrite.AppFolder User.Read offline_access";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Listener listener;
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    /** Dropbox: target -> PKCE verifier of the open sign-in */
    private final Map<String, String> verifiers = new ConcurrentHashMap<>();

    public CloudLogin(Listener listener) {
        this.listener = listener;
    }

    /** Forgets the access token (target edited or disconnected). */
    public void forget(String target) {
        tokens.remove(target);
        pending.remove(target);
        verifiers.remove(target);
    }

    public Pending pending(String target) {
        Pending p = pending.get(target);
        if (p != null && p.state().equals("pending") && p.expires() < System.currentTimeMillis()) {
            p = new Pending(target, "expired", "", "", p.expires(), "");
            pending.put(target, p);
        }
        return p;
    }

    // ------------------------------------------------------------ access tokens

    /** A valid access token, renewed with the refresh token when needed. */
    public String accessToken(BackupConfig.Target t) throws IOException {
        Token cached = tokens.get(t.id());
        if (cached != null && cached.until() > System.currentTimeMillis() + 60_000) {
            return cached.value();
        }
        String refresh = t.option("refresh-token");
        if (refresh.isEmpty()) {
            throw new IOException("not connected - sign in first (Connect)");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refresh);
        form.put("client_id", t.option("client-id"));
        String url = switch (t.type()) {
            case "gdrive" -> {
                form.put("client_secret", t.option("client-secret"));
                yield "https://oauth2.googleapis.com/token";
            }
            case "onedrive" -> {
                form.put("scope", ONEDRIVE_SCOPE);
                yield "https://login.microsoftonline.com/" + tenant(t) + "/oauth2/v2.0/token";
            }
            case "dropbox" -> "https://api.dropboxapi.com/oauth2/token";
            default -> throw new IOException("no cloud target");
        };
        JsonObject o = Net.ok(Net.postForm(url, form));
        String access = Net.str(o, "access_token");
        long seconds = o.has("expires_in") ? o.get("expires_in").getAsLong() : 3600;
        tokens.put(t.id(), new Token(access, System.currentTimeMillis() + seconds * 1000));
        // Microsoft hands out a new refresh token each time - keep the newest
        String newRefresh = Net.str(o, "refresh_token");
        if (!newRefresh.isEmpty() && !newRefresh.equals(refresh)) {
            listener.connected(t.id(), newRefresh, t.option("account"));
        }
        return access;
    }

    private static String tenant(BackupConfig.Target t) {
        String tenant = t.option("tenant");
        return tenant.isBlank() ? "common" : URLEncoder.encode(tenant.strip(), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------ sign-in

    /** Starts the sign-in of a cloud target. */
    public Pending start(BackupConfig.Target t) throws IOException {
        forget(t.id());
        if (t.option("client-id").isBlank()) {
            throw new IOException("client id missing");
        }
        return switch (t.type()) {
            case "gdrive" -> device(t, "https://oauth2.googleapis.com/device/code",
                    Map.of("client_id", t.option("client-id"), "scope", GOOGLE_SCOPE));
            case "onedrive" -> device(t, "https://login.microsoftonline.com/" + tenant(t) + "/oauth2/v2.0/devicecode",
                    Map.of("client_id", t.option("client-id"), "scope", ONEDRIVE_SCOPE));
            case "dropbox" -> dropbox(t);
            default -> throw new IOException("no cloud target");
        };
    }

    private Pending device(BackupConfig.Target t, String url, Map<String, String> form) throws IOException {
        JsonObject o = Net.ok(Net.postForm(url, form));
        String deviceCode = Net.str(o, "device_code");
        String link = Net.str(o, "verification_url").isEmpty() ? Net.str(o, "verification_uri") : Net.str(o, "verification_url");
        long expires = System.currentTimeMillis() + (o.has("expires_in") ? o.get("expires_in").getAsLong() : 900) * 1000;
        int interval = o.has("interval") ? Math.max(2, o.get("interval").getAsInt()) : 5;
        Pending p = new Pending(t.id(), "pending", Net.str(o, "user_code"), link, expires, "");
        pending.put(t.id(), p);
        Thread.ofVirtual().name("MRadmin cloud sign-in").start(() -> poll(t, deviceCode, interval, p));
        return p;
    }

    private void poll(BackupConfig.Target t, String deviceCode, int interval, Pending started) {
        long wait = interval * 1000L;
        while (pending.get(t.id()) == started && System.currentTimeMillis() < started.expires()) {
            try {
                Thread.sleep(wait);
                Map<String, String> form = new LinkedHashMap<>();
                form.put("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
                form.put("client_id", t.option("client-id"));
                form.put("device_code", deviceCode);
                String url;
                if (t.type().equals("gdrive")) {
                    form.put("client_secret", t.option("client-secret"));
                    url = "https://oauth2.googleapis.com/token";
                } else {
                    url = "https://login.microsoftonline.com/" + tenant(t) + "/oauth2/v2.0/token";
                }
                var response = Net.postForm(url, form);
                JsonObject o = Net.json(response);
                if (response.statusCode() / 100 == 2) {
                    String access = Net.str(o, "access_token");
                    long seconds = o.has("expires_in") ? o.get("expires_in").getAsLong() : 3600;
                    tokens.put(t.id(), new Token(access, System.currentTimeMillis() + seconds * 1000));
                    String account = account(t.type(), access);
                    listener.connected(t.id(), Net.str(o, "refresh_token"), account);
                    pending.put(t.id(), new Pending(t.id(), "done", "", "", started.expires(), account));
                    return;
                }
                String error = Net.str(o, "error");
                if (error.equals("slow_down")) {
                    wait += 5000;
                } else if (!error.equals("authorization_pending")) {
                    pending.put(t.id(), new Pending(t.id(), "failed", "", "", started.expires(), Net.error(response.body())));
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException e) {
                pending.put(t.id(), new Pending(t.id(), "failed", "", "", started.expires(), String.valueOf(e.getMessage())));
                return;
            }
        }
    }

    private Pending dropbox(BackupConfig.Target t) {
        byte[] raw = new byte[48];
        RANDOM.nextBytes(raw);
        String verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        String challenge;
        try {
            challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        verifiers.put(t.id(), verifier);
        String url = "https://www.dropbox.com/oauth2/authorize?response_type=code&token_access_type=offline"
                + "&code_challenge_method=S256&code_challenge=" + challenge
                + "&client_id=" + URLEncoder.encode(t.option("client-id"), StandardCharsets.UTF_8);
        Pending p = new Pending(t.id(), "paste", "", url, System.currentTimeMillis() + 10 * 60_000, "");
        pending.put(t.id(), p);
        return p;
    }

    /** Dropbox: the code the admin copied from Dropbox's page. */
    public Pending finish(BackupConfig.Target t, String code) throws IOException {
        String verifier = verifiers.get(t.id());
        if (verifier == null) {
            throw new IOException("start the sign-in first");
        }
        JsonObject o = Net.ok(Net.postForm("https://api.dropboxapi.com/oauth2/token", Map.of(
                "grant_type", "authorization_code", "code", code.strip(), "client_id", t.option("client-id"),
                "code_verifier", verifier)));
        verifiers.remove(t.id());
        String access = Net.str(o, "access_token");
        long seconds = o.has("expires_in") ? o.get("expires_in").getAsLong() : 3600;
        tokens.put(t.id(), new Token(access, System.currentTimeMillis() + seconds * 1000));
        String account = account("dropbox", access);
        listener.connected(t.id(), Net.str(o, "refresh_token"), account);
        Pending done = new Pending(t.id(), "done", "", "", System.currentTimeMillis(), account);
        pending.put(t.id(), done);
        return done;
    }

    /** The e-mail of the signed-in account (shown in the web interface), "" if it cannot be read. */
    private static String account(String type, String access) {
        try {
            return switch (type) {
                case "gdrive" -> {
                    JsonObject o = Net.ok(Net.send(Net.request("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)")
                            .header("Authorization", "Bearer " + access).GET().build()));
                    yield o.has("user") ? Net.str(o.getAsJsonObject("user"), "emailAddress") : "";
                }
                case "onedrive" -> {
                    JsonObject o = Net.ok(Net.send(Net.request("https://graph.microsoft.com/v1.0/me?$select=userPrincipalName")
                            .header("Authorization", "Bearer " + access).GET().build()));
                    yield Net.str(o, "userPrincipalName");
                }
                case "dropbox" -> {
                    JsonObject o = Net.ok(Net.send(Net.request("https://api.dropboxapi.com/2/users/get_current_account")
                            .header("Authorization", "Bearer " + access)
                            .POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build()));
                    yield Net.str(o, "email");
                }
                default -> "";
            };
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }
}
