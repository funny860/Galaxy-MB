package com.medbilling.core.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class BillNumbersTest {
    @Test
    void financialYearRunsAprilToMarch() {
        assertThat(BillNumbers.financialYear(LocalDate.of(2026, 12, 17))).isEqualTo("26-27");
        assertThat(BillNumbers.financialYear(LocalDate.of(2027, 3, 31))).isEqualTo("26-27");
        assertThat(BillNumbers.financialYear(LocalDate.of(2027, 4, 1))).isEqualTo("27-28");
    }

    @Test
    void formatsSixDigitSequence() {
        assertThat(BillNumbers.format("26-27", 1)).isEqualTo("26-27/000001");
    }
}
