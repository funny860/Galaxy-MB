package com.medbilling.core.sync;

import com.medbilling.core.db.Backups;
import com.medbilling.core.db.Database;
import com.medbilling.core.search.ProductSearch;
import com.medbilling.core.settings.SettingsRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The shop hub: a copy of the shop on a server on the internet, like a counter that never sells. The main counter
 * fills it and keeps it up to date; laptops away from the shop join it as they would join the main counter. It needs
 * no screen: {@code java -jar medbilling.jar --hub --port 47800 --data /var/lib/medbilling}.
 */
public final class ShopHub implements AutoCloseable {
    /** Where the hub reads the shop key the first time it starts (and whenever the shop key changes). */
    public static final String KEY_VARIABLE = "MEDBILLING_SHOP_KEY";
    static final String NO_KEY = "The shop hub needs the shop key the first time it starts. Start it with "
            + KEY_VARIABLE + " set to the key shown on the main counter, under Settings > Counters.";
    static final String USAGE = "Usage: java -jar medbilling.jar --hub [--port 47800] [--data <folder>]";
    private static final int BACKUPS_KEPT = 30;

    private final Database db;
    private final SyncServer server;
    private final ScheduledExecutorService backups;

    private ShopHub(Database db, SyncServer server, ScheduledExecutorService backups) {
        this.db = db;
        this.server = server;
        this.backups = backups;
    }

    /**
     * Opens the hub's data in {@code dataDir} and starts answering on {@code port} (0 = any free port). A key given
     * here is stored and replaces the one stored before; with none given, the stored one is used.
     */
    public static ShopHub start(Path dataDir, int port, String keyText, Clock clock) {
        Database db = Database.open(dataDir.resolve("medbilling.db"));
        try {
            SettingsRepository settings = new SettingsRepository(db, clock);
            if (keyText != null && !keyText.isBlank()) {
                settings.put(SyncClient.SHOP_KEY, ShopKey.normalize(keyText));
            }
            if (settings.get(SyncClient.SHOP_KEY, "").isEmpty()) {
                throw new SyncException(NO_KEY);
            }
            SyncServer server = SyncServer.hub(db, new ChangeApplier(db, new ProductSearch(List.of())),
                    new ChangeLog(db), settings, clock);
            server.startHub(port);
            ScheduledExecutorService backups = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "hub-backup");
                t.setDaemon(true);
                return t;
            });
            Path backupDir = dataDir.resolve("backups");
            backups.scheduleWithFixedDelay(() -> {   // one copy a day, as on a counter
                try {
                    Backups.backupNow(db, backupDir, LocalDate.now(clock));
                    Backups.prune(backupDir, BACKUPS_KEPT);
                } catch (RuntimeException e) {
                    System.err.println("Backup failed: " + e.getMessage());
                }
            }, 0, 6, TimeUnit.HOURS);
            return new ShopHub(db, server, backups);
        } catch (IOException e) {
            db.close();
            throw new UncheckedIOException("Could not open port " + port + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            db.close();
            throw e;
        }
    }

    /** Starts a hub from the command line's words and the environment's shop key. */
    static ShopHub fromArgs(List<String> args, Map<String, String> env, Clock clock) {
        int port = SyncServer.HTTP_PORT;
        Path data = Path.of(System.getProperty("user.home"), ".medbilling-hub");
        for (int i = 0; i < args.size(); i++) {
            switch (args.get(i)) {
                case "--hub" -> {
                }
                case "--port" -> port = Integer.parseInt(value(args, ++i));
                case "--data" -> data = Path.of(value(args, ++i));
                default -> throw new IllegalArgumentException(USAGE);
            }
        }
        return start(data, port, env.get(KEY_VARIABLE), clock);
    }

    private static String value(List<String> args, int i) {
        if (i >= args.size()) {
            throw new IllegalArgumentException(USAGE);
        }
        return args.get(i);
    }

    public int port() {
        return server.port();
    }

    /** Whether the main counter has filled the hub yet. */
    public boolean filled() {
        return !new SettingsRepository(db, Clock.systemDefaultZone()).get(SyncServer.HUB_SEEDED, "").isEmpty();
    }

    Database database() {
        return db;
    }

    @Override
    public void close() {
        server.stop();
        backups.shutdownNow();
        db.close();
    }

    /** Runs the hub until the process is stopped. */
    public static void main(String[] args) {
        // the shop's first copy can take minutes to upload over a shop's broadband; counters keep 30 s
        System.setProperty("sun.net.httpserver.maxReqTime", Long.toString(HubLink.SEED_TIMEOUT.toSeconds()));
        ShopHub hub;
        try {
            hub = fromArgs(List.of(args), System.getenv(), Clock.systemDefaultZone());
        } catch (RuntimeException e) {
            System.err.println(e.getMessage());
            System.exit(2);
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(hub::close, "hub-stop"));
        System.out.println("MedBilling shop hub answering on port " + hub.port() + ". "
                + (hub.filled() ? "It holds the shop's data." : "Waiting for the main counter to fill it."));
        try {
            new CountDownLatch(1).await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
