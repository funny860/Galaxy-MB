package com.medbilling.desktop;

import com.medbilling.core.billing.BillService;
import com.medbilling.core.billing.DraftBook;
import com.medbilling.core.catalog.BarcodeRepository;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.print.PrintGateway;
import com.medbilling.core.register.ScheduleRegister;
import com.medbilling.core.scan.ScanResolver;
import com.medbilling.core.search.ProductSearch;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.staff.Session;
import com.medbilling.core.staff.StaffRepository;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stockin.StockInService;
import com.medbilling.core.sync.ChangeApplier;
import com.medbilling.core.sync.ChangeLog;
import java.time.Clock;
import java.util.concurrent.Executor;

/** Everything the screens use, wired once. */
public record Services(Database db, Clock clock, ProductRepository products, BarcodeRepository barcodes,
        BatchRepository batches, CustomerRepository customers, ProductSearch search, ScanResolver scanner,
        StockInService stockIn, BillService bills, DraftBook drafts, ScheduleRegister register,
        SettingsRepository settings, PrintGateway printing, Executor background, ChangeLog changes,
        ChangeApplier applier, Session session) {

    public static Services create(Database db, Clock clock, PrintGateway printing, Executor background) {
        ProductRepository products = new ProductRepository(db, clock);
        BarcodeRepository barcodes = new BarcodeRepository(db, clock);
        BatchRepository batches = new BatchRepository(db, clock);
        CustomerRepository customers = new CustomerRepository(db, clock);
        ProductSearch search = new ProductSearch(products.findAll());
        return new Services(db, clock, products, barcodes, batches, customers, search,
                new ScanResolver(barcodes, batches), new StockInService(db, products, batches, search, clock),
                new BillService(db, batches, customers, clock), new DraftBook(db, products, batches, clock),
                new ScheduleRegister(db), new SettingsRepository(db, clock), printing, background, new ChangeLog(db),
                new ChangeApplier(db, search), new Session(new StaffRepository(db, clock)));
    }
}
