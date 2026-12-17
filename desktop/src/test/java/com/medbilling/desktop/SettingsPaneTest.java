package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.settings.CounterRole;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;

class SettingsPaneTest extends ApplicationTest {
    private Services services;
    private final FakeCounterControl control = new FakeCounterControl();
    private final InetSocketAddress findAt = new InetSocketAddress(InetAddress.getLoopbackAddress(), 9);
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        services = Services.create(TestData.seededDb(), TestData.CLOCK, new FakePrintGateway(), Runnable::run);
        Theme.loadFonts();
        Scene scene = new Scene(new SettingsPane(services, control, findAt), 1278, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void savesShopProfile() {
        clickOn("#shopName").push(KeyCode.CONTROL, KeyCode.A).write("SAI MEDICALS");
        clickOn("#saveSettingsButton");
        assertThat(services.settings().load().name()).isEqualTo("SAI MEDICALS");
        assertThat(lookup("#settingsMessage").queryLabeled().getText()).isEqualTo("Settings saved");
    }

    @Test
    void savesOpenBillTimeLimit() {
        assertThat(lookup("#draftExpiryMinutes").queryTextInputControl().getText()).isEqualTo("60");
        clickOn("#draftExpiryMinutes").push(KeyCode.CONTROL, KeyCode.A).write("30");
        clickOn("#saveSettingsButton");
        assertThat(services.settings().draftExpiryMinutes()).isEqualTo(30);
    }

    @Test
    void badTimeLimitSavesNothing() {
        clickOn("#shopName").push(KeyCode.CONTROL, KeyCode.A).write("SAI MEDICALS");
        clickOn("#draftExpiryMinutes").push(KeyCode.CONTROL, KeyCode.A).write("an hour");
        clickOn("#saveSettingsButton");
        assertThat(lookup("#settingsMessage").queryLabeled().getText())
                .isEqualTo("Enter minutes from 0 to 1440 (0 keeps open bills until saved)");
        assertThat(services.settings().load().name()).isEqualTo("My Medical Store");
        assertThat(services.settings().draftExpiryMinutes()).isEqualTo(60);
    }

    @Test
    void largeTextAppliesAtOnce() {
        clickOn("#largeText");
        clickOn("#saveSettingsButton");
        assertThat(services.settings().largeText()).isTrue();
        assertThat(lookup("#largeText").query().getScene().getRoot().getStyleClass()).contains("large-text");
    }

    @Test
    void countersAreSetHereToo() {
        assertThat(lookup("#allowJoinToggle").tryQuery()).isPresent();
        assertThat(lookup("#joinButton").tryQuery()).isPresent();
    }

    @Test
    void shopDetailsAreReadOnlyOnAJoinedCounter() {
        interact(() -> {
            services.settings().setCounter(2, CounterRole.JOINED);
            stage.getScene().setRoot(new SettingsPane(services, control, findAt));
        });
        assertThat(lookup("#shopName").query().isDisabled()).isTrue();
        assertThat(lookup("#draftExpiryMinutes").query().isDisabled()).isTrue();
        assertThat(lookup("#shopDetailsNote").queryLabeled().getText())
                .isEqualTo("Shop details are changed on the main counter.");
        long before = services.changes().lastSeq();
        services.settings().put("shop.name", "SAI MEDICALS");      // arrives from the main counter meanwhile
        clickOn("#largeText");
        clickOn("#saveSettingsButton");
        assertThat(services.settings().largeText()).isTrue();
        assertThat(services.settings().load().name()).isEqualTo("SAI MEDICALS");
        assertThat(services.changes().lastSeq()).isEqualTo(before + 1);   // only the name that arrived
    }
}
