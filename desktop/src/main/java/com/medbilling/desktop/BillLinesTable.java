package com.medbilling.desktop;

import com.medbilling.core.billing.BillCalculator;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.money.Percent;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stock.Quantity;
import java.time.Clock;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleExpression;
import javafx.beans.binding.NumberBinding;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.CssMetaData;
import javafx.css.SimpleStyleableDoubleProperty;
import javafx.css.StyleConverter;
import javafx.css.Styleable;
import javafx.css.StyleableDoubleProperty;
import javafx.css.StyleableProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

/** The lines of the bill on screen, each with its own quantity stepper, discount and remove button. */
public final class BillLinesTable extends TableView<BillLine> {
    private static final String INDEX = "line-index";
    private static final double SCROLL_BAR = 18;

    // Columns whose contents must never be cut take the width app.css gives them, in em so it grows with Large
    // text; a width of 0 hides the column. Item takes what is left, so only names are ever cut.
    private static final CssMetaData<BillLinesTable, Number> BATCH_WIDTH =
            width("-mb-batch-width", 104, t -> t.batchWidth);
    private static final CssMetaData<BillLinesTable, Number> QTY_WIDTH = width("-mb-qty-width", 164, t -> t.qtyWidth);
    private static final CssMetaData<BillLinesTable, Number> MRP_WIDTH = width("-mb-mrp-width", 96, t -> t.mrpWidth);
    private static final CssMetaData<BillLinesTable, Number> DISCOUNT_WIDTH =
            width("-mb-discount-width", 80, t -> t.discountWidth);
    private static final CssMetaData<BillLinesTable, Number> AMOUNT_WIDTH =
            width("-mb-amount-width", 104, t -> t.amountWidth);
    private static final CssMetaData<BillLinesTable, Number> REMOVE_WIDTH =
            width("-mb-remove-width", 60, t -> t.removeWidth);
    private static final List<CssMetaData<? extends Styleable, ?>> CSS;

    static {
        List<CssMetaData<? extends Styleable, ?>> all = new ArrayList<>(TableView.getClassCssMetaData());
        all.addAll(List.of(BATCH_WIDTH, QTY_WIDTH, MRP_WIDTH, DISCOUNT_WIDTH, AMOUNT_WIDTH, REMOVE_WIDTH));
        CSS = List.copyOf(all);
    }

    private final StyleableDoubleProperty batchWidth =
            new SimpleStyleableDoubleProperty(BATCH_WIDTH, this, "batchWidth", 104.0);
    private final StyleableDoubleProperty qtyWidth = new SimpleStyleableDoubleProperty(QTY_WIDTH, this, "qtyWidth", 164.0);
    private final StyleableDoubleProperty mrpWidth = new SimpleStyleableDoubleProperty(MRP_WIDTH, this, "mrpWidth", 96.0);
    private final StyleableDoubleProperty discountWidth =
            new SimpleStyleableDoubleProperty(DISCOUNT_WIDTH, this, "discountWidth", 80.0);
    private final StyleableDoubleProperty amountWidth =
            new SimpleStyleableDoubleProperty(AMOUNT_WIDTH, this, "amountWidth", 104.0);
    private final StyleableDoubleProperty removeWidth =
            new SimpleStyleableDoubleProperty(REMOVE_WIDTH, this, "removeWidth", 60.0);

    private final LineActions actions;
    private final Clock clock;
    private Function<BillLine, String> details = l -> l.packSize() == 1 ? "" : "pack of " + l.packSize();

