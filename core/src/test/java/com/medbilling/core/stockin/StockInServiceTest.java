package com.medbilling.core.stockin;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.TestData.batch;
import static com.medbilling.core.sync.TestShop.ship;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.medbilling.core.TestData.MutableClock;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.db.Database;
import com.medbilling.core.money.Money;
import com.medbilling.core.search.ProductSearch;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.sync.TestShop;
import java.io.StringReader;
import java.time.Duration;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class StockInServiceTest {
    private final Database db = Database.inMemory();
    private final ProductRepository products = new ProductRepository(db, CLOCK);
    private final BatchRepository batches = new BatchRepository(db, CLOCK);
    private final ProductSearch search;
    private final StockInService service;
    private final ParsedInvoice parsed = InvoiceParser.parseCsv(new StringReader(InvoiceParserTest.MESSY_CSV));

    StockInServiceTest() {
        products.save(DOLO);
        batch(batches, DOLO, "DL1", "2027-08", 3020, 20);
        search = new ProductSearch(products.findAll());
        service = new StockInService(db, products, batches, search, CLOCK);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void previewMatchesKnownItemsAndBatches() {
        var pv = service.preview("ABC Pharma", "INV-1", TODAY, parsed);
        assertThat(pv.errors()).isEmpty();
        assertThat(pv.canImport()).isTrue();
        assertThat(pv.lines()).extracting(l -> l.product().name(), PreviewLine::newProduct, l -> l.existingBatch() != null)
                .containsExactly(tuple("DOLO 650 TAB", false, true), tuple("COFREX SYRUP", true, false),
                        tuple("CEFIX 200 TAB", true, false));
    }

    @Test
    void commitAddsStockCreatesItemsAndMakesThemSearchable() {
        var pv = service.preview("ABC Pharma", "INV-1", TODAY, parsed);
        Product cefix = pv.lines().get(2).product();
        pv.replaceProduct(cefix.withGenericName("Cefixime").withSchedule(Schedule.H1).withDefaultDiscount(500));
        List<Batch> touched = service.commit(pv);
        assertThat(touched).extracting(Batch::batchNo, Batch::unitsInStock)
                .containsExactly(tuple("DL1", 140), tuple("SY1", 5), tuple("CF1", 30));
        assertThat(products.findByNameAndPack("CEFIX 200 TAB", 10).orElseThrow())
                .extracting(Product::schedule, Product::defaultDiscountBasisPoints).containsExactly(Schedule.H1, 500);
        assertThat(search.search("cofrex", 5)).extracting(Product::name).containsExactly("COFREX SYRUP");
    }

    @Test
    void sameInvoiceCannotBeImportedTwice() {
        service.commit(service.preview("ABC Pharma", "INV-1", TODAY, parsed));
        assertThat(service.preview("abc pharma ", "inv-1", TODAY, parsed).errors()).extracting(RowError::display)
                .containsExactly("Invoice INV-1 from ABC Pharma was already imported on 17-12-2026");
    }

    @Test
    void batchWithDifferentMrpIsAnError() {   // DL1 is in stock at MRP 30.20
        var pv = service.preview("ABC Pharma", "INV-2", TODAY,
                new ParsedInvoice(List.of(row(5, "DOLO 650 TAB", 10, "DL1", "2027-08", 1, 3200)), List.of()));
        assertThat(pv.errors()).extracting(RowError::display).containsExactly(
                "Row 5: batch DL1 is already in stock with MRP 30.20 and Exp 08/27; this invoice says MRP 32.00 and Exp 08/27");
    }

    @Test
    void sameNewItemOnTwoRowsBecomesOneItem() {
        var pv = service.preview("ABC Pharma", "INV-3", TODAY, new ParsedInvoice(List.of(
                row(2, "NEWMOX 500 CAP", 10, "NX1", "2027-05", 1, 9550),
                row(3, "NEWMOX 500 CAP", 10, "NX2", "2027-06", 1, 9550)), List.of()));
        assertThat(pv.lines().get(0).product().id()).isEqualTo(pv.lines().get(1).product().id());
        service.commit(pv);
        assertThat(products.findAll()).extracting(Product::name).containsOnlyOnce("NEWMOX 500 CAP");
    }

    @Test
    void existingItemOnlyTakesADiscountChange() {
        var pv = service.preview("ABC Pharma", "INV-4", TODAY, parsed);
        assertThatThrownBy(() -> pv.replaceProduct(DOLO.withSchedule(Schedule.H)))
                .hasMessage("Only the discount can be changed for an existing item");
        pv.replaceProduct(DOLO.withDefaultDiscount(1500));
        service.commit(pv);
        assertThat(products.findById(DOLO.id()).orElseThrow().defaultDiscountBasisPoints()).isEqualTo(1500);
    }

    @Test
    void missingDetailsAndErrorsBlockImport() {
        var pv = service.preview(" ", "", TODAY, new ParsedInvoice(List.of(), List.of()));
        assertThat(pv.errors()).extracting(RowError::display)
                .containsExactly("Enter the distributor name", "Enter the invoice number", "No items found in the file");
        assertThat(pv.canImport()).isFalse();
        assertThatThrownBy(() -> service.commit(pv)).hasMessage("Fix the errors before importing");
    }

    @Test
    void knownItemTakesTheInvoicesGstAndHsn() {   // a GST rate change reaches the item, and every counter
        InvoiceRow newRate = new InvoiceRow(2, "DOLO 650 TAB", "", 10, "TAB", "DL9", YearMonth.of(2028, 1), 1, 0,
                Money.ofPaise(3020), Money.ZERO, "30049011", 1200);
        InvoiceRow noHsn = new InvoiceRow(3, "DOLO 650 TAB", "", 10, "TAB", "DL9", YearMonth.of(2028, 1), 1, 0,
                Money.ofPaise(3020), Money.ZERO, "", 1200);
        var pv = service.preview("ABC Pharma", "INV-5", TODAY, new ParsedInvoice(List.of(newRate, noHsn), List.of()));
        assertThat(pv.errors()).isEmpty();
        assertThat(pv.lines()).extracting(l -> l.product().gstBasisPoints(), l -> l.product().hsn())
                .containsExactly(tuple(1200, "30049011"), tuple(1200, "30049011"));
        pv.replaceProduct(pv.lines().get(0).product().withDefaultDiscount(1500));
        service.commit(pv);
        assertThat(products.findById(DOLO.id()).orElseThrow()).extracting(Product::gstBasisPoints, Product::hsn,
                Product::defaultDiscountBasisPoints, Product::schedule).containsExactly(1200, "30049011", 1500,
                Schedule.NONE);
        assertThat(new com.medbilling.core.sync.ChangeLog(db).after(0, 0, 100))
                .extracting(com.medbilling.core.sync.Change::kind).contains("product");
    }

    @Test
    void anItemEditMadeAfterThePreviewStaysWhenTheInvoiceIsImported() {
        var pv = service.preview("ABC Pharma", "INV-6", TODAY, new ParsedInvoice(List.of(doloAt12()), List.of()));
        products.edit(new Product(DOLO.id(), DOLO.name(), "Paracetamol IP", "Micro Labs Ltd", DOLO.hsn(),
                DOLO.gstBasisPoints(), 10, "TAB", Schedule.H1, 1200));
        service.commit(pv);
        Product expected = new Product(DOLO.id(), DOLO.name(), "Paracetamol IP", "Micro Labs Ltd", "30049011", 1200,
                10, "TAB", Schedule.H1, 1200);
        assertThat(products.findById(DOLO.id()).orElseThrow()).isEqualTo(expected);
        assertThat(search.search("dolo", 5)).containsExactly(expected);
    }

    @Test
    void aDiscountTypedInThePreviewStillAppliesOverAnEditMadeMeanwhile() {
        var pv = service.preview("ABC Pharma", "INV-7", TODAY, new ParsedInvoice(List.of(doloAt12()), List.of()));
        pv.replaceProduct(pv.lines().get(0).product().withDefaultDiscount(1500));
        products.edit(DOLO.withSchedule(Schedule.H1).withDefaultDiscount(500));
        service.commit(pv);
        assertThat(products.findById(DOLO.id()).orElseThrow()).extracting(Product::schedule,
                Product::defaultDiscountBasisPoints, Product::gstBasisPoints, Product::hsn)
                .containsExactly(Schedule.H1, 1500, 1200, "30049011");
    }

    @Test
    void anItemEditFromAnotherCounterStaysOnEveryCounterAfterAnInvoiceImportedOnMain() {
        MutableClock clock = new MutableClock(CLOCK);
        try (TestShop main = new TestShop(1, clock); TestShop c2 = new TestShop(2, clock)) {
            main.importInvoice("INV-1", TestShop.DOLO_CSV);                // Dolo at GST 5%
            ship(main, c2);
            clock.advance(Duration.ofMinutes(1));
            StockInPreview pv = main.stockIn.preview("ABC Pharma", "INV-2", TODAY, InvoiceParser.parseCsv(
                    new StringReader("Item Name,Pack,Batch No,Exp,Qty,MRP,GST %\n"
                            + "DOLO 650 TAB,1x10,DL2,09/27,10,30.20,12\n")));
            clock.advance(Duration.ofMinutes(1));
            Product d = c2.dolo();
            c2.products.edit(new Product(d.id(), d.name(), "Paracetamol", d.manufacturer(), d.hsn(),
                    d.gstBasisPoints(), d.packSize(), d.unit(), Schedule.H1, 1000));
            ship(c2, main);
            clock.advance(Duration.ofMinutes(1));
            main.stockIn.commit(pv);
            ship(main, c2);
            ship(c2, main);
            for (TestShop shop : List.of(main, c2)) {
                assertThat(shop.dolo()).extracting(Product::schedule, Product::genericName,
                        Product::defaultDiscountBasisPoints, Product::gstBasisPoints)
                        .containsExactly(Schedule.H1, "Paracetamol", 1000, 1200);
            }
        }
    }

    private static InvoiceRow doloAt12() {   // stored at GST 5% with HSN 30049099
        return new InvoiceRow(2, "DOLO 650 TAB", "", 10, "TAB", "DL9", YearMonth.of(2028, 1), 1, 0,
                Money.ofPaise(3020), Money.ZERO, "30049011", 1200);
    }

    private static InvoiceRow row(int n, String name, int pack, String batch, String expiry, int packs, long mrpPaise) {
        String unit = name.contains("CAP") ? "CAP" : "TAB";
        return new InvoiceRow(n, name, "", pack, unit, batch, YearMonth.parse(expiry), packs, 0,
                Money.ofPaise(mrpPaise), Money.ZERO, "", 500);
    }
}
