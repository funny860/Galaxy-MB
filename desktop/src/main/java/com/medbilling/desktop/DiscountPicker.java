package com.medbilling.desktop;

import com.medbilling.core.money.Percent;
import java.util.function.IntConsumer;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

/** A small popup for choosing a discount: common ones as buttons, any other typed in. */
public final class DiscountPicker {
    private static final int[] COMMON = {0, 5, 10, 15, 20};

    private DiscountPicker() {
    }

    public static void show(Node anchor, IntConsumer onPick) {
        Popup popup = new Popup();
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);

        HBox common = new HBox(6);
        for (int percent : COMMON) {
            Button b = new Button(percent + "%");
            b.setId("discount" + percent);
            b.getStyleClass().add("discount-choice");
            b.setOnAction(e -> {
                popup.hide();
                onPick.accept(percent * 100);
            });
            common.getChildren().add(b);
        }

        TextField input = new TextField();
        input.setId("discountInput");
        input.setPromptText("Other, e.g. 12.5");
        input.setPrefColumnCount(8);
        Button ok = new Button("OK");
        ok.setId("discountOk");
        ok.getStyleClass().add("primary");
        Label error = new Label();
        error.setId("discountError");
        error.getStyleClass().addAll("message", "error");
        error.setVisible(false);
        error.setManaged(false);
        error.setMaxWidth(320);
        Runnable pickTyped = () -> {
            try {
                int bp = Percent.parse(input.getText());
                popup.hide();
                onPick.accept(bp);
            } catch (IllegalArgumentException ex) {
                error.setText(ex.getMessage());
                error.setVisible(true);
                error.setManaged(true);
            }
        };
        ok.setOnAction(e -> pickTyped.run());
        input.setOnAction(e -> pickTyped.run());
        HBox typed = new HBox(6, input, ok);
        typed.setAlignment(Pos.CENTER_LEFT);

        Label title = new Label("Discount");
        title.getStyleClass().add("semibold");
        VBox box = new VBox(10, title, common, typed, error);
        box.getStyleClass().addAll("sheet", "discount-picker");
        box.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER) {
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                popup.hide();
                e.consume();
            }
        });
        Theme.styleLike(box, anchor);
        popup.getContent().add(box);

        Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        popup.show(anchor, b.getMinX(), b.getMaxY() + 4);
        input.requestFocus();
    }
}
