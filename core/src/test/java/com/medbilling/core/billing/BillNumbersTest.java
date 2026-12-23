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

    @Test
    void otherCountersCarryTheirNumber() {
        assertThat(BillNumbers.format("26-27", 1, 7)).isEqualTo("26-27/000007");
        assertThat(BillNumbers.format("26-27", 2, 1)).isEqualTo("26-27/C2-000001");
        assertThat(BillNumbers.counterOf("26-27/C2-000001")).isEqualTo(2);
        assertThat(BillNumbers.counterOf("26-27/C12-000001")).isEqualTo(12);
        assertThat(BillNumbers.counterOf("26-27/000001")).isEqualTo(1);
    }
}
