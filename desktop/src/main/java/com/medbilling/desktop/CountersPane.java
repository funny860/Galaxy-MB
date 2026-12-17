package com.medbilling.desktop;

import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.sync.CounterInfo;
import com.medbilling.core.sync.ShopKey;
import com.medbilling.core.sync.SyncServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

/**
 * Settings › Counters. On its own a PC can become the main counter or join one; the main counter shows its shop key
 * and who joined; a joined counter shows its number and takes a new address or key.
 */
public final class CountersPane extends VBox {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM, ", Locale.ENGLISH);

    private final Services services;
    private final CounterControl control;
    private final InetSocketAddress findAt;
    private final CheckBox allowJoinToggle = new CheckBox("Let other counters join");
    private final Label standaloneNote = new Label("Other PCs in this shop can bill from the same stock.");
    private final Label shopKeyLabel = new Label();
    private final Button copyShopKeyButton = new Button("Copy");
    private final Button changeShopKeyButton = new Button("Change key");
    private final ListView<String> countersList = new ListView<>();
    private final Button joinButton = new Button("Join a main counter");
    private final Label counterInfo = new Label();
    private final TextField mainAddressField = new TextField();
    private final TextField shopKeyField = new TextField();
    private final Button saveCounterButton = new Button("Save");
    private final Label countersMessage = new Label();
    private final VBox mainFace;
    private final VBox joinedFace;
    private final javafx.animation.Timeline refresher =
            new javafx.animation.Timeline(new KeyFrame(Duration.seconds(5), e -> refreshCounters()));

    public CountersPane(Services services, CounterControl control, InetSocketAddress findAt) {
        super(10);
        this.services = services;
        this.control = control;
        this.findAt = findAt;
        getStyleClass().add("counters-pane");

        allowJoinToggle.setId("allowJoinToggle");
        allowJoinToggle.setOnAction(e -> {
            if (allowJoinToggle.isSelected()) {
                turnOn();
            } else {
                turnOff();
            }
        });
        standaloneNote.getStyleClass().add("muted");
        standaloneNote.setWrapText(true);
        shopKeyLabel.setId("shopKeyLabel");
        shopKeyLabel.getStyleClass().add("shop-key");
        copyShopKeyButton.setId("copyShopKeyButton");
        copyShopKeyButton.setGraphic(Icons.of(Feather.COPY));
        copyShopKeyButton.setOnAction(e -> copyKey());
        changeShopKeyButton.setId("changeShopKeyButton");
        changeShopKeyButton.setGraphic(Icons.of(Feather.REFRESH_CW));
        changeShopKeyButton.setOnAction(e -> changeKey());
        countersList.setId("countersList");
        countersList.setPlaceholder(new Label("No other counters yet"));
        countersList.setPrefHeight(132);
        countersList.setFocusTraversable(false);
        joinButton.setId("joinButton");
        joinButton.setGraphic(Icons.of(Feather.LINK));
        joinButton.setOnAction(e -> openJoin());
        counterInfo.setId("counterInfo");
        counterInfo.getStyleClass().add("semibold");
        counterInfo.setWrapText(true);
        mainAddressField.setId("mainAddressField");
        mainAddressField.setPromptText("e.g. 192.168.1.10");
        shopKeyField.setId("shopKeyField");
        shopKeyField.setPromptText("ABCD-EFGH-JKLM-NPQR");
        saveCounterButton.setId("saveCounterButton");
        saveCounterButton.getStyleClass().add("primary");
        saveCounterButton.setGraphic(Icons.of(Feather.CHECK));
        saveCounterButton.setOnAction(e -> saveJoined());
        countersMessage.setId("countersMessage");
        countersMessage.setWrapText(true);
        countersMessage.managedProperty().bind(countersMessage.textProperty().isNotEmpty());
        countersMessage.visibleProperty().bind(countersMessage.textProperty().isNotEmpty());

        HBox keyRow = new HBox(8, shopKeyLabel, copyShopKeyButton, changeShopKeyButton);
        keyRow.setAlignment(Pos.CENTER_LEFT);
        Label keyNote = new Label("Type this key on each PC that joins.");
        keyNote.getStyleClass().add("muted");
        keyNote.setWrapText(true);
        mainFace = new VBox(8, fieldLabel("Shop key"), keyRow, keyNote, fieldLabel("Counters that joined"),
                countersList);
        joinedFace = new VBox(8, counterInfo, row("Main counter address", mainAddressField),
                row("Shop key", shopKeyField), saveCounterButton);
        getChildren().addAll(allowJoinToggle, standaloneNote, mainFace, joinButton, joinedFace, countersMessage);

        refresher.setCycleCount(Animation.INDEFINITE);
        sceneProperty().addListener((obs, old, scene) -> showFace());
        showFace();
    }

