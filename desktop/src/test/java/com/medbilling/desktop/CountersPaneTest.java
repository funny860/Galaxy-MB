package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.sync.CounterInfo;
import com.medbilling.core.sync.ShopKey;
import com.medbilling.core.sync.SyncStatus;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.Clipboard;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class CountersPaneTest extends ApplicationTest {
    private Services services;
    private FakeCounterControl control;
    private final InetSocketAddress findAt = new InetSocketAddress(InetAddress.getLoopbackAddress(), 9);
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        services = Services.create(TestData.seededDb(), TestData.CLOCK, new FakePrintGateway(), Runnable::run);
        control = new FakeCounterControl();
        control.counters = List.of(new CounterInfo(2, "Counter by the door", LocalDateTime.of(2026, 12, 17, 14, 0)));
        Theme.loadFonts();
        Scene scene = new Scene(new CountersPane(services, control, findAt), 900, 700);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void standaloneCounterOffersBothWays() {
        assertThat(lookup("#allowJoinToggle").query().isVisible()).isTrue();
        assertThat(lookup("#joinButton").query().isVisible()).isTrue();
        assertThat(onScreen(lookup("#shopKeyLabel").query())).isFalse();
        assertThat(onScreen(lookup("#counterInfo").query())).isFalse();
    }

    /** Whether the node and every parent are visible. */
    private static boolean onScreen(Node node) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (!n.isVisible()) {
                return false;
            }
        }
        return true;
    }

    @Test
    void turningOnJoiningMakesThisTheMainCounterAndShowsTheKey() {
        clickOn("#allowJoinToggle");
        assertThat(control.started).isTrue();
        assertThat(services.settings().counterRole()).isEqualTo(CounterRole.MAIN);
        String shown = lookup("#shopKeyLabel").queryLabeled().getText();
        assertThat(shown).matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}");
        assertThat(services.settings().get("counter.shop_key", "")).isEqualTo(ShopKey.normalize(shown));
        assertThat(lookup("#countersList").queryListView().getItems())
                .containsExactly("Counter 2 · Counter by the door · last seen 2:00 pm");
        assertThat(lookup("#joinButton").query().isVisible()).isFalse();
        clickOn("#copyShopKeyButton");
        assertThat(WaitForAsyncUtils.waitForAsyncFx(2000, () -> Clipboard.getSystemClipboard().getString()))
                .isEqualTo(shown);
        assertThat(lookup("#countersMessage").queryLabeled().getText()).isEqualTo("Copied");
    }

    @Test
    void counterSeenOnAnotherDayShowsTheDay() {
        control.counters = List.of(new CounterInfo(2, "Counter by the door", LocalDateTime.of(2026, 12, 16, 18, 5)),
                new CounterInfo(3, "Back counter", null));
        clickOn("#allowJoinToggle");
        assertThat(lookup("#countersList").queryListView().getItems()).containsExactly(
                "Counter 2 · Counter by the door · last seen 16 Dec, 6:05 pm",
                "Counter 3 · Back counter · not seen yet");
    }

    @Test
    void portInUseLeavesThisCounterOnItsOwn() {
        CounterControl busyPort = new CounterControl() {
            @Override
            public void startMain() throws IOException {
                throw new IOException("Address already in use");
            }

            @Override
            public void stopMain() {
            }

            @Override
            public List<CounterInfo> counters() {
                return List.of();
            }

            @Override
            public void joined() {
            }
        };
        interact(() -> stage.getScene().setRoot(new CountersPane(services, busyPort, findAt)));
        clickOn("#allowJoinToggle");
        assertThat(lookup("#countersMessage").queryLabeled().getText())
                .isEqualTo("Could not open port 47800: Address already in use");
        assertThat(services.settings().counterRole()).isEqualTo(CounterRole.STANDALONE);
        assertThat(lookup("#allowJoinToggle").queryAs(javafx.scene.control.CheckBox.class).isSelected()).isFalse();
    }

    @Test
    void changingTheKeyMakesANewOne() {
        clickOn("#allowJoinToggle");
        String before = lookup("#shopKeyLabel").queryLabeled().getText();
        clickOn("#changeShopKeyButton");
        clickOn("OK");
        assertThat(lookup("#shopKeyLabel").queryLabeled().getText()).isNotEqualTo(before);
        assertThat(services.settings().get("counter.shop_key", ""))
                .isEqualTo(ShopKey.normalize(lookup("#shopKeyLabel").queryLabeled().getText()));
    }

    @Test
    void turningOffStopsTheMainCounter() {
        clickOn("#allowJoinToggle");
        clickOn("#allowJoinToggle");
        clickOn("OK");
        assertThat(control.stopped).isTrue();
        assertThat(services.settings().counterRole()).isEqualTo(CounterRole.STANDALONE);
        assertThat(lookup("#joinButton").query().isVisible()).isTrue();
    }

    @Test
    void joinedCounterShowsItsNumberAndCanTakeANewKey() {
        interact(() -> {
            services.settings().setCounter(2, CounterRole.JOINED);
            services.settings().put("counter.main_address", "192.168.1.10:47800");
            stage.getScene().setRoot(new CountersPane(services, control, findAt));
        });
        assertThat(lookup("#counterInfo").queryLabeled().getText())
                .isEqualTo("This is counter 2. Main counter: 192.168.1.10:47800");
        assertThat(lookup("#allowJoinToggle").query().isVisible()).isFalse();
        assertThat(lookup("#joinButton").query().isVisible()).isFalse();
        clickOn("#shopKeyField").write("abcd-efgh-jklm-npqr");
        clickOn("#saveCounterButton");
        assertThat(services.settings().get("counter.shop_key", "")).isEqualTo("ABCDEFGHJKLMNPQR");
        assertThat(lookup("#countersMessage").queryLabeled().getText()).isEqualTo("Saved");
    }

    @Test
    void joinedCounterRefusesABadKey() {
        interact(() -> {
            services.settings().setCounter(2, CounterRole.JOINED);
            services.settings().put("counter.shop_key", "ABCDEFGHJKLMNPQR");
            stage.getScene().setRoot(new CountersPane(services, control, findAt));
        });
        assertThat(lookup("#shopKeyField").queryTextInputControl().getText()).isEqualTo("ABCD-EFGH-JKLM-NPQR");
        interact(() -> lookup("#shopKeyField").queryTextInputControl().setText("ABCD"));
        clickOn("#saveCounterButton");
        assertThat(lookup("#countersMessage").queryLabeled().getText())
                .isEqualTo("The shop key has 16 letters and digits");
        assertThat(services.settings().get("counter.shop_key", "")).isEqualTo("ABCDEFGHJKLMNPQR");
    }

    @Test
    void theMainCounterTurnsOnSyncWithTheShopHub() {
        clickOn("#allowJoinToggle");
        assertThat(lookup("#hubToggle").queryLabeled().getText()).isEqualTo("Sync with the shop hub");
        clickOn("#hubAddressField").write("hub.example.com");
        clickOn("#hubToggle");
        assertThat(services.settings().get("hub.address", "")).isEqualTo("hub.example.com:47800");
        assertThat(services.settings().get("hub.on", "")).isEqualTo("true");
        assertThat(control.hubChanges).isEqualTo(1);
        assertThat(lookup("#hubAddressField").query().isDisabled()).isTrue();   // turn off to change it
        assertThat(lookup("#hubStatus").queryLabeled().getText()).isEqualTo("Connecting to the shop hub");
        clickOn("#hubToggle");
        assertThat(services.settings().get("hub.on", "")).isEqualTo("false");
        assertThat(lookup("#hubAddressField").query().isDisabled()).isFalse();
        assertThat(control.hubChanges).isEqualTo(2);
    }

    @Test
    void theShopHubNeedsAnAddress() {
        clickOn("#allowJoinToggle");
        clickOn("#hubToggle");
        assertThat(lookup("#countersMessage").queryLabeled().getText()).isEqualTo("Type the shop hub's address");
        assertThat(lookup("#hubToggle").queryAs(javafx.scene.control.CheckBox.class).isSelected()).isFalse();
        assertThat(services.settings().get("hub.on", "false")).isEqualTo("false");
    }

    @Test
    void howTheShopHubIsKeepingUpIsShown() {
        interact(() -> {
            services.settings().put("hub.address", "hub.example.com:47800");
            services.settings().put("hub.on", "true");
        });
        control.hubStatus = new SyncStatus(true, LocalDateTime.of(2026, 12, 17, 14, 0), 0, "");
        clickOn("#allowJoinToggle");
        assertThat(lookup("#hubToggle").queryAs(javafx.scene.control.CheckBox.class).isSelected()).isTrue();
        assertThat(lookup("#hubAddressField").queryTextInputControl().getText()).isEqualTo("hub.example.com:47800");
        assertThat(lookup("#hubStatus").queryLabeled().getText()).isEqualTo("In sync. Last synced 2:00 pm.");
        LocalDate today = LocalDate.of(2026, 12, 17);
        LocalDateTime two = LocalDateTime.of(2026, 12, 17, 14, 0);
        assertThat(CountersPane.hubText(new SyncStatus(false, two, 2, "Shop hub not reachable"), today))
                .isEqualTo("Shop hub not reachable since 2:00 pm. Billing continues. 2 bills to send.");
        assertThat(CountersPane.hubText(new SyncStatus(false, null, 1, "Shop hub not reachable"), today))
                .isEqualTo("Shop hub not reachable. Billing continues. 1 bill to send.");
        assertThat(CountersPane.hubText(new SyncStatus(false, two, 0, "Wrong shop key"), today))
                .isEqualTo("The shop hub has another shop key. Start the hub again with this shop's key.");
        assertThat(CountersPane.hubText(null, today)).isEqualTo("Connecting to the shop hub");
    }

    @Test
    void theShopHubPartFitsInLargeText() {
        control.hubStatus = new SyncStatus(false, LocalDateTime.of(2026, 12, 16, 18, 5), 12,
                "Shop hub not reachable");
        interact(() -> {
            services.settings().put("hub.address", "medbilling-hub.example.com:47800");
            services.settings().put("hub.on", "true");
            services.settings().setCounter(1, CounterRole.MAIN);
            services.settings().put("counter.shop_key", ShopKey.generate());
            stage.getScene().setRoot(new SettingsPane(services, control, findAt));
            Theme.apply(stage.getScene(), true);
            stage.setWidth(1366);
            stage.setHeight(768);
        });
        assertThat(ScreenChecks.cutIn(List.of(lookup("#hubGroup").query()))).isEmpty();
        assertThat(lookup("#hubToggle").queryAs(javafx.scene.control.CheckBox.class).getHeight())
                .isGreaterThanOrEqualTo(2.75 * lookup("#hubToggle").queryAs(javafx.scene.control.CheckBox.class)
                        .getFont().getSize() - 0.5);
    }

    @Test
    void anAddressTypedWithoutAPortGetsTheCountersPort() {
        interact(() -> {
            services.settings().setCounter(2, CounterRole.JOINED);
            services.settings().put("counter.main_address", "192.168.1.10:47800");
            stage.getScene().setRoot(new CountersPane(services, control, findAt));
            lookup("#mainAddressField").queryTextInputControl().setText("192.168.1.20");
        });
        clickOn("#shopKeyField").write("abcd-efgh-jklm-npqr");
        clickOn("#saveCounterButton");
        assertThat(services.settings().get("counter.main_address", "")).isEqualTo("192.168.1.20:47800");
    }
}
