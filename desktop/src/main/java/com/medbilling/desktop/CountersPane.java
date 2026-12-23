package com.medbilling.desktop;

import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.sync.CounterInfo;
import com.medbilling.core.sync.HubLink;
import com.medbilling.core.sync.ShopKey;
import com.medbilling.core.sync.SyncClient;
import com.medbilling.core.sync.SyncServer;
import com.medbilling.core.sync.SyncStatus;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.LocalDate;
import java.util.List;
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
 * and who joined, and syncs with the shop hub; a joined counter shows its number and takes a new address or key.
 */
public final class CountersPane extends VBox {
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
    private final TextField hubAddressField = new TextField();
    private final CheckBox hubToggle = new CheckBox("Sync with the shop hub");
    private final Label hubStatus = new Label();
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

        hubAddressField.setId("hubAddressField");
        hubAddressField.setPromptText("e.g. hub.example.com");
        hubToggle.setId("hubToggle");
        hubToggle.getStyleClass().add("hub-toggle");
        hubToggle.setOnAction(e -> turnHub(hubToggle.isSelected()));
        hubStatus.setId("hubStatus");
        hubStatus.getStyleClass().add("muted");
        hubStatus.setWrapText(true);
        hubStatus.managedProperty().bind(hubStatus.textProperty().isNotEmpty());
        hubStatus.visibleProperty().bind(hubStatus.textProperty().isNotEmpty());
        Label hubNote = new Label("A server on the internet that keeps a copy of the shop. Laptops away from the "
                + "shop join it with its address and the shop key.");
        hubNote.getStyleClass().add("muted");
        hubNote.setWrapText(true);
        VBox hubGroup = new VBox(8, fieldLabel("Shop hub"), hubNote, row("Shop hub address", hubAddressField),
                hubToggle, hubStatus);
        hubGroup.setId("hubGroup");

        HBox keyRow = new HBox(8, shopKeyLabel, copyShopKeyButton, changeShopKeyButton);
        keyRow.setAlignment(Pos.CENTER_LEFT);
        Label keyNote = new Label("Type this key on each PC that joins.");
        keyNote.getStyleClass().add("muted");
        keyNote.setWrapText(true);
        mainFace = new VBox(8, fieldLabel("Shop key"), keyRow, keyNote, fieldLabel("Counters that joined"),
                countersList, hubGroup);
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
            hubAddressField.setText(settings.get(HubLink.ADDRESS, ""));
            showHub(Boolean.parseBoolean(settings.get(HubLink.ON, "false")));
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
        services.settings().put("counter.main_address", SyncClient.withPort(address));
        services.settings().put("counter.shop_key", key);
        message("Saved", "ok");
        showFace();
    }

    private void turnHub(boolean on) {
        SettingsRepository settings = services.settings();
        if (on) {
            String address = hubAddressField.getText().strip();
            if (address.isEmpty()) {
                hubToggle.setSelected(false);
                message("Type the shop hub's address", "error");
                return;
            }
            settings.put(HubLink.ADDRESS, SyncClient.withPort(address));
            hubAddressField.setText(settings.get(HubLink.ADDRESS, ""));
        }
        settings.put(HubLink.ON, Boolean.toString(on));
        clearMessage();
        control.hubChanged();
        showHub(on);
    }

    private void showHub(boolean on) {
        hubToggle.setSelected(on);
        hubAddressField.setDisable(on);
        hubStatus.setText(on ? hubText(control.hubStatus(), LocalDate.now(services.clock())) : "");
    }

    /** How the main counter is keeping up with the shop hub, in a sentence or two. */
    static String hubText(SyncStatus status, LocalDate today) {
        if (status == null) {
            return "Connecting to the shop hub";
        }
        if (status.connected()) {
            return status.lastContact() == null ? "In sync."
                    : "In sync. Last synced " + StatusText.when(status.lastContact(), today) + ".";
        }
        if ("Wrong shop key".equals(status.problem())) {
            return "The shop hub has another shop key. Start the hub again with this shop's key.";
        }
        String text = status.problem() + (status.lastContact() == null ? ""
                : " since " + StatusText.when(status.lastContact(), today)) + ". Billing continues.";
        return switch (status.unsentBills()) {
            case 0 -> text;
            case 1 -> text + " 1 bill to send.";
            default -> text + " " + status.unsentBills() + " bills to send.";
        };
    }

    private void refreshCounters() {
        if (services.settings().counterRole() != CounterRole.MAIN) {
            return;
        }
        if (hubToggle.isSelected()) {
            hubStatus.setText(hubText(control.hubStatus(), LocalDate.now(services.clock())));
        }
        LocalDate today = LocalDate.now(services.clock());
        List<String> lines = control.counters().stream()
                .map(c -> "Counter " + c.number() + " · " + c.name() + " · "
                        + (c.lastSeen() == null ? "not seen yet" : "last seen " + StatusText.when(c.lastSeen(), today)))
                .toList();
        countersList.getItems().setAll(lines);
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
