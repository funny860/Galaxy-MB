package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.money.Money;
import java.io.IOException;
import javafx.css.CssParser;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;

class ThemeTest extends ApplicationTest {
    private Scene scene;

    @Override
    public void start(Stage stage) {
        Theme.loadFonts();
        Label dolo = new Label("DOLO");
        dolo.setId("dolo");
        MoneyLabel amount = new MoneyLabel();
        amount.setId("amount");
        VBox root = new VBox(dolo, amount);
        scene = new Scene(root, 400, 200);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void theStylesheetReadsWithoutErrors() throws IOException {   // a rule cut short silently drops all after it
        CssParser.errorsProperty().clear();
        new CssParser().parse(Theme.class.getResource("app.css"));
        assertThat(CssParser.errorsProperty()).extracting(Object::toString).isEmpty();
    }

    @Test
    void bundledFontsAreLoaded() {
        assertThat(Font.getFamilies()).contains("Atkinson Hyperlegible Next", "Atkinson Hyperlegible Next SemiBold",
                "Atkinson Hyperlegible Mono", "Atkinson Hyperlegible Mono SemiBold");
        assertThat(Font.font("Atkinson Hyperlegible Next", FontWeight.BOLD, 16).getName())
                .isEqualTo("Atkinson Hyperlegible Next Bold");
    }

    @Test
    void largeTextScalesEverything() {
        assertThat(lookup("#dolo").queryLabeled().getFont().getSize()).isEqualTo(16.0);
        interact(() -> Theme.apply(scene, true));
        assertThat(scene.getRoot().getStyleClass()).contains("large-text");
        assertThat(lookup("#dolo").queryLabeled().getFont().getSize()).isEqualTo(20.0);
        interact(() -> Theme.apply(scene, false));
        assertThat(scene.getRoot().getStyleClass()).doesNotContain("large-text");
        assertThat(scene.getStylesheets()).hasSize(1);
    }

    @Test
    void moneyLabelDrawsRupeeInNextAndDigitsInMono() {
        MoneyLabel m = lookup("#amount").query();
        interact(() -> m.setAmount(Money.ofPaise(27300)));
        assertThat(m.getText()).isEqualTo("₹273.00");
        assertThat(lookup("#amount .rupee").queryLabeled().getFont().getFamily())
                .isEqualTo("Atkinson Hyperlegible Next");
        assertThat(lookup("#amount .digits").queryLabeled().getFont().getFamily())
                .startsWith("Atkinson Hyperlegible Mono");
        interact(() -> m.setAmount(Money.ofPaise(-1179)));
        assertThat(m.getText()).isEqualTo("−₹11.79");
        interact(() -> {
            m.setSigned(true);
            m.setAmount(Money.ofPaise(39));
        });
        assertThat(m.getText()).isEqualTo("+₹0.39");
        interact(() -> m.setAmount(Money.ZERO));
        assertThat(m.getText()).isEqualTo("₹0.00");
    }
}