    public BillLinesTable(LineActions actions, Clock clock) {
        this.actions = actions;
        this.clock = clock;
        setId("lines");
        getStyleClass().add("bill-lines");
        setPlaceholder(new Label(""));
        setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        NumberBinding left = Bindings.max(0, widthProperty().subtract(SCROLL_BAR).subtract(batchWidth)
                .subtract(qtyWidth).subtract(mrpWidth).subtract(discountWidth).subtract(amountWidth)
                .subtract(removeWidth));
        TableColumn<BillLine, BillLine> mrp = column("MRP", mrpWidth, () -> new MoneyCell(false));
        mrp.visibleProperty().bind(mrpWidth.greaterThan(0));
        getColumns().setAll(List.of(
                column("Item", DoubleExpression.doubleExpression(left), ItemCell::new),
                column("Batch", batchWidth, BatchCell::new),
                column("Qty", qtyWidth, QtyCell::new),
                mrp,
                column("Discount", discountWidth, DiscountCell::new),
                column("Amount", amountWidth, () -> new MoneyCell(true)),
                column("", removeWidth, RemoveCell::new)));
    }

    private static CssMetaData<BillLinesTable, Number> width(String property, double initial,
            Function<BillLinesTable, StyleableDoubleProperty> field) {
        return new CssMetaData<>(property, StyleConverter.getSizeConverter(), initial) {
            @Override
            public boolean isSettable(BillLinesTable table) {
                return !field.apply(table).isBound();
            }

            @Override
            public StyleableProperty<Number> getStyleableProperty(BillLinesTable table) {
                return field.apply(table);
            }
        };
    }

