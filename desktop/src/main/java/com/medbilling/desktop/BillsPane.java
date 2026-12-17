package com.medbilling.desktop;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillNumbers;
import com.medbilling.core.print.ReceiptFormatter;
import com.medbilling.core.register.ScheduleRegister;
import com.medbilling.core.settings.CounterRole;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.feather.Feather;

/** The day's bills: look one up, reprint it or cancel it; and the H1/X register for the inspector. */
public final class BillsPane extends BorderPane {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    private final Services services;
    private final DatePicker billsDate = new DatePicker();
    private final TableView<Bill> billsTable = new TableView<>();
    private final VBox billPreview = new VBox();
    private final Button reprintButton = new Button("Reprint");
    private final Button cancelBillButton = new Button("Cancel bill");
    private final DatePicker registerFrom = new DatePicker();
    private final DatePicker registerTo = new DatePicker();
    private final Button exportRegisterButton = new Button("Export register");
    private final Label billsMessage = new Label();
    private final Label placeholder = new Label();

    private final TableColumn<Bill, String> counterColumn = new TableColumn<>("Counter");

    public BillsPane(Services services) {
        this.services = services;
        getStyleClass().add("bills-pane");
        LocalDate today = LocalDate.now(services.clock());

        billsDate.setId("billsDate");
        billsDate.setValue(today);
        billsDate.valueProperty().addListener((o, a, b) -> refresh());
        Label title = new Label("Bills");
        title.getStyleClass().add("title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(12, title, spacer, new Label("Day"), billsDate);
        top.setAlignment(Pos.CENTER_LEFT);

        buildTable();
        VBox.setVgrow(billsTable, Priority.ALWAYS);

        registerFrom.setId("registerFrom");
        registerTo.setId("registerTo");
        registerFrom.setValue(today.withDayOfMonth(1));
        registerTo.setValue(today);
        exportRegisterButton.setId("exportRegisterButton");
        exportRegisterButton.setGraphic(Icons.of(Feather.DOWNLOAD));
        exportRegisterButton.setOnAction(e -> chooseRegisterFile());
        Label registerTitle = new Label("Schedule H1 and X register");
        registerTitle.getStyleClass().add("semibold");
        Label from = new Label("From");
        Label to = new Label("to");
        from.setMinWidth(Region.USE_PREF_SIZE);
        to.setMinWidth(Region.USE_PREF_SIZE);
        exportRegisterButton.setMinWidth(Region.USE_PREF_SIZE);
        HBox dates = new HBox(10, from, registerFrom, to, registerTo, exportRegisterButton);
        dates.setAlignment(Pos.CENTER_LEFT);
        VBox register = new VBox(6, registerTitle, dates);
        billsMessage.setId("billsMessage");
        billsMessage.setWrapText(true);

        VBox left = new VBox(12, top, billsTable, register, billsMessage);
        left.getStyleClass().add("sheet");
        HBox.setHgrow(left, Priority.ALWAYS);

        billPreview.setId("billPreview");
        billPreview.getStyleClass().add("receipt");
        billPreview.setFillWidth(true);
        ScrollPane previewScroll = new ScrollPane(billPreview);
        previewScroll.setFitToWidth(true);
        previewScroll.getStyleClass().add("receipt-scroll");
        VBox.setVgrow(previewScroll, Priority.ALWAYS);
        reprintButton.setId("reprintButton");
        reprintButton.setGraphic(Icons.of(Feather.PRINTER));
        reprintButton.setMaxWidth(Double.MAX_VALUE);
        reprintButton.setOnAction(e -> reprint());
        cancelBillButton.setId("cancelBillButton");
        cancelBillButton.getStyleClass().add("danger");
        cancelBillButton.setGraphic(Icons.of(Feather.X_CIRCLE));
        cancelBillButton.setMaxWidth(Double.MAX_VALUE);
        cancelBillButton.setOnAction(e -> cancelSelected());
        VBox right = new VBox(10, previewScroll, reprintButton, cancelBillButton);
        right.getStyleClass().addAll("sheet", "bill-preview-sheet");

        HBox body = new HBox(16, left, right);
        setCenter(body);

        billsTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> showSelected());
        sceneProperty().addListener((o, old, scene) -> {   // shown again: bills from other counters may have come
            if (scene != null) {
                refresh();
            }
        });
        refresh();
    }

    /** Reloads the chosen day's bills, with a Counter column when the shop has more than one counter. */
    public void refresh() {
        boolean counters = services.settings().counterRole() != CounterRole.STANDALONE;
        if (counters && !billsTable.getColumns().contains(counterColumn)) {
            billsTable.getColumns().add(1, counterColumn);
        } else if (!counters) {
            billsTable.getColumns().remove(counterColumn);
        }
        Bill selected = billsTable.getSelectionModel().getSelectedItem();
        LocalDate day = billsDate.getValue() == null ? LocalDate.now(services.clock()) : billsDate.getValue();
        placeholder.setText("No bills on " + day.format(DAY));
        billsTable.getItems().setAll(services.bills().billsOn(day));
        if (selected != null) {
            billsTable.getItems().stream().filter(b -> b.billNo().equals(selected.billNo())).findFirst()
                    .ifPresent(b -> billsTable.getSelectionModel().select(b));
        }
        showSelected();
    }

