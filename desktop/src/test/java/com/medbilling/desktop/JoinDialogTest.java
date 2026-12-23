package com.medbilling.desktop;

import static com.medbilling.core.TestData.CLOCK;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.db.Database;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.sync.FoundMain;
import com.medbilling.core.sync.ShopKey;
import com.medbilling.core.sync.SyncServer;
import com.medbilling.core.sync.TestShop;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class JoinDialogTest extends ApplicationTest {
    private TestShop main;
    private String key;
    private SyncServer server;
    private Path dir;
    private Database db;
    private volatile boolean joined;

    @Override
    public void start(Stage stage) {
        try {
            main = new TestShop(1, CLOCK);
            main.settings.put("shop.name", "SAI MEDICALS");
            key = ShopKey.generate();
            main.settings.put("counter.shop_key", key);
            server = new SyncServer(main.db, main.applier, main.log, main.settings, CLOCK);
            server.start(0, 0);
            dir = Files.createTempDirectory("join-dialog");
            db = Database.open(dir.resolve("c.db"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Theme.loadFonts();
        Scene scene = new Scene(new JoinDialog(db, CLOCK, Runnable::run,
                new InetSocketAddress(InetAddress.getLoopbackAddress(), server.discoveryPort()), () -> joined = true),
                640, 560);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @AfterEach
    void stopMain() throws IOException {
        server.stop();
        db.close();
        main.close();
        try (var files = Files.list(dir)) {
            for (Path f : files.toList()) {
                Files.deleteIfExists(f);
            }
        }
        Files.deleteIfExists(dir);
    }

    @Test
    void findsTheMainAndJoinsWithTheKey() throws Exception {
        ListView<FoundMain> found = lookup("#foundMains").queryListView();
        WaitForAsyncUtils.waitFor(3, TimeUnit.SECONDS, () -> !found.getItems().isEmpty());
        assertThat(lookup("#foundMains .list-cell").nth(0).queryLabeled().getText())
                .isEqualTo("SAI MEDICALS (127.0.0.1)");
        clickOn(lookup("#foundMains .list-cell").nth(0).queryAs(Node.class));
        assertThat(lookup("#joinAddressField").queryTextInputControl().getText())
                .isEqualTo("127.0.0.1:" + server.port());
        clickOn("#joinKeyField").write(ShopKey.display(key));
        clickOn("#counterNameField").write("Counter by the door");
        clickOn("#joinOkButton");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> joined);
        assertThat(new SettingsRepository(db, CLOCK).counterNumber()).isEqualTo(2);
        assertThat(server.counters().get(0).name()).isEqualTo("Counter by the door");
    }

    @Test
    void wrongKeyIsShown() {
        clickOn("#joinAddressField").write("127.0.0.1:" + server.port());
        clickOn("#joinKeyField").write(ShopKey.display(ShopKey.generate()));
        clickOn("#joinOkButton");
        assertThat(lookup("#joinMessage").queryLabeled().getText()).isEqualTo("Wrong shop key");
        assertThat(joined).isFalse();
    }

    @Test
    void blankNameJoinsAsCounter() throws Exception {
        clickOn("#joinAddressField").write("127.0.0.1:" + server.port());
        clickOn("#joinKeyField").write(key);
        clickOn("#joinOkButton");
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> joined);
        assertThat(server.counters().get(0).name()).isEqualTo("Counter");
    }
}
