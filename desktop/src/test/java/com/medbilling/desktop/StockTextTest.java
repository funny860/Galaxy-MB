package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.catalog.Schedule;
import org.junit.jupiter.api.Test;

class StockTextTest {
    @Test
    void stockIsShownInPacksWithLooseUnitsAfter() {
        assertThat(StockText.packs(130, 10, "TAB")).isEqualTo("13 packs");
        assertThat(StockText.packs(10, 10, "TAB")).isEqualTo("1 pack");
        assertThat(StockText.packs(135, 10, "TAB")).isEqualTo("13 packs 5 TAB");
        assertThat(StockText.packs(5, 10, "TAB")).isEqualTo("5 TAB");
        assertThat(StockText.packs(0, 10, "TAB")).isEqualTo("0 packs");
        assertThat(StockText.packs(-15, 10, "TAB")).isEqualTo("-1 pack 5 TAB");
    }

    @Test
    void itemsSoldByThePieceKeepTheirUnit() {
        assertThat(StockText.packs(5, 1, "PCS")).isEqualTo("5 PCS");
        assertThat(StockText.packs(-3, 1, "BTL")).isEqualTo("-3 BTL");
    }

    @Test
    void noScheduleReadsNone() {
        assertThat(StockText.schedule(Schedule.NONE)).isEqualTo("None");
        assertThat(StockText.schedule(Schedule.H1)).isEqualTo("H1");
        assertThat(StockText.schedule(null)).isEmpty();
    }
}
