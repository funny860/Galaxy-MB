package com.medbilling.desktop;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.report.DayEnd;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.CorrectionReason;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stock.Quantity;
import com.medbilling.core.stock.StockCorrection;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/** Corrects one batch's stock: a new count or a number to take off, a reason and a note; shows its history. */
final class CorrectStockDialog extends VBox {
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH);

    /** Does the correction; throws with what to do when it can't. */
    interface Apply {
        void correct(boolean newCount, int units, CorrectionReason reason, String note);
    }

    private final Product product;
    private final ToggleGroup modeGroup = new ToggleGroup();
    private final ToggleButton takeOffMode = new ToggleButton("Take off");
    private final ToggleButton newCountMode = new ToggleButton("New count");
    private final Label qtyLabel = new Label();
    private final TextField correctionQty = new TextField();
    private final ToggleGroup reasonGroup = new ToggleGroup();
    private final TextField correctionNote = new TextField();
    private final Label correctionMessage = new Label();

    CorrectStockDialog(Product product, Batch batch, List<StockCorrection> history, Apply apply, Runnable cancel) {
        super(12);
        this.product = product;
        getStyleClass().add("correct-stock-dialog");

        Label title = new Label("Correct stock");
        title.getStyleClass().add("title");
        Label what = new Label(product.name() + " \u00b7 Batch " + batch.batchNo() + " \u00b7 Exp "
                + Expiry.format(batch.expiry()) + " \u00b7 In stock " + units(batch.unitsInStock()));
        what.setWrapText(true);

        takeOffMode.setId("takeOffMode");
        newCountMode.setId("newCountMode");
        for (ToggleButton b : List.of(takeOffMode, newCountMode)) {
            b.setToggleGroup(modeGroup);
            b.setMinWidth(Region.USE_PREF_SIZE);
        }
        takeOffMode.setSelected(true);
        modeGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null) {
                old.setSelected(true);
            }
            showMode();
        });
        HBox modes = new HBox(8, takeOffMode, newCountMode);

        correctionQty.setId("correctionQty");
        correctionQty.setPromptText("Packs (2) or loose units (15t)");
        qtyLabel.getStyleClass().addAll("muted", "field-label");
        qtyLabel.setLabelFor(correctionQty);
        showMode();

        Label reasonLabel = new Label("Reason");
        reasonLabel.getStyleClass().addAll("muted", "field-label");
        FlowPane reasons = new FlowPane(8, 8);
        reasons.getStyleClass().add("reasons");
        for (CorrectionReason r : CorrectionReason.values()) {
            ToggleButton b = new ToggleButton(r.label());
            b.setId("reason" + r.name());
            b.setUserData(r);
            b.setToggleGroup(reasonGroup);
            b.setMinWidth(Region.USE_PREF_SIZE);
            reasons.getChildren().add(b);
        }

        correctionNote.setId("correctionNote");
        correctionNote.setPromptText("Optional, e.g. strip torn");
        Label noteLabel = new Label("Note");
        noteLabel.getStyleClass().addAll("muted", "field-label");
        noteLabel.setLabelFor(correctionNote);

        Button applyButton = new Button("Correct stock");
        applyButton.setId("applyCorrectionButton");
        applyButton.getStyleClass().add("primary");
        applyButton.setGraphic(Icons.of(Feather.CHECK));
        applyButton.setDefaultButton(true);
        applyButton.setMinWidth(Region.USE_PREF_SIZE);
        applyButton.setOnAction(e -> {
            try {
                apply.correct(newCountMode.isSelected(), units(), reason(), correctionNote.getText());
            } catch (IllegalArgumentException ex) {
                correctionMessage.setText(ex.getMessage());
                correctionMessage.getStyleClass().removeAll("message", "error");
                correctionMessage.getStyleClass().addAll("message", "error");
            }
        });
        Button cancelButton = new Button("Cancel");
        cancelButton.setId("cancelCorrectionButton");
        cancelButton.setCancelButton(true);
        cancelButton.setMinWidth(Region.USE_PREF_SIZE);
        cancelButton.setOnAction(e -> cancel.run());
        HBox buttons = new HBox(12, applyButton, cancelButton);
        buttons.setAlignment(Pos.CENTER_LEFT);

        correctionMessage.setId("correctionMessage");
        correctionMessage.setWrapText(true);
        correctionMessage.setMaxWidth(Double.MAX_VALUE);

        Label historyTitle = new Label("History of this batch");
        historyTitle.getStyleClass().add("semibold");
        VBox historyBox = new VBox(4);
        historyBox.setId("correctionHistory");
        if (history.isEmpty()) {
            Label none = new Label("No corrections yet");
            none.getStyleClass().add("muted");
            historyBox.getChildren().add(none);
        }
        for (StockCorrection c : history) {
            String note = c.note().isEmpty() ? "" : " \u00b7 " + c.note();
            Label line = new Label(c.createdAt().format(WHEN).replace("AM", "am").replace("PM", "pm") + " \u00b7 "
                    + c.reason().label() + " \u00b7 " + units(c.unitsBefore()) + " \u2192 " + units(c.unitsAfter())
                    + " \u00b7 " + (c.madeBy().isEmpty() ? DayEnd.NOBODY : "by " + c.madeBy()) + note);
            line.setWrapText(true);
            historyBox.getChildren().add(line);
        }

        getChildren().addAll(title, what, modes, new VBox(2, qtyLabel, correctionQty), new VBox(4, reasonLabel,
                reasons), new VBox(2, noteLabel, correctionNote), buttons, correctionMessage, historyTitle,
                historyBox);
        Platform.runLater(correctionQty::requestFocus);
    }

    private void showMode() {
        qtyLabel.setText(newCountMode.isSelected() ? "Count on the shelf" : "How many to take off");
    }

    private int units() {
        String text = correctionQty.getText() == null ? "" : correctionQty.getText().strip();
        if (newCountMode.isSelected() && text.matches("0+t?")) {
            return 0;                                           // all gone is a count too
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException(newCountMode.isSelected() ? "Type the count you found"
                    : "Type how many to take off");
        }
        return Quantity.parseUnits(text, product.packSize());
    }

    private CorrectionReason reason() {
        if (reasonGroup.getSelectedToggle() == null) {
            throw new IllegalArgumentException("Choose a reason");
        }
        return (CorrectionReason) reasonGroup.getSelectedToggle().getUserData();
    }

    private String units(int units) {
        return Quantity.display(units, product.packSize(), product.unit());
    }
}
