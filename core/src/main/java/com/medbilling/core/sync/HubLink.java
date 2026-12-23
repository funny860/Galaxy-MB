package com.medbilling.core.sync;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.gson.JsonObject;
import com.medbilling.core.db.Backups;
import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.settings.SettingsRepository;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;
import javax.crypto.SecretKey;

/**
 * The main counter's link to the shop hub. The first time, it fills the hub with a copy of the shop; from then on it
 * swaps changes with the hub: every change made in the shop (on this counter or a counter that joined it) goes up,
 * and every change made through the hub (on a laptop away from the shop) comes down.
 */
public final class HubLink {
    public static final String ADDRESS = "hub.address";
    public static final String ON = "hub.on";
    static final String PULLED_SEQ = "hub.pulled_seq";
    static final String PUSHED_SEQ = "hub.pushed_seq";
    static final String LAST_CONTACT = "hub.last_contact";
    static final String NOT_REACHABLE = "Shop hub not reachable";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    /** How long the first copy of the shop may take to reach the hub. */
    static final Duration SEED_TIMEOUT = Duration.ofMinutes(20);

    private final Database db;
    private final ChangeApplier applier;
    private final ChangeLog log;
    private final SettingsRepository settings;
    private final Clock clock;
    private final HttpClient http = SyncClient.newHttp();
    private final KeyCache keys = new KeyCache();

    public HubLink(Database db, ChangeApplier applier, ChangeLog log, SettingsRepository settings, Clock clock) {
        this.db = db;
        this.applier = applier;
        this.log = log;
        this.settings = settings;
        this.clock = clock;
    }

    /** Syncs with the hub at {@code address} ({@code host} or {@code host:port}) from now on. */
    public void turnOn(String address) {
        db.inTransaction(c -> {
            settings.put(ADDRESS, SyncClient.withPort(address));
            settings.put(ON, "true");
            return null;
        });
    }

    public void turnOff() {
        settings.put(ON, "false");
    }

    public boolean isOn() {
        return Boolean.parseBoolean(settings.get(ON, "false")) && !settings.get(ADDRESS, "").isEmpty();
    }

    /** Swaps changes with the hub, as many rounds as it takes; fills the hub first if it is empty. */
    public SyncStatus syncOnce() {
        if (!isOn()) {
            return new SyncStatus(true, null, 0, "");
        }
        SecretKey key = keys.get(settings.get(SyncClient.SHOP_KEY, ""));
        if (key == null) {
            return down(new WrongKeyException().getMessage());
        }
        try {
            return exchange(settings.get(ADDRESS, ""), key);
        } catch (SyncClient.NotReachable e) {
            return down(NOT_REACHABLE);
        } catch (SyncException e) {
            return down(e.getMessage());
        }
    }

    private SyncStatus exchange(String address, SecretKey key) throws SyncClient.NotReachable {
        boolean seeded = false;
        while (true) {
            long pushed = number(PUSHED_SEQ);
            ChangeLog.Page page = log.pageAfter(pushed, SyncServer.BATCH, SyncServer.BATCH_CHARS);
            JsonObject ask = ask();
            ask.addProperty("after", number(PULLED_SEQ));
            ask.add("changes", Json.gson().toJsonTree(shopSide(page.changes())));
            JsonObject reply;
            try {
                reply = SyncClient.json(SyncClient.post(http, address, "/sync", key, "sync",
                        ask.toString().getBytes(UTF_8), REQUEST_TIMEOUT));
            } catch (SyncException e) {
                if (!seeded && SyncServer.HUB_EMPTY.equals(e.getMessage())) {
                    seed(address, key);
                    seeded = true;
                    continue;
                }
                throw e;
            }
            applier.applyAll(List.of(Json.gson().fromJson(reply.get("changes"), Change[].class)));
            long upTo = reply.get("upTo").getAsLong();
            long sent = page.changes().isEmpty() ? pushed : page.changes().get(page.changes().size() - 1).seq();
            db.inTransaction(c -> {
                settings.put(PULLED_SEQ, Long.toString(upTo));
                settings.put(PUSHED_SEQ, Long.toString(sent));
                settings.put(LAST_CONTACT, Timestamps.format(Timestamps.now(clock)));
                return null;
            });
            if (!reply.get("more").getAsBoolean() && !page.more()) {
                return new SyncStatus(true, lastContact(), unsentBills(), "");
            }
        }
    }

    /**
     * The changes the hub lacks: those made in the shop. A change made by a counter the hub numbered came here from
     * the hub, so it is not sent back.
     */
    static List<Change> shopSide(List<Change> changes) {
        return changes.stream().filter(ch -> ch.counter() < SyncServer.FIRST_HUB_COUNTER).toList();
    }

    /**
     * Sends the hub a copy of the whole shop, and starts both logs from the copy's last change: the hub's log is the
     * copy's, so everything up to there is on both sides.
     */
    private void seed(String address, SecretKey key) throws SyncClient.NotReachable {
        Path dir;
        try {
            dir = Files.createTempDirectory("medbilling-hub-seed");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        try {
            long[] last = new long[1];
            Path file = db.query(c -> {     // nothing is written between the copy and reading its last change
                Path copy = Backups.backupNow(db, dir, LocalDate.now(clock));
                last[0] = log.lastSeq();
                return copy;
            });
            ByteArrayOutputStream plain = new ByteArrayOutputStream();
            plain.writeBytes(ask().toString().getBytes(UTF_8));
            plain.write('\n');
            plain.writeBytes(Files.readAllBytes(file));
            SyncClient.post(http, address, "/seed", key, "seed", plain.toByteArray(), SEED_TIMEOUT);
            db.inTransaction(c -> {
                settings.put(PUSHED_SEQ, Long.toString(last[0]));
                settings.put(PULLED_SEQ, Long.toString(last[0]));
                return null;
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteAll(dir);
        }
    }

    private JsonObject ask() {
        JsonObject ask = new JsonObject();
        ask.addProperty("counter", 1);
        ask.addProperty("schema", db.schemaVersion());
        ask.addProperty("sync", SyncServer.SYNC_VERSION);
        return ask;
    }

    private SyncStatus down(String problem) {
        return new SyncStatus(false, lastContact(), unsentBills(), problem);
    }

    /** Bills made in the shop that the hub does not have yet. */
    private int unsentBills() {
        return log.count(number(PUSHED_SEQ), "bill", SyncServer.FIRST_HUB_COUNTER);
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

    private static void deleteAll(Path dir) {
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                Files.deleteIfExists(f);
            }
            Files.deleteIfExists(dir);
        } catch (IOException e) {
            // a temporary folder left behind is harmless
        }
    }
}
