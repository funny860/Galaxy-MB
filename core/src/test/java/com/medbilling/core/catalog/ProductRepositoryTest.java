package com.medbilling.core.catalog;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.COFREX;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.medbilling.core.TestData;
import com.medbilling.core.db.Database;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.sync.ChangeLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ProductRepositoryTest {
    private final Database db = Database.inMemory();
    private final ProductRepository products = new ProductRepository(db, CLOCK);

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void savesFindsAndUpdates() {
        products.save(DOLO);
        assertThat(products.findById(DOLO.id())).contains(DOLO);
        assertThat(products.findByNameAndPack("Dolo-650  tab.", 10)).contains(DOLO);
        assertThat(products.findByNameAndPack("DOLO 650 TAB", 15)).isEmpty();
        products.save(DOLO.withGenericName("Paracetamol IP"));
        assertThat(products.findAll()).extracting(Product::genericName).containsExactly("Paracetamol IP");
    }

    @Test
    void namesAreNormalizedForMatching() {
        assertThat(Names.normalize("Dolo-650  Tab.")).isEqualTo("dolo 650 tab");
    }

    @Test
    void withersChangeOneField() {
        assertThat(DOLO.withSchedule(Schedule.H).schedule()).isEqualTo(Schedule.H);
        assertThat(DOLO.withDefaultDiscount(500).defaultDiscountBasisPoints()).isEqualTo(500);
        assertThat(DOLO.withDefaultDiscount(500).name()).isEqualTo(DOLO.name());
    }

    private static Product edited(Product p, String generic, String maker, String hsn, int gst, Schedule schedule,
            int discount) {
        return new Product(p.id(), p.name(), generic, maker, hsn, gst, p.packSize(), p.unit(), schedule, discount);
    }

    @Test
    void editSavesTheDetailsAndLogsThem() {
        products.save(DOLO);
        Product saved = products.edit(edited(DOLO, " Paracetamol IP ", "Micro Labs Ltd", "3004", 1200, Schedule.H,
                1250));
        assertThat(saved.genericName()).isEqualTo("Paracetamol IP");
        assertThat(products.findById(DOLO.id())).contains(saved);
        assertThat(saved).extracting(Product::manufacturer, Product::hsn, Product::gstBasisPoints,
                Product::schedule, Product::defaultDiscountBasisPoints)
                .containsExactly("Micro Labs Ltd", "3004", 1200, Schedule.H, 1250);
        assertThat(new ChangeLog(db).after(0, 0, 10)).extracting(c -> c.kind()).containsExactly("product", "product");
    }

    @Test
    void editKeepsTheNameAndPackSize() {
        products.save(DOLO);
        Product renamed = new Product(DOLO.id(), "DOLO 650", "", "", "", 500, 10, "TAB", Schedule.NONE, 0);
        assertThatThrownBy(() -> products.edit(renamed))
                .hasMessage("The name and pack size can't be changed: invoices find the item by them");
        Product repacked = new Product(DOLO.id(), DOLO.name(), "", "", "", 500, 15, "TAB", Schedule.NONE, 0);
        assertThatThrownBy(() -> products.edit(repacked))
                .hasMessage("The name and pack size can't be changed: invoices find the item by them");
        assertThat(products.findById(DOLO.id())).contains(DOLO);
    }

    @Test
    void editRefusesDetailsThatCannotBeRight() {
        products.save(DOLO);
        assertThatThrownBy(() -> products.edit(edited(DOLO, "", "", "", 4500, Schedule.NONE, 0)))
                .hasMessage("GST must be between 0% and 40%");
        assertThatThrownBy(() -> products.edit(edited(DOLO, "", "", "30A4", 500, Schedule.NONE, 0)))
                .hasMessage("HSN is 4 to 8 digits, or leave it empty");
        assertThatThrownBy(() -> products.edit(edited(DOLO, "", "", "", 500, Schedule.NONE, 10_001)))
                .hasMessage("Discount must be between 0% and 100%");
        assertThat(products.findById(DOLO.id())).contains(DOLO);
    }

    @Test
    void editWithNothingChangedLogsNothing() {
        products.save(DOLO);
        products.edit(DOLO);
        assertThat(new ChangeLog(db).after(0, 0, 10)).hasSize(1);
    }

    @Test
    void listsItemsWithStockAndFindsTheOnesToLookAt() {
        try (Database shop = TestData.seededDb()) {   // DOLO 140, CEFIX 50, COFREX 5, METHYLPHEN 30
            ProductRepository repo = new ProductRepository(shop, CLOCK);
            BatchRepository batches = new BatchRepository(shop, CLOCK);
            TestData.batch(batches, DOLO, "DL0", "2026-11", 3020, 20);          // expired last month, 20 left
            TestData.batch(batches, COFREX, "SY0", "2026-10", 11500, 0);        // expired, none left
            batches.removeUnits(batches.findByShortCode("MB0000003").orElseThrow().id(), 5);
            batches.addUnits(batches.findByShortCode("MB0000003").orElseThrow().id(), -3);   // COFREX at -3
            TestData.batch(batches, TestData.CEFIX, "CF2", "2026-12", 10900, 10);   // expires this month: sellable

            assertThat(repo.list(ItemFilter.ALL, TODAY))
                    .extracting(l -> l.product().name(), ItemListing::unitsInStock, ItemListing::belowZero,
                            ItemListing::expiredWithStock)
                    .containsExactly(tuple("CEFIX 200 TAB", 60, false, false),
                            tuple("COFREX SYRUP 100ML", -3, true, false),
                            tuple("DOLO 650 TAB", 160, false, true),
                            tuple("METHYLPHEN 10 TAB", 30, false, false));
            assertThat(repo.list(ItemFilter.BELOW_ZERO, TODAY)).extracting(l -> l.product().name())
                    .containsExactly("COFREX SYRUP 100ML");
            assertThat(repo.list(ItemFilter.EXPIRED_WITH_STOCK, TODAY)).extracting(l -> l.product().name())
                    .containsExactly("DOLO 650 TAB");
        }
    }
}
