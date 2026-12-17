package com.medbilling.core.catalog;

import static com.medbilling.core.TestData.CEFIX;
import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.db.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BarcodeRepositoryTest {
    private final Database db = Database.inMemory();
    private final BarcodeRepository codes = new BarcodeRepository(db, CLOCK);

    BarcodeRepositoryTest() {
        ProductRepository products = new ProductRepository(db, CLOCK);
        products.save(DOLO);
        products.save(CEFIX);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void linksAndRelinksCodes() {
        codes.link("8901234567890", DOLO.id());
        assertThat(codes.findProductId("8901234567890")).contains(DOLO.id());
        assertThat(codes.hasCode(DOLO.id())).isTrue();
        assertThat(codes.hasCode(CEFIX.id())).isFalse();
        codes.link("8901234567890", CEFIX.id());
        assertThat(codes.findProductId("8901234567890")).contains(CEFIX.id());
    }
}
