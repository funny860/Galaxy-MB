package com.medbilling.desktop;

import static com.medbilling.core.TestData.COFREX;
import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.catalog.ItemListing;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.stock.CorrectionReason;
import com.medbilling.core.stock.StockCorrection;
import com.medbilling.core.stock.StockCorrectionService;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;

class ItemsPaneTest extends ApplicationTest {
    private Services services;
    private ItemsPane pane;
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        services = Services.create(TestData.seededDb(), TestData.CLOCK, new FakePrintGateway(), Runnable::run);
        var batches = services.batches();
        TestData.batch(batches, DOLO, "DL0", "2026-11", 3020, 20);               // expired last month, 20 left
        batches.addUnits(batches.findByShortCode("MB0000003").orElseThrow().id(), -8);   // COFREX at -3
        Theme.loadFonts();
        pane = new ItemsPane(services);
        Scene scene = new Scene(pane, 1278, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    private List<String> listed() {
        TableView<ItemListing> table = lookup("#itemsTable").queryTableView();
        return table.getItems().stream().map(l -> l.product().name()).toList();
    }

    private void choose(Product p) {
        interact(() -> pane.select(p.id()));
    }

    /** The table's row showing item {@code index}: rows are not kept in order among the table's nodes. */
    private Node row(String table, int index) {
        return lookup(table + " .table-row-cell").queryAll().stream()
                .filter(n -> n.isVisible() && ((javafx.scene.control.TableRow<?>) n).getIndex() == index)
                .findFirst().orElseThrow();
    }

    /** Replaces a field's text, as a person selecting it all and typing would. */
    private void retype(String query, String text) {
        clickOn(query);
        interact(() -> lookup(query).queryTextInputControl().selectAll());
        write(text);
    }

    private int stock(String shortCode) {
        return services.batches().findByShortCode(shortCode).orElseThrow().unitsInStock();
    }

    @Test
    void listsEveryItemAndFiltersTheOnesToLookAt() {
        assertThat(listed()).containsExactly("CEFIX 200 TAB", "COFREX SYRUP 100ML", "DOLO 650 TAB",
                "METHYLPHEN 10 TAB");
        clickOn("#filterBelowZero");
        assertThat(listed()).containsExactly("COFREX SYRUP 100ML");
        clickOn("#filterExpired");
        assertThat(listed()).containsExactly("DOLO 650 TAB");
        clickOn("#filterAll");
        assertThat(listed()).hasSize(4);
    }

    @Test
    void searchFindsByNameOrGenericName() {
        clickOn("#itemSearch").write("paracet");
        assertThat(listed()).containsExactly("DOLO 650 TAB");
        clickOn("#filterBelowZero");
        assertThat(listed()).isEmpty();
        assertThat(((Labeled) lookup("#itemsTable").queryTableView().getPlaceholder()).getText())
                .isEqualTo("No items match");
    }

    @Test
    void editingSavesTheDetailsButNotTheNameOrPack() {
        clickOn(row("#itemsTable", 2));       // DOLO
        assertThat(lookup("#itemName").queryLabeled().getText()).isEqualTo("DOLO 650 TAB");
        assertThat((Object) lookup("#itemName").query()).isNotInstanceOf(TextInputControl.class);
        assertThat(lookup("#saveItemButton").queryButton().isDisabled()).isTrue();
        retype("#genericField", "Paracetamol IP");
        retype("#manufacturerField", "Micro Labs Ltd");
        retype("#gstField", "12");
        interact(() -> lookup("#scheduleBox").<ComboBox<Schedule>>query().setValue(Schedule.H));
        retype("#discountField", "12.5");
        clickOn("#saveItemButton");
        Product saved = services.products().findById(DOLO.id()).orElseThrow();
        assertThat(saved).isEqualTo(new Product(DOLO.id(), "DOLO 650 TAB", "Paracetamol IP", "Micro Labs Ltd",
                "30049099", 1200, 10, "TAB", Schedule.H, 1250));
        assertThat(services.search().search("paracetamol ip", 5)).containsExactly(saved);
        assertThat(lookup("#itemsMessage").queryLabeled().getText()).isEqualTo("Saved DOLO 650 TAB");
        assertThat(lookup("#saveItemButton").queryButton().isDisabled()).isTrue();
    }

    @Test
    void aMistakeInTheDetailsSaysWhatToDo() {
        choose(DOLO);
        retype("#gstField", "50");
        clickOn("#saveItemButton");
        assertThat(lookup("#itemsMessage").queryLabeled().getText()).isEqualTo("GST must be between 0% and 40%");
        assertThat(services.products().findById(DOLO.id())).contains(DOLO);
    }

    @Test
    void showsBatchesAndUnlinksABarcode() {
        choose(DOLO);
        TableView<?> batches = lookup("#batchesTable").queryTableView();
        assertThat(batches.getItems()).hasSize(2);
        assertThat(lookup("#barcodesBox .code-label").queryLabeled().getText()).isEqualTo("8901234567890");
        interact(() -> lookup(".items-detail-scroll").<ScrollPane>query().setVvalue(1));   // scrolled down
        clickOn(lookup("#barcodesBox .button").queryButton());
        assertThat(services.barcodes().findProductId("8901234567890")).isEmpty();
        assertThat(lookup("#itemsMessage").queryLabeled().getText())
                .isEqualTo("Unlinked 8901234567890. Scanning it will ask which item it is.");
        assertThat(lookup("#barcodesBox .code-label").tryQuery()).isEmpty();
    }

    @Test
    void correctingStockTakesItOffWithAReasonAndKeepsTheHistory() {
        choose(DOLO);
        clickOn(row("#batchesTable", 1));       // DL1, 140 (Exp 08/27)
        clickOn("#correctStockButton");
        clickOn("#takeOffMode");
        clickOn("#correctionQty").write("2");
        clickOn("#reasonDAMAGED");
        clickOn("#correctionNote").write("Wet in the rain");
        clickOn("#applyCorrectionButton");
        assertThat(stock("MB0000001")).isEqualTo(120);
        assertThat(lookup("#itemsMessage").queryLabeled().getText()).isEqualTo("Batch DL1 now has 12x10");
        List<StockCorrection> history = new StockCorrectionService(services.db(), services.clock())
                .history(services.batches().findByShortCode("MB0000001").orElseThrow().id());
        assertThat(history).extracting(StockCorrection::reason, StockCorrection::delta, StockCorrection::note)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(CorrectionReason.DAMAGED, -20,
                        "Wet in the rain"));

        clickOn("#correctStockButton");                                                    // open it again
        assertThat(lookup("#correctionHistory .label").queryAllAs(Labeled.class)).extracting(Labeled::getText)
                .anyMatch(t -> t.contains("Damaged") && t.contains("14x10 \u2192 12x10") && t.contains("Wet"));
        clickOn("#newCountMode");
        clickOn("#correctionQty").write("125t");
        clickOn("#reasonCOUNT_CORRECTION");
        clickOn("#applyCorrectionButton");
        assertThat(stock("MB0000001")).isEqualTo(125);
    }

