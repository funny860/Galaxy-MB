package com.medbilling.core.report;

import com.medbilling.core.billing.GstSlab;
import com.medbilling.core.money.Percent;
import com.medbilling.core.print.ReceiptFormatter;
import com.medbilling.core.settings.ShopProfile;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Lays the day-end report out as fixed-width lines for the receipt printer. */
public final class DayEndPrint {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private DayEndPrint() {
    }

    public static List<String> format(DayEnd day, ShopProfile shop) {
        int w = shop.receiptWidth();
        String dashes = "-".repeat(w);
        List<String> out = new ArrayList<>();
        out.add(ReceiptFormatter.center(shop.name(), w));
        out.add(ReceiptFormatter.center("Day end report", w));
        out.add(cut("Day: " + day.day().format(DATE), w));
        out.add(dashes);
        out.add(lr("Bills saved", Integer.toString(day.bills()), w));
        out.add(lr("Items at MRP", day.gross().toPlainString(), w));
        out.add(lr("Discount given", day.discount().isZero() ? "0.00" : "-" + day.discount().toPlainString(), w));
        out.add(lr("Round off", day.roundOff().toPlainString(), w));
        out.add(lr("Collected Rs.", day.collected().toPlainString(), w));
        if (!day.refunds().isEmpty()) {
            out.add(lr("Refunds Rs.", day.refundAmount().negate().toPlainString(), w));
            out.add(lr("Net collected Rs.", day.net().toPlainString(), w));
        }
        section(out, "By payment", day.byMode(), w);
        if (!day.refunds().isEmpty()) {
            out.add(dashes);
            out.add(cut("Refunds for earlier bills", w));
            for (DayEnd.Refund r : day.refunds()) {
                out.add(lr(r.billNo(), r.amount().negate().toPlainString(), w));
                out.add(cut("  Made " + r.madeOn().format(DATE) + ", paid by " + r.mode().label(), w));
            }
            out.add(dashes);
            out.add("Net by payment");
            for (DayEnd.Row r : day.netByMode()) {
                out.add(lr(r.name(), r.amount().toPlainString(), w));
            }
        }
        section(out, "By counter", day.byCounter(), w);
        section(out, "By staff", day.byStaff(), w);
        if (!day.gst().isEmpty()) {
            out.add(dashes);
            out.add("GST by slab");
            for (GstSlab s : day.gst()) {
                out.add(cut("GST " + Percent.format(s.gstBasisPoints()) + "% Tx " + s.taxable().toPlainString()
                        + " C " + s.cgst().toPlainString() + " S " + s.sgst().toPlainString(), w));
            }
        }
        if (!day.cancelled().isEmpty()) {
            out.add(dashes);
            out.add(cut("Cancelled, not in the totals", w));
            for (DayEnd.Row r : day.cancelled()) {
                out.add(lr(r.name(), r.amount().toPlainString(), w));
            }
            out.add(lr("Cancelled (" + day.cancelled().size() + ")", day.cancelledAmount().toPlainString(), w));
        }
        out.add(dashes);
        return out;
    }

    private static void section(List<String> out, String title, List<DayEnd.Row> rows, int w) {
        if (rows.isEmpty()) {
            return;
        }
        out.add("-".repeat(w));
        out.add(title);
        for (DayEnd.Row r : rows) {
            out.add(lr(r.name() + " (" + r.bills() + ")", r.amount().toPlainString(), w));
        }
    }

    private static String lr(String left, String right, int w) {
        return ReceiptFormatter.lr(left, right, w);
    }

    private static String cut(String s, int w) {
        return s.length() <= w ? s : s.substring(0, w);
    }
}
