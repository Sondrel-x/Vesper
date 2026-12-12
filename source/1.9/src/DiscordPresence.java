import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Local Discord desktop RPC. One connection lives only while sharing a game. */
final class DiscordPresence {
    // Release builds can supply discord-application-id.txt at the archive root.
    static String applicationId() throws IOException {
        String id = System.getenv("VESPER_DISCORD_APPLICATION_ID");
        if (id == null || id.isBlank()) {
            try (var resource = DiscordPresence.class.getResourceAsStream("/discord-application-id.txt")) {
                id = resource == null ? "" : new String(resource.readAllBytes(), StandardCharsets.US_ASCII);
            }
        }
        return id.strip().matches("[0-9]{17,20}") ? id.strip() : "";
    }

    private final String id;
    private Thread worker;
    private Closeable pipe;
    DiscordPresence(String id) { this.id = id; }

    synchronized void active(boolean enabled) {
        if (!enabled) {
            if (worker != null) worker.interrupt();
            worker = null;
            var oldPipe = pipe;
            pipe = null;
            if (oldPipe != null) Thread.ofPlatform().daemon().start(() -> {
                try { oldPipe.close(); } catch (IOException ignored) {}
            });
        } else if (worker == null && !id.isEmpty()) {
            worker = Thread.ofPlatform().daemon().unstarted(this::connect);
            worker.start();
        }
    }

    private void connect() {
        Thread self = Thread.currentThread();
        while (!self.isInterrupted()) {
            for (int slot = 0; slot < 10; slot++) {
                try {
                    if (Mac.active) {
                        var dir = System.getenv().getOrDefault("TMPDIR", System.getProperty("java.io.tmpdir"));
                        var socket = java.net.UnixDomainSocketAddress.of(java.nio.file.Path.of(dir, "discord-ipc-" + slot));
                        try (var channel = java.nio.channels.SocketChannel.open(socket)) {
                            synchronized(this) {
                                if (worker != self) return;
                                pipe = channel;
                            }
                            session(new DataInputStream(java.nio.channels.Channels.newInputStream(channel)),
                                    new DataOutputStream(java.nio.channels.Channels.newOutputStream(channel)), id);
                        }
                    } else {
                        try (var channel = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + slot, "rw")) {
                            synchronized (this) {
                                if (worker != self) return;
                                pipe = channel;
                            }
                            session(channel, channel, id);
                        }
                    }
                } catch (IOException | JsonParseException ignored) {
                    // Discord may be closed or restarting.
                } finally {
                    synchronized (this) {
                        if (worker != self) return;
                        pipe = null;
                    }
                }
            }
            try { Thread.sleep(15000); } catch (InterruptedException stopped) { return; }
        }
    }

    static void session(DataInput in, DataOutput out, String id) throws IOException {
        var hello = new JsonObject();
        hello.addProperty("v", 1);
        hello.addProperty("client_id", id);
        send(out, 0, hello.toString().getBytes(StandardCharsets.UTF_8));
        while (true) {
            int opcode = Integer.reverseBytes(in.readInt());
            int size = Integer.reverseBytes(in.readInt());
            if (size < 0 || size > 65536) throw new IOException("Invalid Discord frame length");
            byte[] bytes = new byte[size];
            in.readFully(bytes);
            if (opcode == 2) return;
            if (opcode == 3) send(out, 4, bytes);
            if (opcode != 1) continue;
            var message = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            var event = message.get("evt");
            if (event == null || !event.isJsonPrimitive()) continue;
            if ("ERROR".equals(event.getAsString())) return;
            if (!"READY".equals(event.getAsString())) continue;
            var link = new JsonObject();
            link.addProperty("label", "Vesper on GitHub");
            link.addProperty("url", "https://github.com/Sondrel-x/Vesper");
            var buttons = new JsonArray();
            buttons.add(link);
            var activity = new JsonObject();
            activity.addProperty("details", "Playing Minecraft Java Edition");
            var artwork = new JsonObject();
            artwork.addProperty("large_image", "https://raw.githubusercontent.com/Sondrel-x/Vesper/bb2a5842d91402b81af4b0762fdb7c35e0619dde/assets/vesper-logo.png");
            artwork.addProperty("large_text", "Vesper Client");
            activity.add("assets", artwork);
            activity.add("buttons", buttons);
            var args = new JsonObject();
            args.addProperty("pid", ProcessHandle.current().pid());
            args.add("activity", activity);
            var request = new JsonObject();
            request.addProperty("cmd", "SET_ACTIVITY");
            request.addProperty("nonce", UUID.randomUUID().toString());
            request.add("args", args);
            send(out, 1, request.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void send(DataOutput out, int opcode, byte[] data) throws IOException {
        out.writeInt(Integer.reverseBytes(opcode));
        out.writeInt(Integer.reverseBytes(data.length));
        out.write(data);
    }
}
