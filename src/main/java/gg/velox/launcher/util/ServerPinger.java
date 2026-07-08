package gg.velox.launcher.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Minecraft Server List Ping — the same protocol the in-game multiplayer screen
 * uses. Gives live player counts and MOTD instead of hardcoded guesses.
 */
public final class ServerPinger {

    public record Status(boolean online, int players, int maxPlayers, String motd, long pingMs) {
        public static Status offline() { return new Status(false, 0, 0, "", -1); }
    }

    private ServerPinger() {}

    public static Status ping(String address, int timeoutMs) {
        String host = address;
        int port = 25565;
        int colon = address.lastIndexOf(':');
        if (colon > 0) {
            host = address.substring(0, colon);
            try { port = Integer.parseInt(address.substring(colon + 1)); } catch (NumberFormatException ignored) {}
        }

        long start = System.currentTimeMillis();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            DataInputStream in = new DataInputStream(socket.getInputStream());

            // Handshake: id 0x00, protocol -1 (status), host, port, next-state 1
            ByteArrayOutputStream handshake = new ByteArrayOutputStream();
            DataOutputStream h = new DataOutputStream(handshake);
            h.writeByte(0x00);
            writeVarInt(h, -1);
            byte[] hostBytes = host.getBytes(StandardCharsets.UTF_8);
            writeVarInt(h, hostBytes.length);
            h.write(hostBytes);
            h.writeShort(port);
            writeVarInt(h, 1);
            writePacket(out, handshake.toByteArray());

            // Status request: empty packet id 0x00
            writePacket(out, new byte[]{0x00});

            // Response: length, id 0x00, JSON string
            readVarInt(in);              // packet length
            readVarInt(in);              // packet id
            int jsonLength = readVarInt(in);
            byte[] jsonBytes = new byte[jsonLength];
            in.readFully(jsonBytes);
            long ping = System.currentTimeMillis() - start;

            JsonObject json = JsonParser.parseString(
                    new String(jsonBytes, StandardCharsets.UTF_8)).getAsJsonObject();

            int online = 0, max = 0;
            if (json.has("players")) {
                JsonObject players = json.getAsJsonObject("players");
                if (players.has("online")) online = players.get("online").getAsInt();
                if (players.has("max"))    max = players.get("max").getAsInt();
            }
            return new Status(true, online, max, parseMotd(json.get("description")), ping);
        } catch (Exception e) {
            return Status.offline();
        }
    }

    /** description is either a plain string or a chat component tree. */
    private static String parseMotd(JsonElement description) {
        if (description == null) return "";
        StringBuilder sb = new StringBuilder();
        collectText(description, sb);
        return sb.toString().replaceAll("§.", "").trim();
    }

    private static void collectText(JsonElement el, StringBuilder sb) {
        if (el.isJsonPrimitive()) {
            sb.append(el.getAsString());
        } else if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("text")) sb.append(obj.get("text").getAsString());
            if (obj.has("extra")) obj.getAsJsonArray("extra").forEach(e -> collectText(e, sb));
        }
    }

    private static void writePacket(DataOutputStream out, byte[] data) throws IOException {
        writeVarInt(out, data.length);
        out.write(data);
        out.flush();
    }

    private static void writeVarInt(DataOutputStream out, int value) throws IOException {
        while (true) {
            if ((value & ~0x7F) == 0) {
                out.writeByte(value);
                return;
            }
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0, position = 0;
        while (true) {
            byte b = in.readByte();
            value |= (b & 0x7F) << position;
            if ((b & 0x80) == 0) return value;
            position += 7;
            if (position >= 32) throw new IOException("VarInt too big");
        }
    }
}
