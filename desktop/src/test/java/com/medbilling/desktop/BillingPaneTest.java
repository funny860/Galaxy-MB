package com.medbilling.desktop;

import static com.medbilling.core.TestData.COFREX;
import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.medbilling.core.TestData;
import com.medbilling.core.TestData.MutableClock;
import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.billing.PaymentMode;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.staff.StaffRole;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class BillingPaneTest extends ApplicationTest {
    private final FakePrintGateway fake = new FakePrintGateway();
    private MutableClock clock;
    private Services services;
    private BillingPane pane;
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        clock = new MutableClock(TestData.CLOCK);
        services = Services.create(TestData.seededDb(), clock, fake, Runnable::run);
        Theme.loadFonts();
        pane = new BillingPane(services);
        Scene scene = new Scene(pane, 1278, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    private List<BillLine> lines() {
        return lookup("#lines").queryTableView().getItems().stream().map(BillLine.class::cast).toList();
    }

    private String message() {
        return lookup("#messageLabel").queryLabeled().getText();
    }

    private String total() {
        return lookup("#totalLabel").<MoneyLabel>query().getText();
    }

    private List<String> openBills() {
        HBox box = lookup("#openBills").query();
        return box.getChildren().stream()
                .map(chip -> ((HBox) chip).getChildren().get(0))
                .map(button -> ((ToggleButton) button).getAccessibleText())
                .toList();
    }

    @Test
    void knownPhoneFillsNameAndMovesToItems() {
        services.customers().remember("9848012345", "Ravi Kumar");
        clickOn("#phoneField").write("98480 12345").type(KeyCode.ENTER);
        assertThat(lookup("#nameField").queryTextInputControl().getText()).isEqualTo("Ravi Kumar");
        assertThat(lookup("#returningLabel").query().isVisible()).isTrue();
        assertThat(lookup("#scanField").query().isFocused()).isTrue();
    }

    @Test
    void newPhoneAsksForNameAndIsRememberedOnSave() {
        clickOn("#phoneField").write("9000000001").type(KeyCode.ENTER);
        assertThat(lookup("#nameField").query().isFocused()).isTrue();
        assertThat(lookup("#returningLabel").query().isVisible()).isFalse();
        write("Sita").type(KeyCode.ENTER);
        write("MB0000003").type(KeyCode.ENTER).type(KeyCode.F10);
        assertThat(services.customers().nameFor("9000000001")).contains("Sita");
    }

    @Test
    void typedNameJumpsToQuantityThenAddsWithDefaultDiscount() {
        clickOn("#phoneField").type(KeyCode.ENTER);
        write("dolo");
        assertThat(lookup("#suggestions").queryListView().getItems().get(0)).isEqualTo(DOLO);
        type(KeyCode.ENTER);
        assertThat(lookup("#qtyField").queryTextInputControl().getText()).isEqualTo("1");
        write("2").type(KeyCode.ENTER);
        assertThat(lines()).extracting(BillLine::batchNo, BillLine::units, BillLine::discountBasisPoints)
                .containsExactly(tuple("DL1", 20, 1000));
        assertThat(total()).isEqualTo("₹54.00");
        assertThat(lookup("#scanField").query().isFocused()).isTrue();
    }

    @Test
    void stickerScanAddsOnePackAndStaysInScanField() {
        clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER);
        assertThat(lines()).extracting(BillLine::productName, BillLine::units)
                .containsExactly(tuple("COFREX SYRUP 100ML", 1));
        assertThat(total()).isEqualTo("₹115.00");
        assertThat(lookup("#scanField").query().isFocused()).isTrue();
    }

    @Test
    void unknownCodeIsLinkedOnceThenRecognised() {
        clickOn("#scanField").write("8909999999999").type(KeyCode.ENTER);
        clickOn("#linkSearch").write("cofrex").type(KeyCode.ENTER);
        assertThat(services.barcodes().findProductId("8909999999999")).contains(COFREX.id());
        clickOn("#scanField").write("8909999999999").type(KeyCode.ENTER);
        assertThat(lines()).extracting(BillLine::units).containsExactly(2);
    }

    @Test
    void everythingButTypingANameWorksWithTheMouse() {
        clickOn("#scanField").write("dolo");
        clickOn(lookup("#suggestions .list-cell").nth(0).queryAs(Node.class)); // adds one pack
        assertThat(lines()).extracting(BillLine::units).containsExactly(10);
        clickOn(lookup(".line-plus").queryButton());
        assertThat(lines().get(0).units()).isEqualTo(20);
        clickOn(lookup(".line-discount").queryButton()).clickOn("#discount5");
        assertThat(lines().get(0).discountBasisPoints()).isEqualTo(500);
        clickOn(lookup(".line-minus").queryButton());
        assertThat(lines().get(0).units()).isEqualTo(10);
        clickOn("#saveNoPrintButton");
        assertThat(message()).isEqualTo("Saved bill 26-27/000001");
        assertThat(lookup("#messageLabel").query().getStyleClass()).contains("ok");
        assertThat(fake.receipts).isEmpty();
    }

    @Test
    void paymentModeIsChosenBesideSaveAndKeptWithTheBill() {
        assertThat(lookup("#payCash").queryAs(ToggleButton.class).isSelected()).isTrue();
        clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER);
        clickOn("#payUpi");
        clickOn("#payUpi");                                    // tapping it again keeps it chosen
        assertThat(lookup("#payUpi").queryAs(ToggleButton.class).isSelected()).isTrue();
        clickOn("#saveButton");
        assertThat(fake.receipts).extracting(Bill::paymentMode).containsExactly(PaymentMode.UPI);
        assertThat(lookup("#payCash").queryAs(ToggleButton.class).isSelected()).isTrue();   // the next bill
    }

    @Test
    void eachOpenBillKeepsItsOwnPaymentMode() {
        clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER);
        clickOn("#payCard");
        clickOn("#newBillButton");
        assertThat(lookup("#payCash").queryAs(ToggleButton.class).isSelected()).isTrue();
        interact(() -> ((ToggleButton) ((HBox) ((HBox) lookup("#openBills").query()).getChildren().get(0))
                .getChildren().get(0)).fire());
        assertThat(lookup("#payCard").queryAs(ToggleButton.class).isSelected()).isTrue();
    }

    @Test
    void theBillKeepsWhoMadeIt() {
        interact(() -> services.session().add("Asha", "2580", StaffRole.OWNER));   // the first owner is signed in
        clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER);
        clickOn("#saveNoPrintButton");
        assertThat(services.bills().billsOn(TestData.TODAY)).extracting(Bill::billedBy).containsExactly("Asha");
    }

    @Test
    void addButtonUsesTheStepperQuantity() {
        clickOn("#scanField").write("dolo");
        clickOn("#qtyPlus").clickOn("#qtyPlus");
        assertThat(lookup("#qtyField").queryTextInputControl().getText()).isEqualTo("3");
        clickOn("#addButton");
        assertThat(lines()).extracting(BillLine::units).containsExactly(30);
        assertThat(lookup("#qtyField").queryTextInputControl().getText()).isEqualTo("1");
        clickOn("#qtyMinus");
        assertThat(lookup("#qtyField").queryTextInputControl().getText()).isEqualTo("1");
    }

    @Test
    void lineMinusStopsAtOnePackAndBinRemovesTheLine() {
        clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
        assertThat(lookup(".line-minus").queryButton().isDisabled()).isTrue();
        clickOn(lookup(".line-remove").queryButton());
        assertThat(lines()).isEmpty();
        assertThat(lookup("#emptyHint").queryLabeled().getText())
                .isEqualTo("Scan a pack, or type a medicine name above");
    }

    @Test
    void theHintShowsOnlyWhileTheBillIsEmpty() {
        assertThat(lookup("#emptyHint").query().isVisible()).isTrue();
        clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
        assertThat(lookup("#emptyHint").query().isVisible()).isFalse();   // the rows and the scan box say it
        assertThat(lookup("#emptyHint").query().isManaged()).isFalse();   // the bill takes its room
        clickOn(lookup(".line-remove").queryButton());
        assertThat(lookup("#emptyHint").query().isVisible()).isTrue();
    }

    @Test
    void quantityDiscountAndDeleteKeys() {
        clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
        type(KeyCode.F4);
        write("15t").type(KeyCode.ENTER);
        assertThat(lines().get(0).units()).isEqualTo(15);
        type(KeyCode.F8);
        write("5").type(KeyCode.ENTER);
        assertThat(lines().get(0).discountBasisPoints()).isEqualTo(500);
        type(KeyCode.DELETE);
        assertThat(lines()).isEmpty();
    }

    @Test
    void prescriptionPanelAppearsForH1AndSaveNamesWhatIsMissing() {
        assertThat(lookup("#prescriptionPanel").query().isVisible()).isFalse();
        services.customers().remember("9848012345", "Ravi Kumar");
        clickOn("#phoneField").write("9848012345").type(KeyCode.ENTER);
        write("MB0000002").type(KeyCode.ENTER);
        assertThat(lookup("#lines .rx-tag").queryLabeled().getText()).isEqualTo("Rx H1");
        assertThat(lookup(".expiry-soon").queryAll()).hasSize(1); // CF1 expires 03/27
        assertThat(lookup("#prescriptionPanel").query().isVisible()).isTrue();
        assertThat(lookup("#patientName").queryTextInputControl().getText()).isEqualTo("Ravi Kumar");
        assertThat(lookup("#patientAddress").query().isVisible()).isFalse();
        clickOn("#saveButton");
        assertThat(message()).isEqualTo("Missing: doctor name, doctor address");
        assertThat(lookup("#messageLabel").query().getStyleClass()).contains("error");
        assertThat(lookup("#doctorName").query().getStyleClass()).contains("missing");
        assertThat(lookup("#doctorName").query().isFocused()).isTrue();
        write("Dr. Rao");
        clickOn("#doctorAddress").write("MG Road");
        clickOn("#saveButton");
        assertThat(message()).isEqualTo("Saved bill 26-27/000001");
        assertThat(fake.receipts).extracting(Bill::billNo).containsExactly("26-27/000001");
        assertThat(lines()).isEmpty();
        assertThat(lookup("#phoneField").query().isFocused()).isTrue();
    }

    @Test
    void printingFailureStillSavesTheBill() {
        fake.failWith("Printer 'X' not found");
        clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER).type(KeyCode.F10);
        assertThat(message()).isEqualTo("Saved bill 26-27/000001. Printing failed: Printer 'X' not found");
        assertThat(services.bills().findByNumber("26-27/000001")).isPresent();
    }

    @Test
    void onlyExpiredStockIsExplained() {
        Product old = TestData.product("OLDMED 5 TAB", "Oldmedicine");
        services.products().save(old);
        services.search().upsert(old);
        TestData.batch(services.batches(), old, "O1", "2026-11", 1000, 10);
        clickOn("#scanField").write("oldmed").type(KeyCode.ENTER).type(KeyCode.ENTER);
        assertThat(message()).isEqualTo("Only expired stock (Exp 11/26)");
    }

    @Test
    void severalOpenBillsKeepTheirOwnItemsAndShareStock() {
        clickOn("#scanField").write("MB0000003").type(KeyCode.ENTER); // COFREX SY1 has 5
        type(KeyCode.F4);
        write("5").type(KeyCode.ENTER); // bill 1 holds all 5
        type(KeyCode.F2);
        assertThat(openBills()).containsExactly("1. Walk-in  ₹575.00", "2. Walk-in  ₹0.00");
        assertThat(lookup("#phoneField").query().isFocused()).isTrue();
        type(KeyCode.ENTER).write("MB0000003").type(KeyCode.ENTER);
        assertThat(message()).isEqualTo("Out of stock (5 on other open bills)");
        write("MB0000001").type(KeyCode.ENTER); // DOLO on bill 2
        clickOn(lookup(".bill-chip").nth(0).queryAs(Node.class));
        assertThat(lines()).extracting(BillLine::productName).containsExactly("COFREX SYRUP 100ML");
        type(KeyCode.F10);
        assertThat(message()).isEqualTo("Saved bill 26-27/000001");
        assertThat(openBills()).containsExactly("1. Walk-in  ₹27.00");
        assertThat(lines()).extracting(BillLine::productName).containsExactly("DOLO 650 TAB");
    }

    @Test
    void closingABillFromItsTab() {
        clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
        clickOn("#newBillButton");
        clickOn(lookup(".bill-chip-close").nth(1).queryButton()); // empty: closes without asking
        assertThat(openBills()).containsExactly("1. Walk-in  ₹27.00");
        clickOn(lookup(".bill-chip-close").nth(0).queryButton());
        clickOn("OK"); // "Discard this bill?"
        assertThat(openBills()).containsExactly("1. Walk-in  ₹0.00");
    }

    @Test
    void openBillsUntouchedForAnHourAreRemoved() {
        clickOn("#scanField").write("MB0000001").type(KeyCode.ENTER);
        type(KeyCode.F2).type(KeyCode.ENTER).write("MB0000003").type(KeyCode.ENTER);
        clock.advance(Duration.ofMinutes(61));
        interact(pane::removeIdleBills);
        assertThat(message()).isEqualTo("Removed 2 open bills untouched for 60 minutes");
        assertThat(openBills()).containsExactly("1. Walk-in  ₹0.00");
        assertThat(lines()).isEmpty();
    }

    @Test
    void sixLinesFitOnACounterScreenWithoutScrolling() {
        for (String name : List.of("EXTRA ONE TAB", "EXTRA TWO TAB")) {
            Product p = TestData.product(name, "Testine");
            services.products().save(p);
            services.search().upsert(p);
            TestData.batch(services.batches(), p, name.substring(6, 9), "2027-06", 1000, 50);
        }
        clickOn("#scanField");
        for (String code : List.of("MB0000001", "MB0000002", "MB0000003", "MB0000004")) { // MP1 is Schedule X
            write(code).type(KeyCode.ENTER);
        }
        write("extra one").type(KeyCode.ENTER).type(KeyCode.ENTER);
        write("extra two").type(KeyCode.ENTER).type(KeyCode.ENTER);
        assertThat(lines()).hasSize(6);
        assertThat(lookup("#lines .scroll-bar:vertical").<Node>queryAll()).noneMatch(Node::isVisible);
        Node save = lookup("#saveButton").query();
        assertThat(save.localToScene(save.getBoundsInLocal()).getMaxY()).isLessThanOrEqualTo(768);
    }

    /** CEFIX 10 packs comes to \u20b91,090.00; DOLO 1 pack goes under it. */
    private void addThousandRupeeLine() {
        services.batches().addUnits(services.batches().findByShortCode("MB0000002").orElseThrow().id(), 100);
        clickOn("#phoneField").type(KeyCode.ENTER);
        write("cefix").type(KeyCode.ENTER).write("10").type(KeyCode.ENTER);
        write("dolo").type(KeyCode.ENTER).type(KeyCode.ENTER);
    }

    /**
     * Text and controls under the node that are cut: drawn shorter than their text ("full -> drawn"), running past
     * the edge of their table cell ("full past edge"), or typed text wider than its box ("full doesn't fit").
     * Item names and their second line may be cut; the Rx tag beside them may not.
     */
    private List<String> cutIn(String selector) {
        WaitForAsyncUtils.waitForFxEvents();
        List<String> cut = new ArrayList<>();
        interact(() -> walk(lookup(selector).query(), null, false, cut));
        return cut;
    }

    private static void walk(Node node, Bounds cell, boolean inItem, List<String> cut) {
        if (!node.isVisible()) {
            return;
        }
        if (node instanceof TableCell<?, ?> c && c.getTableColumn() != null) {
            inItem = "Item".equals(c.getTableColumn().getText());
            cell = c.localToScene(c.getLayoutBounds());
        }
        boolean checked = !inItem || node.getStyleClass().contains("rx-tag");
        if (checked && node instanceof Labeled l && l.getText() != null && !l.getText().isEmpty()
                && l.lookup(".text") instanceof Text drawn && !drawn.getText().equals(l.getText())) {
            cut.add(l.getText() + " -> " + drawn.getText());
        }
        if (node instanceof TextInputControl field && !field.getText().isEmpty()) {
            Text text = new Text(field.getText());
            text.setFont(field.getFont());
            double room = field.getWidth() - field.snappedLeftInset() - field.snappedRightInset();
            if (text.getLayoutBounds().getWidth() > room + 0.5) {
                cut.add(field.getText() + " doesn't fit");
            }
        }
        if (checked && cell != null && node instanceof Control control && !(control instanceof TableCell)) {
            Bounds own = control.localToScene(control.getLayoutBounds());
            if (own.getMinX() < cell.getMinX() - 0.5 || own.getMaxX() > cell.getMaxX() + 0.5) {
                cut.add((control instanceof Labeled l ? l.getText() : control.getStyleClass().toString())
                        + " past edge");
            }
        }
        if (node instanceof Parent parent) {
            Bounds inCell = cell;
            boolean item = inItem;
            parent.getChildrenUnmodifiable().forEach(child -> walk(child, inCell, item, cut));
        }
    }

    @Test
    void amountsOverAThousandAreDrawnWhole() {
        addThousandRupeeLine();
        assertThat(lines()).hasSize(2);
        assertThat(cutIn("#lines")).isEmpty();
        assertThat(cutIn(".customer-sheet")).isEmpty();
    }

    @Test
    void largeTextKeepsNumbersWholeAndSaveOnScreen() {
        services.customers().remember("9848012345", "Ravi Kumar");
        clickOn("#phoneField").write("9848012345").type(KeyCode.ENTER);
        addThousandRupeeLine();
        interact(() -> {
            Theme.apply(stage.getScene(), true);
            stage.setWidth(1226);   // beside the wider Large text rail on a 1366 x 768 screen
        });
        assertThat(cutIn("#lines")).isEmpty();
        assertThat(cutIn(".customer-sheet")).isEmpty();
        Node save = lookup("#saveNoPrintButton").query();
        assertThat(save.localToScene(save.getBoundsInLocal()).getMaxY())
                .isLessThanOrEqualTo(stage.getScene().getHeight());
    }

    @Test
    void medicineNamesAreWholeOnTheSeededBill() {
        interact(() -> stage.setWidth(1254));   // beside the rail on a 1366 x 768 screen
        clickOn("#phoneField").type(KeyCode.ENTER);
        write("dolo").type(KeyCode.ENTER).write("2").type(KeyCode.ENTER);
        write("cefix").type(KeyCode.ENTER).type(KeyCode.ENTER);
        write("cofrex").type(KeyCode.ENTER).type(KeyCode.ENTER);
        assertThat(lines()).hasSize(3);
        assertThat(ScreenChecks.cutIn(List.of(lookup("#lines").query()))).isEmpty();
    }

    @Test
    void lineControlsAreFingerSized() {
        addThousandRupeeLine();
        List<Node> controls = new ArrayList<>(lookup("#lines .button").queryAll());
        controls.addAll(lookup("#lines .line-qty").queryAll());
        assertThat(controls).hasSizeGreaterThanOrEqualTo(10)
                .allSatisfy(n -> assertThat(n.getLayoutBounds().getHeight()).isGreaterThanOrEqualTo(44));
    }

    @Test
    void phoneTypedWithoutEnterStillFindsTheName() {
        services.customers().remember("9848012345", "Ravi Kumar");
        clickOn("#phoneField").write("98480 12345");
        clickOn("#scanField");
        assertThat(lookup("#nameField").queryTextInputControl().getText()).isEqualTo("Ravi Kumar");
        assertThat(lookup("#returningLabel").query().isVisible()).isTrue();
        assertThat(lookup("#scanField").query().isFocused()).isTrue();
        write("dolo").type(KeyCode.ENTER).type(KeyCode.ENTER).type(KeyCode.F10);
        assertThat(services.bills().billsOn(TestData.TODAY)).extracting(Bill::customerName)
                .containsExactly("Ravi Kumar");
        assertThat(services.customers().nameFor("9848012345")).contains("Ravi Kumar");
    }
}
