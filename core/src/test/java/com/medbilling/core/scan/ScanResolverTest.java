package com.medbilling.core.scan;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.batch;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.catalog.BarcodeRepository;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ScanResolverTest {
    private final Database db = Database.inMemory();
    private final BatchRepository batches = new BatchRepository(db, CLOCK);
    private final BarcodeRepository codes = new BarcodeRepository(db, CLOCK);
    private final ScanResolver resolver = new ScanResolver(codes, batches);
    private final Batch dl1;

    ScanResolverTest() {
        new ProductRepository(db, CLOCK).save(DOLO);
        dl1 = batch(batches, DOLO, "DL1", "2027-08", 3020, 100);
        codes.link("8901234567890", DOLO.id());
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void stickersBarcodesAndGs1Codes() {
        assertThat(resolver.resolve("MB0000001")).isEqualTo(new ScanResult.BatchHit(dl1.id()));
        assertThat(resolver.resolve("MB0000099")).isEqualTo(new ScanResult.Unknown("MB0000099"));
        assertThat(resolver.resolve(" 8901234567890 \n")).isEqualTo(new ScanResult.ProductHit(DOLO.id()));
        assertThat(resolver.resolve("0108901234567890" + "17270831" + "10DL1")).isEqualTo(new ScanResult.BatchHit(dl1.id()));
        assertThat(resolver.resolve("]d20108901234567890" + "17270831" + "10DL1"))
                .isEqualTo(new ScanResult.BatchHit(dl1.id()));
        assertThat(resolver.resolve("0108901234567890" + "10ZZ9")).isEqualTo(new ScanResult.ProductHit(DOLO.id()));
        assertThat(resolver.resolve("0109999999999999" + "10X1")).isEqualTo(new ScanResult.Unknown("09999999999999"));
        assertThat(resolver.resolve("1234567890123")).isEqualTo(new ScanResult.Unknown("1234567890123"));
    }

    @Test
    void gs1WithoutSeparatorFallsBackToProduct() {   // Review Focus 1
        assertThat(resolver.resolve("0108901234567890" + "10DL1" + "17270831"))
                .isEqualTo(new ScanResult.ProductHit(DOLO.id()));
    }

    @Test
    void looksLikeCode() {
        assertThat(ScanResolver.looksLikeCode("8901234567890")).isTrue();
        assertThat(ScanResolver.looksLikeCode("MB0000001")).isTrue();
        assertThat(ScanResolver.looksLikeCode("https://verify.example/q/123")).isTrue();
        assertThat(ScanResolver.looksLikeCode("dolo")).isFalse();
        assertThat(ScanResolver.looksLikeCode("dolo 650")).isFalse();
    }
}
