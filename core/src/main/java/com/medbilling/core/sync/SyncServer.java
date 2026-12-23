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
 *
 * <p>The same server runs as the shop hub, on a server on the internet: the main counter fills it once with a copy of
 * the shop ({@code /seed}) and then swaps changes with it as a counter does; counters away from the shop join the hub
 * and get numbers from {@link #FIRST_HUB_COUNTER} up, so they never clash with the shop's own 2 to 9.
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
    /** The first counter number the hub hands out; the main counter hands out 2 to 9. */
    public static final int FIRST_HUB_COUNTER = 10;
    static final int LAST_HUB_COUNTER = 99;
    /** A copy of the whole shop, sent once to fill the hub. */
    static final int SEED_REQUEST = 512 * 1024 * 1024;
    static final String HUB_EMPTY =
            "The shop hub has no shop data yet. Turn on Sync with the shop hub on the main counter.";
    static final String HUB_FULL = "The shop hub already has this shop's data";
    /** Set on the hub once the main counter has filled it. */
    static final String HUB_SEEDED = "hub.seeded_at";

    private final Database db;
    private final ChangeApplier applier;
    private final ChangeLog log;
    private final SettingsRepository settings;
    private final Clock clock;
    private final boolean hub;
    private final KeyCache keys = new KeyCache();
    private HttpServer http;
    private ExecutorService workers;
    private DatagramSocket discovery;

    public SyncServer(Database db, ChangeApplier applier, ChangeLog log, SettingsRepository settings, Clock clock) {
        this(db, applier, log, settings, clock, false);
    }

    private SyncServer(Database db, ChangeApplier applier, ChangeLog log, SettingsRepository settings, Clock clock,
            boolean hub) {
        this.db = db;
        this.applier = applier;
        this.log = log;
        this.settings = settings;
        this.clock = clock;
        this.hub = hub;
    }

    /** The shop hub's server, over the hub's own database; start it with {@link #startHub}. */
    public static SyncServer hub(Database db, ChangeApplier applier, ChangeLog log, SettingsRepository settings,
            Clock clock) {
        return new SyncServer(db, applier, log, settings, clock, true);
    }

    /** Starts answering on both ports (0 = any free port). */
    public synchronized void start(int httpPort, int discoveryPort) throws IOException {
        DatagramSocket socket = new DatagramSocket(discoveryPort);
        try {
            startHttp(httpPort);
        } catch (IOException e) {
            socket.close();
            throw e;
        }
        discovery = socket;
        Thread answering = new Thread(() -> answerFinders(socket), "counter-discovery");
        answering.setDaemon(true);
        answering.start();
    }

    /** Starts the shop hub on its port (0 = any free port). It is not looked for on a network, so it has no UDP. */
    public synchronized void startHub(int httpPort) throws IOException {
        startHttp(httpPort);
    }

    private void startHttp(int httpPort) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(httpPort), 0);
        workers = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "counter-sync");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(workers);
        server.createContext("/join", ex -> handle(ex, "join", this::join));
        server.createContext("/snapshot", ex -> handle(ex, "snapshot", this::snapshot));
        server.createContext("/sync", ex -> handle(ex, "sync", this::sync));
        if (hub) {
            server.createContext("/seed", ex -> handle(ex, "seed", this::seed));
        }
        server.start();
        http = server;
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
        byte[] answer(Request request) throws IOException;
    }

    /** An opened request: its JSON, and for a seed the copy of the shop that follows it from {@code from} on. */
    private record Request(JsonObject json, byte[] opened, int from) {
        int getInt(String name) {
            return json.get(name).getAsInt();
        }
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
            boolean seed = "seed".equals(purpose);
            if (hub && seed && seeded()) {     // a hub is filled once: refused before a copy of a shop is read
                throw new Refused(409, HUB_FULL);
            }
            byte[] body = readBody(ex, seed ? SEED_REQUEST : "sync".equals(purpose) ? SYNC_REQUEST : SMALL_REQUEST);
            SecretKey key = keys.get(settings.get("counter.shop_key", ""));
            if (key == null) {
                throw new Refused(403, new WrongKeyException().getMessage());
            }
            byte[] opened;
            try {
                opened = Sealed.open(key, purpose, body);
            } catch (WrongKeyException e) {
                throw new Refused(403, e.getMessage());
            }
            if (hub && !seed && !seeded()) {   // and answers nothing else until then
                throw new Refused(409, HUB_EMPTY);
            }
            int end = seed ? lineEnd(opened) : opened.length;   // a seed is a line of JSON, then the shop's data
            JsonObject request = JsonParser.parseString(new String(opened, 0, end, UTF_8)).getAsJsonObject();
            if (!request.has("schema") || request.get("schema").getAsInt() != db.schemaVersion()
                    || !request.has("sync") || request.get("sync").getAsInt() != SYNC_VERSION) {
                throw new Refused(409, OTHER_VERSION);
            }
            byte[] reply = Sealed.seal(key, purpose + "-reply",
                    answer.answer(new Request(request, opened, Math.min(end + 1, opened.length))));
            ex.sendResponseHeaders(200, reply.length);
            ex.getResponseBody().write(reply);
        } catch (Refused r) {
            plain(ex, r.status, r.getMessage());
        } catch (IOException | RuntimeException e) {
            plain(ex, 500, (hub ? "The shop hub" : "The main counter") + " could not answer: " + e.getMessage());
        } finally {
            ex.close();
        }
    }

    private static int lineEnd(byte[] bytes) {
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] == '\n') {
                return i;
            }
        }
        return bytes.length;
    }

    /** Whether the main counter has filled this hub with the shop's data. */
    private boolean seeded() {
        return !settings.get(HUB_SEEDED, "").isEmpty();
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

    private byte[] join(Request request) {
        JsonObject json = request.json();
        String name = json.has("name") ? json.get("name").getAsString() : "";
        int number = db.inTransaction(c -> {
            List<Integer> taken = new ArrayList<>();
            // a number that ever made a change stays taken, also on a hub filled again after losing its data
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT number FROM counters UNION SELECT DISTINCT counter FROM changes");
                    ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    taken.add(rs.getInt(1));
                }
            }
            int first = hub ? FIRST_HUB_COUNTER : 2;
            int last = hub ? LAST_HUB_COUNTER : 9;
            for (int n = first; n <= last; n++) {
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
            throw new Refused(409, hub ? "This shop hub already has " + (last - first + 1) + " counters"
                    : "This shop already has 9 counters");
        });
        JsonObject reply = new JsonObject();
        reply.addProperty("number", number);
        return reply.toString().getBytes(UTF_8);
    }

    private byte[] snapshot(Request request) throws IOException {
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

    private byte[] sync(Request request) {
        int counter = requireJoined(request);
        long after = request.json().get("after").getAsLong();
        applier.applyAll(List.of(Json.gson().fromJson(request.json().get("changes"), Change[].class)));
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
        reply.add("changes", Json.gson().toJsonTree(read.stream().filter(ch -> lacks(counter, ch)).toList()));
        reply.addProperty("upTo", read.isEmpty() ? after : read.get(read.size() - 1).seq());
        reply.addProperty("more", page.more());
        return reply.toString().getBytes(UTF_8);
    }

    /**
     * Fills an empty hub with the main counter's copy of the shop. The copy becomes the hub: it keeps the hub's
     * key, none of the main counter's own settings or open bills, and only the main counter among its counters.
     */
    private byte[] seed(Request request) throws IOException {
        if (request.getInt("counter") != 1) {
            throw new Refused(403, NOT_JOINED);
        }
        Path file = Files.createTempFile("medbilling-seed", ".db");
        try {
            try (var out = Files.newOutputStream(file)) {
                out.write(request.opened(), request.from(), request.opened().length - request.from());
            }
            prepareHubCopy(file, clock, settings.get("counter.shop_key", ""));
            db.restoreFrom(file);
        } finally {
            Files.deleteIfExists(file);
        }
        JsonObject reply = new JsonObject();
        reply.addProperty("lastSeq", log.lastSeq());
        return reply.toString().getBytes(UTF_8);
    }

    /** Turns the main counter's copy, in its file, into the hub's data. */
    static void prepareHubCopy(Path file, Clock clock, String keyText) {
        try (Database copy = Database.open(file)) {
            SettingsRepository copySettings = new SettingsRepository(copy, clock);
            copy.inTransaction(c -> {
                for (String sql : List.of("DELETE FROM draft_lines", "DELETE FROM drafts", "DELETE FROM counters",
                        "DELETE FROM settings WHERE key LIKE 'printer.%' OR key LIKE 'ui.%' OR key LIKE 'counter.%' "
                                + "OR key LIKE 'sync.%' OR key LIKE 'camera.%' OR key LIKE 'hub.%'")) {
                    try (PreparedStatement s = c.prepareStatement(sql)) {
                        s.executeUpdate();
                    }
                }
                String now = Timestamps.format(Timestamps.now(clock));
                try (PreparedStatement s = c.prepareStatement(
                        "INSERT INTO counters (number, name, joined_at) VALUES (1, 'Main counter', ?)")) {
                    s.setString(1, now);
                    s.executeUpdate();
                }
                copySettings.put("counter.shop_key", keyText);
                copySettings.put(HUB_SEEDED, now);
                return null;
            });
        }
    }

    /**
     * Whether the counter asking lacks the change: it made every change of its own, and the main counter, asking a
     * hub, sent it every change made in the shop (on the hub, counters below {@link #FIRST_HUB_COUNTER} reach it only
     * through the main counter).
     */
    private boolean lacks(int asking, Change change) {
        if (hub && asking == 1) {
            return change.counter() >= FIRST_HUB_COUNTER;
        }
        return change.counter() != asking;
    }

    private int requireJoined(Request request) {
        int counter = request.getInt("counter");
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