    /** Writes the register for the dates, both included, as CSV. */
    public void exportRegister(Path file, LocalDate from, LocalDate to) {
        try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            ScheduleRegister.writeCsv(services.register().entries(from, to), out);
            message("Saved register to " + file.getFileName(), "ok");
        } catch (IOException | RuntimeException e) {
            message("Could not save the register: " + e.getMessage(), "error");
        }
    }

    private void buildTable() {
        billsTable.setId("billsTable");
        billsTable.getStyleClass().add("bills-table");
        billsTable.setPlaceholder(placeholder);
        placeholder.getStyleClass().add("muted");
        billsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<Bill, String> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().cancelled() ? "Cancelled" : ""));
        status.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                setText(null);
                if (empty || text == null || text.isEmpty()) {
                    setGraphic(null);
                } else {
                    Label tag = new Label(text);
                    tag.getStyleClass().add("rx-tag");
                    setGraphic(tag);
                }
            }
        });
        TableColumn<Bill, Bill> total = new TableColumn<>("Total");
        total.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        total.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Bill bill, boolean empty) {
                super.updateItem(bill, empty);
                setText(null);
                if (empty || bill == null) {
                    setGraphic(null);
                } else {
                    MoneyLabel m = new MoneyLabel();
                    m.setAmount(bill.totals().payable());
                    setGraphic(m);
                }
            }
        });
        billsTable.getColumns().setAll(List.of(
                text("Bill no", Bill::billNo),
                text("Time", b -> b.createdAt().format(TIME).toLowerCase(Locale.ENGLISH)),
                text("Customer", b -> (b.customerName() + " " + b.customerPhone()).strip()),
                text("Items", b -> Integer.toString(b.lines().size())),
                total, status));
        counterColumn.setCellValueFactory(c -> {
            int counter = BillNumbers.counterOf(c.getValue().billNo());
            return new ReadOnlyStringWrapper(counter == 1 ? "Main" : Integer.toString(counter));
        });
        counterColumn.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                setText(empty ? null : text);
                getStyleClass().remove("counter-cell");
                if (!empty && text != null) {
                    getStyleClass().add("counter-cell");
                }
            }
        });
        for (TableColumn<Bill, ?> c : billsTable.getColumns()) {
            c.setSortable(false);
            c.setReorderable(false);
        }
        counterColumn.setSortable(false);
        counterColumn.setReorderable(false);
    }

    private TableColumn<Bill, String> text(String title, Function<Bill, String> value) {
        TableColumn<Bill, String> c = new TableColumn<>(title);
        c.setCellValueFactory(p -> new ReadOnlyStringWrapper(value.apply(p.getValue())));
        return c;
    }

    private void showSelected() {
        Bill bill = billsTable.getSelectionModel().getSelectedItem();
        billPreview.getChildren().clear();
        reprintButton.setDisable(bill == null);
        cancelBillButton.setDisable(bill == null || bill.cancelled());
        if (bill == null) {
            Label hint = new Label("Choose a bill to see it here");
            hint.getStyleClass().add("muted");
            billPreview.getChildren().add(hint);
            return;
        }
        for (String line : ReceiptFormatter.format(bill, services.settings().load())) {
            Label l = new Label(line);
            l.getStyleClass().add("receipt-line");
            l.setMinWidth(Region.USE_PREF_SIZE);
            billPreview.getChildren().add(l);
        }
    }

    private void reprint() {
        Bill bill = billsTable.getSelectionModel().getSelectedItem();
        if (bill == null) {
            return;
        }
        var shop = services.settings().load();
        services.background().execute(() -> {
            try {
                services.printing().printReceipt(bill, shop);
                Platform.runLater(() -> message("Sent bill " + bill.billNo() + " to the printer", "ok"));
            } catch (RuntimeException e) {
                Platform.runLater(() -> message("Printing failed: " + e.getMessage(), "error"));
            }
        });
    }

    private void cancelSelected() {
        Bill bill = billsTable.getSelectionModel().getSelectedItem();
        if (bill == null || bill.cancelled()) {
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Cancel bill " + bill.billNo()
                + "? Stock will be returned.", ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(null);
        confirm.setTitle("Cancel bill");
        if (getScene() != null) {
            confirm.initOwner(getScene().getWindow());
        }
        Theme.styleLike(confirm.getDialogPane(), this);
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        try {
            services.bills().cancel(bill.billNo());
            message("Cancelled bill " + bill.billNo() + ". Its stock is back.", "ok");
        } catch (RuntimeException e) {
            message(e.getMessage(), "error");
        }
        refresh();
    }

    private void chooseRegisterFile() {
        LocalDate from = registerFrom.getValue();
        LocalDate to = registerTo.getValue();
        if (from == null || to == null || to.isBefore(from)) {
            message("Choose a start date on or before the end date", "error");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save the register");
        chooser.setInitialFileName("register-" + from + "-to-" + to + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV file", "*.csv"));
        var file = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (file != null) {
            exportRegister(file.toPath(), from, to);
        }
    }

    private void message(String text, String style) {
        billsMessage.setText(text);
        billsMessage.getStyleClass().removeAll("message", "ok", "error");
        billsMessage.getStyleClass().addAll("message", style);
    }
}
