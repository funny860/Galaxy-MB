package com.medbilling.desktop;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.billing.BillService;
import com.medbilling.core.billing.PaymentMode;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.money.Money;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.stock.BatchRepository;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class BillsPaneTest extends ApplicationTest {
    private final FakePrintGateway fake = new FakePrintGateway();
    private Services services;
    private BillsPane pane;

    @Override
    public void start(Stage stage) {
        services = Services.create(TestData.seededDb(), CLOCK, fake, Runnable::run);
        BillDraft draft = new BillDraft(services.batches(), CLOCK);
        draft.addProduct(DOLO, 10);
        draft.setCustomer("9848011111", "Sita Devi");
        services.bills().finalizeBill(draft);
        Theme.loadFonts();
        pane = new BillsPane(services);
        Scene scene = new Scene(pane, 1278, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void listsReprintsAndCancels() {
        TableView<Bill> table = lookup("#billsTable").queryTableView();
        assertThat(table.getItems()).extracting(Bill::billNo).containsExactly("26-27/000001");
        assertThat(lookup("#reprintButton").queryButton().isDisabled()).isTrue();
        clickOn(lookup("#billsTable .table-row-cell").nth(0).queryAs(Node.class));
        assertThat(lookup("#billPreview .label").queryAllAs(Label.class)).extracting(Label::getText)
                .anyMatch(t -> t.contains("26-27/000001"));
        clickOn("#reprintButton");
        assertThat(fake.receipts).hasSize(1);
        clickOn("#cancelBillButton");
        clickOn("OK");
        assertThat(services.bills().findByNumber("26-27/000001").orElseThrow().cancelled()).isTrue();
        assertThat(services.batches().findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(140);
        assertThat(lookup("#billPreview .label").queryAllAs(Label.class)).extracting(Label::getText)
                .anyMatch(t -> t.contains("** CANCELLED **"));
        assertThat(lookup("#cancelBillButton").queryButton().isDisabled()).isTrue();
    }

    @Test
    void anotherDayWithNoBillsSaysSo() {
        interact(() -> lookup("#billsDate").<javafx.scene.control.DatePicker>query().setValue(TODAY.minusDays(1)));
        assertThat(lookup("#billsTable").queryTableView().getItems()).isEmpty();
        assertThat(lookup("#billsTable").queryTableView().getPlaceholder()).isInstanceOf(Label.class);
        assertThat(((Label) lookup("#billsTable").queryTableView().getPlaceholder()).getText())
                .isEqualTo("No bills on 16 Dec 2026");
    }

    @Test
    void exportsRegister(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("register.csv");
        interact(() -> pane.exportRegister(out, TODAY, TODAY));
        assertThat(Files.readString(out)).startsWith("Date,Bill No,Drug,Batch,Quantity,Schedule");
        assertThat(lookup("#billsMessage").queryLabeled().getText()).isEqualTo("Saved register to register.csv");
    }

    @Test
    void counterColumnShowsWhereEachBillWasMade() {
        TableView<Bill> table = lookup("#billsTable").queryTableView();
        assertThat(table.getColumns()).extracting(TableColumnBase::getText).doesNotContain("Counter");
        interact(() -> {
            services.settings().setCounter(1, CounterRole.MAIN);
            pane.refresh();
        });
        assertThat(table.getColumns()).extracting(TableColumnBase::getText).contains("Counter");
        assertThat(lookup("#billsTable .counter-cell").queryLabeled().getText()).isEqualTo("Main");
        interact(() -> {
            services.settings().setCounter(1, CounterRole.STANDALONE);
            pane.refresh();
        });
        assertThat(table.getColumns()).extracting(TableColumnBase::getText).doesNotContain("Counter");
    }

    @Test
    void staffCannotCancelABill() {
        interact(() -> {
            services.session().add("Asha", "2580", StaffRole.OWNER);
            Staff ravi = services.session().add("Ravi", "1111", StaffRole.STAFF);
            services.session().signIn(ravi.id(), "1111");
            pane.refresh();
        });
        interact(() -> lookup("#billsTable").queryTableView().getSelectionModel().select(0));
        assertThat(lookup("#reprintButton").queryButton().isDisabled()).isFalse();
        assertThat(lookup("#cancelBillButton").queryButton().isDisabled()).isTrue();
        assertThat(lookup("#cancelNote").queryLabeled().getText()).isEqualTo("Only an owner can cancel a bill");
        assertThat(lookup("#cancelNote").query().isVisible()).isTrue();
    }

    @Test
    void dayEndShowsTheTakingsAndPrintsThem() {
        Money collected = services.bills().billsOn(TODAY).get(0).totals().payable();
        clickOn("#dayEndViewButton");
        assertThat(lookup("#dayEndCollected").<MoneyLabel>query().getAmount()).isEqualTo(collected);
        assertThat(lookup("#dayEnd .label").queryAllAs(Label.class)).extracting(Label::getText)
                .contains("By payment", "Cash", "UPI", "Card", "By staff", "Not signed in", "GST by slab");
        assertThat(lookup("#billPreview .label").queryAllAs(Label.class)).extracting(Label::getText)
                .anyMatch(t -> t.contains("Day end report"));
        clickOn("#printDayEndButton");
        assertThat(fake.reports).hasSize(1);
        assertThat(fake.reports.get(0)).anyMatch(l -> l.contains("Day end report"));
        assertThat(lookup("#billsMessage").queryLabeled().getText()).isEqualTo("Sent the day end to the printer");
        clickOn("#billsViewButton");
        assertThat(lookup("#billsTable").query().isVisible()).isTrue();
    }

    @Test
    void dayEndShowsRefundsForEarlierBillsAndWhatIsLeftToCollect() {
        Money sales = services.bills().billsOn(TODAY).get(0).totals().payable();
        Clock yesterday = Clock.offset(CLOCK, Duration.ofDays(-1));
        BatchRepository then = new BatchRepository(services.db(), yesterday);
        BillDraft d = new BillDraft(then, yesterday);
        d.addProduct(TestData.COFREX, 1);
        d.setPaymentMode(PaymentMode.UPI);
        Bill old = new BillService(services.db(), then, new CustomerRepository(services.db(), yesterday), yesterday)
                .finalizeBill(d, "Asha");
        interact(() -> {
            services.bills().cancel(old.billNo());   // brought back today
            Theme.apply(pane.getScene(), true);
            pane.getScene().getWindow().setWidth(1226);   // beside the wider Large text rail on a 1366 x 768 screen
        });
        Money back = old.totals().payable();
        clickOn("#dayEndViewButton");
        assertThat(lookup("#dayEndCollected").<MoneyLabel>query().getAmount()).isEqualTo(sales);
        assertThat(lookup("#dayEndRefunds").<MoneyLabel>query().getAmount()).isEqualTo(back.negate());
        assertThat(lookup("#dayEndNet").<MoneyLabel>query().getAmount()).isEqualTo(sales.minus(back));
        assertThat(lookup("#dayEnd .label").queryAllAs(Label.class)).extracting(Label::getText)
                .contains("Refunds", "Net collected", "Refunds for earlier bills", old.billNo() + " (UPI)",
                        "16 Dec 2026", "Net by payment");
        assertThat(lookup("#billPreview .label").queryAllAs(Label.class)).extracting(Label::getText)
                .anyMatch(t -> t.startsWith("Refunds for earlier bills"))
                .anyMatch(t -> t.startsWith("Net collected Rs."));
        assertThat(cutIn(".bills-pane")).isEmpty();
        interact(() -> lookup("#billsDate").<javafx.scene.control.DatePicker>query().setValue(TODAY.minusDays(1)));
        assertThat(lookup("#dayEndCollected").<MoneyLabel>query().getAmount()).as("the day it was made")
                .isEqualTo(back);
    }

    @Test
    void dayEndSavesAsCsvForExcel(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("day.csv");
        clickOn("#dayEndViewButton");
        interact(() -> pane.exportDayEnd(out));
        assertThat(Files.readString(out, StandardCharsets.UTF_8)).startsWith("\uFEFFSection,Name,Bills");
        assertThat(lookup("#billsMessage").queryLabeled().getText()).isEqualTo("Saved the day end to day.csv");
    }

    @Test
    void dayEndIsShownWholeInLargeText() {
        interact(() -> {
            services.session().add("Asha Lakshmi Narayanan", "2580", StaffRole.OWNER);
            BillDraft d = new BillDraft(services.batches(), CLOCK);
            d.addProduct(TestData.COFREX, 1);
            d.setPaymentMode(PaymentMode.UPI);
            services.bills().finalizeBill(d, "Asha Lakshmi Narayanan");
            Theme.apply(pane.getScene(), true);
            pane.getScene().getWindow().setWidth(1226);   // beside the wider Large text rail on a 1366 x 768 screen
        });
        clickOn("#dayEndViewButton");
        assertThat(cutIn(".bills-pane")).isEmpty();
        assertThat(lookup("#printDayEndButton").query().localToScene(
                lookup("#printDayEndButton").query().getBoundsInLocal()).getMaxY())
                .isLessThanOrEqualTo(pane.getScene().getHeight());
    }

    /** Text under the node drawn shorter than it is, as "full -> drawn". */
    private List<String> cutIn(String selector) {
        WaitForAsyncUtils.waitForFxEvents();
        List<String> cut = new ArrayList<>();
        interact(() -> walk(lookup(selector).query(), cut));
        return cut;
    }

    private static void walk(Node node, List<String> cut) {
        if (!node.isVisible()) {
            return;
        }
        if (node instanceof Labeled l && l.getText() != null && !l.getText().isEmpty()
                && l.lookup(".text") instanceof Text drawn && !drawn.getText().equals(l.getText())) {
            cut.add(l.getText() + " -> " + drawn.getText());
        }
        if (node instanceof Parent parent) {
            parent.getChildrenUnmodifiable().forEach(child -> walk(child, cut));
        }
    }

    @Test
    void wideReceiptAndRegisterRowAreShownWhole() {
        clickOn(lookup("#billsTable .table-row-cell").nth(0).queryAs(Node.class));
        assertThat(lookup("#billPreview .label").queryAllAs(Label.class)).extracting(Label::getText)
                .anyMatch(t -> t.length() == 48);
        assertThat(cutIn("#billPreview")).isEmpty();
        assertThat(lookup(".receipt-scroll .scroll-bar").queryAllAs(ScrollBar.class))
                .noneMatch(bar -> bar.getOrientation() == Orientation.HORIZONTAL && bar.isVisible());
        assertThat(cutIn(".bills-pane")).isEmpty();
    }

    @Test
    void customerPhoneIsMutedAfterTheName() {
        List<Label> labels = lookup("#billsTable .customer-cell .label").queryAllAs(Label.class).stream().toList();
        assertThat(labels).extracting(Label::getText).containsExactly("Sita Devi", "9848011111");
        assertThat(labels.get(1).getStyleClass()).contains("muted");
        assertThat(labels.get(0).getStyleClass()).doesNotContain("muted");
        clickOn(labels.get(0));   // a chosen row keeps the phone grey
        List<Text> drawn = lookup("#billsTable .customer-cell .label .text").queryAllAs(Text.class).stream().toList();
        assertThat(drawn).extracting(Text::getText).containsExactly("Sita Devi", "9848011111");
        assertThat(drawn.get(1).getFill()).isNotEqualTo(drawn.get(0).getFill());
    }

    @Test
    void discountGivenLinesUpWithItsLabel() {
        clickOn("#dayEndViewButton");
        Label label = lookup("#dayEnd .label").queryAllAs(Label.class).stream()
                .filter(l -> l.getText().equals("Discount given")).findFirst().orElseThrow();
        MoneyLabel amount = lookup("#dayEndDiscount").query();
        double labelBase = label.localToScene(0, label.getBaselineOffset()).getY();
        double amountBase = amount.localToScene(0, amount.getBaselineOffset()).getY();
        assertThat(amountBase).isCloseTo(labelBase, org.assertj.core.data.Offset.offset(1.0));
    }

    @Test
    void emptyRowsArePlainAndFilledRowsAreNot() {
        List<javafx.scene.control.TableRow<?>> rows = lookup("#billsTable .table-row-cell").queryAll().stream()
                .filter(Node::isVisible).<javafx.scene.control.TableRow<?>>map(n -> (javafx.scene.control.TableRow<?>) n)
                .toList();
        assertThat(rows.stream().filter(r -> !r.isEmpty())).isNotEmpty()
                .allMatch(r -> r.getBackground() != null && !r.getBackground().isEmpty());
        assertThat(rows.stream().filter(javafx.scene.control.TableRow::isEmpty)).hasSizeGreaterThan(2)
                .allMatch(BillsPaneTest::plain)
                .allMatch(r -> r.getChildrenUnmodifiable().stream().allMatch(BillsPaneTest::plain));
    }

    /** No fill and no border that shows: transparent everything. */
    static boolean plain(Node n) {
        if (!(n instanceof javafx.scene.layout.Region r)) {
            return true;
        }
        boolean fills = r.getBackground() == null || r.getBackground().getFills().stream()
                .allMatch(f -> f.getFill().equals(javafx.scene.paint.Color.TRANSPARENT));
        boolean borders = r.getBorder() == null || r.getBorder().getStrokes().stream()
                .allMatch(s -> List.of(s.getTopStroke(), s.getRightStroke(), s.getBottomStroke(), s.getLeftStroke())
                        .stream().allMatch(p -> p.equals(javafx.scene.paint.Color.TRANSPARENT)));
        return fills && borders;
    }
}
