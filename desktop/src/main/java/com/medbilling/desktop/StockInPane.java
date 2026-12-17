package com.medbilling.desktop;

import com.medbilling.core.catalog.Names;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.money.Percent;
import com.medbilling.core.print.StickerJob;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stockin.InvoiceFiles;
import com.medbilling.core.stockin.InvoiceRow;
import com.medbilling.core.stockin.ParsedInvoice;
import com.medbilling.core.stockin.PreviewLine;
import com.medbilling.core.stockin.RowError;
import com.medbilling.core.stockin.StockInPreview;
import java.io.File;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.ComboBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;
import org.kordamp.ikonli.feather.Feather;

/** Stock in from a distributor's invoice file: check it, fix new items' details, import, print stickers. */
public final class StockInPane extends BorderPane {
    private static final String DROP_TEXT = "Drop the distributor's invoice file (CSV or Excel) here";

    private final Services services;
    private final TextField distributorField = new TextField();
    private final TextField invoiceNoField = new TextField();
    private final DatePicker invoiceDatePicker = new DatePicker();
    private final HBox dropZone = new HBox(12);
    private final Label dropLabel = new Label(DROP_TEXT);
    private final Button chooseFileButton = new Button("Choose file");
    private final TableView<PreviewLine> previewTable = new TableView<>();
    private final ListView<String> errorsList = new ListView<>();
    private final Button importButton = new Button("Import");
    private final Button printStickersButton = new Button("Print stickers");
    private final Label stockInMessage = new Label();

    /** Details typed for items, by name and pack, kept when the preview is rebuilt. */
    private final Map<String, Product> edits = new HashMap<>();
    private Path file;
    private ParsedInvoice parsed;
    private StockInPreview preview;
    private List<StickerJob> stickerJobs = List.of();

    public StockInPane(Services services) {
        this.services = services;
        getStyleClass().add("stock-in-pane");
        if (services.settings().counterRole() == CounterRole.JOINED) {
            Label title = new Label("Stock in");
            title.getStyleClass().add("title");
            Label mainOnly = new Label(
                    "Stock-in is done on the main counter. New stock reaches this counter within seconds.");
            mainOnly.setId("stockInMainOnly");
            mainOnly.getStyleClass().add("hint");
            mainOnly.setWrapText(true);
            mainOnly.setMaxWidth(Double.MAX_VALUE);
            VBox sheet = new VBox(12, title, mainOnly);
            sheet.getStyleClass().add("sheet");
            setTop(sheet);
            return;
        }

        distributorField.setId("distributorField");
        distributorField.setPromptText("e.g. ABC Pharma");
        invoiceNoField.setId("invoiceNoField");
        invoiceNoField.setPromptText("As printed on the invoice");
        invoiceDatePicker.setId("invoiceDatePicker");
        invoiceDatePicker.setValue(LocalDate.now(services.clock()));
        VBox distributorBox = labelled("Distributor", distributorField);
        HBox.setHgrow(distributorBox, Priority.ALWAYS);
        HBox fields = new HBox(12, distributorBox, labelled("Invoice number", invoiceNoField),
                labelled("Invoice date", invoiceDatePicker));
        distributorField.textProperty().addListener((o, a, b) -> rebuild());
        invoiceNoField.textProperty().addListener((o, a, b) -> rebuild());
        invoiceDatePicker.valueProperty().addListener((o, a, b) -> rebuild());

        buildDropZone();

        errorsList.setId("errorsList");
        errorsList.getStyleClass().add("errors-list");
        errorsList.setPrefHeight(110);
        errorsList.setFocusTraversable(false);
        showErrors(List.of());

        buildTable();
        VBox.setVgrow(previewTable, Priority.ALWAYS);

        importButton.setId("importButton");
        importButton.getStyleClass().add("primary");
        importButton.setGraphic(Icons.of(Feather.DOWNLOAD));
        importButton.setDisable(true);
        importButton.setOnAction(e -> importInvoice());
        printStickersButton.setId("printStickersButton");
        printStickersButton.setGraphic(Icons.barcode());
        printStickersButton.setVisible(false);
        printStickersButton.setManaged(false);
        printStickersButton.setOnAction(e -> printStickers());
        stockInMessage.setId("stockInMessage");
        stockInMessage.setWrapText(true);
        HBox.setHgrow(stockInMessage, Priority.ALWAYS);
        stockInMessage.setMaxWidth(Double.MAX_VALUE);
        HBox bottom = new HBox(12, importButton, printStickersButton, stockInMessage);
        bottom.setAlignment(Pos.CENTER_LEFT);

        Label title = new Label("Stock in");
        title.getStyleClass().add("title");
        VBox sheet = new VBox(12, title, fields, dropZone, errorsList, previewTable, bottom);
        sheet.getStyleClass().add("sheet");
        setCenter(sheet);
    }

