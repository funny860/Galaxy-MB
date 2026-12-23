package com.medbilling.core.print;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.billing.BillTotals;
import com.medbilling.core.billing.GstSlab;
import com.medbilling.core.billing.Prescription;
import com.medbilling.core.money.Money;
import com.medbilling.core.money.Percent;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stock.Quantity;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Lays a bill out as fixed-width lines for a thermal receipt. */
public final class ReceiptFormatter {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");

    private ReceiptFormatter() {
    }

    public static List<String> format(Bill bill, ShopProfile shop) {
        int w = shop.receiptWidth();
        List<String> out = new ArrayList<>();
        out.add(center(shop.name(), w));
        addCentred(out, shop.addressLine(), "", w);
        addCentred(out, shop.phone(), "Ph: ", w);
        addCentred(out, shop.gstin(), "GSTIN: ", w);
        addCentred(out, shop.drugLicence(), "DL: ", w);
        if (bill.cancelled()) {
            out.add(center("** CANCELLED **", w));
        }
        String dashes = "-".repeat(w);
        out.add(dashes);
        out.add(cut("Bill: " + bill.billNo(), w));
        out.add(cut("Date: " + bill.createdAt().format(DATE), w));
        String customer = (bill.customerName() + " " + bill.customerPhone()).strip();
        if (!customer.isEmpty()) {
            out.add(cut("Customer: " + customer, w));
        }
        Prescription p = bill.prescription();
        if (!p.patientName().isBlank()) {
            out.add(cut("Patient: " + p.patientName(), w));
        }
        if (!p.doctorName().isBlank()) {
            out.add(cut("Dr: " + p.doctorName(), w));
        }
        out.add(dashes);
        BillTotals totals = bill.totals();
        for (int i = 0; i < bill.lines().size(); i++) {
            BillLine line = bill.lines().get(i);
            out.add(cut(line.productName(), w));
            out.add(lr("  " + line.batchNo() + " " + Expiry.format(line.expiry()) + " "
                    + Quantity.display(line.units(), line.packSize(), line.unit()),
                    totals.lines().get(i).net().toPlainString(), w));
        }
        out.add(dashes);
        out.add(lr("Gross", totals.gross().toPlainString(), w));
        if (totals.discount().compareTo(Money.ZERO) > 0) {
            out.add(lr("Discount", "-" + totals.discount().toPlainString(), w));
        }
        if (!totals.roundOff().isZero()) {
            out.add(lr("Round off", totals.roundOff().toPlainString(), w));
        }
        out.add(lr("TOTAL Rs.", totals.payable().toPlainString(), w));
        out.add(cut("Paid by " + bill.paymentMode().label(), w));
        if (!bill.billedBy().isBlank()) {
            out.add(cut("Billed by " + bill.billedBy(), w));
        }
        out.add(dashes);
        for (GstSlab slab : totals.gstSlabs()) {
            out.add(cut("GST " + Percent.format(slab.gstBasisPoints()) + "% Tx " + slab.taxable().toPlainString()
                    + " C " + slab.cgst().toPlainString() + " S " + slab.sgst().toPlainString(), w));
        }
        out.add(center("Thank you. Get well soon!", w));
        return out;
    }

    private static void addCentred(List<String> out, String value, String label, int w) {
        if (value != null && !value.isBlank()) {
            out.add(center(label + value.strip(), w));
        }
    }

    public static String center(String s, int w) {
        String text = cut(s.strip(), w);
        return " ".repeat((w - text.length()) / 2) + text;
    }

    public static String lr(String left, String right, int w) {
        String l = cut(left, Math.max(0, w - right.length() - 1));
        return l + " ".repeat(Math.max(1, w - l.length() - right.length())) + right;
    }

    private static String cut(String s, int w) {
        return s.length() <= w ? s : s.substring(0, w);
    }
}
