package com.medbilling.core.report;

import com.medbilling.core.billing.GstSlab;
import com.medbilling.core.money.Percent;
import com.medbilling.core.print.ReceiptFormatter;
import com.medbilling.core.settings.ShopProfile;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Lays the day-end report out as fixed-width lines for the receipt printer. Nothing is cut: a label too long for
 * the paper wraps onto more lines, and every amount is printed whole.
 */
public final class DayEndPrint {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private DayEndPrint() {
    }

    public static List<String> format(DayEnd day, ShopProfile shop) {
        int w = shop.receiptWidth();
        String dashes = "-".repeat(w);
        List<String> out = new ArrayList<>();
        for (String line : wrap(shop.name().strip(), w)) {
            out.add(ReceiptFormatter.center(line, w));
        }
        out.add(ReceiptFormatter.center("Day end report", w));
        text(out, "Day: " + day.day().format(DATE), w);
        out.add(dashes);
        row(out, "Bills saved", Integer.toString(day.bills()), w);
        row(out, "Items at MRP", day.gross().toPlainString(), w);
        row(out, "Discount given", day.discount().isZero() ? "0.00" : "-" + day.discount().toPlainString(), w);
        row(out, "Round off", day.roundOff().toPlainString(), w);
        row(out, "Collected Rs.", day.collected().toPlainString(), w);
        if (!day.refunds().isEmpty()) {
            row(out, "Refunds Rs.", day.refundAmount().negate().toPlainString(), w);
            row(out, "Net collected Rs.", day.net().toPlainString(), w);
        }
        section(out, "By payment", day.byMode(), w);
        if (!day.refunds().isEmpty()) {
            out.add(dashes);
            text(out, "Refunds for earlier bills", w);
            for (DayEnd.Refund r : day.refunds()) {
                row(out, r.billNo(), r.amount().negate().toPlainString(), w);
                text(out, "  Made " + r.madeOn().format(DATE) + ", paid by " + r.mode().label(), w);
            }
            out.add(dashes);
            text(out, "Net by payment", w);
            for (DayEnd.Row r : day.netByMode()) {
                row(out, r.name(), r.amount().toPlainString(), w);
            }
        }
        section(out, "By counter", day.byCounter(), w);
        section(out, "By staff", day.byStaff(), w);
        if (!day.gst().isEmpty()) {
            out.add(dashes);
            text(out, "GST by slab", w);
            for (GstSlab s : day.gst()) {   // one slab over four lines: the figures never share a line
                text(out, "GST " + Percent.format(s.gstBasisPoints()) + "%", w);
                row(out, "  Taxable value", s.taxable().toPlainString(), w);
                row(out, "  CGST", s.cgst().toPlainString(), w);
                row(out, "  SGST", s.sgst().toPlainString(), w);
            }
        }
        if (!day.cancelled().isEmpty()) {
            out.add(dashes);
            text(out, "Cancelled, not in the totals", w);
            for (DayEnd.Row r : day.cancelled()) {
                row(out, r.name(), r.amount().toPlainString(), w);
            }
            row(out, "Cancelled (" + day.cancelled().size() + ")", day.cancelledAmount().toPlainString(), w);
        }
        out.add(dashes);
        return out;
    }

    private static void section(List<String> out, String title, List<DayEnd.Row> rows, int w) {
        if (rows.isEmpty()) {
            return;
        }
        out.add("-".repeat(w));
        text(out, title, w);
        for (DayEnd.Row r : rows) {
            row(out, r.name() + " (" + r.bills() + ")", r.amount().toPlainString(), w);
        }
    }

    /** A label with its amount at the right edge; a label too long to share the line wraps above the amount. */
    private static void row(List<String> out, String left, String right, int w) {
        if (left.length() + 1 + right.length() <= w) {
            out.add(ReceiptFormatter.lr(left, right, w));
            return;
        }
        List<String> lines = wrap(left, w);
        String last = lines.remove(lines.size() - 1);
        out.addAll(lines);
        if (last.length() + 1 + right.length() <= w) {
            out.add(ReceiptFormatter.lr(last, right, w));
        } else {
            out.add(last);
            out.add(" ".repeat(Math.max(0, w - right.length())) + right);
        }
    }

    private static void text(List<String> out, String s, int w) {
        out.addAll(wrap(s, w));
    }

    /** The text in lines of at most {@code w}, broken between words and keeping its indent. */
    static List<String> wrap(String s, int w) {
        int indent = 0;
        while (indent < s.length() && s.charAt(indent) == ' ') {
            indent++;
        }
        String pad = s.substring(0, indent);
        int room = Math.max(1, w - indent);
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : s.substring(indent).split(" +")) {
            while (word.length() > room) {   // a word longer than the paper is split
                if (line.length() > 0) {
                    lines.add(pad + line);
                    line.setLength(0);
                }
                lines.add(pad + word.substring(0, room));
                word = word.substring(room);
            }
            if (line.length() > 0 && line.length() + 1 + word.length() > room) {
                lines.add(pad + line);
                line.setLength(0);
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0 || lines.isEmpty()) {
            lines.add(pad + line);
        }
        return lines;
    }
}
