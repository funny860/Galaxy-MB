package com.medbilling.desktop;

import com.medbilling.core.catalog.ItemFilter;
import com.medbilling.core.catalog.ItemListing;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.money.Percent;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.CorrectionReason;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stock.Quantity;
import com.medbilling.core.stock.StockCorrection;
import com.medbilling.core.stock.StockCorrectionService;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import org.kordamp.ikonli.feather.Feather;

/**
 * The shop's items: find one, change its details, see its batches and barcodes, unlink a code and correct a batch's
 * stock. Name and pack size are not editable: invoices find the item by them.
 */
public final class ItemsPane extends BorderPane {
    private final Services services;
    private final StockCorrectionService corrections;
    private final TextField itemSearch = new TextField();
    private final ToggleGroup filterGroup = new ToggleGroup();
    private final Map<ItemFilter, ToggleButton> filterButtons = new LinkedHashMap<>();
    private final TableView<ItemListing> itemsTable = new TableView<>();
    private final Label placeholder = new Label();

    private final VBox detail = new VBox(12);
    private final Label itemName = new Label();
    private final Label itemPack = new Label();
    private final TextField genericField = new TextField();
    private final TextField manufacturerField = new TextField();
    private final TextField hsnField = new TextField();
    private final TextField gstField = new TextField();
    private final ComboBox<Schedule> scheduleBox = new ComboBox<>(FXCollections.observableArrayList(Schedule.values()));
    private final TextField discountField = new TextField();
    private final Button saveItemButton = new Button("Save changes");
    private final TableView<Batch> batchesTable = new TableView<>();
    private final Button correctStockButton = new Button("Correct stock");
    private final VBox barcodesBox = new VBox(6);
    private final Label itemsMessage = new Label();
    private final VBox chooseHint = new VBox();
    private final VBox itemForm = new VBox(12);

    private Product shown;

    /** Fixed columns get their widths from app.css; the first column of each table takes the rest. */
    private void width(TableColumn<?, ?> column, String styleClass) {
        CssLength length = new CssLength(styleClass);
        getChildren().add(length);
        column.prefWidthProperty().bind(length.length());
        column.minWidthProperty().bind(length.length());
        column.maxWidthProperty().bind(length.length());
        column.setResizable(false);
    }