    @Override
    public List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
        return CSS;
    }

    /** The second line under an item's name, e.g. its generic name and pack. */
    public void setDetails(Function<BillLine, String> details) {
        this.details = details;
        refresh();
    }

    /** Puts the cursor in the line's quantity box with its text selected. */
    public void focusQuantity(int index) {
        if (index < 0 || index >= getItems().size()) {
            return;
        }
        scrollTo(index);
        getSelectionModel().select(index);
        layout();
        cellNode(".line-qty", index).ifPresent(n -> {
            TextField field = (TextField) n;
            field.requestFocus();
            field.selectAll();
        });
    }

    /** The discount button on the line, if it is on screen. */
    public Optional<Node> discountButton(int index) {
        scrollTo(index);
        layout();
        return cellNode(".line-discount", index);
    }

    private Optional<Node> cellNode(String selector, int index) {
        return lookupAll(selector).stream()
                .filter(n -> Integer.valueOf(index).equals(n.getProperties().get(INDEX)))
                .filter(Node::isVisible)
                .findFirst();
    }

    private static TableColumn<BillLine, BillLine> column(String title, DoubleExpression width,
            java.util.function.Supplier<TableCell<BillLine, BillLine>> cell) {
        TableColumn<BillLine, BillLine> c = new TableColumn<>(title);
        c.setCellValueFactory(p -> new ReadOnlyObjectWrapper<>(p.getValue()));
        c.setCellFactory(col -> cell.get());
        c.setSortable(false);
        c.setReorderable(false);
        c.setResizable(false);
        c.prefWidthProperty().bind(width);
        return c;
    }

    private abstract static class LineCell extends TableCell<BillLine, BillLine> {
        @Override
        protected void updateItem(BillLine line, boolean empty) {
            super.updateItem(line, empty);
            setText(null);
            setGraphic(empty || line == null ? null : build(line, getIndex()));
        }

        abstract Node build(BillLine line, int index);

        static Node tag(Node node, int index) {
            node.getProperties().put(INDEX, index);
            return node;
        }
    }

    private final class ItemCell extends LineCell {
        @Override
        Node build(BillLine line, int index) {
            Label name = new Label(line.productName());
            name.getStyleClass().add("item-name");
            HBox top = new HBox(8, name);
            top.setAlignment(Pos.CENTER_LEFT);
            if (line.schedule() != Schedule.NONE) {
                Label rx = new Label("Rx " + line.schedule().name());
                rx.getStyleClass().add("rx-tag");
                rx.setMinWidth(Region.USE_PREF_SIZE);   // the name gives way; the schedule is always read
                top.getChildren().add(rx);
            }
            VBox box = new VBox(2, top);
            String detail = details.apply(line);
            if (detail != null && !detail.isBlank()) {
                Label sub = new Label(detail);
                sub.getStyleClass().add("muted");
                box.getChildren().add(sub);
            }
            return box;
        }
    }

    private final class BatchCell extends LineCell {
        @Override
        Node build(BillLine line, int index) {
            Label batch = new Label(line.batchNo());
            batch.getStyleClass().add("mono");
            Label exp = new Label("Exp " + Expiry.format(line.expiry()));
            exp.getStyleClass().add("muted");
            YearMonth thisMonth = YearMonth.now(clock);
            if (!line.expiry().isAfter(thisMonth.plusMonths(3))) {
                exp.getStyleClass().setAll("label", "expiry-soon");
            }
            VBox box = new VBox(2, batch, exp);
            box.setAlignment(Pos.CENTER_LEFT);
            return box;
        }
    }

    private final class QtyCell extends LineCell {
        @Override
        Node build(BillLine line, int index) {
            int pack = line.packSize();
            int down = pack == 1 ? line.units() - 1 : line.units() % pack == 0 ? line.units() - pack
                    : line.units() / pack * pack;
            int up = pack == 1 ? line.units() + 1 : (line.units() / pack + 1) * pack;

            Button minus = new Button();
            minus.setGraphic(Icons.of(Feather.MINUS));
            minus.getStyleClass().add("line-minus");
            minus.setAccessibleText("One pack less");
            minus.setDisable(down <= 0);
            minus.setOnAction(e -> actions.setUnits(index, down));

            String shown = line.units() % pack == 0 ? Integer.toString(line.units() / pack) : line.units() + "t";
            TextField qty = new TextField(shown);
            qty.getStyleClass().add("line-qty");
            qty.setTooltip(new Tooltip(Quantity.display(line.units(), pack, line.unit())));
            qty.setAccessibleText("Quantity, " + Quantity.display(line.units(), pack, line.unit()));
            qty.setPrefColumnCount(3);
            qty.setOnAction(e -> {
                e.consume();
                actions.typeUnits(index, qty.getText());
            });
            qty.focusedProperty().addListener((obs, was, now) -> {
                if (!now && !qty.getText().equals(shown) && qty.getScene() != null) {
                    actions.typeUnits(index, qty.getText());
                }
            });

            Button plus = new Button();
            plus.setGraphic(Icons.of(Feather.PLUS));
            plus.getStyleClass().add("line-plus");
            plus.setAccessibleText("One pack more");
            plus.setOnAction(e -> actions.setUnits(index, up));

            HBox stepper = new HBox(4, minus, tag(qty, index), plus);
            stepper.getStyleClass().add("stepper");
            stepper.setAlignment(Pos.CENTER_LEFT);
            return stepper;
        }
    }

    private static final class MoneyCell extends LineCell {
        private final boolean net;

        MoneyCell(boolean net) {
            this.net = net;
        }

        @Override
        Node build(BillLine line, int index) {
            MoneyLabel money = new MoneyLabel();
            money.setAmount(net ? BillCalculator.calculate(List.of(line)).net() : line.mrp());
            money.setAlignment(Pos.CENTER_RIGHT);
            money.setMaxWidth(Double.MAX_VALUE);
            return money;
        }
    }

    private final class DiscountCell extends LineCell {
        @Override
        Node build(BillLine line, int index) {
            Button discount = new Button(Percent.format(line.discountBasisPoints()) + "%");
            discount.getStyleClass().add("line-discount");
            if (line.discountBasisPoints() > 0) {
                discount.getStyleClass().add("discounted");
            }
            discount.setAccessibleText("Discount " + discount.getText() + ", change");
            discount.setOnAction(e -> actions.editDiscount(index, discount));
            return tag(discount, index);
        }
    }

    private final class RemoveCell extends LineCell {
        @Override
        Node build(BillLine line, int index) {
            Button remove = new Button();
            remove.setGraphic(Icons.of(Feather.TRASH_2));
            remove.getStyleClass().add("line-remove");
            remove.setTooltip(new Tooltip("Remove"));
            remove.setAccessibleText("Remove " + line.productName());
            remove.setOnAction(e -> actions.remove(index));
            return remove;
        }
    }
}
