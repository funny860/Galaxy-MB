package com.medbilling.desktop;

import com.medbilling.core.print.PrinterOutput;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.vision.CameraSetting;
import java.net.InetSocketAddress;
import java.util.List;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/** The shop's details, printers, open-bill time limit, text size and counters. */
public final class SettingsPane extends BorderPane {
    private final Services services;
    private final TextField shopName = field("shopName");
    private final TextField shopAddress = field("shopAddress");
    private final TextField shopPhone = field("shopPhone");
    private final TextField shopGstin = field("shopGstin");
    private final TextField shopDl = field("shopDl");
    private final ComboBox<String> receiptPrinter = new ComboBox<>();
    private final ComboBox<Integer> receiptWidth = new ComboBox<>();
    private final ComboBox<String> labelPrinter = new ComboBox<>();
    private final TextField draftExpiryMinutes = field("draftExpiryMinutes");
    private final CheckBox largeText = new CheckBox("Large text (for a screen across the counter)");
    private final ComboBox<String> cameraChoice = new ComboBox<>();
    private final Button saveSettingsButton = new Button("Save settings");
    private final Label settingsMessage = new Label();
    private final boolean joined;

    public SettingsPane(Services services, CounterControl control, InetSocketAddress findAt) {
        this.services = services;
        getStyleClass().add("settings-pane");

        List<String> printers = printerNames();
        receiptPrinter.setId("receiptPrinter");
        receiptPrinter.setEditable(true);
        receiptPrinter.getItems().setAll(printers);
        receiptPrinter.setPromptText("Choose the receipt printer");
        receiptPrinter.setMaxWidth(Double.MAX_VALUE);
        receiptWidth.setId("receiptWidth");
        receiptWidth.getItems().setAll(32, 48);
        labelPrinter.setId("labelPrinter");
        labelPrinter.setEditable(true);
        labelPrinter.getItems().setAll(printers);
        labelPrinter.setPromptText("Leave empty if you don't print stickers");
        labelPrinter.setMaxWidth(Double.MAX_VALUE);
        largeText.setId("largeText");
        saveSettingsButton.setId("saveSettingsButton");
        saveSettingsButton.getStyleClass().add("primary");
        saveSettingsButton.setGraphic(Icons.of(Feather.CHECK));
        saveSettingsButton.setOnAction(e -> save());
        settingsMessage.setId("settingsMessage");
        settingsMessage.setWrapText(true);

        joined = services.settings().counterRole() == CounterRole.JOINED;
        VBox shop = group("Shop", "Printed at the top of every receipt.",
                row("Shop name", shopName), row("Address", shopAddress), row("Phone", shopPhone),
                row("GSTIN", shopGstin), row("Drug licence numbers", shopDl));
        VBox billing = group("Billing", null,
                row("Remove unsaved open bills after (minutes, 0 = never)", draftExpiryMinutes));
        if (joined) {                       // shop details come from the main counter
            Label note = new Label("Shop details are changed on the main counter.");
            note.setId("shopDetailsNote");
            note.getStyleClass().add("hint");
            note.setWrapText(true);
            note.setMaxWidth(Double.MAX_VALUE);
            shop.getChildren().add(2, note);
            Label billingNote = new Label("Set on the main counter.");
            billingNote.getStyleClass().add("muted");
            billing.getChildren().add(1, billingNote);
            for (TextField f : List.of(shopName, shopAddress, shopPhone, shopGstin, shopDl, draftExpiryMinutes)) {
                f.setDisable(true);
            }
        }
        VBox left = new VBox(16, shop, group("Counters", null, new CountersPane(services, control, findAt)));
        VBox others = new VBox(16,
                group("Printers", null,
                        row("Receipt printer", receiptPrinter),
                        row("Receipt width (characters)", receiptWidth),
                        row("Label printer for stickers", labelPrinter)),
                billing,
                group("Display", null, largeText));
        others.getChildren().add(cameraGroup());
        GridPane columns = new GridPane();
        columns.setHgap(16);
        for (int i = 0; i < 2; i++) {
            ColumnConstraints half = new ColumnConstraints();
            half.setPercentWidth(50);
            half.setHgrow(Priority.ALWAYS);
            columns.getColumnConstraints().add(half);
        }
        columns.add(left, 0, 0);
        columns.add(others, 1, 0);
        GridPane.setValignment(left, VPos.TOP);
        GridPane.setValignment(others, VPos.TOP);
        VBox page = new VBox(16, title("Settings"), columns);
        page.getStyleClass().add("settings-page");
        page.setMaxWidth(1180);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("settings-scroll");
        setCenter(scroll);

        HBox bottom = new HBox(12, saveSettingsButton, settingsMessage);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.getStyleClass().add("settings-bottom");
        setBottom(bottom);

        load();
    }

