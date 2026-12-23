package com.medbilling.core.sync;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.TestData.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.billing.BillService;
import com.medbilling.core.catalog.BarcodeRepository;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.search.ProductSearch;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stock.StockException;
import com.medbilling.core.stockin.InvoiceParser;
import com.medbilling.core.stockin.InvoiceParserTest;
import com.medbilling.core.stockin.StockInService;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ChangeLogTest {
    private final Database db = Database.inMemory();
    private final ProductRepository products = new ProductRepository(db, CLOCK);
    private final BarcodeRepository barcodes = new BarcodeRepository(db, CLOCK);
    private final CustomerRepository customers = new CustomerRepository(db, CLOCK);
    private final SettingsRepository settings = new SettingsRepository(db, CLOCK);
    private final BatchRepository batches = new BatchRepository(db, CLOCK);
    private final StockInService stockIn = new StockInService(db, products, batches, new ProductSearch(List.of()),
            CLOCK);
    private final BillService bills = new BillService(db, batches, customers, CLOCK);
    private final ChangeLog log = new ChangeLog(db);

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void everySharedWriteIsLogged() {
        products.save(DOLO);
        barcodes.link("8901234567890", DOLO.id());
        customers.remember("9848012345", "Ravi Kumar");
        settings.save(new ShopProfile("SAI MEDICALS", "", "", "", "", "TVS RP3160", 32, ""));
        stockIn.commit(stockIn.preview("ABC Pharma", "INV-1", TODAY,
                InvoiceParser.parseCsv(new StringReader(InvoiceParserTest.MESSY_CSV))));
        BillDraft d = new BillDraft(batches, CLOCK);
        d.addProduct(DOLO, 10);
        Bill bill = bills.finalizeBill(d);
        bills.cancel(bill.billNo());
        List<Change> all = log.after(0, 0, 100);
        assertThat(all).extracting(Change::kind).containsExactly(
                "product", "barcode", "customer", "setting", "product", "product", "purchase", "bill", "cancel");
        assertThat(all).extracting(Change::counter).containsOnly(1);
        assertThat(all.get(1).entity()).isEqualTo("8901234567890");
        assertThat(all.get(3).entity()).isEqualTo("shop.name");        // printer and width stay on this counter
        PurchaseChange purchase = Json.gson().fromJson(all.get(6).body(), PurchaseChange.class);
        assertThat(purchase.lines()).hasSize(3);
        assertThat(purchase.lines()).extracting(PurchaseChange.Line::units).containsExactly(120, 5, 30);
        assertThat(purchase.batches()).extracting(PurchaseChange.BatchIn::batchNo).containsExactly("DL1", "SY1", "CF1");
        assertThat(Json.gson().fromJson(all.get(7).body(), Bill.class)).isEqualTo(bill);
        assertThat(all.get(8).entity()).isEqualTo(bill.id().toString());
        assertThat(all.get(7).createdAt()).isEqualTo(bill.createdAt());
    }

    @Test
    void failedSaveLogsNothing() {
        products.save(DOLO);
        Batch b1 = batch(batches, DOLO, "B1", "2027-08", 3020, 20);
        BillDraft d = new BillDraft(batches, CLOCK);
        d.addProduct(DOLO, 20);
        batches.removeUnits(b1.id(), 15);
        long before = log.lastSeq();
        assertThatThrownBy(() -> bills.finalizeBill(d)).isInstanceOf(StockException.class);
        assertThat(log.lastSeq()).isEqualTo(before);
    }

    @Test
    void readingTheLogByCounter() {
        assertThat(log.lastSeq()).isZero();
        products.save(DOLO);
        customers.remember("9848012345", "Ravi");
        settings.setCounter(2, CounterRole.JOINED);                     // not shared: logs nothing
        customers.remember("9848011111", "Sita");
        assertThat(log.lastSeq()).isEqualTo(3);
        assertThat(log.after(0, 2, 100)).extracting(Change::entity)
                .containsExactly(DOLO.id().toString(), "9848012345");
        assertThat(log.after(1, 0, 1)).extracting(Change::entity).containsExactly("9848012345");
        assertThat(log.madeBy(2, 0, 100)).extracting(Change::entity).containsExactly("9848011111");
    }

    @Test
    void aRoundOfChangesStopsAtItsSizeButAlwaysCarriesOne() {
        for (String name : List.of("A", "B", "C")) {
            db.inTransaction(c -> {
                ChangeLog.record(c, TODAY.atTime(9, 0), "setting", name, ChangeLog.fields("blob", "x".repeat(1000)));
                return null;
            });
        }
        assertThat(log.pageMadeBy(1, 0, 500, 2500).changes()).extracting(Change::entity).containsExactly("A", "B");
        assertThat(log.pageMadeBy(1, 0, 500, 2500).more()).isTrue();
        assertThat(log.pageMadeBy(1, 0, 500, 10).changes()).extracting(Change::entity).containsExactly("A");
        assertThat(log.pageMadeBy(1, 1, 500, 1_000_000).changes()).extracting(Change::entity)
                .containsExactly("B", "C");
        assertThat(log.pageMadeBy(1, 0, 3, 1_000_000).more()).isFalse();      // exactly a round's worth left
        assertThat(log.pageMadeBy(1, 0, 2, 1_000_000).more()).isTrue();
        assertThat(log.pageMadeBy(2, 0, 500, 2500).changes()).isEmpty();
        assertThat(log.pageAfter(0, 500, 2500).changes()).extracting(Change::entity).containsExactly("A", "B");
        assertThat(log.pageAfter(2, 500, 2500).changes()).extracting(Change::entity).containsExactly("C");
        assertThat(log.pageAfter(2, 500, 2500).more()).isFalse();
    }

    @Test
    void secondCounterNumbersItsOwnBills() {
        products.save(DOLO);
        batch(batches, DOLO, "B1", "2027-08", 3020, 30);
        settings.setCounter(2, CounterRole.JOINED);
        BillDraft d = new BillDraft(batches, CLOCK);
        d.addProduct(DOLO, 10);
        assertThat(bills.finalizeBill(d).billNo()).isEqualTo("26-27/C2-000001");
        BillDraft d2 = new BillDraft(batches, CLOCK);
        d2.addProduct(DOLO, 10);
        assertThat(bills.finalizeBill(d2).billNo()).isEqualTo("26-27/C2-000002");
    }
}
