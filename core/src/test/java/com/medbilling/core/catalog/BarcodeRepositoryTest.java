package com.medbilling.core.catalog;

import static com.medbilling.core.TestData.CEFIX;
import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import com.medbilling.core.sync.Change;
import com.medbilling.core.sync.ChangeLog;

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

    @Test
    void listsAnItemsCodesAndUnlinksOne() {
        codes.link("8901234567890", DOLO.id());
        codes.link("8901234567883", DOLO.id());
        codes.link("8900000000017", CEFIX.id());
        assertThat(codes.codesFor(DOLO.id())).containsExactly("8901234567883", "8901234567890");
        assertThat(codes.unlink("8901234567890")).isTrue();
        assertThat(codes.findProductId("8901234567890")).isEmpty();
        assertThat(codes.codesFor(DOLO.id())).containsExactly("8901234567883");
        assertThat(codes.unlink("8901234567890")).isFalse();             // already gone: nothing to log
        Change logged = new ChangeLog(db).after(0, 0, 100).stream()
                .filter(c -> c.kind().equals("barcode-unlink")).findFirst().orElseThrow();
        assertThat(new ChangeLog(db).after(0, 0, 100)).filteredOn(c -> c.kind().equals("barcode-unlink")).hasSize(1);
        assertThat(logged.entity()).isEqualTo("8901234567890");
        assertThat(JsonParser.parseString(logged.body()).getAsJsonObject().get("productId").getAsString())
                .isEqualTo(DOLO.id().toString());
    }
}
