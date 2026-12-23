package com.medbilling.desktop;

import com.medbilling.core.db.Database;
import com.medbilling.core.sync.CounterFinder;
import com.medbilling.core.sync.FoundMain;
import com.medbilling.core.sync.SyncClient;
import com.medbilling.core.sync.SyncException;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/** Finds the main counter on the shop network and joins it with the shop key. */
public final class JoinDialog extends VBox {
    private static final Duration SEARCH = Duration.ofSeconds(2);

    private final Database db;
    private final Clock clock;
    private final Executor background;
    private final InetSocketAddress findAt;
    private final Runnable onJoined;
    private final ListView<FoundMain> foundMains = new ListView<>();
    private final Label foundPlaceholder = new Label();
    private final Button searchAgainButton = new Button("Search again");
    private final TextField joinAddressField = new TextField();
    private final TextField joinKeyField = new TextField();
    private final TextField counterNameField = new TextField();
    private final Button joinOkButton = new Button("Join");
    private final Label joinMessage = new Label();

    public JoinDialog(Database db, Clock clock, Executor background, InetSocketAddress findAt, Runnable onJoined) {
        super(12);
        this.db = db;
        this.clock = clock;
        this.background = background;
        this.findAt = findAt;
        this.onJoined = onJoined;
        getStyleClass().add("join-dialog");

        Label title = new Label("Join a main counter");
        title.getStyleClass().add("title");
        Label note = new Label("This PC gets a copy of the shop's items, stock and bills, and bills from the same "
                + "stock as the main counter.");
        note.getStyleClass().add("muted");
        note.setWrapText(true);

        foundMains.setId("foundMains");
        foundMains.setPrefHeight(120);
        foundPlaceholder.setWrapText(true);
        foundMains.setPlaceholder(foundPlaceholder);
        foundMains.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(FoundMain item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.shopName() + " (" + item.address() + ")");
            }
        });
        foundMains.getSelectionModel().selectedItemProperty().addListener((obs, old, main) -> {
            if (main != null) {
                joinAddressField.setText(main.address() + ":" + main.port());
            }
        });
        searchAgainButton.setId("searchAgainButton");
        searchAgainButton.setGraphic(Icons.of(Feather.REFRESH_CW));
        searchAgainButton.setOnAction(e -> search());
        joinAddressField.setId("joinAddressField");
        joinAddressField.setPromptText("e.g. 192.168.1.10");
        joinKeyField.setId("joinKeyField");
        joinKeyField.setPromptText("16 letters and digits");
        counterNameField.setId("counterNameField");
        counterNameField.setPromptText("e.g. Counter by the door");
        joinOkButton.setId("joinOkButton");
        joinOkButton.getStyleClass().add("primary");
        joinOkButton.setGraphic(Icons.of(Feather.LINK));
        joinOkButton.setDefaultButton(true);
        joinOkButton.setOnAction(e -> join());
        joinMessage.setId("joinMessage");
        joinMessage.setWrapText(true);

        HBox foundHead = new HBox(8, fieldLabel("Main counters on this network"), searchAgainButton);
        foundHead.setAlignment(Pos.CENTER_LEFT);
        HBox bottom = new HBox(12, joinOkButton, joinMessage);
        bottom.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(title, note, foundHead, foundMains, row("Main counter address", joinAddressField),
                row("Shop key (on the main counter, in Settings › Counters)", joinKeyField),
                row("Name for this counter", counterNameField), bottom);
        search();
    }

    private void search() {
        foundPlaceholder.setText("Looking for main counters…");
        foundMains.getItems().clear();
        searchAgainButton.setDisable(true);
        background.execute(() -> {
            List<FoundMain> found;
            try {
                found = CounterFinder.find(findAt, SEARCH);
            } catch (RuntimeException e) {
                found = List.of();
            }
            List<FoundMain> result = found;
            onFx(() -> {
                foundMains.getItems().setAll(result);
                foundPlaceholder.setText("No main counter found. Type its address below.");
                searchAgainButton.setDisable(false);
            });
        });
    }

    private void join() {
        String address = joinAddressField.getText().strip();
        if (address.isEmpty()) {
            message("Type the main counter's address, or pick it above", "error");
            return;
        }
        String key = joinKeyField.getText();
        String typedName = counterNameField.getText().strip();
        String name = typedName.isEmpty() ? "Counter" : typedName;
        joinOkButton.setDisable(true);
        message("Joining…", null);
        background.execute(() -> {
            try {
                SyncClient.join(db, clock, address, key, name);
                onFx(() -> {
                    joinOkButton.setDisable(false);
                    onJoined.run();
                });
            } catch (SyncException | IllegalArgumentException e) {
                failed(e.getMessage());
            } catch (RuntimeException e) {
                failed("Could not join: " + e.getMessage());
            }
        });
    }

    private void failed(String text) {
        onFx(() -> {
            joinOkButton.setDisable(false);
            message(text, "error");
        });
    }

    private void message(String text, String kind) {
        joinMessage.setText(text);
        joinMessage.getStyleClass().removeAll("message", "ok", "error");
        if (kind != null) {
            joinMessage.getStyleClass().addAll("message", kind);
        }
    }

    private static void onFx(Runnable r) {
        if (Platform.isFxApplicationThread()) {
            r.run();
        } else {
            Platform.runLater(r);
        }
    }

    private static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().addAll("muted", "field-label");
        return l;
    }

    private static Node row(String label, TextField field) {
        Label l = fieldLabel(label);
        l.setLabelFor(field);
        l.setWrapText(true);
        field.setMaxWidth(Double.MAX_VALUE);
        return new VBox(4, l, field);
    }
}