    @Test
    void theHistorySaysWhoMadeEachCorrectionAndLargeTextCutsNothing() {
        new StockCorrectionService(services.db(), services.clock()).takeOff(       // made before logins were on
                services.batches().findByShortCode("MB0000001").orElseThrow().id(), 10, CorrectionReason.EXPIRED, "");
        interact(() -> services.session().add("Ravi", "1111", StaffRole.OWNER));  // the first owner is signed in
        choose(DOLO);
        clickOn(row("#batchesTable", 1));
        clickOn("#correctStockButton");
        clickOn("#takeOffMode");
        clickOn("#correctionQty").write("2");
        clickOn("#reasonDAMAGED");
        clickOn("#correctionNote").write("Wet in the rain");
        clickOn("#applyCorrectionButton");

        interact(() -> {
            Theme.apply(stage.getScene(), true);
            stage.setWidth(1226);   // beside the wider Large text rail on a 1366 x 768 screen
        });
        interact(() -> lookup(".items-detail-scroll").<ScrollPane>query().setVvalue(1));   // scrolled down
        clickOn("#correctStockButton");
        assertThat(lookup("#correctionHistory .label").queryAllAs(Labeled.class)).extracting(Labeled::getText)
                .satisfiesExactly(
                        t -> assertThat(t).contains("Damaged").contains("by Ravi").contains("Wet in the rain"),
                        t -> assertThat(t).contains("Expired").contains("Not signed in"));
        assertThat(cutIn("#correctionHistory")).isEmpty();
        clickOn("#cancelCorrectionButton");
    }

