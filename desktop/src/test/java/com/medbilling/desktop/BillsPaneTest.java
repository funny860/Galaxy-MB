package com.medbilling.desktop;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.settings.CounterRole;
import java.nio.file.Files;
import java.nio.file.Path;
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
}
