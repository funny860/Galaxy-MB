package com.medbilling.core.sync;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.medbilling.core.db.Backups;
import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.settings.SettingsRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.SecretKey;

/**
 * The main counter's side: lets counters join, hands them a copy of the shop, and swaps changes with them. Every
 * request and reply is sealed with the shop key; refusals come back as plain text.
 */
public final class SyncServer {
    /** A join or copy request is a few hundred bytes; a sync request is at most one batch of changes. */
    static final int SMALL_REQUEST = 64 * 1024;
    static final int SYNC_REQUEST = 16 * 1024 * 1024;
    static final String TOO_LARGE = "The request is too large.";

    static {
        // A peer that sends its request a few bytes at a time would hold a worker for good; give up after 30 s.
        // Read once by the JDK's HTTP server, so this must be set before the first server is made.
        if (System.getProperty("sun.net.httpserver.maxReqTime") == null) {
            System.setProperty("sun.net.httpserver.maxReqTime", "30");
        }
    }

    public static final int HTTP_PORT = 47800;
    public static final int DISCOVERY_PORT = 47801;
    static final int BATCH = 500;
    /**
     * Change bodies sent in one round, in characters. Pack photos are about 64 KB each once encoded, so a round
     * counts size as well as changes: this keeps every request far under {@link #SYNC_REQUEST}, and short enough
     * to cross slow shop Wi-Fi within the client's time limit.
     */
    static final int BATCH_CHARS = 2 * 1024 * 1024;
    /**
     * The sync format these counters speak. Raise it with any change to what counters send each other, including
     * a new kind of change; counters on another number are refused, as are counters whose data has another schema.
     */
    public static final int SYNC_VERSION = 2;
    static final String OTHER_VERSION =
            "Counter software versions differ. Update every counter to the same MedBilling version.";
    static final String NOT_JOINED = "This counter is not joined to this main counter";

    private final Database db;
    private final ChangeApplier applier;
    private final ChangeLog log;
    private final SettingsRepository settings;
    private final Clock clock;
    private final KeyCache keys = new KeyCache();
    private HttpServer http;
    private ExecutorService workers;
    private DatagramSocket discovery;

    public SyncServer(Database db, ChangeApplier applier, ChangeLog log, SettingsRepository settings, Clock clock) {
        this.db = db;
        this.applier = applier;
        this.log = log;
        this.settings = settings;
        this.clock = clock;
    }

