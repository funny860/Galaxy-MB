package com.medbilling.core.sync;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import javax.crypto.SecretKey;

/** A joined counter's side: joins a main counter once, then swaps changes with it. */
public final class SyncClient {
    static final String SHOP_KEY = "counter.shop_key";
    static final String MAIN_ADDRESS = "counter.main_address";
    static final String PULLED_SEQ = "sync.pulled_seq";
    static final String PUSHED_SEQ = "sync.pushed_seq";
    static final String LAST_CONTACT = "sync.last_contact";
    static final String NOT_REACHABLE = "Main counter not reachable";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration SNAPSHOT_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration FIND_WAIT = Duration.ofMillis(500);

    private final Database db;
    private final ChangeApplier applier;
    private final ChangeLog log;
    private final SettingsRepository settings;
    private final Clock clock;
    private final InetSocketAddress findAt;
    private final HttpClient http = newHttp();
    private final KeyCache keys = new KeyCache();

    public SyncClient(Database db, ChangeApplier applier, ChangeLog log, SettingsRepository settings, Clock clock,
            InetSocketAddress findAt) {
        this.db = db;
        this.applier = applier;
        this.log = log;
        this.settings = settings;
        this.clock = clock;
        this.findAt = findAt;
    }

    /** The main counter could not be reached at all (as opposed to refusing). */
    static final class NotReachable extends Exception {
    }

