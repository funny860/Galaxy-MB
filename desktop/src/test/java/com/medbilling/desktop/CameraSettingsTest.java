package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.vision.CameraSetting;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;

class CameraSettingsTest extends ApplicationTest {
    private Services services;

    @Override
    public void start(Stage stage) {
        services = Services.create(TestData.seededDb(), TestData.CLOCK, new FakePrintGateway(), Runnable::run);
        Theme.loadFonts();
        Scene scene = new Scene(new SettingsPane(services, new FakeCounterControl(),
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 9)), 1366, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void cameraOneUntilAnotherIsChosen() {
        assertThat(lookup("#cameraChoice").<ComboBox<String>>query().getValue()).isEqualTo("Camera 1");
        assertThat(lookup("#cameraChoice").<ComboBox<String>>query().getItems())
                .containsExactly("No camera", "Camera 1", "Camera 2", "Camera 3", "Camera 4");
    }

    @Test
    void choosingACameraOrNoneIsSaved() {
        ComboBox<String> choice = lookup("#cameraChoice").query();
        interact(() -> choice.setValue("Camera 3"));
        clickOn("#saveSettingsButton");
        assertThat(CameraSetting.get(services.settings())).isEqualTo(2);
        interact(() -> choice.setValue("No camera"));
        clickOn("#saveSettingsButton");
        assertThat(CameraSetting.get(services.settings())).isEqualTo(CameraSetting.NONE);
    }
}