    /** Starts answering on both ports (0 = any free port). */
    public synchronized void start(int httpPort, int discoveryPort) throws IOException {
        DatagramSocket socket = new DatagramSocket(discoveryPort);
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress(httpPort), 0);
        } catch (IOException e) {
            socket.close();
            throw e;
        }
        workers = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "counter-sync");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(workers);
        server.createContext("/join", ex -> handle(ex, "join", this::join));
        server.createContext("/snapshot", ex -> handle(ex, "snapshot", this::snapshot));
        server.createContext("/sync", ex -> handle(ex, "sync", this::sync));
        server.start();
        http = server;
        discovery = socket;
        Thread answering = new Thread(() -> answerFinders(socket), "counter-discovery");
        answering.setDaemon(true);
        answering.start();
    }

    public synchronized int port() {
        return http.getAddress().getPort();
    }

    public synchronized int discoveryPort() {
        return discovery.getLocalPort();
    }

    /** Stops answering; safe to call twice. */
    public synchronized void stop() {
        if (discovery != null) {
            discovery.close();
            discovery = null;
        }
        if (http != null) {
            http.stop(0);
            http = null;
            workers.shutdownNow();
        }
    }

    /** The counters that joined, by number. */
    public List<CounterInfo> counters() {
        return db.query(c -> {
            List<CounterInfo> all = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT number, name, last_seen FROM counters ORDER BY number");
                    ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    all.add(new CounterInfo(rs.getInt(1), rs.getString(2), Timestamps.parse(rs.getString(3))));
                }
            }
            return all;
        });
    }

    private void answerFinders(DatagramSocket socket) {
        byte[] buffer = new byte[256];
        while (!socket.isClosed()) {
            try {
                DatagramPacket question = new DatagramPacket(buffer, buffer.length);
                socket.receive(question);
                String text = new String(question.getData(), 0, question.getLength(), UTF_8);
                if (CounterFinder.FIND.equals(text)) {
                    byte[] answer = CounterFinder.answer(settings.load().name(), port()).getBytes(UTF_8);
                    socket.send(new DatagramPacket(answer, answer.length, question.getSocketAddress()));
                }
            } catch (IOException | RuntimeException e) {
                // closed, or one bad question: keep answering until stopped
            }
        }
    }

    private interface Answer {
        byte[] answer(JsonObject request) throws IOException;
    }

    /** A request refused with a reason the other counter shows. */
    private static final class Refused extends RuntimeException {
        final int status;

        Refused(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /** The request body, read only up to the limit: anyone on the shop network can send one, key or not. */
    private static byte[] readBody(HttpExchange ex, int limit) throws IOException {
        String length = ex.getRequestHeaders().getFirst("Content-Length");
        if (length != null) {
            try {
                if (Long.parseLong(length.strip()) > limit) {
                    throw new Refused(413, TOO_LARGE);
                }
            } catch (NumberFormatException e) {
                throw new Refused(400, TOO_LARGE);
            }
        }
        byte[] body = ex.getRequestBody().readNBytes(limit + 1);
        if (body.length > limit) {
            throw new Refused(413, TOO_LARGE);
        }
        return body;
    }

    private void handle(HttpExchange ex, String purpose, Answer answer) {
        try {
            byte[] body = readBody(ex, "sync".equals(purpose) ? SYNC_REQUEST : SMALL_REQUEST);
            SecretKey key = keys.get(settings.get("counter.shop_key", ""));
            if (key == null) {
                throw new Refused(403, new WrongKeyException().getMessage());
            }
            JsonObject request;
            try {
                request = JsonParser.parseString(new String(Sealed.open(key, purpose, body), UTF_8)).getAsJsonObject();
            } catch (WrongKeyException e) {
                throw new Refused(403, e.getMessage());
            }
            if (!request.has("schema") || request.get("schema").getAsInt() != db.schemaVersion()
                    || !request.has("sync") || request.get("sync").getAsInt() != SYNC_VERSION) {
                throw new Refused(409, OTHER_VERSION);
            }
            byte[] reply = Sealed.seal(key, purpose + "-reply", answer.answer(request));
            ex.sendResponseHeaders(200, reply.length);
            ex.getResponseBody().write(reply);
        } catch (Refused r) {
            plain(ex, r.status, r.getMessage());
        } catch (IOException | RuntimeException e) {
            plain(ex, 500, "The main counter could not answer: " + e.getMessage());
        } finally {
            ex.close();
        }
    }

    private static void plain(HttpExchange ex, int status, String message) {
        try {
            byte[] text = message.getBytes(UTF_8);
            ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            ex.sendResponseHeaders(status, text.length);
            ex.getResponseBody().write(text);
        } catch (IOException e) {
            // the other counter went away
        }
    }

    private byte[] join(JsonObject request) {
        String name = request.has("name") ? request.get("name").getAsString() : "";
        int number = db.inTransaction(c -> {
            List<Integer> taken = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT number FROM counters");
                    ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    taken.add(rs.getInt(1));
                }
            }
            for (int n = 2; n <= 9; n++) {
                if (!taken.contains(n)) {
                    try (PreparedStatement s = c.prepareStatement(
                            "INSERT INTO counters (number, name, joined_at) VALUES (?, ?, ?)")) {
                        s.setInt(1, n);
                        s.setString(2, name);
                        s.setString(3, Timestamps.format(Timestamps.now(clock)));
                        s.executeUpdate();
                    }
                    return n;
                }
            }
            throw new Refused(409, "This shop already has 9 counters");
        });
        JsonObject reply = new JsonObject();
        reply.addProperty("number", number);
        return reply.toString().getBytes(UTF_8);
    }

    private byte[] snapshot(JsonObject request) throws IOException {
        requireJoined(request);
        Path dir = Files.createTempDirectory("medbilling-snapshot");
        try {
            Path file = Backups.backupNow(db, dir, LocalDate.now(clock));
            try {
                return Files.readAllBytes(file);
            } finally {
                Files.deleteIfExists(file);
            }
        } finally {
            Files.deleteIfExists(dir);
        }
    }

    private byte[] sync(JsonObject request) {
        int counter = requireJoined(request);
        long after = request.get("after").getAsLong();
        for (Change change : Json.gson().fromJson(request.get("changes"), Change[].class)) {
            applier.apply(change);
        }
        db.inTransaction(c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE counters SET last_seen = ? WHERE number = ?")) {
                s.setString(1, Timestamps.format(Timestamps.now(clock)));
                s.setInt(2, counter);
                s.executeUpdate();
            }
            return null;
        });
        ChangeLog.Page page = log.pageAfter(after, BATCH, BATCH_CHARS);
        List<Change> read = page.changes();
        JsonObject reply = new JsonObject();
        reply.add("changes", Json.gson().toJsonTree(read.stream().filter(ch -> ch.counter() != counter).toList()));
        reply.addProperty("upTo", read.isEmpty() ? after : read.get(read.size() - 1).seq());
        reply.addProperty("more", page.more());
        return reply.toString().getBytes(UTF_8);
    }

    private int requireJoined(JsonObject request) {
        int counter = request.get("counter").getAsInt();
        boolean joined = db.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM counters WHERE number = ?")) {
                s.setInt(1, counter);
                try (ResultSet rs = s.executeQuery()) {
                    return rs.next();
                }
            }
        });
        if (!joined) {
            throw new Refused(403, NOT_JOINED);
        }
        return counter;
    }
}
