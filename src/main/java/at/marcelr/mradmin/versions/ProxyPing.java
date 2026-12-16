package at.marcelr.mradmin.versions;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks a proxy (Velocity) which Minecraft versions it supports - with the normal server list ping, which Velocity
 * answers with "Velocity &lt;oldest&gt;-&lt;newest&gt;" (only while ping-passthrough does not pass the version of a
 * backend on). Nothing else is sent; no login.
 */
public final class ProxyPing {

    /** "Velocity 1.7.2-26.4" -&gt; supported range; null if the answer is not Velocity's own. */
    public record Range(String software, String oldest, String newest) {
    }

    private static final Pattern RANGE = Pattern.compile("^(Velocity|Waterfall|BungeeCord)\\S*\\s+([0-9][0-9.]*)\\s*-\\s*([0-9][0-9.]*)");

    private ProxyPing() {
    }

    /** The range in a version name (pure logic). */
    public static Range parse(String versionName) {
        if (versionName == null) {
            return null;
        }
        Matcher m = RANGE.matcher(versionName.strip());
        return m.find() ? new Range(m.group(1), m.group(2), m.group(3)) : null;
    }

    /** The version name the server at this address answers with ("Velocity 1.7.2-26.4"). */
    public static String versionName(String host, int port) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 5000);
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            ByteArrayOutputStream handshake = new ByteArrayOutputStream();
            varInt(handshake, 0);
            varInt(handshake, -1); // protocol "unknown" - the proxy answers with its own range
            byte[] h = host.getBytes(StandardCharsets.UTF_8);
            varInt(handshake, h.length);
            handshake.write(h);
            handshake.write((port >> 8) & 0xFF);
            handshake.write(port & 0xFF);
            varInt(handshake, 1);
            packet(out, handshake.toByteArray());
            packet(out, new byte[]{0});
            out.flush();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            readVarInt(in); // length
            readVarInt(in); // packet id
            int length = readVarInt(in);
            if (length <= 0 || length > 1_000_000) {
                throw new IOException("unexpected answer");
            }
            byte[] json = new byte[length];
            in.readFully(json);
            JsonObject o = JsonParser.parseString(new String(json, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject version = o.has("version") ? o.getAsJsonObject("version") : null;
            return version != null && version.has("name") ? version.get("name").getAsString() : "";
        } catch (RuntimeException e) {
            throw new IOException("unexpected answer: " + e.getMessage());
        }
    }

    private static void packet(OutputStream out, byte[] data) throws IOException {
        ByteArrayOutputStream length = new ByteArrayOutputStream();
        varInt(length, data.length);
        out.write(length.toByteArray());
        out.write(data);
    }

    private static void varInt(ByteArrayOutputStream out, int value) {
        int v = value;
        do {
            int b = v & 0x7F;
            v >>>= 7;
            out.write(v != 0 ? b | 0x80 : b);
        } while (v != 0);
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            int b = in.readUnsignedByte();
            value |= (b & 0x7F) << (7 * i);
            if ((b & 0x80) == 0) {
                return value;
            }
        }
        throw new IOException("VarInt too long");
    }
}