    public ItemsPane(Services services) {
        this.services = services;
        this.corrections = new StockCorrectionService(services.db(), services.clock(), services.session());
        getStyleClass().add("items-pane");

        Label title = new Label("Items");
        title.getStyleClass().add("title");
        itemSearch.setId("itemSearch");
        itemSearch.setPromptText("Search by name or generic name");
        itemSearch.textProperty().addListener((o, a, b) -> refresh());
        HBox filters = new HBox(8);
        filters.getStyleClass().add("items-filters");
        filters.setAlignment(Pos.CENTER_LEFT);
        for (ItemFilter f : ItemFilter.values()) {
            ToggleButton b = new ToggleButton(f.label());
            b.setId(switch (f) {
                case ALL -> "filterAll";
                case BELOW_ZERO -> "filterBelowZero";
                case EXPIRED_WITH_STOCK -> "filterExpired";
            });
            b.setUserData(f);
            b.setToggleGroup(filterGroup);
            b.setMinWidth(Region.USE_PREF_SIZE);
            filterButtons.put(f, b);
            filters.getChildren().add(b);
        }
        filterButtons.get(ItemFilter.ALL).setSelected(true);
        filterGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null) {
                old.setSelected(true);          // one filter is always on
            } else {
                refresh();
            }
        });
        buildItemsTable();
        VBox.setVgrow(itemsTable, Priority.ALWAYS);
        VBox left = new VBox(12, title, itemSearch, filters, itemsTable);
        left.getStyleClass().add("sheet");
        HBox.setHgrow(left, Priority.ALWAYS);

        buildDetail();
        ScrollPane detailScroll = new ScrollPane(detail);
        detailScroll.setFitToWidth(true);
        detailScroll.getStyleClass().add("items-detail-scroll");
        VBox right = new VBox(detailScroll);
        VBox.setVgrow(detailScroll, Priority.ALWAYS);
        right.getStyleClass().addAll("sheet", "item-detail-sheet");

        HBox body = new HBox(16, left, right);
        setCenter(body);

        itemsTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null && (shown == null || !shown.id().equals(b.product().id()))) {
                show(b.product());
            }
        });
        sceneProperty().addListener((o, old, scene) -> {   // shown again: stock may have moved
            if (scene != null) {
                refresh();
            }
        });
        refresh();
        show(null);
    }

    /** Reloads the list for the search and filter, keeping the chosen item. */
    public void refresh() {
        ItemFilter filter = (ItemFilter) filterGroup.getSelectedToggle().getUserData();
        List<ItemListing> all = services.products().list(filter, LocalDate.now(services.clock()));
        String query = itemSearch.getText() == null ? "" : itemSearch.getText().strip();
        List<ItemListing> rows = all;
        if (!query.isEmpty()) {
            Map<UUID, ItemListing> byId = new LinkedHashMap<>();
            all.forEach(l -> byId.put(l.product().id(), l));
            rows = services.search().search(query, 500).stream().map(p -> byId.get(p.id()))
                    .filter(Objects::nonNull).toList();
        }
        placeholder.setText(query.isEmpty() && filter == ItemFilter.ALL ? "No items yet. Stock in an invoice to "
                + "add them." : "No items match");
        itemsTable.getItems().setAll(rows);
        if (shown != null) {
            rows.stream().filter(l -> l.product().id().equals(shown.id())).findFirst()
                    .ifPresent(l -> itemsTable.getSelectionModel().select(l));
            showBatches();
        }
    }

    /** Shows the item, as when it is chosen in the list. */
    public void select(UUID productId) {
        itemsTable.getItems().stream().filter(l -> l.product().id().equals(productId)).findFirst()
                .ifPresent(l -> itemsTable.getSelectionModel().select(l));
        services.products().findById(productId).ifPresent(this::show);
    }

    // ---------------------------------------------------------------- actions (owner-only once logins exist)

    /** Saves the details typed for the shown item. */
    public void saveItemDetails() {
        if (shown == null) {
            return;
        }
        try {
            Product saved = services.products().edit(typed());
            services.search().upsert(saved);
            show(saved);
            refresh();
            message("Saved " + saved.name(), "ok");
        } catch (IllegalArgumentException e) {
            message(e.getMessage(), "error");
        }
    }

    /** Unlinks a barcode from the shown item: scanning it will ask which item it is. */
    public void unlinkBarcode(String code) {
        services.barcodes().unlink(code);
        showBarcodes();
        message("Unlinked " + code + ". Scanning it will ask which item it is.", "ok");
    }

    /** Corrects a batch's stock: a new count, or a number taken off. Throws with what to do when it can't. */
    public StockCorrection correctStock(Batch batch, boolean newCount, int units, CorrectionReason reason,
            String note) {
        StockCorrection done = newCount ? corrections.setCount(batch.id(), units, reason, note)
                : corrections.takeOff(batch.id(), units, reason, note);
        refresh();
        message("Batch " + batch.batchNo() + " now has " + Quantity.display(done.unitsAfter(), shown.packSize(),
                shown.unit()), "ok");
        return done;
    }

    // ---------------------------------------------------------------- building

    private void buildItemsTable() {
        itemsTable.setId("itemsTable");
        itemsTable.getStyleClass().add("items-table");
        itemsTable.setPlaceholder(placeholder);
        placeholder.getStyleClass().add("muted");
        placeholder.setWrapText(true);
        itemsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        TableColumn<ItemListing, String> status = new TableColumn<>("Check");
        status.getStyleClass().add("status-column");
        status.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().belowZero() ? "Below zero"
                : c.getValue().expiredWithStock() ? "Expired stock" : ""));
        status.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                setText(null);
                if (empty || text == null || text.isEmpty()) {
                    setGraphic(null);
                } else {
                    Label tag = new Label(text);
                    tag.getStyleClass().add("stock-tag");
                    tag.setMinWidth(Region.USE_PREF_SIZE);
                    setGraphic(tag);
                }
            }
        });
        itemsTable.getColumns().setAll(List.of(
                column("Item", l -> l.product().name(), "item-column"),
                column("Pack", l -> l.product().packSize() + " " + l.product().unit(), "pack-column"),
                column("Stock", l -> Quantity.display(l.unitsInStock(), l.product().packSize(), l.product().unit()),
                        "stock-column"),
                status));
        for (TableColumn<ItemListing, ?> c : itemsTable.getColumns()) {
            c.setSortable(false);
            c.setReorderable(false);
        }
        width(itemsTable.getColumns().get(1), "items-pack-width");
        width(itemsTable.getColumns().get(2), "items-stock-width");
        width(status, "items-check-width");
    }

    private void buildDetail() {
        detail.setId("itemDetail");
        detail.getStyleClass().add("item-detail");
        itemName.setId("itemName");
        itemName.getStyleClass().add("title");
        itemName.setWrapText(true);
        itemPack.setId("itemPack");
        itemPack.getStyleClass().add("muted");
        itemPack.setWrapText(true);

        genericField.setId("genericField");
        manufacturerField.setId("manufacturerField");
        hsnField.setId("hsnField");
        hsnField.setPromptText("4 to 8 digits");
        gstField.setId("gstField");
        gstField.setPromptText("e.g. 5");
        discountField.setId("discountField");
        discountField.setPromptText("e.g. 10");
        scheduleBox.setId("scheduleBox");
        scheduleBox.setMaxWidth(Double.MAX_VALUE);
        scheduleBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Schedule s) {
                return s == null ? "" : s == Schedule.NONE ? "None" : s.name();
            }

            @Override
            public Schedule fromString(String text) {
                return null;
            }
        });
        for (TextField f : List.of(genericField, manufacturerField, hsnField, gstField, discountField)) {
            f.textProperty().addListener((o, a, b) -> markChanged());
        }
        scheduleBox.valueProperty().addListener((o, a, b) -> markChanged());

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        ColumnConstraints half = new ColumnConstraints();
        half.setPercentWidth(50);
        grid.getColumnConstraints().addAll(half, half);
        grid.add(labelled("Generic name", genericField), 0, 0);
        grid.add(labelled("Manufacturer", manufacturerField), 1, 0);
        grid.add(labelled("HSN", hsnField), 0, 1);
        grid.add(labelled("GST %", gstField), 1, 1);
        grid.add(labelled("Schedule", scheduleBox), 0, 2);
        grid.add(labelled("Default discount %", discountField), 1, 2);

        saveItemButton.setId("saveItemButton");
        saveItemButton.getStyleClass().add("primary");
        saveItemButton.setGraphic(Icons.of(Feather.CHECK));
        saveItemButton.setOnAction(e -> saveItemDetails());
        saveItemButton.setMinWidth(Region.USE_PREF_SIZE);

        Label batchesTitle = new Label("Batches");
        batchesTitle.getStyleClass().add("semibold");
        buildBatchesTable();
        correctStockButton.setId("correctStockButton");
        correctStockButton.setGraphic(Icons.of(Feather.EDIT_2));
        correctStockButton.setMinWidth(Region.USE_PREF_SIZE);
        correctStockButton.setOnAction(e -> openCorrection());
        correctStockButton.disableProperty().bind(batchesTable.getSelectionModel().selectedItemProperty().isNull());
        Label correctHint = new Label("Choose a batch, then correct its stock");
        correctHint.getStyleClass().add("muted");
        correctHint.setWrapText(true);
        HBox.setHgrow(correctHint, Priority.ALWAYS);
        HBox correctRow = new HBox(12, correctStockButton, correctHint);
        correctRow.setAlignment(Pos.CENTER_LEFT);

        Label codesTitle = new Label("Barcodes");
        codesTitle.getStyleClass().add("semibold");
        barcodesBox.setId("barcodesBox");

        itemsMessage.setId("itemsMessage");
        itemsMessage.setWrapText(true);
        itemsMessage.setMaxWidth(Double.MAX_VALUE);

        itemForm.getChildren().addAll(itemName, itemPack, grid, saveItemButton, batchesTitle, batchesTable,
                correctRow, codesTitle, barcodesBox);
        Label hint = new Label("Choose an item to see and change its details, batches and barcodes");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        chooseHint.getChildren().add(hint);
        detail.getChildren().addAll(chooseHint, itemForm, itemsMessage);
    }

    private void buildBatchesTable() {
        batchesTable.setId("batchesTable");
        batchesTable.getStyleClass().add("batches-table");
        batchesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        batchesTable.setPlaceholder(new Label("No batches yet"));
        LocalDate today = LocalDate.now(services.clock());
        TableColumn<Batch, Batch> exp = new TableColumn<>("Exp");
        exp.getStyleClass().add("exp-column");
        exp.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        exp.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Batch b, boolean empty) {
                super.updateItem(b, empty);
                getStyleClass().remove("expired");
                setText(empty || b == null ? null : Expiry.format(b.expiry()));
                if (!empty && b != null && Expiry.isExpired(b.expiry(), today)) {
                    getStyleClass().add("expired");
                }
            }
        });
        TableColumn<Batch, Batch> stock = new TableColumn<>("Stock");
        stock.getStyleClass().add("stock-column");
        stock.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        stock.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Batch b, boolean empty) {
                super.updateItem(b, empty);
                getStyleClass().remove("below-zero");
                if (empty || b == null || shown == null) {
                    setText(null);
                    return;
                }
                setText(Quantity.display(b.unitsInStock(), shown.packSize(), shown.unit()));
                if (b.unitsInStock() < 0) {
                    getStyleClass().add("below-zero");
                }
            }
        });
        TableColumn<Batch, String> batchNo = new TableColumn<>("Batch");
        batchNo.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().batchNo()));
        TableColumn<Batch, String> mrp = new TableColumn<>("MRP");
        mrp.getStyleClass().add("mrp-column");
        mrp.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().mrp().toPlainString()));
        batchesTable.getColumns().setAll(List.of(batchNo, exp, mrp, stock));
        for (TableColumn<Batch, ?> c : batchesTable.getColumns()) {
            c.setSortable(false);
            c.setReorderable(false);
        }
        width(exp, "batches-exp-width");
        width(mrp, "batches-mrp-width");
        width(stock, "batches-stock-width");
    }

    // ---------------------------------------------------------------- showing an item

    private void show(Product p) {
        shown = p;
        boolean any = p != null;
        chooseHint.setVisible(!any);
        chooseHint.setManaged(!any);
        itemForm.setVisible(any);
        itemForm.setManaged(any);
        clearMessage();
        if (!any) {
            return;
        }
        itemName.setText(p.name());
        itemPack.setText("Pack of " + p.packSize() + " " + p.unit()
                + ". The name and pack size come from invoices and can't be changed here.");
        genericField.setText(p.genericName());
        manufacturerField.setText(p.manufacturer());
        hsnField.setText(p.hsn());
        gstField.setText(Percent.format(p.gstBasisPoints()));
        scheduleBox.setValue(p.schedule());
        discountField.setText(Percent.format(p.defaultDiscountBasisPoints()));
        markChanged();
        showBatches();
        showBarcodes();
    }

    private void showBatches() {
        if (shown == null) {
            return;
        }
        Batch selected = batchesTable.getSelectionModel().getSelectedItem();
        batchesTable.getItems().setAll(services.batches().findByProduct(shown.id()));
        if (selected != null) {
            batchesTable.getItems().stream().filter(b -> b.id().equals(selected.id())).findFirst()
                    .ifPresent(b -> batchesTable.getSelectionModel().select(b));
        }
        batchesTable.refresh();
    }

    private void showBarcodes() {
        barcodesBox.getChildren().clear();
        List<String> codes = services.barcodes().codesFor(shown.id());
        if (codes.isEmpty()) {
            Label none = new Label("No barcode linked. Scanning a pack on the Billing screen links it.");
            none.getStyleClass().add("muted");
            none.setWrapText(true);
            barcodesBox.getChildren().add(none);
            return;
        }
        for (String code : codes) {
            Label codeLabel = new Label(code);
            codeLabel.getStyleClass().addAll("mono", "code-label");
            codeLabel.setMinWidth(Region.USE_PREF_SIZE);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Button unlink = new Button("Unlink");
            unlink.setGraphic(Icons.of(Feather.LINK_2));
            unlink.getStyleClass().add("danger");
            unlink.setMinWidth(Region.USE_PREF_SIZE);
            unlink.setAccessibleText("Unlink " + code);
            unlink.setOnAction(e -> unlinkBarcode(code));
            HBox row = new HBox(12, codeLabel, spacer, unlink);
            row.setAlignment(Pos.CENTER_LEFT);
            barcodesBox.getChildren().add(row);
        }
    }

    private void markChanged() {
        if (shown == null) {
            saveItemButton.setDisable(true);
            return;
        }
        boolean same = genericField.getText().strip().equals(shown.genericName())
                && manufacturerField.getText().strip().equals(shown.manufacturer())
                && hsnField.getText().strip().equals(shown.hsn())
                && gstField.getText().strip().equals(Percent.format(shown.gstBasisPoints()))
                && scheduleBox.getValue() == shown.schedule()
                && discountField.getText().strip().equals(Percent.format(shown.defaultDiscountBasisPoints()));
        saveItemButton.setDisable(same);
    }

    /** The shown item with the typed details; throws with what to do when a number can't be read. */
    private Product typed() {
        int gst;
        try {
            gst = Percent.parse(gstField.getText());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Type the GST like 5 or 18");
        }
        int discount = Percent.parse(discountField.getText());
        return new Product(shown.id(), shown.name(), genericField.getText(), manufacturerField.getText(),
                hsnField.getText(), gst, shown.packSize(), shown.unit(), scheduleBox.getValue(), discount);
    }

    private void openCorrection() {
        Batch batch = batchesTable.getSelectionModel().getSelectedItem();
        if (batch == null || shown == null) {
            return;
        }
        Stage window = new Stage();
        window.setTitle("Correct stock");
        if (getScene() != null) {
            window.initOwner(getScene().getWindow());
            window.initModality(Modality.WINDOW_MODAL);
        }
        CorrectStockDialog content = new CorrectStockDialog(shown, batch, corrections.history(batch.id()),
                (newCount, units, reason, note) -> {
                    correctStock(batch, newCount, units, reason, note);
                    window.close();
                }, window::close);
        Theme.styleLike(content, this);
        window.setScene(new Scene(content));
        window.show();
    }

    // ---------------------------------------------------------------- small builders

    private void message(String text, String style) {
        itemsMessage.setText(text);
        itemsMessage.getStyleClass().removeAll("message", "ok", "error");
        itemsMessage.getStyleClass().addAll("message", style);
    }

    private void clearMessage() {
        itemsMessage.setText("");
        itemsMessage.getStyleClass().removeAll("message", "ok", "error");
    }

    private static VBox labelled(String text, Node field) {
        Label label = new Label(text);
        label.getStyleClass().addAll("muted", "field-label");
        label.setLabelFor(field);
        if (field instanceof Region r) {
            r.setMaxWidth(Double.MAX_VALUE);
        }
        return new VBox(2, label, field);
    }

    private static TableColumn<ItemListing, String> column(String title, Function<ItemListing, String> value,
            String style) {
        TableColumn<ItemListing, String> c = new TableColumn<>(title);
        c.getStyleClass().add(style);
        c.setCellValueFactory(p -> new ReadOnlyStringWrapper(value.apply(p.getValue())));
        return c;
    }
}