    private void showFace() {
        SettingsRepository settings = services.settings();
        CounterRole role = settings.counterRole();
        show(allowJoinToggle, role != CounterRole.JOINED);
        allowJoinToggle.setSelected(role == CounterRole.MAIN);
        show(standaloneNote, role == CounterRole.STANDALONE);
        show(joinButton, role == CounterRole.STANDALONE);
        show(mainFace, role == CounterRole.MAIN);
        show(joinedFace, role == CounterRole.JOINED);
        String key = settings.get("counter.shop_key", "");
        if (role == CounterRole.MAIN) {
            shopKeyLabel.setText(ShopKey.display(key));
            refreshCounters();
        }
        if (role == CounterRole.JOINED) {
            String address = settings.get("counter.main_address", "");
            counterInfo.setText("This is counter " + settings.counterNumber() + ". Main counter: " + address);
            mainAddressField.setText(address);
            shopKeyField.setText(key.isEmpty() ? "" : ShopKey.display(key));
        }
        if (role == CounterRole.MAIN && getScene() != null) {
            refresher.play();
        } else {
            refresher.stop();
        }
    }

    private void turnOn() {
        SettingsRepository settings = services.settings();
        if (settings.get("counter.shop_key", "").isEmpty()) {
            settings.put("counter.shop_key", ShopKey.generate());
        }
        settings.setCounter(1, CounterRole.MAIN);
        try {
            control.startMain();
            clearMessage();
        } catch (IOException e) {
            settings.setCounter(1, CounterRole.STANDALONE);
            message("Could not open port " + SyncServer.HTTP_PORT + ": " + e.getMessage(), "error");
        }
        showFace();
    }

    private void turnOff() {
        if (!confirm("Stop letting counters join",
                "Other counters will stop getting changes until this is turned on again.")) {
            allowJoinToggle.setSelected(true);
            return;
        }
        control.stopMain();
        services.settings().setCounter(1, CounterRole.STANDALONE);
        clearMessage();
        showFace();
    }

    private void copyKey() {
        ClipboardContent content = new ClipboardContent();
        content.putString(shopKeyLabel.getText());
        Clipboard.getSystemClipboard().setContent(content);
        message("Copied", "ok");
    }

    private void changeKey() {
        if (!confirm("Change shop key",
                "Make a new shop key? Every other counter stops syncing until it is given the new key.")) {
            return;
        }
        services.settings().put("counter.shop_key", ShopKey.generate());
        message("New key made. Type it on each other counter.", "ok");
        showFace();
    }

    private void saveJoined() {
        String key;
        try {
            key = ShopKey.normalize(shopKeyField.getText());
        } catch (IllegalArgumentException e) {
            message(e.getMessage(), "error");
            return;
        }
        String address = mainAddressField.getText().strip();
        if (address.isEmpty()) {
            message("Type the main counter's address", "error");
            return;
        }
        services.settings().put("counter.main_address", address);
        services.settings().put("counter.shop_key", key);
        message("Saved", "ok");
        showFace();
    }

    private void refreshCounters() {
        if (services.settings().counterRole() != CounterRole.MAIN) {
            return;
        }
        LocalDate today = LocalDate.now(services.clock());
        List<String> lines = control.counters().stream()
                .map(c -> "Counter " + c.number() + " · " + c.name() + " · "
                        + (c.lastSeen() == null ? "not seen yet" : "last seen " + when(c.lastSeen(), today)))
                .toList();
        countersList.getItems().setAll(lines);
    }

    /** {@code 2:00 pm} today, {@code 16 Dec, 6:05 pm} on another day. */
    static String when(LocalDateTime time, LocalDate today) {
        String clock = TIME.format(time).toLowerCase(Locale.ENGLISH);
        return time.toLocalDate().equals(today) ? clock : DAY.format(time) + clock;
    }

    private void openJoin() {
        Stage dialog = new Stage();
        dialog.setTitle("Join a main counter");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
            dialog.initModality(Modality.WINDOW_MODAL);
        }
        JoinDialog content = new JoinDialog(services.db(), services.clock(), services.background(), findAt, () -> {
            dialog.close();
            control.joined();
        });
        Theme.styleLike(content, this);
        dialog.setScene(new Scene(content, 560, 620));
        dialog.show();
    }

    private boolean confirm(String title, String text) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText(null);
        alert.setTitle(title);
        if (getScene() != null) {
            alert.initOwner(getScene().getWindow());
        }
        Theme.styleLike(alert.getDialogPane(), this);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void message(String text, String kind) {
        countersMessage.setText(text);
        countersMessage.getStyleClass().removeAll("message", "ok", "error");
        countersMessage.getStyleClass().addAll("message", kind);
    }

    private void clearMessage() {
        countersMessage.setText("");
        countersMessage.getStyleClass().removeAll("message", "ok", "error");
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().addAll("muted", "field-label");
        return l;
    }

    private static Node row(String label, TextField field) {
        Label l = fieldLabel(label);
        l.setLabelFor(field);
        field.setMaxWidth(Double.MAX_VALUE);
        return new VBox(4, l, field);
    }
}
