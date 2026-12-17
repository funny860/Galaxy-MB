package com.medbilling.core.scan;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import org.junit.jupiter.api.Test;

class Gs1ParserTest {
    private static final String GTIN = "08901234567890";

    @Test
    void readsGtinBatchAndExpiryInAnyOrder() {
        assertThat(Gs1Parser.parse("01" + GTIN + "17270831" + "10DL1"))
                .contains(new Gs1Data(GTIN, "DL1", YearMonth.of(2027, 8)));
        assertThat(Gs1Parser.parse("01" + GTIN + "10DL1\u001D17270800"))
                .contains(new Gs1Data(GTIN, "DL1", YearMonth.of(2027, 8)));
        assertThat(Gs1Parser.parse("(01)" + GTIN + "(17)270831(10)DL1"))
                .contains(new Gs1Data(GTIN, "DL1", YearMonth.of(2027, 8)));
        assertThat(Gs1Parser.parse("01" + GTIN + "11250101" + "17270831"))
                .contains(new Gs1Data(GTIN, null, YearMonth.of(2027, 8)));
    }

    @Test
    void plainBarcodesAreNotGs1() {
        assertThat(Gs1Parser.parse("8901234567890")).isEmpty();
        assertThat(Gs1Parser.parse("01ABC")).isEmpty();
    }
}
