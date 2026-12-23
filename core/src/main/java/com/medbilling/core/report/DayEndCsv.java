package com.medbilling.core.report;

import com.medbilling.core.billing.GstSlab;
import com.medbilling.core.money.Percent;
import java.io.IOException;
import java.io.Writer;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

/** The day-end report as one CSV table, UTF-8 with a byte order mark so Excel shows ₹ and names right. */
public final class DayEndCsv {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final String[] HEADER = {"Section", "Name", "Bills", "Amount (\u20B9)", "Taxable value (\u20B9)",
        "CGST (\u20B9)", "SGST (\u20B9)"};

    private DayEndCsv() {
    }

    public static void write(DayEnd day, Writer out) throws IOException {
        out.write('\uFEFF');
        CSVPrinter csv = new CSVPrinter(out, CSVFormat.DEFAULT.builder().setHeader(HEADER).get());
        csv.printRecord("Day", day.day().format(DATE), "", "", "", "", "");
        csv.printRecord("Total", "Items at MRP", "", day.gross().toPlainString(), "", "", "");
        csv.printRecord("Total", "Discount given", "", day.discount().toPlainString(), "", "", "");
        csv.printRecord("Total", "Round off", "", day.roundOff().toPlainString(), "", "", "");
        csv.printRecord("Total", "Collected", day.bills(), day.collected().toPlainString(), "", "", "");
        csv.printRecord("Total", "Refunds for earlier bills", day.refunds().size(),
                day.refundAmount().negate().toPlainString(), "", "", "");
        csv.printRecord("Total", "Net collected", "", day.net().toPlainString(), "", "", "");
        rows(csv, "Payment", day.byMode());
        for (DayEnd.Refund r : day.refunds()) {
            csv.printRecord("Refund", r.billNo() + " (made " + r.madeOn().format(DATE) + ", " + r.mode().label() + ")",
                    1, r.amount().negate().toPlainString(), "", "", "");
        }
        if (!day.refunds().isEmpty()) {
            for (DayEnd.Row r : day.netByMode()) {
                csv.printRecord("Net by payment", r.name(), "", r.amount().toPlainString(), "", "", "");
            }
        }
        rows(csv, "Counter", day.byCounter());
        rows(csv, "Staff", day.byStaff());
        for (GstSlab s : day.gst()) {
            csv.printRecord("GST", Percent.format(s.gstBasisPoints()) + "%", "",
                    s.cgst().plus(s.sgst()).toPlainString(), s.taxable().toPlainString(), s.cgst().toPlainString(),
                    s.sgst().toPlainString());
        }
        rows(csv, "Cancelled", day.cancelled());
        csv.printRecord("Total", "Cancelled, not in the totals", day.cancelled().size(),
                day.cancelledAmount().toPlainString(), "", "", "");
        csv.flush();
    }

    private static void rows(CSVPrinter csv, String section, List<DayEnd.Row> rows) throws IOException {
        for (DayEnd.Row r : rows) {
            csv.printRecord(section, r.name(), r.bills(), r.amount().toPlainString(), "", "", "");
        }
    }
}
