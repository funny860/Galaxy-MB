package com.medbilling.core.print;

import static com.medbilling.core.TestData.COFREX;
import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillCalculator;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.billing.PaymentMode;
import com.medbilling.core.billing.Prescription;
import com.medbilling.core.money.Money;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.stock.Batch;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReceiptFormatterTest {
    private static final ShopProfile SHOP = new ShopProfile("SAI MEDICALS", "12 MG Road, Hyderabad", "9800000000",
            "36ABCDE1234F1Z5", "20B/123 21B/124", "TVS RP3160", 32, "TSC TE244");

    private static Bill bill(Prescription prescription, String phone, String name) {
        Batch dl1 = new Batch(UUID.randomUUID(), "MB0000001", DOLO.id(), "DL1", YearMonth.of(2027, 8),
                Money.ofPaise(3020), Money.ZERO, 100);
        Batch sy1 = new Batch(UUID.randomUUID(), "MB0000002", COFREX.id(), "SY1", YearMonth.of(2027, 1),
                Money.ofPaise(11500), Money.ZERO, 100);
        List<BillLine> lines = List.of(BillLine.of(DOLO, dl1, 20), BillLine.of(COFREX, sy1, 1).withDiscount(1000));
        return new Bill(UUID.randomUUID(), "26-27/000001", LocalDateTime.of(2026, 12, 17, 14, 0), phone, name,
                prescription, lines, BillCalculator.calculate(lines), false);
    }

    private static Bill cancelledCopyOf(Bill b) {
        return new Bill(b.id(), b.billNo(), b.createdAt(), b.customerPhone(), b.customerName(), b.prescription(),
                b.lines(), b.totals(), true);
    }

    @Test
    void formatsTheBillToTheReceiptWidth() {
        Bill bill = bill(Prescription.NONE, "", "");
        List<String> out = ReceiptFormatter.format(bill, SHOP);
        assertThat(out).startsWith("          SAI MEDICALS");
        assertThat(out).contains("-".repeat(32), "Bill: 26-27/000001", "Date: 17-12-2026 14:00",
                "DOLO 650 TAB", "  DL1 08/27 2x10" + " ".repeat(11) + "54.36",
                "COFREX SYRUP 100ML", "  SY1 01/27 1 PCS" + " ".repeat(9) + "103.50",
                "Gross" + " ".repeat(21) + "175.40", "Discount" + " ".repeat(18) + "-17.54",
                "Round off" + " ".repeat(19) + "0.14", "TOTAL Rs." + " ".repeat(17) + "158.00",
                "GST 5% Tx 51.77 C 1.29 S 1.30", "GST 18% Tx 87.71 C 7.89 S 7.90");
        assertThat(out.get(out.size() - 1)).isEqualTo("   Thank you. Get well soon!");
        assertThat(out).allMatch(l -> l.length() <= 32);
        assertThat(out).allMatch(l -> !l.endsWith(" "));
        assertThat(out).noneMatch(l -> l.startsWith("Customer:") || l.startsWith("Patient:"));
        assertThat(ReceiptFormatter.format(cancelledCopyOf(bill), SHOP)).contains("        ** CANCELLED **");
    }

    @Test
    void showsCustomerAndPrescription() {
        Bill bill = bill(new Prescription("Ravi Kumar", "", "Dr. Rao", "MG Road"), "9848012345", "Ravi Kumar");
        assertThat(ReceiptFormatter.format(bill, SHOP))
                .contains("Customer: Ravi Kumar 9848012345", "Patient: Ravi Kumar", "Dr: Dr. Rao");
    }

    @Test
    void saysHowItWasPaidAndWhoBilledIt() {
        Bill b = bill(Prescription.NONE, "", "");
        List<String> cash = ReceiptFormatter.format(b, SHOP);
        assertThat(cash.get(cash.indexOf("TOTAL Rs." + " ".repeat(17) + "158.00") + 1)).isEqualTo("Paid by Cash");
        assertThat(cash).noneMatch(l -> l.startsWith("Billed by"));
        Bill upi = new Bill(b.id(), b.billNo(), b.createdAt(), b.customerPhone(), b.customerName(), b.prescription(),
                b.lines(), b.totals(), false, PaymentMode.UPI, "Asha");
        assertThat(ReceiptFormatter.format(upi, SHOP)).contains("Paid by UPI", "Billed by Asha");
    }

    @Test
    void skipsBlankShopDetails() {
        List<String> out = ReceiptFormatter.format(bill(Prescription.NONE, "", ""), ShopProfile.defaults());
        assertThat(out.get(1)).isEqualTo("-".repeat(48));
        assertThat(out).allMatch(l -> l.length() <= 48);
    }
}
