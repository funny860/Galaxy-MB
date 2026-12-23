package com.medbilling.desktop;

import com.medbilling.core.print.PrinterOutput;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.vision.CameraSetting;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRole;
import java.net.InetSocketAddress;
import java.util.List;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/** The shop's details, printers, open-bill time limit, text size, counters and staff. */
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
    private final VBox staffList = new VBox(6);
    private final Label staffNote = new Label();
    private final Label staffMessage = new Label();
    private final TextField staffName = field("staffName");
    private final PasswordField staffPin = new PasswordField();
    private final ToggleGroup staffRole = new ToggleGroup();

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
        others.getChildren().add(buildStaffGroup());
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
        VBox page = new VBox(16, columns);
        page.getStyleClass().add("settings-page");
        page.setMaxWidth(1180);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        HBox bottom = new HBox(12, saveSettingsButton, settingsMessage);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.getStyleClass().add("settings-bottom");

        VBox sheet = new VBox(12, title("Settings"), scroll, bottom);  // as Stock in: title, then the work, then Save
        sheet.getStyleClass().add("sheet");
        setCenter(sheet);

        load();
    }

    // ---------------------------------------------------------------- staff

    /** Staff and their PINs; adding the first owner turns logins on. */
    private VBox buildStaffGroup() {
        staffList.setId("staffList");
        staffNote.setId("staffNote");
        staffNote.getStyleClass().add("muted");
        staffNote.setWrapText(true);
        staffMessage.setId("staffMessage");
        staffMessage.setWrapText(true);
        staffPin.setId("staffPin");
        staffPin.setPromptText("4 digits");
        staffPin.setMaxWidth(Double.MAX_VALUE);
        ToggleButton asStaff = new ToggleButton(StaffRole.STAFF.label());
        asStaff.setId("staffStaff");
        asStaff.setUserData(StaffRole.STAFF);
        ToggleButton asOwner = new ToggleButton(StaffRole.OWNER.label());
        asOwner.setId("staffOwner");
        asOwner.setUserData(StaffRole.OWNER);
        HBox roles = new HBox(0, asStaff, asOwner);
        roles.getStyleClass().add("segmented");
        for (ToggleButton b : List.of(asStaff, asOwner)) {
            b.setToggleGroup(staffRole);
            b.setMinWidth(Region.USE_PREF_SIZE);
        }
        staffRole.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null && old != null) {
                old.setSelected(true);
            }
        });
        asStaff.setSelected(true);
        Button add = new Button("Add to staff");
        add.setId("addStaffButton");
        add.setGraphic(Icons.of(Feather.USER_PLUS));
        add.setMinWidth(Region.USE_PREF_SIZE);
        add.setOnAction(e -> addStaff());
        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(4);
        ColumnConstraints wide = new ColumnConstraints();
        wide.setHgrow(Priority.ALWAYS);
        wide.setMinWidth(0);
        ColumnConstraints narrow = new ColumnConstraints();
        narrow.setPrefWidth(Region.USE_COMPUTED_SIZE);
        form.getColumnConstraints().setAll(wide, narrow);
        form.add(row("Name", staffName), 0, 0);
        form.add(row("PIN", staffPin), 1, 0);
        form.add(row("Role", roles), 0, 1);
        GridPane.setValignment(add, VPos.BOTTOM);
        form.add(add, 1, 1);
        VBox box = group("Staff", null, staffNote, staffList, form, staffMessage);
        box.setId("staffGroup");
        showStaff();
        box.sceneProperty().addListener((o, old, scene) -> {      // shown again: staff may have come by sync
            if (scene != null) {
                showStaff();
            }
        });
        return box;
    }

    private void showStaff() {
        boolean on = services.session().loginsOn();
        staffNote.setText(on
                ? "Everyone signs in with their name and PIN. Staff can bill, stock in and see bills. Owners can "
                        + "also edit items and correct stock, change settings and staff, and cancel bills."
                : "Logins are off. Add an owner to turn them on: then everyone signs in with their name and PIN.");
        staffList.getChildren().clear();
        for (Staff s : services.session().staff().all()) {
            Label name = new Label(s.name());
            name.getStyleClass().addAll("staff-name", "semibold");
            name.setWrapText(true);
            name.setMinWidth(0);
            HBox.setHgrow(name, Priority.ALWAYS);
            name.setMaxWidth(Double.MAX_VALUE);
            Label role = new Label(s.role().label());
            role.getStyleClass().add("muted");
            role.setMinWidth(Region.USE_PREF_SIZE);
            Button pin = new Button("Change PIN");
            pin.getStyleClass().add("change-pin");
            pin.setMinWidth(Region.USE_PREF_SIZE);
            pin.setOnAction(e -> changePin(s));
            Button remove = new Button();
            remove.getStyleClass().addAll("remove-staff", "danger", "icon-button");
            remove.setGraphic(Icons.of(Feather.TRASH_2));
            remove.setAccessibleText("Remove " + s.name());
            remove.setTooltip(new Tooltip("Remove " + s.name()));
            remove.setOnAction(e -> removeStaff(s));
            HBox line = new HBox(10, name, role, pin, remove);
            line.setAlignment(Pos.CENTER_LEFT);
            line.getStyleClass().add("staff-row");
            staffList.getChildren().add(line);
        }
    }

    private void addStaff() {
        try {
            Staff added = services.session().add(staffName.getText(), staffPin.getText(),
                    (StaffRole) staffRole.getSelectedToggle().getUserData());
            staffName.clear();
            staffPin.clear();
            staffRole.getToggles().stream().filter(t -> t.getUserData() == StaffRole.STAFF).findFirst()
                    .ifPresent(t -> t.setSelected(true));     // most people added are staff
            staffMessage("Added " + added.name(), "ok");
        } catch (RuntimeException e) {
            staffMessage(e.getMessage(), "error");
        }
        showStaff();
    }

    private void changePin(Staff s) {
        Dialog<String> ask = new Dialog<>();
        ask.setTitle("Change PIN");
        ask.setHeaderText(null);
        PasswordField pin = new PasswordField();
        pin.setId("newPinField");
        pin.setPromptText("4 digits");
        Label label = new Label("New PIN for " + s.name());
        label.setWrapText(true);
        ask.getDialogPane().setContent(new VBox(8, label, pin));
        ButtonType save = new ButtonType("Save PIN", ButtonBar.ButtonData.OK_DONE);
        ask.getDialogPane().getButtonTypes().setAll(save, new ButtonType("Keep the old PIN",
                ButtonBar.ButtonData.CANCEL_CLOSE));
        ask.setResultConverter(b -> b == save ? pin.getText() : null);
        if (getScene() != null) {
            ask.initOwner(getScene().getWindow());
        }
        Theme.styleLike(ask.getDialogPane(), this);
        Platform.runLater(pin::requestFocus);
        ask.showAndWait().ifPresent(typed -> {
            try {
                services.session().changePin(s.id(), typed);
                staffMessage("Changed the PIN for " + s.name(), "ok");
            } catch (RuntimeException e) {
                staffMessage(e.getMessage(), "error");
            }
        });
    }

    private void removeStaff(Staff s) {
        ButtonType remove = new ButtonType("Remove " + s.name(), ButtonBar.ButtonData.OK_DONE);
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Take " + s.name()
                + " off the staff list? Their bills keep their name.", remove,
                new ButtonType("Keep", ButtonBar.ButtonData.CANCEL_CLOSE));
        confirm.setHeaderText(null);
        confirm.setTitle("Remove staff");
        if (getScene() != null) {
            confirm.initOwner(getScene().getWindow());
        }
        Theme.styleLike(confirm.getDialogPane(), this);
        if (confirm.showAndWait().orElse(null) != remove) {
            return;
        }
        try {
            services.session().remove(s.id());
            staffMessage("Removed " + s.name(), "ok");
        } catch (RuntimeException e) {
            staffMessage(e.getMessage(), "error");
        }
        showStaff();
    }

    private void staffMessage(String text, String style) {
        staffMessage.setText(text);
        staffMessage.getStyleClass().removeAll("message", "ok", "error");
        staffMessage.getStyleClass().addAll("message", style);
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