    /**
     * Joins the main counter at {@code address} ({@code host} or {@code host:port}) and turns this PC into a copy
     * of the shop. Nothing on this PC changes until the copy is in hand. Returns the new counter number.
     */
    public static int join(Database db, Clock clock, String address, String typedKey, String counterName) {
        String keyText = ShopKey.normalize(typedKey);
        if (hasBills(db)) {
            throw new SyncException("This PC already has bills. Join from a fresh install.");
        }
        String at = withPort(address);
        SecretKey key = ShopKey.derive(keyText);
        try (HttpClient http = newHttp()) {
            JsonObject ask = new JsonObject();
            ask.addProperty("name", counterName);
            ask.addProperty("schema", db.schemaVersion());
            ask.addProperty("sync", SyncServer.SYNC_VERSION);
            int number = json(post(http, at, "/join", key, "join", ask, REQUEST_TIMEOUT)).get("number").getAsInt();
            JsonObject copyAsk = new JsonObject();
            copyAsk.addProperty("counter", number);
            copyAsk.addProperty("schema", db.schemaVersion());
            copyAsk.addProperty("sync", SyncServer.SYNC_VERSION);
            byte[] copy = post(http, at, "/snapshot", key, "snapshot", copyAsk, SNAPSHOT_TIMEOUT);
            Path file = Files.createTempFile("medbilling-join", ".db");
            try {
                Files.write(file, copy);
                prepareCopy(file, clock, number, at, keyText);
                db.restoreFrom(file);   // the only change to this PC: a power cut leaves it as it was, or joined
            } finally {
                Files.deleteIfExists(file);
            }
            return number;
        } catch (NotReachable e) {
            throw new SyncException("No main counter at " + at);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Turns the main counter's copy, in its file, into this counter: no open bills, none of the main's printer,
     * display, counter, sync, camera or shop hub settings, and this counter's number, role, main address, key and log
     * position.
     */
    static void prepareCopy(Path file, Clock clock, int number, String mainAddress, String keyText) {
        try (Database copy = Database.open(file)) {
            SettingsRepository settings = new SettingsRepository(copy, clock);
            copy.inTransaction(c -> {
                try (PreparedStatement s = c.prepareStatement("DELETE FROM draft_lines")) {
                    s.executeUpdate();
                }
                try (PreparedStatement s = c.prepareStatement("DELETE FROM drafts")) {
                    s.executeUpdate();
                }
                try (PreparedStatement s = c.prepareStatement("DELETE FROM settings WHERE key LIKE 'printer.%' "
                        + "OR key LIKE 'ui.%' OR key LIKE 'counter.%' OR key LIKE 'sync.%' OR key LIKE 'camera.%' "
                        + "OR key LIKE 'hub.%'")) {
                    s.executeUpdate();
                }
                settings.setCounter(number, CounterRole.JOINED);
                settings.put(MAIN_ADDRESS, mainAddress);
                settings.put(SHOP_KEY, keyText);
                String last = Long.toString(new ChangeLog(copy).lastSeq());
                settings.put(PULLED_SEQ, last);
                settings.put(PUSHED_SEQ, last);
                settings.put(LAST_CONTACT, Timestamps.format(Timestamps.now(clock)));
                return null;
            });
        }
    }

    /**
     * Sends this counter's new changes to the main counter and applies the main counter's, as many rounds as it
     * takes. When the main counter can't be reached at its last address, looks for it on the shop network.
     */
    public SyncStatus syncOnce() {
        if (settings.counterRole() != CounterRole.JOINED) {
            return new SyncStatus(true, null, 0, "");
        }
        SecretKey key = keys.get(settings.get(SHOP_KEY, ""));
        try {
            try {
                return exchange(settings.get(MAIN_ADDRESS, ""), key);
            } catch (NotReachable e) {
                for (FoundMain main : CounterFinder.find(findAt, FIND_WAIT)) {
                    String address = main.address() + ":" + main.port();
                    try {
                        SyncStatus status = exchange(address, key);
                        settings.put(MAIN_ADDRESS, address);
                        return status;
                    } catch (NotReachable | WrongKeyException another) {
                        // not this shop's main counter
                    } catch (SyncException another) {
                        if (!SyncServer.NOT_JOINED.equals(another.getMessage())) {
                            throw another;
                        }
                        // this shop's main counter, but this counter joined through the shop hub
                    }
                }
                return down(NOT_REACHABLE);
            }
        } catch (SyncException e) {
            return down(e.getMessage());
        }
    }

    private SyncStatus exchange(String address, SecretKey key) throws NotReachable {
        if (address.isEmpty() || key == null) {
            throw new NotReachable();
        }
        int me = settings.counterNumber();
        while (true) {
            long pushed = number(PUSHED_SEQ);
            ChangeLog.Page own = log.pageMadeBy(me, pushed, SyncServer.BATCH, SyncServer.BATCH_CHARS);
            JsonObject ask = new JsonObject();
            ask.addProperty("counter", me);
            ask.addProperty("schema", db.schemaVersion());
            ask.addProperty("sync", SyncServer.SYNC_VERSION);
            ask.addProperty("after", number(PULLED_SEQ));
            ask.add("changes", Json.gson().toJsonTree(own.changes()));
            JsonObject reply = json(post(http, address, "/sync", key, "sync", ask, REQUEST_TIMEOUT));
            applier.applyAll(List.of(Json.gson().fromJson(reply.get("changes"), Change[].class)));
            long upTo = reply.get("upTo").getAsLong();
            long sent = own.changes().isEmpty() ? pushed : own.changes().get(own.changes().size() - 1).seq();
            db.inTransaction(c -> {
                settings.put(PULLED_SEQ, Long.toString(upTo));
                settings.put(PUSHED_SEQ, Long.toString(sent));
                settings.put(LAST_CONTACT, Timestamps.format(Timestamps.now(clock)));
                return null;
            });
            if (!reply.get("more").getAsBoolean() && !own.more()) {
                return new SyncStatus(true, lastContact(), unsentBills(), "");
            }
        }
    }

    private SyncStatus down(String problem) {
        return new SyncStatus(false, lastContact(), unsentBills(), problem);
    }

    private int unsentBills() {
        return (int) log.madeBy(settings.counterNumber(), number(PUSHED_SEQ), Integer.MAX_VALUE).stream()
                .filter(c -> c.kind().equals("bill")).count();
    }

    private LocalDateTime lastContact() {
        String text = settings.get(LAST_CONTACT, "");
        return text.isEmpty() ? null : Timestamps.parse(text);
    }

    private long number(String key) {
        try {
            return Long.parseLong(settings.get(key, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static byte[] post(HttpClient http, String address, String path, SecretKey key, String purpose,
            JsonObject body, Duration timeout) throws NotReachable {
        return post(http, address, path, key, purpose, body.toString().getBytes(UTF_8), timeout);
    }

    /** Seals and sends the bytes, and opens the reply; a refusal comes back as a {@link SyncException}. */
    static byte[] post(HttpClient http, String address, String path, SecretKey key, String purpose, byte[] plain,
            Duration timeout) throws NotReachable {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + address + path)).timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofByteArray(Sealed.seal(key, purpose, plain)))
                .build();
        HttpResponse<byte[]> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException | IllegalArgumentException e) {
            throw new NotReachable();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NotReachable();
        }
        if (response.statusCode() == 200) {
            return Sealed.open(key, purpose + "-reply", response.body());
        }
        String text = new String(response.body(), UTF_8);
        if (response.statusCode() == 403 && text.equals(new WrongKeyException().getMessage())) {
            throw new WrongKeyException();
        }
        throw new SyncException(text.isBlank() ? "The main counter answered " + response.statusCode() : text);
    }

    static JsonObject json(byte[] bytes) {
        return JsonParser.parseString(new String(bytes, UTF_8)).getAsJsonObject();
    }

    /** {@code host} becomes {@code host:47800}; {@code host:port} stays as it is. */
    public static String withPort(String address) {
        String a = address == null ? "" : address.strip();
        return a.contains(":") ? a : a + ":" + SyncServer.HTTP_PORT;
    }

    private static boolean hasBills(Database db) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM bills LIMIT 1");
                    ResultSet rs = s.executeQuery()) {
                return rs.next();
            }
        });
    }

    static HttpClient newHttp() {
        return HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).proxy(HttpClient.Builder.NO_PROXY).build();
    }
}
