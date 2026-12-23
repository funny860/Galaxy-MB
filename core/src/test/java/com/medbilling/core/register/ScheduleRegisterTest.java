package com.medbilling.core.register;

import static com.medbilling.core.TestData.CEFIX;
import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.METHYLPHEN;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.TestData.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.billing.BillService;
import com.medbilling.core.billing.Prescription;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.stock.BatchRepository;
import java.io.IOException;
import java.io.StringWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ScheduleRegisterTest {
    private final Database db = Database.inMemory();
    private final BatchRepository batches = new BatchRepository(db, CLOCK);
    private final BillService bills = new BillService(db, batches, new CustomerRepository(db, CLOCK), CLOCK);
    private final ScheduleRegister register = new ScheduleRegister(db);

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void listsRegisterDrugsOfLiveBillsAndWritesCsv() throws IOException {
        ProductRepository products = new ProductRepository(db, CLOCK);
        products.save(DOLO);
        products.save(CEFIX);
        products.save(METHYLPHEN);
        batch(batches, DOLO, "DL1", "2027-08", 3020, 100);
        batch(batches, CEFIX, "CF1", "2027-03", 10900, 100);
        batch(batches, METHYLPHEN, "MP1", "2027-05", 5000, 100);

        BillDraft one = new BillDraft(batches, CLOCK);
        one.addProduct(DOLO, 10);
        one.addProduct(CEFIX, 10);
        one.setPrescription(new Prescription("Ravi Kumar", "", "Dr. Rao", "MG Road, Hyderabad"));
        bills.finalizeBill(one);
        BillDraft two = new BillDraft(batches, CLOCK);
        two.addProduct(METHYLPHEN, 10);
        two.setPrescription(new Prescription("Sita Devi", "Ameerpet", "Dr. Iyer", "Banjara Hills"));
        bills.finalizeBill(two);
        BillDraft three = new BillDraft(batches, CLOCK);
        three.addProduct(CEFIX, 10);
        three.setPrescription(new Prescription("Anil", "", "Dr. Rao", "MG Road"));
        bills.cancel(bills.finalizeBill(three).billNo());

        var entries = register.entries(TODAY, TODAY);
        assertThat(entries).extracting(RegisterEntry::billNo, RegisterEntry::productName, RegisterEntry::quantity,
                RegisterEntry::schedule)
                .containsExactly(tuple("26-27/000001", "CEFIX 200 TAB", "1x10", Schedule.H1),
                        tuple("26-27/000002", "METHYLPHEN 10 TAB", "1x10", Schedule.X));
        var out = new StringWriter();
        ScheduleRegister.writeCsv(entries, out);
        assertThat(out.toString().split("\r\n")).containsExactly(
                "Date,Bill No,Drug,Batch,Quantity,Schedule,Patient,Patient Address,Doctor,Doctor Address",
                "17-12-2026,26-27/000001,CEFIX 200 TAB,CF1,1x10,H1,Ravi Kumar,,Dr. Rao,\"MG Road, Hyderabad\"",
                "17-12-2026,26-27/000002,METHYLPHEN 10 TAB,MP1,1x10,X,Sita Devi,Ameerpet,Dr. Iyer,Banjara Hills");
        assertThat(register.entries(TODAY.plusDays(1), TODAY.plusDays(2))).isEmpty();
    }
}
