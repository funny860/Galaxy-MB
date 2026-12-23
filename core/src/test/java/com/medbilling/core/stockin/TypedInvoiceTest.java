package com.medbilling.core.stockin;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.search.ProductSearch;
import com.medbilling.core.stock.BatchRepository;
import java.io.StringReader;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TypedInvoiceTest {
    private static final TypedInvoice.Row DOLO = new TypedInvoice.Row("DOLO 650 TAB", "1x10", "DL1", "08/27", "10",
            "2", "30.20", "", "5", "");
    private static final TypedInvoice.Row NEWMOX = new TypedInvoice.Row("NEWMOX 500 CAP", "10'S", "NX1", "05/27",
            "4", "", "95.50", "70", "5", "30042019");

    private final Database db = TestData.seededDb();
    private final TypedInvoice typed = new TypedInvoice();

    @AfterEach
    void close() {
        db.close();
    }

    private static TypedInvoice.Row withExpiry(TypedInvoice.Row r, String expiry) {
        return new TypedInvoice.Row(r.name(), r.pack(), r.batch(), expiry, r.qty(), r.free(), r.mrp(), r.rate(),
                r.gst(), r.hsn());
    }

    @Test
    void aBadExpiryIsRefusedWithTheSameMessageAsInAFile() {
        Optional<RowError> error = typed.add(withExpiry(DOLO, "13/27"));
        assertThat(error.map(RowError::display)).contains("Row 1: expiry '13/27' not understood");
        ParsedInvoice file = InvoiceParser.parseCsv(new StringReader(
                "Item Name,Pack,Batch No,Exp,Qty,MRP,GST %\nDOLO 650 TAB,1x10,DL1,13/27,10+2,30.20,5\n"));
        assertThat(error.orElseThrow().message()).isEqualTo(file.errors().get(0).message());
        assertThat(typed.rows()).isEmpty();
    }

    @Test
    void otherMistakesReadAsInAFileToo() {
        assertThat(typed.add(new TypedInvoice.Row("DOLO 650 TAB", "1x10", "DL1", "08/27", "ten", "", "30.20", "",
                "5", "")).map(RowError::message)).contains("quantity 'ten' not understood");
        assertThat(typed.add(new TypedInvoice.Row("DOLO 650 TAB", "1x10", "DL1", "08/27", "10", "", "30.20", "",
                "", "")).map(RowError::message)).contains("GST '' not understood");
        assertThat(typed.add(new TypedInvoice.Row("DOLO 650 TAB", "1x10", "", "08/27", "10", "", "30.20", "", "5",
                "")).map(RowError::message)).contains("batch number is missing");
    }

    @Test
    void aRowNeedsAnItemNameAndABatch() {   // a file skips such rows; a typed one is told
        assertThat(typed.add(new TypedInvoice.Row(" ", "1x10", "DL1", "08/27", "10", "", "30.20", "", "5", ""))
                .map(RowError::display)).contains("Row 1: item name is missing");
        assertThat(typed.add(new TypedInvoice.Row("DOLO 650 TAB", "1x10", "", "", "10", "", "30.20", "", "5", ""))
                .map(RowError::display)).contains("Row 1: batch number and expiry are missing");
    }

    @Test
    void typedRowsAreNumberedFromOneAndImportLikeAFile() {
        assertThat(typed.add(DOLO)).isEmpty();
        assertThat(typed.add(NEWMOX)).isEmpty();
        ParsedInvoice parsed = typed.parsed();
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.rows()).extracting(InvoiceRow::rowNumber, InvoiceRow::name, InvoiceRow::packs,
                InvoiceRow::freePacks).containsExactly(org.assertj.core.groups.Tuple.tuple(1, "DOLO 650 TAB", 10, 2),
                org.assertj.core.groups.Tuple.tuple(2, "NEWMOX 500 CAP", 4, 0));

        ProductRepository products = new ProductRepository(db, CLOCK);
        BatchRepository batches = new BatchRepository(db, CLOCK);
        StockInService stockIn = new StockInService(db, products, batches, new ProductSearch(products.findAll()),
                CLOCK);
        StockInPreview preview = stockIn.preview("ABC Pharma", "INV-9", TODAY, parsed);
        assertThat(preview.canImport()).isTrue();
        stockIn.commit(preview);
        assertThat(batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(260);
        assertThat(products.findByNameAndPack("NEWMOX 500 CAP", 10).orElseThrow().hsn()).isEqualTo("30042019");
    }

    @Test
    void removingARowNumbersTheRestAgain() {
        typed.add(DOLO);
        typed.add(NEWMOX);
        typed.remove(1);
        assertThat(typed.parsed().rows()).extracting(InvoiceRow::rowNumber, InvoiceRow::name)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "NEWMOX 500 CAP"));
        typed.clear();
        assertThat(typed.rows()).isEmpty();
    }
}
