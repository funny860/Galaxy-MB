package com.medbilling.desktop;

import com.medbilling.core.db.Backups;
import com.medbilling.core.db.Database;
import com.medbilling.core.print.DevicePrintGateway;
import com.medbilling.core.print.PrintGateway;
import com.medbilling.core.staff.StaffRepository;
import com.medbilling.core.sync.CounterInfo;
import com.medbilling.core.sync.HubLink;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.kordamp.ikonli.feather.Feather;

/** The counter app: one PC's screens, and its part in the shop's counters. */
public final class MedBillingApp extends Application implements CounterControl {
    /** Where counters ask for the main counter: everyone on the shop network. */
    static final InetSocketAddress FIND_AT = new InetSocketAddress("255.255.255.255", SyncServer.DISCOVERY_PORT);

    private Stage stage;
    private Database db;
    private Path dataDir;
    private Clock clock;
    private ExecutorService background;
    private PrintGateway printing;
    private LocalDateTime lastBackup;
    private String backupProblem;
    private volatile SyncStatus lastSync;
    private final Timeline statusTimer = new Timeline(new KeyFrame(javafx.util.Duration.seconds(30),
            e -> showStatus()));
    private Services services;
    private MainView view;
    private SyncServer server;
    private ScheduledExecutorService syncLoop;
    private ScheduledExecutorService hubLoop;
    private HubLink hubLink;
    private volatile SyncStatus lastHubSync;
    private AppLock appLock;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        dataDir = AppPaths.dataDir();
        try {
            Files.createDirectories(dataDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create " + dataDir, e);
        }
        if (!lockDataFolder()) {
            return;
        }
        clock = Clock.systemDefaultZone();
        db = Database.open(dataDir.resolve("medbilling.db"));
        backUp();
        resetStaffIfAsked(getParameters().getRaw(), db, clock);
        background = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "medbilling-background");
            t.setDaemon(true);
            return t;
        });
        printing = new DevicePrintGateway();
        Theme.loadFonts();
        stage.setMinWidth(1024);
        stage.setMinHeight(700);
        statusTimer.setCycleCount(Animation.INDEFINITE);
        statusTimer.play();
        showApp();
        stage.show();
        if (getParameters().getRaw().contains("--smoke-test")) {   // used by the build to check the jar starts
            PauseTransition pause = new PauseTransition(javafx.util.Duration.seconds(2));
            pause.setOnFinished(e -> Platform.exit());
            pause.play();
        }
    }

    /** Takes the data folder for this copy of the app; if another copy has it, says so and closes. */
    private boolean lockDataFolder() {
        try {
            appLock = AppLock.acquire(dataDir).orElse(null);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not open " + dataDir, e);
        }
        if (appLock != null) {
            return true;
        }
        Theme.loadFonts();
        Alert alert = new Alert(Alert.AlertType.INFORMATION, AppLock.ALREADY_OPEN,
                new ButtonType("Close", ButtonBar.ButtonData.OK_DONE));
        alert.setTitle("MedBilling");
        alert.setHeaderText(null);
        Theme.styleLike(alert.getDialogPane(), null);
        alert.showAndWait();
        Platform.exit();
        return false;
    }

    /** Builds the services and screens over the database and takes this counter's part in the shop. */
    private void showApp() {
        stopSyncLoop();
        lastSync = null;
        services = Services.create(db, clock, printing, background);
        view = buildMainView(services, this, FIND_AT);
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
                    return;
                }
            }
            case JOINED -> startSyncLoop();
            case STANDALONE -> {
            }
        }
        showStatus();
    }

    /** Puts this counter's state, and any backup problem, at the foot of the rail. */
    private void showStatus() {
        if (view == null) {
            return;
        }
        String text = StatusText.of(services.settings().counterRole(), services.settings().counterNumber(),
                counters().size(), lastSync, lastBackup, LocalDate.now(clock));
        view.setStatus(backupProblem == null ? text : text + "\n" + backupProblem);
    }

    @Override
    public void startMain() throws IOException {
        if (server != null) {
            return;
        }
        SyncServer started = new SyncServer(db, services.applier(), services.changes(), services.settings(), clock);
        started.start(SyncServer.HTTP_PORT, SyncServer.DISCOVERY_PORT);
        server = started;
        startHubLoop();
        Platform.runLater(this::showStatus);
    }

    @Override
    public void stopMain() {
        stopHubLoop();
        if (server != null) {
            server.stop();
            server = null;
        }
        Platform.runLater(this::showStatus);
    }

    @Override
    public SyncStatus hubStatus() {
        return lastHubSync;
    }

    @Override
    public void hubChanged() {
        lastHubSync = null;
        if (hubLoop != null) {
            hubLoop.execute(this::syncWithHub);
        }
    }

    /** While this is the main counter, swaps changes with the shop hub every few seconds when that is turned on. */
    private void startHubLoop() {
        hubLink = new HubLink(db, services.applier(), services.changes(), services.settings(), clock);
        hubLoop = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "medbilling-hub");
            t.setDaemon(true);
            return t;
        });
        hubLoop.scheduleWithFixedDelay(this::syncWithHub, 0, 5, TimeUnit.SECONDS);
    }

    private void syncWithHub() {
        HubLink link = hubLink;
        if (link == null || !link.isOn()) {
            lastHubSync = null;
            return;
        }
        try {
            lastHubSync = link.syncOnce();
        } catch (RuntimeException e) {             // never let one failure end the loop
            lastHubSync = new SyncStatus(false, null, 0, "Sync with the shop hub failed: " + e.getMessage());
        }
    }

    private void stopHubLoop() {
        if (hubLoop == null) {
            return;
        }
        hubLoop.shutdownNow();
        try {
            hubLoop.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        hubLoop = null;
        hubLink = null;
        lastHubSync = null;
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
            lastSync = status;
            Platform.runLater(this::showStatus);
        }, 0, 5, TimeUnit.SECONDS);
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
        statusTimer.stop();
        view = null;  // no status refresh once the database closes
        stopMain();
        com.medbilling.core.vision.PhoneCameraServer.stopAll();
        stopSyncLoop();
        if (background != null) {
            background.shutdown();
        }
        if (db != null) {
            backUp();
            db.close();
        }
        if (appLock != null) {
            try {
                appLock.close();
            } catch (IOException e) {
                // the lock goes with the process anyway
            }
        }
    }

    /**
     * With {@code --reset-staff}, removes all staff so logins are off again, for a shop locked out of its counters.
     * The removal is synced like any other change. Anyone who can start the app this way can already read the data.
     */
    static boolean resetStaffIfAsked(List<String> args, Database db, Clock clock) {
        if (!args.contains("--reset-staff")) {
            return false;
        }
        int removed = new StaffRepository(db, clock).removeAll();
        System.out.println("Removed " + removed + " staff. Logins are off until an owner is added in Settings.");
        return true;
    }

    /** The main window's screens. */
    static MainView buildMainView(Services services, CounterControl counters, InetSocketAddress findAt) {
        MainView view = new MainView();
        view.addScreen("billing", "Billing", Feather.FILE_TEXT, KeyCode.F1, new BillingPane(services));
        view.addScreen("stockin", "Stock in", Feather.PACKAGE, KeyCode.F5, new StockInPane(services));
        view.addScreen("bills", "Bills", Feather.ARCHIVE, KeyCode.F6, new BillsPane(services));
        view.addScreen("items", "Items", Feather.LIST, KeyCode.F7, new ItemsPane(services));
        view.addScreen("settings", "Settings", Feather.SLIDERS, KeyCode.F9,
                new SettingsPane(services, counters, findAt));
        view.setOwnerOnly("settings");
        view.setOwnerOnly("items");   // where items are edited and stock is corrected
        view.holdLockWhile(() -> services.drafts().open().stream().anyMatch(d -> !d.isEmpty()));
        view.useSession(services.session());
        services.applier().onApplied(kinds -> {       // staff changed on another counter: who may do what changes here
            if (kinds.contains("staff")) {
                services.session().staffChanged();
            }
        });
        return view;
    }

    private void backUp() {
        Path dir = dataDir.resolve("backups");
        try {
            Backups.backupNow(db, dir, LocalDate.now(clock));
            Backups.prune(dir, 30);
            lastBackup = LocalDateTime.now(clock);
            backupProblem = null;
        } catch (RuntimeException e) {
            backupProblem = "Backup failed: " + e.getMessage();
        }
    }
}
