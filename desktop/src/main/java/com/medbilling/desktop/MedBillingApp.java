package com.medbilling.desktop;

import com.medbilling.core.db.Backups;
import com.medbilling.core.db.Database;
import com.medbilling.core.print.DevicePrintGateway;
import com.medbilling.core.print.PrintGateway;
import com.medbilling.core.sync.CounterInfo;
import com.medbilling.core.sync.SyncClient;
import com.medbilling.core.sync.SyncServer;
import com.medbilling.core.sync.SyncStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.kordamp.ikonli.feather.Feather;

/** The counter app: one PC's screens, and its part in the shop's counters. */
public final class MedBillingApp extends Application implements CounterControl {
    /** Where counters ask for the main counter: everyone on the shop network. */
    static final InetSocketAddress FIND_AT = new InetSocketAddress("255.255.255.255", SyncServer.DISCOVERY_PORT);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    private Stage stage;
    private Database db;
    private Path dataDir;
    private Clock clock;
    private ExecutorService background;
    private PrintGateway printing;
    private String backupStatus;
    private Services services;
    private MainView view;
    private SyncServer server;
    private ScheduledExecutorService syncLoop;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        dataDir = AppPaths.dataDir();
        try {
            Files.createDirectories(dataDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create " + dataDir, e);
        }
        clock = Clock.systemDefaultZone();
        db = Database.open(dataDir.resolve("medbilling.db"));
        backupStatus = backUp();
        background = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "medbilling-background");
            t.setDaemon(true);
            return t;
        });
        printing = new DevicePrintGateway();
        Theme.loadFonts();
        stage.setMinWidth(1024);
        stage.setMinHeight(700);
        showApp();
        stage.show();
    }

    /** Builds the services and screens over the database and takes this counter's part in the shop. */
    private void showApp() {
        stopSyncLoop();
        services = Services.create(db, clock, printing, background);
        view = buildMainView(services, this, FIND_AT);
        view.setStatus(backupStatus);
        if (stage.getScene() == null) {
            stage.setScene(new Scene(view, 1366, 768));
        } else {
            stage.getScene().setRoot(view);
        }
        Theme.apply(stage.getScene(), services.settings().largeText());
        stage.setTitle("MedBilling \u2014 " + services.settings().load().name());
        switch (services.settings().counterRole()) {
            case MAIN -> {
                try {
                    startMain();
                } catch (IOException e) {
                    view.setStatus("Could not open port " + SyncServer.HTTP_PORT + ": " + e.getMessage());
                }
            }
            case JOINED -> startSyncLoop();
            case STANDALONE -> {
            }
        }
    }

    @Override
    public void startMain() throws IOException {
        if (server != null) {
            return;
        }
        SyncServer started = new SyncServer(db, services.applier(), services.changes(), services.settings(), clock);
        started.start(SyncServer.HTTP_PORT, SyncServer.DISCOVERY_PORT);
        server = started;
    }

    @Override
    public void stopMain() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    @Override
    public List<CounterInfo> counters() {
        return server == null ? List.of() : server.counters();
    }

    @Override
    public void joined() {
        stopMain();
        showApp();
    }

    private void startSyncLoop() {
        SyncClient client = new SyncClient(db, services.applier(), services.changes(), services.settings(), clock,
                FIND_AT);
        MainView shown = view;
        int number = services.settings().counterNumber();
        syncLoop = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "medbilling-sync");
            t.setDaemon(true);
            return t;
        });
        syncLoop.scheduleWithFixedDelay(() -> {
            SyncStatus status;
            try {
                status = client.syncOnce();
            } catch (RuntimeException e) {             // never let one failure end the loop
                status = new SyncStatus(false, null, 0, "Sync failed: " + e.getMessage());
            }
            SyncStatus result = status;
            Platform.runLater(() -> showSync(shown, number, result));
        }, 0, 5, TimeUnit.SECONDS);
    }

    private static void showSync(MainView shown, int number, SyncStatus status) {
        shown.setStatus(status.connected() ? "Counter " + number + " · In sync" : status.problem());
    }

    private void stopSyncLoop() {
        if (syncLoop == null) {
            return;
        }
        syncLoop.shutdownNow();
        try {
            syncLoop.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        syncLoop = null;
    }

    @Override
    public void stop() {
        stopMain();
        stopSyncLoop();
        if (background != null) {
            background.shutdown();
        }
        if (db != null) {
            backUp();
            db.close();
        }
    }

    /** The main window's screens. */
    static MainView buildMainView(Services services, CounterControl counters, InetSocketAddress findAt) {
        MainView view = new MainView();
        view.addScreen("billing", "Billing", Feather.FILE_TEXT, KeyCode.F1, new BillingPane(services));
        view.addScreen("stockin", "Stock in", Feather.PACKAGE, KeyCode.F5, new StockInPane(services));
        BillsPane bills = new BillsPane(services);
        view.addScreen("bills", "Bills", Feather.ARCHIVE, KeyCode.F6, bills);
        view.addScreen("settings", "Settings", Feather.SLIDERS, KeyCode.F9,
                new SettingsPane(services, counters, findAt));
        bills.sceneProperty().addListener((o, a, b) -> bills.refresh());
        return view;
    }

    private String backUp() {
        Path dir = dataDir.resolve("backups");
        try {
            Backups.backupNow(db, dir, LocalDate.now(clock));
            Backups.prune(dir, 30);
            return "Backed up today at " + LocalTime.now(clock).format(TIME).toLowerCase(Locale.ENGLISH);
        } catch (RuntimeException e) {
            return "Backup failed: " + e.getMessage();
        }
    }
}
