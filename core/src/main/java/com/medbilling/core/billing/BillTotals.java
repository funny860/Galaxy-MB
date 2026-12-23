package com.medbilling.core.billing;

import com.medbilling.core.money.Money;
import java.util.List;

/** Everything a bill adds up to. */
public record BillTotals(List<LineAmounts> lines, Money gross, Money discount, Money net, Money roundOff,
        Money payable, List<GstSlab> gstSlabs) {
    public BillTotals {
        lines = List.copyOf(lines);
        gstSlabs = List.copyOf(gstSlabs);
    }
}
