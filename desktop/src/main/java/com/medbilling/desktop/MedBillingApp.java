package com.medbilling.desktop;

import com.medbilling.core.db.Backups;
import com.medbilling.core.db.Database;
import com.medbilling.core.print.DevicePrintGateway;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.kordamp.ikonli.feather.Feather;

/** The counter app. */
public final class MedBillingApp extends Application {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    private Database db;
    private Path dataDir;
    private Clock clock;
    private ExecutorService background;

    @Override
    public void start(Stage stage) {
        dataDir = AppPaths.dataDir();
        try {
            Files.createDirectories(dataDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create " + dataDir, e);
        }
        clock = Clock.systemDefaultZone();
        db = Database.open(dataDir.resolve("medbilling.db"));
        String backupStatus = backUp();
        background = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "medbilling-background");
            t.setDaemon(true);
            return t;
        });
        Services services = Services.create(db, clock, new DevicePrintGateway(), background);

        Theme.loadFonts();
        MainView view = buildMainView(services);
        view.setStatus(backupStatus);
        Scene scene = new Scene(view, 1366, 768);
        Theme.apply(scene, services.settings().largeText());
        stage.setMinWidth(1024);
        stage.setMinHeight(700);
        stage.setTitle("MedBilling \u2014 " + services.settings().load().name());
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        if (background != null) {
            background.shutdown();
        }
        if (db != null) {
            backUp();
            db.close();
        }
    }

    /** The main window's screens. */
    static MainView buildMainView(Services services) {
        MainView view = new MainView();
        view.addScreen("billing", "Billing", Feather.FILE_TEXT, KeyCode.F1, new BillingPane(services));
        view.addScreen("stockin", "Stock in", Feather.PACKAGE, KeyCode.F5, new StockInPane(services));
        BillsPane bills = new BillsPane(services);
        view.addScreen("bills", "Bills", Feather.ARCHIVE, KeyCode.F6, bills);
        view.addScreen("settings", "Settings", Feather.SLIDERS, KeyCode.F9, new SettingsPane(services));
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