    /** Reads an invoice file and shows what it would add. */
    public void loadFile(Path path) {
        file = path;
        edits.clear();
        parsed = InvoiceFiles.read(path);
        clearMessage();
        hideStickerButton();
        showFileName();
        rebuild();
    }

    /** Loads the first CSV or Excel file among those dropped; false if there is none. */
    public boolean dropFiles(List<File> files) {
        Optional<File> invoice = files.stream().filter(StockInPane::isInvoiceFile).findFirst();
        if (invoice.isEmpty()) {
            error("Drop a CSV or Excel file");
            return false;
        }
        loadFile(invoice.get().toPath());
        return true;
    }

    /** Sets a line's item details: generic name and schedule (new items only) and discount (any item). */
    void editNewItem(int index, String generic, Schedule schedule, String discount) {
        PreviewLine line = preview.lines().get(index);
        Product p = line.product();
        if (line.newProduct()) {
            p = p.withGenericName(generic == null ? "" : generic.strip()).withSchedule(schedule);
        }
        p = p.withDefaultDiscount(Percent.parse(discount));
        applyEdit(line, p);
    }

    // ---------------------------------------------------------------- building

    private void buildDropZone() {
        dropZone.setId("dropZone");
        dropZone.getStyleClass().addAll("hint", "drop-zone");
        dropZone.setAlignment(Pos.CENTER_LEFT);
        chooseFileButton.setId("chooseFileButton");
        chooseFileButton.setGraphic(Icons.of(Feather.FOLDER));
        chooseFileButton.setOnAction(e -> chooseFile());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        dropZone.getChildren().addAll(Icons.of(Feather.UPLOAD), dropLabel, spacer, chooseFileButton);
        dropZone.setMinHeight(96);

        dropZone.setOnDragOver(e -> {
            if (hasInvoiceFile(e.getDragboard())) {
                e.acceptTransferModes(TransferMode.COPY);
                if (!dropZone.getStyleClass().contains("drag-over")) {
                    dropZone.getStyleClass().add("drag-over");
                }
            }
            e.consume();
        });
        dropZone.setOnDragExited(e -> dropZone.getStyleClass().remove("drag-over"));
        dropZone.setOnDragDropped(e -> {
            Dragboard board = e.getDragboard();
            boolean done = board.hasFiles() && dropFiles(board.getFiles());
            e.setDropCompleted(done);
            dropZone.getStyleClass().remove("drag-over");
            e.consume();
        });
    }

