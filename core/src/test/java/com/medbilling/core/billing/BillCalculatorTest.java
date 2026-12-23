package com.medbilling.core.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.money.Money;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BillCalculatorTest {
    @Test
    void linesTotalsAndGstSlabs() {
        var dolo = line("DOLO 650 TAB", 3020, 10, 20, 500, 1000);
        var azi = line("AZITHRAL 500 TAB", 23700, 3, 1, 500, 1000);
        var syrup = line("COFREX SYRUP 100ML", 11500, 1, 1, 1800, 1000);
        BillTotals t = BillCalculator.calculate(List.of(dolo, azi, syrup));
        assertThat(t.lines()).containsExactly(
                new LineAmounts(p(6040), p(604), p(5436), p(5177), p(129), p(130)),
                new LineAmounts(p(7900), p(790), p(7110), p(6771), p(169), p(170)),
                new LineAmounts(p(11500), p(1150), p(10350), p(8771), p(789), p(790)));
        assertThat(List.of(t.gross(), t.discount(), t.net(), t.roundOff(), t.payable()))
                .containsExactly(p(25440), p(2544), p(22896), p(4), p(22900));
        assertThat(t.gstSlabs()).containsExactly(
                new GstSlab(500, p(11948), p(298), p(300)), new GstSlab(1800, p(8771), p(789), p(790)));
    }

    @Test
    void totalIsRoundedToTheNearestRupee() {   // 30.20 → 30.00, 125.50 → 126.00
        assertThat(BillCalculator.calculate(List.of(line("A", 3020, 10, 10, 500, 0))).roundOff()).isEqualTo(p(-20));
        assertThat(BillCalculator.calculate(List.of(line("B", 12550, 1, 1, 500, 0))).payable()).isEqualTo(p(12600));
    }

    @Test
    void emptyBillIsZero() {
        assertThat(BillCalculator.calculate(List.of()).payable()).isEqualTo(Money.ZERO);
    }

    private static Money p(long paise) {
        return Money.ofPaise(paise);
    }

    private static BillLine line(String name, long mrpPaise, int packSize, int units, int gstBp, int discountBp) {
        return new BillLine(UUID.randomUUID(), UUID.randomUUID(), name, "30049099", "B1", YearMonth.of(2027, 8), units,
                packSize, "TAB", Money.ofPaise(mrpPaise), gstBp, discountBp, Schedule.NONE);
    }
}
