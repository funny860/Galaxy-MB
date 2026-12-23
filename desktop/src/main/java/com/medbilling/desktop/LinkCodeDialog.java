package com.medbilling.desktop;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.search.ProductSearch;
import java.util.List;
import java.util.Optional;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** Asks which medicine a new barcode belongs to, once; the code is recognised from then on. */
public final class LinkCodeDialog {
    private static final String BEFORE_TYPING = "Medicines matching what you type show here";

    private LinkCodeDialog() {
    }

    public static Optional<Product> show(Window owner, String code, ProductSearch search) {
        return ask(owner, "New barcode", "Code " + code + " is new. Which medicine is it? It will be recognised "
                + "from now on.", "Link code", null, search, true);
    }

    /**
     * Asks for one medicine by name search, with {@code picture} (may be null) shown above the search. The search
     * starts empty and nothing is chosen until the pharmacist taps a medicine in the list.
     */
    public static Optional<Product> pick(Window owner, String title, String introText, String okText, Node picture,
            ProductSearch search) {
        return ask(owner, title, introText, okText, picture, search, false);
    }

    /** The dialog; {@code firstFound} chooses the first medicine found as the pharmacist types. */
    private static Optional<Product> ask(Window owner, String title, String introText, String okText, Node picture,
            ProductSearch search, boolean firstFound) {
        Dialog<Product> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText(null);

        Label intro = new Label(introText);
        intro.setWrapText(true);
        TextField query = new TextField();
        query.setId("linkSearch");
        query.setPromptText("Type the medicine name");
        ListView<Product> results = new ListView<>();
        results.setId("linkResults");
        results.setPrefHeight(240);
        Label empty = new Label(BEFORE_TYPING);
        empty.setId("linkResultsEmpty");
        empty.getStyleClass().addAll("muted", "link-results-empty");
        empty.setWrapText(true);
        results.setPlaceholder(empty);
        results.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(Product p, boolean empty) {
                super.updateItem(p, empty);
                setText(empty || p == null ? null : p.name() + "   " + p.genericName());
            }
        });
        query.textProperty().addListener((obs, old, now) -> {
            results.getItems().setAll(now.isBlank() ? List.of() : search.search(now, 20));
            empty.setText(now.isBlank() ? BEFORE_TYPING : "No medicine matches \"" + now.strip()
                    + "\". Check the spelling, or add it at Stock in.");
            results.getSelectionModel().clearSelection();
            if (firstFound && !results.getItems().isEmpty()) {
                results.getSelectionModel().select(0);
            }
        });
        query.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN || e.getCode() == KeyCode.UP) {
                int i = results.getSelectionModel().getSelectedIndex() + (e.getCode() == KeyCode.DOWN ? 1 : -1);
                if (i >= 0 && i < results.getItems().size()) {
                    results.getSelectionModel().select(i);
                    results.scrollTo(i);
                }
                e.consume();
            }
        });
        results.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && results.getSelectionModel().getSelectedItem() != null) {
                ((Button) dialog.getDialogPane().lookupButton(ButtonType.OK)).fire();
            }
        });

        VBox content = picture == null ? new VBox(10, intro, query, results) : new VBox(10, picture, intro, query,
                results);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Node ok = dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.setId("linkOk");
        ((Button) ok).setText(okText);
        ok.disableProperty().bind(results.getSelectionModel().selectedItemProperty().isNull());
        dialog.setResultConverter(button -> button == ButtonType.OK
                ? results.getSelectionModel().getSelectedItem() : null);
        Theme.styleLike(dialog.getDialogPane(), owner == null || owner.getScene() == null ? null
                : owner.getScene().getRoot());
        dialog.getDialogPane().setPrefWidth(480);
        Platform.runLater(query::requestFocus);
        return dialog.showAndWait();
    }
}
