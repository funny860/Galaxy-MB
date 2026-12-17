package com.medbilling.core.billing;

import static com.medbilling.core.money.Money.divideHalfUp;

import com.medbilling.core.money.Money;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Bill maths. Prices include GST; every division rounds half up. */
public final class BillCalculator {
    private BillCalculator() {
    }

    public static BillTotals calculate(List<BillLine> lines) {
        List<LineAmounts> amounts = new ArrayList<>();
        long gross = 0;
        long discount = 0;
        long net = 0;
        Map<Integer, long[]> slabs = new TreeMap<>();
        for (BillLine line : lines) {
            LineAmounts a = amounts(line);
            amounts.add(a);
            gross += a.gross().paise();
            discount += a.discount().paise();
            net += a.net().paise();
            long[] slab = slabs.computeIfAbsent(line.gstBasisPoints(), k -> new long[3]);
            slab[0] += a.taxable().paise();
            slab[1] += a.cgst().paise();
            slab[2] += a.sgst().paise();
        }
        long payable = net >= 0 ? divideHalfUp(net, 100) * 100 : -divideHalfUp(-net, 100) * 100;
        List<GstSlab> gstSlabs = new ArrayList<>();
        slabs.forEach((rate, s) -> gstSlabs.add(new GstSlab(rate, Money.ofPaise(s[0]), Money.ofPaise(s[1]),
                Money.ofPaise(s[2]))));
        return new BillTotals(amounts, Money.ofPaise(gross), Money.ofPaise(discount), Money.ofPaise(net),
                Money.ofPaise(payable - net), Money.ofPaise(payable), gstSlabs);
    }

    static LineAmounts amounts(BillLine line) {
        long gross = divideHalfUp(line.mrp().paise() * line.units(), line.packSize());
        long discount = divideHalfUp(gross * line.discountBasisPoints(), 10_000);
        long net = gross - discount;
        long taxable = divideHalfUp(net * 10_000, 10_000 + line.gstBasisPoints());
        long gst = net - taxable;
        long cgst = gst / 2;
        return new LineAmounts(Money.ofPaise(gross), Money.ofPaise(discount), Money.ofPaise(net),
                Money.ofPaise(taxable), Money.ofPaise(cgst), Money.ofPaise(gst - cgst));
    }
}
