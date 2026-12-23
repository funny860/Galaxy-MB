package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.medbilling.core.TestData;
import com.medbilling.core.print.StickerJob;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.ShopProfile;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.util.WaitForAsyncUtils;

class StockInPaneTest extends ApplicationTest {
    static final String CSV = """
            Item Name,Pack,Batch No,Exp,Qty,MRP,GST %
            DOLO 650 TAB,1x10,DL1,08/27,10+2,30.20,5
            NEWMOX 500 CAP,10'S,NX1,05/27,4,95.50,5
            """;

    private final FakePrintGateway fake = new FakePrintGateway();
    private Services services;
    private StockInPane pane;
    private Stage stage;

    @TempDir
    Path dir;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        services = Services.create(TestData.seededDb(), TestData.CLOCK, fake, Runnable::run);
        Theme.loadFonts();
        pane = new StockInPane(services);
        Scene scene = new Scene(pane, 1278, 768);
        Theme.apply(scene, false);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void importAddsStockAndPrintsStickersOnlyForItemsWithoutBarcode() throws Exception {
        services.settings().save(new ShopProfile("SAI MEDICALS", "", "", "", "", "", 48, "TSC TE244"));
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-1");
        Path file = Files.writeString(dir.resolve("inv.csv"), CSV);
        interact(() -> pane.loadFile(file));
        assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(2);
        assertThat(lookup("#errorsList").queryListView().getItems()).isEmpty();
        clickOn("#importButton");
        assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Imported 2 items from INV-1");
        assertThat(services.batches().findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(260);
        assertThat(services.search().search("newmox", 5)).hasSize(1);
        clickOn("#printStickersButton");
        assertThat(fake.stickerJobs).extracting(j -> j.product().name(), StickerJob::copies)
                .containsExactly(tuple("NEWMOX 500 CAP", 4));
        assertThat(lookup("#stockInMessage").queryLabeled().getText())
                .isEqualTo("Sent 4 stickers to the label printer");
    }

    @Test
    void noStickerButtonWhenShopHasNoLabelPrinter() throws Exception { // default settings: no label printer
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-4");
        Path file = Files.writeString(dir.resolve("b.csv"), CSV);
        interact(() -> pane.loadFile(file));
        clickOn("#importButton");
        assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Imported 2 items from INV-4");
        assertThat(lookup("#printStickersButton").query().isVisible()).isFalse();
    }

    @Test
    void errorsBlockImport() throws Exception {
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-2");
        Path file = Files.writeString(dir.resolve("bad.csv"), CSV.replace("08/27", "13/27"));
        interact(() -> pane.loadFile(file));
        assertThat(lookup("#errorsList").queryListView().getItems())
                .containsExactly("Row 2: expiry '13/27' not understood");
        assertThat(lookup("#importButton").queryButton().isDisabled()).isTrue();
    }

    @Test
    void excelInvoiceImportsLikeCsv() throws Exception {
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-6");
        Path file = dir.resolve("inv.xlsx");
        try (Workbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            Sheet sh = wb.createSheet("Invoice");
            List<String> lines = CSV.lines().toList();
            for (int i = 0; i < lines.size(); i++) {
                Row r = sh.createRow(i);
                String[] cells = lines.get(i).split(",");
                for (int c = 0; c < cells.length; c++) {
                    r.createCell(c).setCellValue(cells[c]);
                }
            }
            wb.write(out);
        }
        interact(() -> pane.loadFile(file));
        assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(2);
        clickOn("#importButton");
        assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Imported 2 items from INV-6");
    }

    @Test
    void droppingAnInvoiceFileLoadsItAndOtherFilesAreRefused() throws Exception {
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-5");
        Path file = Files.writeString(dir.resolve("drop.csv"), CSV);
        assertThat(WaitForAsyncUtils.waitForAsyncFx(2000, () -> pane.dropFiles(List.of(file.toFile())))).isTrue();
        assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(2);
        Path photo = Files.writeString(dir.resolve("photo.jpg"), "x");
        assertThat(WaitForAsyncUtils.waitForAsyncFx(2000, () -> pane.dropFiles(List.of(photo.toFile())))).isFalse();
        assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Drop a CSV or Excel file");
    }

    @Test
    void blankDistributorIsReported() throws Exception {
        clickOn("#invoiceNoField").write("INV-3");
        Path file = Files.writeString(dir.resolve("a.csv"), CSV);
        interact(() -> pane.loadFile(file));
        assertThat(lookup("#errorsList").queryListView().getItems()).contains("Enter the distributor name");
    }

    @Test
    void scheduleReadsNoneLikeItemsDoes() throws Exception {
        Path file = Files.writeString(dir.resolve("s.csv"), CSV);
        interact(() -> pane.loadFile(file));
        assertThat(lookup("#previewTable .table-cell").queryAllAs(javafx.scene.control.Labeled.class))
                .extracting(javafx.scene.control.Labeled::getText)
                .contains("None").doesNotContain("NONE");
    }

    @Test
    void newItemDetailsCanBeSetBeforeImport() throws Exception {
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-7");
        Path file = Files.writeString(dir.resolve("c.csv"), CSV);
        interact(() -> pane.loadFile(file));
        interact(() -> pane.editNewItem(1, "Amoxicillin", com.medbilling.core.catalog.Schedule.H, "12.5"));
        clickOn("#distributorField").write(" Ltd"); // the preview is rebuilt; the edit stays
        clickOn("#importButton");
        var newmox = services.search().search("newmox", 1).get(0);
        assertThat(newmox.genericName()).isEqualTo("Amoxicillin");
        assertThat(newmox.schedule()).isEqualTo(com.medbilling.core.catalog.Schedule.H);
        assertThat(newmox.defaultDiscountBasisPoints()).isEqualTo(1250);
    }

    @Test
    void joinedCounterSendsStockInToTheMainCounter() {
        interact(() -> {
            services.settings().setCounter(2, CounterRole.JOINED);
            stage.getScene().setRoot(new StockInPane(services));
        });
        assertThat(lookup("#stockInMainOnly").queryLabeled().getText())
                .isEqualTo("Stock-in is done on the main counter. New stock reaches this counter within seconds.");
        assertThat(lookup("#importButton").tryQuery()).isEmpty();
    }

    /** The table's row showing item {@code index}: rows are not kept in order among the table's nodes. */
    private javafx.scene.Node row(String table, int index) {
        return lookup(table + " .table-row-cell").queryAll().stream()
                .filter(n -> n.isVisible() && ((javafx.scene.control.TableRow<?>) n).getIndex() == index)
                .findFirst().orElseThrow();
    }

    /** Types one invoice row into the form and adds it. */
    private void typeRow(String name, String pack, String batch, String expiry, String qty, String free, String mrp,
            String rate, String gst, String hsn) {
        fillRow(name, pack, batch, expiry, qty, free, mrp, rate, gst, hsn);
        clickOn("#addRowButton");
    }

    private void fillRow(String name, String pack, String batch, String expiry, String qty, String free, String mrp,
            String rate, String gst, String hsn) {
        String[][] fields = {{"#typedName", name}, {"#typedPack", pack}, {"#typedBatch", batch},
            {"#typedExpiry", expiry}, {"#typedQty", qty}, {"#typedFree", free}, {"#typedMrp", mrp},
            {"#typedRate", rate}, {"#typedGst", gst}, {"#typedHsn", hsn}};
        for (String[] f : fields) {
            interact(() -> lookup(f[0]).queryTextInputControl().setText(f[1]));
        }
    }

    @Test
    void aTypedBillGetsTheSameChecksAsAFileAndImports() {
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-8");
        clickOn("#typeBillButton");
        typeRow("DOLO 650 TAB", "1x10", "DL1", "13/27", "10", "2", "30.20", "", "5", "");
        assertThat(lookup("#typedRowMessage").queryLabeled().getText())
                .isEqualTo("Row 1: expiry '13/27' not understood");        // as errorsBlockImport shows for a file
        assertThat(lookup("#previewTable").queryTableView().getItems()).isEmpty();
        assertThat(lookup("#typedExpiry").queryTextInputControl().getText()).isEqualTo("13/27");   // kept to fix
        clickOn("#typedExpiry");
        interact(() -> lookup("#typedExpiry").queryTextInputControl().selectAll());
        write("08/27");
        clickOn("#addRowButton");
        assertThat(lookup("#typedRowMessage").queryLabeled().getText()).isEmpty();
        assertThat(lookup("#typedName").queryTextInputControl().getText()).isEmpty();          // ready for the next
        typeRow("NEWMOX 500 CAP", "10'S", "NX1", "05/27", "4", "", "95.50", "70", "5", "30042019");
        assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(2);
        assertThat(lookup("#errorsList").queryListView().getItems()).isEmpty();
        clickOn("#importButton");
        assertThat(lookup("#stockInMessage").queryLabeled().getText()).isEqualTo("Imported 2 items from INV-8");
        assertThat(services.batches().findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(260);
        assertThat(services.search().search("newmox", 5)).hasSize(1);
        assertThat(lookup("#previewTable").queryTableView().getItems()).isEmpty();
    }

    @Test
    void anEmptyTypedFormShowsNoError() {      // "No items found in the file" is for a file, not a form to fill
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-10");
        clickOn("#typeBillButton");
        assertThat(lookup("#errorsList").queryListView().getItems()).isEmpty();
        typeRow("DOLO 650 TAB", "1x10", "DL1", "08/27", "10", "", "30.20", "", "5", "");
        clickOn(row("#previewTable", 0));
        clickOn("#removeRowButton");
        assertThat(lookup("#errorsList").queryListView().getItems()).isEmpty();
        assertThat(lookup("#importButton").query().isDisabled()).isTrue();
    }

    @Test
    void aTypedRowCanBeRemovedAndTheFileCanStillBeUsed() throws Exception {
        clickOn("#distributorField").write("ABC Pharma");
        clickOn("#invoiceNoField").write("INV-9");
        clickOn("#typeBillButton");
        typeRow("DOLO 650 TAB", "1x10", "DL1", "08/27", "10", "", "30.20", "", "5", "");
        typeRow("DOLO 650 TAB", "1x10", "DL1", "09/27", "5", "", "30.20", "", "5", "");
        assertThat(lookup("#errorsList").queryListView().getItems())
                .containsExactly("Row 2: batch DL1 is already in stock with MRP 30.20 and Exp 08/27; this invoice "
                        + "says MRP 30.20 and Exp 09/27");
        javafx.scene.Node importButton = lookup("#importButton").query();     // the form and errors leave it on screen
        assertThat(importButton.localToScene(importButton.getBoundsInLocal()).getMaxY())
                .isLessThanOrEqualTo(stage.getScene().getHeight());
        clickOn(row("#previewTable", 1));
        clickOn("#removeRowButton");
        assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(1);
        assertThat(lookup("#errorsList").queryListView().getItems()).isEmpty();
        clickOn("#useFileButton");
        assertThat(lookup("#dropZone").query().isVisible()).isTrue();
        Path file = Files.writeString(dir.resolve("inv.csv"), CSV);
        interact(() -> pane.loadFile(file));
        assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(2);
        clickOn("#typeBillButton");                                      // the typed row is still there
        assertThat(lookup("#previewTable").queryTableView().getItems()).hasSize(1);
    }

    @Test
    void theTypedFormCutsNothingInLargeText() {
        interact(() -> {
            Theme.apply(stage.getScene(), true);
            stage.setWidth(1226);   // beside the wider Large text rail on a 1366 x 768 screen
        });
        clickOn("#typeBillButton");
        fillRow("NEWMOX 500 CAP", "10'S", "NX1", "05/27", "40+4", "10", "1095.50", "870.25", "12", "30042019");
        assertThat(ScreenChecks.cutIn(List.of(lookup("#typedForm").query()))).isEmpty();
        assertThat(new java.util.ArrayList<javafx.scene.Node>(lookup("#typedForm .text-field").queryAll())).hasSize(10)
                .allSatisfy(n -> assertThat(n.getLayoutBounds().getHeight()).isGreaterThanOrEqualTo(44));
        javafx.scene.Node importButton = lookup("#importButton").query();
        assertThat(importButton.localToScene(importButton.getBoundsInLocal()).getMaxY())
                .isLessThanOrEqualTo(stage.getScene().getHeight());
    }
}