    @Test
    void aCorrectionMistakeKeepsTheWindowOpenAndSaysWhy() {
        choose(DOLO);
        clickOn(row("#batchesTable", 1));
        clickOn("#correctStockButton");
        clickOn("#takeOffMode");
        clickOn("#correctionQty").write("2");
        clickOn("#applyCorrectionButton");
        assertThat(lookup("#correctionMessage").queryLabeled().getText()).isEqualTo("Choose a reason");
        retype("#correctionQty", "20");
        clickOn("#reasonDAMAGED");
        clickOn("#applyCorrectionButton");
        assertThat(lookup("#correctionMessage").queryLabeled().getText())
                .isEqualTo("Only 140 units are in stock. To set the stock, use New count.");
        clickOn("#cancelCorrectionButton");
        assertThat(stock("MB0000001")).isEqualTo(140);
    }

    @Test
    void largeTextCutsNothingAndControlsAreFingerSized() {
        choose(DOLO);
        interact(() -> {
            Theme.apply(stage.getScene(), true);
            stage.setWidth(1226);   // beside the wider Large text rail on a 1366 x 768 screen
        });
        clickOn("#filterExpired");
        clickOn("#filterAll");
        assertThat(cutIn("#itemsTable")).isEmpty();
        assertThat(cutIn(".items-filters")).isEmpty();
        assertThat(cutIn(".item-detail-sheet")).isEmpty();
        List<Node> controls = new ArrayList<>(lookup(".items-pane .button").queryAll());
        controls.addAll(lookup(".items-pane .toggle-button").queryAll());
        controls.addAll(lookup(".items-pane .text-field").queryAll());
        assertThat(controls).hasSizeGreaterThanOrEqualTo(8)
                .allSatisfy(n -> assertThat(n.getLayoutBounds().getHeight()).isGreaterThanOrEqualTo(44));
        Node save = lookup("#saveItemButton").query();
        assertThat(save.localToScene(save.getBoundsInLocal()).getMaxY())
                .isLessThanOrEqualTo(stage.getScene().getHeight());
    }

    @Test
    void anItemBelowZeroIsTagged() {
        assertThat(lookup("#itemsTable .stock-tag").queryAllAs(Labeled.class)).extracting(Labeled::getText)
                .containsExactlyInAnyOrder("Below zero", "Expired stock");
        choose(COFREX);
        assertThat(lookup("#batchesTable .below-zero").queryAllAs(Labeled.class)).isNotEmpty();
    }

    @Test
    void f7OpensItemsFromTheRail() {
        interact(() -> stage.getScene().setRoot(MedBillingApp.buildMainView(services, new FakeCounterControl(),
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 9))));
        assertThat(lookup("#itemsNav .key").queryLabeled().getText()).isEqualTo("F7");
        type(KeyCode.F7);
        assertThat(lookup("#itemsNav").queryAs(ToggleButton.class).isSelected()).isTrue();
        assertThat(lookup("#itemsTable").tryQuery()).isPresent();
    }

    private List<String> cutIn(String selector) {
        return ScreenChecks.cutIn(new ArrayList<>(lookup(selector).queryAll()));
    }

    @Test
    void listSaysWhatNeedsAttentionAndStockInPacks() {
        TableView<ItemListing> table = lookup("#itemsTable").queryTableView();
        assertThat(table.getColumns().get(3).getText()).isEqualTo("Needs attention");
        List<String> stock = new ArrayList<>();
        for (int i = 0; i < table.getItems().size(); i++) {
            stock.add((String) table.getColumns().get(2).getCellData(i));
        }
        assertThat(stock).noneMatch(t -> t.matches(".*\\dx\\d.*"))
                .anyMatch(t -> t.matches("\\d+ packs?( \\d+ \\w+)?"));
        assertThat(cutIn("#itemsTable .column-header")).isEmpty();
    }
}
