package com.medbilling.core.sync;

import static com.medbilling.core.TestData.TODAY;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.billing.BillService;
import com.medbilling.core.catalog.BarcodeRepository;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.search.ProductSearch;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.staff.StaffRepository;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stockin.InvoiceParser;
import com.medbilling.core.stockin.StockInPreview;
import com.medbilling.core.stockin.StockInService;
import java.io.StringReader;
import java.time.Clock;

/** One counter's whole data, in memory, for tests of counters talking to each other. */
public final class TestShop implements AutoCloseable {
    public static final String DOLO_CSV = "Item Name,Pack,Batch No,Exp,Qty,MRP,GST %\n"
            + "DOLO 650 TAB,1x10,DL1,08/27,10+2,30.20,5\n";

    public final Database db;
    public final ProductRepository products;
    public final BarcodeRepository barcodes;
    public final BatchRepository batches;
    public final CustomerRepository customers;
    public final ProductSearch search;
    public final StockInService stockIn;
    public final BillService bills;
    public final SettingsRepository settings;
    public final ChangeLog log;
    public final ChangeApplier applier;
    public final StaffRepository staff;
    private final Clock clock;

    /** A fresh in-memory counter: counter 1 is the main counter, any other number a joined one. */
    public TestShop(int counter, Clock clock) {
        this(Database.inMemory(), clock);
        settings.setCounter(counter, counter == 1 ? CounterRole.MAIN : CounterRole.JOINED);
    }

    /** A counter over an existing database, with whatever counter number it has stored. */
    public TestShop(Database db, Clock clock) {
        this.db = db;
        this.clock = clock;
        products = new ProductRepository(db, clock);
        barcodes = new BarcodeRepository(db, clock);
        batches = new BatchRepository(db, clock);
        customers = new CustomerRepository(db, clock);
        search = new ProductSearch(products.findAll());
        stockIn = new StockInService(db, products, batches, search, clock);
        bills = new BillService(db, batches, customers, clock);
        settings = new SettingsRepository(db, clock);
        log = new ChangeLog(db);
        applier = new ChangeApplier(db, search);
        staff = new StaffRepository(db, clock);
    }

    /** Imports the CSV as an invoice from ABC Pharma dated today. */
    public void importInvoice(String invoiceNo, String csv) {
        StockInPreview preview = stockIn.preview("ABC Pharma", invoiceNo, TODAY,
                InvoiceParser.parseCsv(new StringReader(csv)));
        if (!preview.canImport()) {
            throw new IllegalStateException("Invoice has errors: " + preview.errors());
        }
        stockIn.commit(preview);
    }

    public Bill sell(Product p, int units) {
        BillDraft draft = new BillDraft(batches, clock);
        draft.addProduct(p, units);
        return bills.finalizeBill(draft);
    }

    /** The item named DOLO 650 TAB. */
    public Product dolo() {
        return products.findAll().stream().filter(p -> p.name().equals("DOLO 650 TAB")).findFirst().orElseThrow();
    }

    /** Applies every change in {@code from}'s log to {@code to}, in order. */
    public static void ship(TestShop from, TestShop to) {
        for (Change change : from.log.after(0, 0, Integer.MAX_VALUE)) {
            to.applier.apply(change);
        }
    }

    @Override
    public void close() {
        db.close();
    }
}