    private void load() {
        ShopProfile shop = services.settings().load();
        shopName.setText(shop.name());
        shopAddress.setText(shop.addressLine());
        shopPhone.setText(shop.phone());
        shopGstin.setText(shop.gstin());
        shopDl.setText(shop.drugLicence());
        receiptPrinter.setValue(shop.receiptPrinter());
        receiptWidth.setValue(shop.receiptWidth() <= 32 ? 32 : 48);
        labelPrinter.setValue(shop.labelPrinter());
        draftExpiryMinutes.setText(Integer.toString(services.settings().draftExpiryMinutes()));
        largeText.setSelected(services.settings().largeText());
    }

    private void save() {
        SettingsRepository settings = services.settings();
        if (joined) {
            // keep whatever shop details are stored now (they may just have arrived) with this counter's printers
            ShopProfile now = settings.load();
            settings.save(new ShopProfile(now.name(), now.addressLine(), now.phone(), now.gstin(), now.drugLicence(),
                    comboText(receiptPrinter), receiptWidth.getValue() == null ? 48 : receiptWidth.getValue(),
                    comboText(labelPrinter)));
            saveDisplay(settings);
            return;
        }
        int minutes;
        try {
            minutes = Integer.parseInt(draftExpiryMinutes.getText().strip());
        } catch (NumberFormatException e) {
            error(SettingsRepository.EXPIRY_RANGE);
            return;
        }
        try {
            settings.setDraftExpiryMinutes(minutes);
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
            return;
        }
        settings.save(new ShopProfile(shopName.getText().strip(), shopAddress.getText().strip(),
                shopPhone.getText().strip(), shopGstin.getText().strip(), shopDl.getText().strip(),
                comboText(receiptPrinter), receiptWidth.getValue() == null ? 48 : receiptWidth.getValue(),
                comboText(labelPrinter)));
        saveDisplay(settings);
    }

    private void saveDisplay(SettingsRepository settings) {
        settings.setLargeText(largeText.isSelected());
        saveCamera(settings);
        if (getScene() != null) {
            Theme.apply(getScene(), largeText.isSelected());
        }
        settingsMessage.setText("Settings saved");
        settingsMessage.getStyleClass().removeAll("message", "ok", "error");
        settingsMessage.getStyleClass().addAll("message", "ok");
    }

    /** Which camera Billing uses on this counter, or none. */
    private VBox cameraGroup() {
        cameraChoice.setId("cameraChoice");
        cameraChoice.getItems().add("No camera");
        for (int i = 1; i <= CameraSetting.CAMERAS; i++) {
            cameraChoice.getItems().add("Camera " + i);
        }
        cameraChoice.setValue(cameraChoice.getItems().get(CameraSetting.get(services.settings()) + 1));
        cameraChoice.setMaxWidth(Double.MAX_VALUE);
        return group("Camera", "Reads codes and recognises packs in Billing.",
                row("Camera on this counter (camera 1 is the built-in or first plugged in)", cameraChoice));
    }

    private void saveCamera(SettingsRepository settings) {
        int i = cameraChoice.getItems().indexOf(cameraChoice.getValue());
        CameraSetting.set(settings, i <= 0 ? CameraSetting.NONE : i - 1);
    }

    private void error(String text) {
        settingsMessage.setText(text);
        settingsMessage.getStyleClass().removeAll("message", "ok", "error");
        settingsMessage.getStyleClass().addAll("message", "error");
    }

    private static String comboText(ComboBox<String> box) {
        String typed = box.getEditor() == null ? null : box.getEditor().getText();
        String value = typed != null ? typed : box.getValue();
        return value == null ? "" : value.strip();
    }

    private static List<String> printerNames() {
        try {
            return PrinterOutput.printerNames();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static TextField field(String id) {
        TextField f = new TextField();
        f.setId(id);
        return f;
    }

    private static Label title(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("title");
        return l;
    }

    private static Node row(String label, Node field) {
        Label l = new Label(label);
        l.getStyleClass().addAll("muted", "field-label");
        l.setWrapText(true);
        l.setLabelFor(field);
        if (field instanceof TextField t) {
            t.setMaxWidth(Double.MAX_VALUE);
        }
        return new VBox(4, l, field);
    }

    private static VBox group(String name, String note, Node... rows) {
        Label heading = new Label(name);
        heading.getStyleClass().add("semibold");
        VBox box = new VBox(10, heading);
        if (note != null) {
            Label n = new Label(note);
            n.getStyleClass().add("muted");
            box.getChildren().add(n);
        }
        box.getChildren().addAll(rows);
        box.getStyleClass().add("sheet");
        return box;
    }
}
