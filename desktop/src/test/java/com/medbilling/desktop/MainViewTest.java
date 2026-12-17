package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.kordamp.ikonli.feather.Feather;
import org.testfx.framework.junit5.ApplicationTest;

class MainViewTest extends ApplicationTest {
    private MainView view;

    @Override
    public void start(Stage stage) {
        Theme.loadFonts();
        view = new MainView();
        view.addScreen("billing", "Billing", Feather.FILE_TEXT, KeyCode.F1, new Label("B"));
        view.addScreen("stockin", "Stock in", Feather.PACKAGE, KeyCode.F5, new Label("S"));
        Scene scene = new Scene(view, 1000, 700);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void railButtonsAndKeysSwitchScreens() {
        assertThat(view.currentScreen()).isEqualTo("billing");
        clickOn("#stockinNav");
        assertThat(view.currentScreen()).isEqualTo("stockin");
        assertThat(lookup("#stockinNav").queryAs(ToggleButton.class).isSelected()).isTrue();
        type(KeyCode.F1);
        assertThat(view.currentScreen()).isEqualTo("billing");
        assertThat(lookup("#billingNav").queryAs(ToggleButton.class).isSelected()).isTrue();
    }

    @Test
    void clickingTheCurrentScreenKeepsIt() {
        clickOn("#billingNav");
        assertThat(view.currentScreen()).isEqualTo("billing");
        assertThat(lookup("#billingNav").queryAs(ToggleButton.class).isSelected()).isTrue();
    }

    @Test
    void railButtonsShowTheirKeys() {
        assertThat(lookup("#stockinNav .key").queryLabeled().getText()).isEqualTo("F5");
    }

    @Test
    void statusShowsAtTheFootOfTheRail() {
        interact(() -> view.setStatus("Backed up today at 9:05 am"));
        assertThat(lookup("#statusLabel").queryLabeled().getText()).isEqualTo("Backed up today at 9:05 am");
    }
}
