package com.medbilling.core.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExpiryTest {
    @Test
    void readsTheWaysDistributorsWriteExpiry() {
        for (String s : List.of("08/27", "8/27", "08-2027", "AUG-27", "Aug 2027", "2027-08", "31/08/2027", "31-08-2027")) {
            assertThat(Expiry.parse(s)).as(s).isEqualTo(YearMonth.of(2027, 8));
        }
        assertThatThrownBy(() -> Expiry.parse("13/27")).hasMessage("expiry '13/27' not understood");
    }

    @Test
    void readsFullMonthNamesAndDatesWithShortYears() {   // these used to stop the whole invoice
        for (String s : List.of("31/08/27", "31-08-27", "AUGUST 2027", "August-27", "Aug'27", "AUG.27")) {
            assertThat(Expiry.parse(s)).as(s).isEqualTo(YearMonth.of(2027, 8));
        }
        assertThat(Expiry.parse("SEPT-27")).isEqualTo(YearMonth.of(2027, 9));
        assertThat(Expiry.parse("June 2028")).isEqualTo(YearMonth.of(2028, 6));
        for (String bad : List.of("AU-27", "AUGUSTA 2027", "32/08/27", "31/13/27")) {
            assertThatThrownBy(() -> Expiry.parse(bad)).as(bad).hasMessage("expiry '" + bad + "' not understood");
        }
    }

    @Test
    void formatsAndChecksExpiry() {
        assertThat(Expiry.format(YearMonth.of(2027, 8))).isEqualTo("08/27");
        assertThat(Expiry.isExpired(YearMonth.of(2026, 11), LocalDate.of(2026, 12, 17))).isTrue();
        assertThat(Expiry.isExpired(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 17))).isFalse();
    }
}
