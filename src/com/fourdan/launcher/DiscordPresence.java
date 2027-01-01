package com.fourdan.launcher;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class DiscordPresence implements Closeable {
    private interface Pipe extends Closeable {
        void write(byte[] bytes) throws IOException;
        void readFully(byte[] bytes) throws IOException;
    }

    private record Packet(int opcode, String payload) {}

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "4dan-discord-presence");
        t.setDaemon(true);
        return t;
    });
    private final Consumer<String> logger;
    private volatile Pipe pipe;
    private String applicationId = "";

    DiscordPresence() { this(message -> System.err.println("Discord Rich Presence: " + message)); }

    DiscordPresence(Consumer<String> logger) {
        this.logger = logger == null ? message -> {} : logger;
    }

    static boolean isValidApplicationId(String appId) {
        return appId != null && appId.trim().matches("[0-9]{15,25}");
    }

    void setActivity(String appId, String details, String state, long startedAt) {
        if (!isValidApplicationId(appId)) {
            log("Application ID is missing or invalid: check resources/discord.json.");
            return;
        }
        try {
            worker.execute(() -> {
            MapPayload payload = new MapPayload(appId, details, state, startedAt);
            IOException firstFailure = null;
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    if (pipe == null || !appId.equals(applicationId)) connect(appId);
                    send(payload.json());
                    log(attempt > 0 ? "IPC connection recovered; Rich Presence was sent." : "Rich Presence activity sent to Discord.");
                    return;
                } catch (IOException ex) {
                    if (firstFailure == null) firstFailure = ex;
                    closePipe();
                }
            }
            log("Could not publish activity: " + (firstFailure == null ? "unknown IPC error" : firstFailure.getMessage()));
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // The window can close between a UI event and this queued operation.
        }
    }

    void clear() {
        if (worker.isShutdown()) return;
        try {
            worker.execute(() -> {
            try {
                if (pipe != null) send(Json.stringify(Json.map(
                        "cmd", "SET_ACTIVITY",
                        "args", Json.map("pid", ProcessHandle.current().pid(), "activity", null),
                        "nonce", UUID.randomUUID().toString())));
            } catch (Exception ex) {
                closePipe();
                log("Could not clear activity: " + ex.getMessage());
            }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // Shutdown raced with the optional presence-clear request.
        }
    }

    private void connect(String appId) throws IOException {
        closePipe();
        pipe = openPipe();
        applicationId = appId;
        writePacket(0, Json.stringify(Json.map("v", 1, "client_id", appId)));
        Packet response = readPacket();
        if (response.opcode() != 1 || !response.payload().contains("\"READY\"")) {
            String body = response.payload();
            if (body.length() > 280) body = body.substring(0, 280) + "…";
            closePipe();
            throw new IOException("Discord IPC handshake did not return READY (opcode " + response.opcode() + "): " + body);
        }
        log("Connected to Discord IPC.");
    }

    private void send(String payload) throws IOException { writePacket(1, payload); }

    private void writePacket(int opcode, String payload) throws IOException {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        ByteBuffer header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(opcode).putInt(bytes.length);
        pipe.write(header.array());
        pipe.write(bytes);
    }

    private Packet readPacket() throws IOException {
        byte[] header = new byte[8];
        pipe.readFully(header);
        ByteBuffer buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int opcode = buffer.getInt();
        int length = buffer.getInt();
        if (length < 0 || length > 1024 * 1024) throw new IOException("Invalid Discord IPC frame length.");
        byte[] payload = new byte[length];
        pipe.readFully(payload);
        return new Packet(opcode, new String(payload, StandardCharsets.UTF_8));
    }

    private Pipe openPipe() throws IOException {
        if (System.getProperty("os.name", "").toLowerCase().contains("windows")) {
            IOException last = null;
            for (int i = 0; i < 10; i++) {
                for (String prefix : List.of("\\\\?\\pipe\\discord-ipc-", "\\\\.\\pipe\\discord-ipc-")) {
                    try {
                        RandomAccessFile file = new RandomAccessFile(prefix + i, "rw");
                        return new Pipe() {
                            public void write(byte[] bytes) throws IOException { file.write(bytes); }
                            public void readFully(byte[] bytes) throws IOException { file.readFully(bytes); }
                            public void close() throws IOException { file.close(); }
                        };
                    } catch (IOException ex) { last = ex; }
                }
            }
            throw last == null ? new IOException("Discord IPC named pipe was not found.") : last;
        }

        IOException last = null;
        for (Path socket : socketCandidates()) {
            if (!Files.exists(socket)) continue;
            try {
                SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
                channel.connect(UnixDomainSocketAddress.of(socket));
                return new Pipe() {
                    public void write(byte[] bytes) throws IOException {
                        ByteBuffer b = ByteBuffer.wrap(bytes);
                        while (b.hasRemaining()) channel.write(b);
                    }
                    public void readFully(byte[] bytes) throws IOException {
                        ByteBuffer b = ByteBuffer.wrap(bytes);
                        while (b.hasRemaining()) {
                            int n = channel.read(b);
                            if (n < 0) throw new IOException("Discord closed the IPC connection.");
                        }
                    }
                    public void close() throws IOException { channel.close(); }
                };
            } catch (IOException ex) { last = ex; }
        }
        throw last == null ? new IOException("Discord desktop IPC socket was not found. Start the Discord desktop app first.") : last;
    }

    private List<Path> socketCandidates() {
        Set<Path> paths = new LinkedHashSet<>();
        addSocketPaths(paths, System.getProperty("fourdan.discord.ipcDir"));
        addSocketPaths(paths, System.getenv("XDG_RUNTIME_DIR"));
        addSocketPaths(paths, System.getenv("TMPDIR"));
        addSocketPaths(paths, System.getenv("TMP"));
        addSocketPaths(paths, System.getenv("TEMP"));
        addSocketPaths(paths, System.getProperty("java.io.tmpdir"));
        addSocketPaths(paths, "/tmp");
        String home = System.getProperty("user.home", "");
        if (!home.isBlank()) {
            for (String folder : List.of(".config/discord", ".config/discordptb", ".config/discordcanary",
                    ".discord", "Library/Application Support/discord")) {
                addSocketPaths(paths, Path.of(home, folder).toString());
            }
        }
        return new ArrayList<>(paths);
    }

    private static void addSocketPaths(Set<Path> paths, String directory) {
        if (directory == null || directory.isBlank()) return;
        Path base;
        try { base = Path.of(directory); } catch (RuntimeException ex) { return; }
        for (int i = 0; i < 10; i++) paths.add(base.resolve("discord-ipc-" + i));
    }

    private void log(String message) {
        try { logger.accept(message); } catch (RuntimeException ignored) { }
    }

    private void closePipe() {
        Pipe old = pipe;
        pipe = null;
        applicationId = "";
        if (old != null) try { old.close(); } catch (IOException ignored) { }
    }

    @Override public void close() {
        if (worker.isShutdown()) return;
        worker.shutdown();
        try {
            if (!worker.awaitTermination(750, TimeUnit.MILLISECONDS)) {
                // A stale local IPC socket or Windows pipe can block a read. Closing it
                // unblocks the worker before forcing executor shutdown.
                closePipe();
                worker.shutdownNow();
                worker.awaitTermination(500, TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException ex) {
            closePipe();
            worker.shutdownNow();
            Thread.currentThread().interrupt();
        } finally {
            closePipe();
        }
    }

    private record MapPayload(String appId, String details, String state, long startedAt) {
        String json() {
            var activity = Json.map(
                    "type", 0,
                    "details", details,
                    "state", state,
                    "timestamps", Json.map("start", startedAt));
            return Json.stringify(Json.map("cmd", "SET_ACTIVITY",
                    "args", Json.map("pid", ProcessHandle.current().pid(), "activity", activity),
                    "nonce", UUID.randomUUID().toString()));
        }
    }
}
