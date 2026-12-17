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
}