    private void buildTable() {
        previewTable.setId("previewTable");
        previewTable.setEditable(true);
        previewTable.setPlaceholder(new Label("The invoice's items will show here"));
        previewTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<PreviewLine, String> generic = new TableColumn<>("Generic");
        generic.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().product().genericName()));
        generic.setCellFactory(col -> new TextFieldTableCell<>(identity()) {
            @Override
            public void startEdit() {
                if (getTableRow() != null && getTableRow().getItem() != null && getTableRow().getItem().newProduct()) {
                    super.startEdit();
                }
            }
        });
        generic.setOnEditCommit(e -> edit(e.getTablePosition().getRow(),
                p -> p.withGenericName(e.getNewValue() == null ? "" : e.getNewValue().strip())));
        generic.setEditable(true);

        TableColumn<PreviewLine, Schedule> schedule = new TableColumn<>("Schedule");
        schedule.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(
                c.getValue().product().schedule()));
        schedule.setCellFactory(col -> new ComboBoxTableCell<>(FXCollections.observableArrayList(Schedule.values())) {
            @Override
            public void startEdit() {
                if (getTableRow() != null && getTableRow().getItem() != null && getTableRow().getItem().newProduct()) {
                    super.startEdit();
                }
            }
        });
        schedule.setOnEditCommit(e -> edit(e.getTablePosition().getRow(), p -> p.withSchedule(e.getNewValue())));
        schedule.setEditable(true);

        TableColumn<PreviewLine, String> discount = new TableColumn<>("Disc %");
        discount.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                Percent.format(c.getValue().product().defaultDiscountBasisPoints())));
        discount.setCellFactory(TextFieldTableCell.forTableColumn());
        discount.setOnEditCommit(e -> {
            try {
                int bp = Percent.parse(e.getNewValue());
                edit(e.getTablePosition().getRow(), p -> p.withDefaultDiscount(bp));
            } catch (IllegalArgumentException ex) {
                error(ex.getMessage());
                previewTable.refresh();
            }
        });
        discount.setEditable(true);

        previewTable.getColumns().setAll(List.of(
                text("Row", l -> Integer.toString(l.row().rowNumber()), 0.05),
                text("Item", l -> l.product().name(), 0.18),
                text("New", l -> l.newProduct() ? "New" : "", 0.05),
                sized(generic, 0.13), sized(schedule, 0.09), sized(discount, 0.07),
                text("Pack", l -> l.row().packSize() + " " + l.row().unit(), 0.07),
                text("Batch", l -> l.row().batchNo(), 0.08),
                text("Exp", l -> Expiry.format(l.row().expiry()), 0.06),
                text("Qty+Free", l -> l.row().freePacks() > 0 ? l.row().packs() + "+" + l.row().freePacks()
                        : Integer.toString(l.row().packs()), 0.08),
                text("MRP", l -> l.row().mrp().toPlainString(), 0.07),
                text("GST %", l -> Percent.format(l.row().gstBasisPoints()), 0.06)));
    }

    // ---------------------------------------------------------------- preview

    private void rebuild() {
        if (parsed == null) {
            preview = null;
            previewTable.getItems().clear();
            showErrors(List.of());
            importButton.setDisable(true);
            return;
        }
        preview = services.stockIn().preview(distributorField.getText(), invoiceNoField.getText(),
                invoiceDatePicker.getValue() == null ? LocalDate.now(services.clock()) : invoiceDatePicker.getValue(),
                parsed);
        for (PreviewLine line : preview.lines()) {
            Product edited = edits.get(key(line));
            if (edited != null) {
                Product p = line.product();
                p = line.newProduct() ? p.withGenericName(edited.genericName()).withSchedule(edited.schedule()) : p;
                try {
                    preview.replaceProduct(p.withDefaultDiscount(edited.defaultDiscountBasisPoints()));
                } catch (IllegalArgumentException e) {
                    edits.remove(key(line));
                }
            }
        }
        previewTable.getItems().setAll(preview.lines());
        showErrors(preview.errors().stream().map(RowError::display).toList());
        importButton.setDisable(!preview.canImport());
    }

    private void edit(int index, Function<Product, Product> change) {
        if (preview == null || index < 0 || index >= preview.lines().size()) {
            return;
        }
        PreviewLine line = preview.lines().get(index);
        applyEdit(line, change.apply(line.product()));
    }

    private void applyEdit(PreviewLine line, Product edited) {
        try {
            preview.replaceProduct(edited);
            edits.put(key(line), edited);
            previewTable.getItems().setAll(preview.lines());
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
            previewTable.refresh();
        }
    }

    private static String key(PreviewLine line) {
        return Names.normalize(line.row().name()) + "|" + line.row().packSize();
    }

    // ---------------------------------------------------------------- import and stickers

    private void importInvoice() {
        if (preview == null || !preview.canImport()) {
            return;
        }
        try {
            StockInPreview done = preview;
            List<Batch> touched = services.stockIn().commit(done);
            stickerJobs = stickerJobs(done, touched);
            ok("Imported " + done.lines().size() + " items from " + done.invoiceNo());
            boolean printer = !services.settings().load().labelPrinter().isBlank();
            boolean show = printer && !stickerJobs.isEmpty();
            printStickersButton.setVisible(show);
            printStickersButton.setManaged(show);
            if (show) {
                int copies = stickerJobs.stream().mapToInt(StickerJob::copies).sum();
                printStickersButton.setText("Print " + copies + (copies == 1 ? " sticker" : " stickers"));
            }
            clearInvoice();
        } catch (RuntimeException e) {
            error(e.getMessage());
        }
    }

    /** Stickers for touched batches of items with no barcode of their own: one per pack received. */
    private List<StickerJob> stickerJobs(StockInPreview done, List<Batch> touched) {
        Map<UUID, Integer> packs = new LinkedHashMap<>();
        Map<UUID, Product> productOf = new HashMap<>();
        for (Batch b : touched) {
            for (PreviewLine line : done.lines()) {
                InvoiceRow row = line.row();
                if (line.product().id().equals(b.productId()) && row.batchNo().equals(b.batchNo())) {
                    packs.merge(b.id(), row.packs() + row.freePacks(), Integer::sum);
                    productOf.put(b.id(), line.product());
                }
            }
        }
        List<StickerJob> jobs = new ArrayList<>();
        for (Batch b : touched) {
            Product p = productOf.get(b.id());
            if (p != null && !services.barcodes().hasCode(p.id()) && packs.getOrDefault(b.id(), 0) > 0) {
                jobs.add(new StickerJob(p, b, packs.get(b.id())));
            }
        }
        return jobs;
    }

    private void printStickers() {
        List<StickerJob> jobs = stickerJobs;
        int copies = jobs.stream().mapToInt(StickerJob::copies).sum();
        var shop = services.settings().load();
        services.background().execute(() -> {
            try {
                services.printing().printStickers(jobs, shop);
                Platform.runLater(() -> ok("Sent " + copies + (copies == 1 ? " sticker" : " stickers")
                        + " to the label printer"));
            } catch (RuntimeException e) {
                Platform.runLater(() -> error("Printing failed: " + e.getMessage()));
            }
        });
    }

    private void clearInvoice() {
        file = null;
        parsed = null;
        edits.clear();
        distributorField.clear();
        invoiceNoField.clear();
        invoiceDatePicker.setValue(LocalDate.now(services.clock()));
        dropLabel.setText(DROP_TEXT);
        dropZone.setMinHeight(96);
        rebuild();
    }

    // ---------------------------------------------------------------- files

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose the invoice file");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Invoice files", "*.csv", "*.xlsx",
                "*.xls"));
        File chosen = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (chosen != null) {
            loadFile(chosen.toPath());
        }
    }

    private void showFileName() {
        dropLabel.setText(file.getFileName() + ". Drop another file to replace it.");
        dropZone.setMinHeight(Region.USE_COMPUTED_SIZE);
    }

    private static boolean hasInvoiceFile(Dragboard board) {
        return board.hasFiles() && board.getFiles().stream().anyMatch(StockInPane::isInvoiceFile);
    }

    private static boolean isInvoiceFile(File f) {
        String name = f.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".csv") || name.endsWith(".xlsx") || name.endsWith(".xls");
    }

    // ---------------------------------------------------------------- messages

    private void showErrors(List<String> errors) {
        errorsList.getItems().setAll(errors);
        boolean any = !errors.isEmpty();
        errorsList.setVisible(any);
        errorsList.setManaged(any);
    }

    private void hideStickerButton() {
        printStickersButton.setVisible(false);
        printStickersButton.setManaged(false);
    }

    private void ok(String text) {
        message(text, "ok");
    }

    private void error(String text) {
        message(text, "error");
    }

    private void message(String text, String style) {
        stockInMessage.setText(text);
        stockInMessage.getStyleClass().removeAll("message", "ok", "error");
        stockInMessage.getStyleClass().addAll("message", style);
    }

    private void clearMessage() {
        stockInMessage.setText("");
        stockInMessage.getStyleClass().removeAll("message", "ok", "error");
    }

    // ---------------------------------------------------------------- small builders

    private static VBox labelled(String text, Node field) {
        Label label = new Label(text);
        label.getStyleClass().addAll("muted", "field-label");
        label.setLabelFor(field);
        return new VBox(2, label, field);
    }

    private TableColumn<PreviewLine, String> text(String title, Function<PreviewLine, String> value, double share) {
        TableColumn<PreviewLine, String> c = new TableColumn<>(title);
        c.setCellValueFactory(p -> new ReadOnlyStringWrapper(value.apply(p.getValue())));
        c.setEditable(false);
        return sized(c, share);
    }

    private <T> TableColumn<PreviewLine, T> sized(TableColumn<PreviewLine, T> c, double share) {
        c.setSortable(false);
        c.setReorderable(false);
        c.prefWidthProperty().bind(previewTable.widthProperty().subtract(18).multiply(share));
        return c;
    }

    private static StringConverter<String> identity() {
        return new StringConverter<>() {
            @Override
            public String toString(String s) {
                return s;
            }

            @Override
            public String fromString(String s) {
                return s;
            }
        };
    }
}
