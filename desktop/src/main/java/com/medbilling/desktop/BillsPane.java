package com.medbilling.desktop;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillNumbers;
import com.medbilling.core.billing.GstSlab;
import com.medbilling.core.money.Money;
import com.medbilling.core.money.Percent;
import com.medbilling.core.report.DayEnd;
import com.medbilling.core.report.DayEndCsv;
import com.medbilling.core.report.DayEndPrint;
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
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.feather.Feather;

/**
 * The day's bills: look one up, reprint it or cancel it (owners only); the day end, to print or save; and the H1/X
 * register for the inspector.
 */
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
    private final Label cancelNote = new Label("Only an owner can cancel a bill");
    private final ToggleGroup viewGroup = new ToggleGroup();
    private final ToggleButton billsViewButton = new ToggleButton("Bills");
    private final ToggleButton dayEndViewButton = new ToggleButton("Day end");
    private final GridPane dayEndGrid = new GridPane();
    private final ScrollPane dayEndBox = new ScrollPane(dayEndGrid);
    private final Button printDayEndButton = new Button("Print day end");
    private final Button exportDayEndButton = new Button("Save as CSV");
    private VBox registerBox;
    private DayEnd dayEnd;

    private final TableColumn<Bill, String> counterColumn = new TableColumn<>("Counter");

    public BillsPane(Services services) {
        this.services = services;
        getStyleClass().add("bills-pane");
        LocalDate today = LocalDate.now(services.clock());

        billsDate.setId("billsDate");
        billsDate.setValue(today);
        billsDate.valueProperty().addListener((o, a, b) -> refresh());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label dayLabel = new Label("Day");
        dayLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox top = new HBox(12, buildViewToggle(), spacer, dayLabel, billsDate);   // Bills or Day end is the title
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

        registerBox = register;
        buildDayEnd();
        VBox left = new VBox(12, top, billsTable, dayEndBox, register, billsMessage);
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
        cancelNote.setId("cancelNote");
        cancelNote.getStyleClass().add("muted");
        cancelNote.setWrapText(true);
        printDayEndButton.setId("printDayEndButton");
        printDayEndButton.getStyleClass().add("primary");
        printDayEndButton.setGraphic(Icons.of(Feather.PRINTER));
        printDayEndButton.setMaxWidth(Double.MAX_VALUE);
        printDayEndButton.setOnAction(e -> printDayEnd());
        exportDayEndButton.setId("exportDayEndButton");
        exportDayEndButton.setGraphic(Icons.of(Feather.DOWNLOAD));
        exportDayEndButton.setMaxWidth(Double.MAX_VALUE);
        exportDayEndButton.setOnAction(e -> chooseDayEndFile());
        VBox right = new VBox(10, previewScroll, reprintButton, cancelBillButton, cancelNote, printDayEndButton,
                exportDayEndButton);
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

    /** Writes the chosen day's day-end report as CSV, with a byte order mark so Excel reads it right. */
    public void exportDayEnd(Path file) {
        try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            DayEndCsv.write(dayEnd(), out);
            message("Saved the day end to " + file.getFileName(), "ok");
        } catch (IOException | RuntimeException e) {
            message("Could not save the day end: " + e.getMessage(), "error");
        }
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
                customerColumn(),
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

    /** The name, then the phone in muted grey; with no name the phone stands alone; a walk-in bill is blank. */
    private static TableColumn<Bill, Bill> customerColumn() {
        TableColumn<Bill, Bill> c = new TableColumn<>("Customer");
        c.setCellValueFactory(p -> new ReadOnlyObjectWrapper<>(p.getValue()));
        c.setCellFactory(col -> new TableCell<>() {
            {
                getStyleClass().add("customer-cell");
            }

            @Override
            protected void updateItem(Bill bill, boolean empty) {
                super.updateItem(bill, empty);
                setText(null);
                if (empty || bill == null) {
                    setGraphic(null);
                    return;
                }
                HBox box = new HBox(8);
                box.setAlignment(Pos.CENTER_LEFT);
                if (!bill.customerName().isBlank()) {
                    box.getChildren().add(new Label(bill.customerName()));
                }
                if (!bill.customerPhone().isBlank()) {
                    Label phone = new Label(bill.customerPhone());
                    phone.setMinWidth(Region.USE_PREF_SIZE);
                    if (!box.getChildren().isEmpty()) {
                        phone.getStyleClass().add("muted");
                    }
                    box.getChildren().add(phone);
                }
                setGraphic(box);
            }
        });
        return c;
    }

    private TableColumn<Bill, String> text(String title, Function<Bill, String> value) {
        TableColumn<Bill, String> c = new TableColumn<>(title);
        c.setCellValueFactory(p -> new ReadOnlyStringWrapper(value.apply(p.getValue())));
        return c;
    }

    private void showSelected() {
        Bill bill = billsTable.getSelectionModel().getSelectedItem();
        billPreview.getChildren().clear();
        boolean dayView = dayEndViewButton.isSelected();
        boolean owner = services.session().canManage();
        for (Node n : List.of(billsTable, registerBox, reprintButton, cancelBillButton)) {
            show(n, !dayView);
        }
        show(cancelNote, !dayView && !owner);
        for (Node n : List.of(dayEndBox, printDayEndButton, exportDayEndButton)) {
            show(n, dayView);
        }
        if (dayView) {
            showDayEnd();
            return;
        }
        reprintButton.setDisable(bill == null);
        cancelBillButton.setDisable(bill == null || bill.cancelled() || !owner);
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
        if (!services.session().canManage()) {
            message("Only an owner can cancel a bill. Ask an owner to sign in.", "error");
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

    // ---------------------------------------------------------------- day end

    private HBox buildViewToggle() {
        billsViewButton.setId("billsViewButton");
        dayEndViewButton.setId("dayEndViewButton");
        HBox box = new HBox(0);
        for (ToggleButton b : List.of(billsViewButton, dayEndViewButton)) {
            b.setToggleGroup(viewGroup);
            b.setMinWidth(Region.USE_PREF_SIZE);
            box.getChildren().add(b);
        }
        box.getStyleClass().add("segmented");
        billsViewButton.setSelected(true);
        viewGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null) {
                old.setSelected(true);
            } else {
                showSelected();
            }
        });
        return box;
    }

    private void buildDayEnd() {
        dayEndBox.setId("dayEnd");
        dayEndBox.getStyleClass().add("day-end-scroll");
        dayEndBox.setFitToWidth(true);
        dayEndBox.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(dayEndBox, Priority.ALWAYS);
        dayEndGrid.getStyleClass().add("day-end");
        ColumnConstraints name = new ColumnConstraints();
        name.setHgrow(Priority.ALWAYS);
        name.setMinWidth(0);
        ColumnConstraints middle = new ColumnConstraints();
        middle.setHalignment(HPos.RIGHT);
        middle.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints amount = new ColumnConstraints();
        amount.setHalignment(HPos.RIGHT);
        amount.setMinWidth(Region.USE_PREF_SIZE);
        dayEndGrid.getColumnConstraints().setAll(name, middle, amount);
    }

    private DayEnd dayEnd() {
        LocalDate day = billsDate.getValue() == null ? LocalDate.now(services.clock()) : billsDate.getValue();
        if (dayEnd == null || !dayEnd.day().equals(day)) {
            dayEnd = DayEnd.from(services.bills(), day);
        }
        return dayEnd;
    }

    /** The day's takings on the left, and on the right the day end as it prints. */
    private void showDayEnd() {
        dayEnd = null;
        DayEnd day = dayEnd();
        dayEndGrid.getChildren().clear();
        int row = 0;
        Label collected = new Label("Collected");
        collected.getStyleClass().add("semibold");
        MoneyLabel total = new MoneyLabel();
        total.setId("dayEndCollected");
        total.getStyleClass().add("day-end-total");
        total.setAmount(day.collected());
        dayEndGrid.add(collected, 0, row);
        dayEndGrid.add(cell(bills(day.bills())), 1, row);
        dayEndGrid.add(total, 2, row++);
        if (!day.refunds().isEmpty()) {   // earlier days' bills cancelled today: handed back out of today's takings
            MoneyLabel back = money(day.refundAmount().negate());
            back.setId("dayEndRefunds");
            dayEndGrid.add(cell("Refunds"), 0, row);
            dayEndGrid.add(cell(bills(day.refunds().size())), 1, row);
            dayEndGrid.add(back, 2, row++);
            Label netLabel = new Label("Net collected");
            netLabel.getStyleClass().add("semibold");
            MoneyLabel net = money(day.net());
            net.setId("dayEndNet");
            net.getStyleClass().add("day-end-total");
            dayEndGrid.add(netLabel, 0, row);
            dayEndGrid.add(net, 2, row++);
        }
        row = section(row, "By payment", "Bills", day.byMode());
        if (!day.refunds().isEmpty()) {
            row = heading(row, "Refunds for earlier bills", "Made on", "Amount");
            for (DayEnd.Refund r : day.refunds()) {
                dayEndGrid.add(cell(r.billNo() + " (" + r.mode().label() + ")"), 0, row);
                dayEndGrid.add(cell(r.madeOn().format(DAY)), 1, row);
                dayEndGrid.add(money(r.amount().negate()), 2, row++);
            }
            row = section(row, "Net by payment", "", day.netByMode());
        }
        if (!day.byCounter().isEmpty()) {
            row = section(row, "By counter", "Bills", day.byCounter());
        }
        if (!day.byStaff().isEmpty()) {
            row = section(row, "By staff", "Bills", day.byStaff());
        }
        if (!day.gst().isEmpty()) {
            row = heading(row, "GST by slab", "Taxable value", "GST");
            for (GstSlab s : day.gst()) {
                dayEndGrid.add(cell("GST " + Percent.format(s.gstBasisPoints()) + "%"), 0, row);
                dayEndGrid.add(money(s.taxable()), 1, row);
                dayEndGrid.add(money(s.cgst().plus(s.sgst())), 2, row++);
            }
        }
        Label discountLabel = new Label("Discount given");
        discountLabel.getStyleClass().addAll("semibold", "day-end-heading");
        discountLabel.setMinWidth(Region.USE_PREF_SIZE);
        MoneyLabel discount = money(day.discount());
        discount.setId("dayEndDiscount");
        GridPane.setValignment(discountLabel, VPos.BASELINE);
        GridPane.setValignment(discount, VPos.BASELINE);
        dayEndGrid.add(discountLabel, 0, row);
        dayEndGrid.add(discount, 2, row++);
        if (!day.cancelled().isEmpty()) {
            row = section(row, "Cancelled, not in the totals", "", day.cancelled());
        }
        for (String line : DayEndPrint.format(day, services.settings().load())) {
            Label l = new Label(line);
            l.getStyleClass().add("receipt-line");
            l.setMinWidth(Region.USE_PREF_SIZE);
            billPreview.getChildren().add(l);
        }
    }

    private int section(int row, String title, String countTitle, List<DayEnd.Row> rows) {
        int r = heading(row, title, countTitle, "Amount");
        for (DayEnd.Row x : rows) {
            dayEndGrid.add(cell(x.name()), 0, r);
            dayEndGrid.add(cell(countTitle.isEmpty() ? "" : Integer.toString(x.bills())), 1, r);
            dayEndGrid.add(money(x.amount()), 2, r++);
        }
        return r;
    }

    private int heading(int row, String title, String middle, String right) {
        Label t = new Label(title);
        t.getStyleClass().addAll("semibold", "day-end-heading");
        t.setMinWidth(Region.USE_PREF_SIZE);
        dayEndGrid.add(t, 0, row);
        for (int col = 1; col <= 2; col++) {
            Label h = cell(col == 1 ? middle : right);
            h.getStyleClass().add("muted");
            dayEndGrid.add(h, col, row);
        }
        return row + 1;
    }

    private static String bills(int n) {
        return n + (n == 1 ? " bill" : " bills");
    }

    private static Label cell(String text) {
        Label l = new Label(text);
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    private static MoneyLabel money(Money amount) {
        MoneyLabel m = new MoneyLabel();
        m.setAmount(amount);
        return m;
    }

    private void printDayEnd() {
        List<String> lines = DayEndPrint.format(dayEnd(), services.settings().load());
        var shop = services.settings().load();
        services.background().execute(() -> {
            try {
                services.printing().printLines(lines, shop);
                Platform.runLater(() -> message("Sent the day end to the printer", "ok"));
            } catch (RuntimeException e) {
                Platform.runLater(() -> message("Printing failed: " + e.getMessage(), "error"));
            }
        });
    }

    private void chooseDayEndFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save the day end");
        chooser.setInitialFileName("day-end-" + dayEnd().day() + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV file", "*.csv"));
        var file = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (file != null) {
            exportDayEnd(file.toPath());
        }
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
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
