package com.medbilling.core.catalog;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.db.Database;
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
}
