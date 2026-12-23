package com.medbilling.core.report;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.COFREX;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.billing.BillService;
import com.medbilling.core.billing.GstSlab;
import com.medbilling.core.billing.PaymentMode;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.money.Money;
import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.stock.BatchRepository;
import java.io.StringWriter;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DayEndTest {
    private static final ShopProfile SHOP = new ShopProfile("SAI MEDICALS", "", "", "", "", "", 32, "");

    private final Database db = TestData.seededDb();
    private final BatchRepository batches = new BatchRepository(db, CLOCK);
    private final SettingsRepository settings = new SettingsRepository(db, CLOCK);
    private final BillService bills = new BillService(db, batches, new CustomerRepository(db, CLOCK), CLOCK);
    private final Bill a;
    private final Bill b;
    private final Bill c;
    private final Bill cancelled;
    private final Bill fromCounter2;

    DayEndTest() {
        a = sell(DOLO, 20, PaymentMode.CASH, "Asha");
        b = sell(COFREX, 1, PaymentMode.UPI, "Ravi");
        c = sell(DOLO, 10, PaymentMode.UPI, "Asha");
        cancelled = sell(COFREX, 1, PaymentMode.CARD, "Ravi");
        bills.cancel(cancelled.billNo());
        settings.setCounter(2, CounterRole.JOINED);
        fromCounter2 = sell(COFREX, 2, PaymentMode.CASH, "");
        settings.setCounter(1, CounterRole.MAIN);
    }

    @AfterEach
    void close() {
        db.close();
    }

    private Bill sell(Product p, int units, PaymentMode mode, String by) {
        BillDraft d = new BillDraft(batches, CLOCK);
        d.addProduct(p, units);
        d.setPaymentMode(mode);
        return bills.finalizeBill(d, by);
    }

    private static Money payable(Bill... of) {
        return Stream.of(of).map(x -> x.totals().payable()).reduce(Money.ZERO, Money::plus);
    }

    private DayEnd today() {
        return DayEnd.from(bills, TODAY);
    }

    @Test
    void totalsByModeCounterAndStaffLeaveCancelledBillsOut() {
        DayEnd day = today();
        assertThat(day.bills()).isEqualTo(4);
        assertThat(day.collected()).isEqualTo(payable(a, b, c, fromCounter2));
        assertThat(day.byMode()).containsExactly(
                new DayEnd.Row("Cash", 2, payable(a, fromCounter2)),
                new DayEnd.Row("UPI", 2, payable(b, c)),
                new DayEnd.Row("Card", 0, Money.ZERO));
        assertThat(day.byCounter()).containsExactly(
                new DayEnd.Row("Main counter", 3, payable(a, b, c)),
                new DayEnd.Row("Counter 2", 1, payable(fromCounter2)));
        assertThat(day.byStaff()).containsExactly(
                new DayEnd.Row("Asha", 2, payable(a, c)),
                new DayEnd.Row("Ravi", 1, payable(b)),
                new DayEnd.Row("Not signed in", 1, payable(fromCounter2)));
        assertThat(day.cancelled()).containsExactly(new DayEnd.Row(cancelled.billNo(), 1, payable(cancelled)));
        assertThat(day.cancelledAmount()).isEqualTo(payable(cancelled));
    }

    /** A bill made yesterday, as the shop's clock read then. */
    private Bill sellYesterday(Product p, int units, PaymentMode mode) {
        Clock yesterday = Clock.offset(CLOCK, Duration.ofDays(-1));
        BatchRepository then = new BatchRepository(db, yesterday);
        BillDraft d = new BillDraft(then, yesterday);
        d.addProduct(p, units);
        d.setPaymentMode(mode);
        return new BillService(db, then, new CustomerRepository(db, yesterday), yesterday).finalizeBill(d, "Asha");
    }

    @Test
    void aBillCancelledOnALaterDayStaysInTheDayItWasMadeAndIsARefundOnTheDayOfTheCancel() {
        Bill old = sellYesterday(DOLO, 10, PaymentMode.CASH);
        DayEnd before = DayEnd.from(bills, TODAY.minusDays(1));
        assertThat(before.collected()).isEqualTo(payable(old));
        DayEnd todayBefore = today();

        bills.cancel(old.billNo());   // the customer brings it back today

        assertThat(DayEnd.from(bills, TODAY.minusDays(1)))
                .as("the day the bill was made, as it was banked").isEqualTo(before);
        DayEnd day = today();
        assertThat(day.collected()).as("today's sales").isEqualTo(todayBefore.collected());
        assertThat(day.cancelled()).isEqualTo(todayBefore.cancelled());
        assertThat(day.refunds()).containsExactly(
                new DayEnd.Refund(old.billNo(), TODAY.minusDays(1), PaymentMode.CASH, payable(old)));
        assertThat(day.refundAmount()).isEqualTo(payable(old));
        assertThat(day.net()).isEqualTo(payable(a, b, c, fromCounter2).minus(payable(old)));
        assertThat(day.netByMode()).containsExactly(
                new DayEnd.Row("Cash", 2, payable(a, fromCounter2).minus(payable(old))),
                new DayEnd.Row("UPI", 2, payable(b, c)),
                new DayEnd.Row("Card", 0, Money.ZERO));
        assertThat(DayEnd.from(bills, TODAY.plusDays(1)).refunds()).isEmpty();
    }

    @Test
    void aBillCancelledBeforeCancelTimesWereKeptStaysCancelledOnItsOwnDay() {
        Bill old = sellYesterday(DOLO, 10, PaymentMode.UPI);
        bills.cancel(old.billNo());
        db.inTransaction(x -> {
            try (var s = x.prepareStatement("UPDATE bills SET cancelled_at = NULL WHERE bill_no = ?")) {
                s.setString(1, old.billNo());
                return s.executeUpdate();
            }
        });
        DayEnd made = DayEnd.from(bills, TODAY.minusDays(1));
        assertThat(made.collected()).isEqualTo(Money.ZERO);
        assertThat(made.cancelled()).containsExactly(new DayEnd.Row(old.billNo(), 1, payable(old)));
        assertThat(made.refunds()).isEmpty();
        assertThat(today().refunds()).isEmpty();
        assertThat(today().net()).isEqualTo(today().collected());
    }

    @Test
    void printAndCsvShowTheRefundsAndWhatIsLeftToCollect() throws Exception {
        Bill old = sellYesterday(DOLO, 10, PaymentMode.CASH);
        bills.cancel(old.billNo());
        DayEnd day = today();
        String refund = "-" + payable(old).toPlainString();
        String netCash = payable(a, fromCounter2).minus(payable(old)).toPlainString();

        List<String> out = DayEndPrint.format(day, SHOP);
        assertThat(out).allMatch(l -> l.length() <= 32);
        assertThat(out).containsSubsequence(
                lr("Collected Rs.", payable(a, b, c, fromCounter2).toPlainString()),
                lr("Refunds Rs.", refund),
                lr("Net collected Rs.", day.net().toPlainString()),
                "By payment",
                "Refunds for earlier bills", lr(old.billNo(), refund), "  Made 16-12-2026, paid by Cash",
                "Net by payment", lr("Cash", netCash), lr("UPI", payable(b, c).toPlainString()), lr("Card", "0.00"));

        StringWriter csv = new StringWriter();
        DayEndCsv.write(day, csv);
        assertThat(csv.toString()).contains(
                "Refund,\"" + old.billNo() + " (made 16-12-2026, Cash)\",1," + refund + ",,,\r\n",
                "Total,Refunds for earlier bills,1," + refund + ",,,\r\n",
                "Total,Net collected,," + day.net().toPlainString() + ",,,\r\n",
                "Net by payment,Cash,," + netCash + ",,,\r\n");
    }

    @Test
    void gstBySlabAndDiscountAddUpTheSavedBills() {
        DayEnd day = today();
        List<Bill> kept = List.of(a, b, c, fromCounter2);
        Money doloTaxable = Money.ZERO;
        Money syrupTaxable = Money.ZERO;
        Money syrupGst = Money.ZERO;
        Money discount = Money.ZERO;
        for (Bill bill : kept) {
            discount = discount.plus(bill.totals().discount());
            for (GstSlab s : bill.totals().gstSlabs()) {
                if (s.gstBasisPoints() == 500) {
                    doloTaxable = doloTaxable.plus(s.taxable());
                } else {
                    syrupTaxable = syrupTaxable.plus(s.taxable());
                    syrupGst = syrupGst.plus(s.cgst()).plus(s.sgst());
                }
            }
        }
        assertThat(day.gst()).extracting(GstSlab::gstBasisPoints).containsExactly(500, 1800);
        assertThat(day.gst().get(0).taxable()).isEqualTo(doloTaxable);
        assertThat(day.gst().get(1).taxable()).isEqualTo(syrupTaxable);
        assertThat(day.gst().get(1).cgst().plus(day.gst().get(1).sgst())).isEqualTo(syrupGst);
        assertThat(day.discount()).isEqualTo(discount).isNotEqualTo(Money.ZERO);
        assertThat(day.gross().minus(day.discount()).plus(day.roundOff())).isEqualTo(day.collected());
    }

    @Test
    void aDayWithNoBillsStillListsEveryPaymentMode() {
        DayEnd day = DayEnd.from(bills, TODAY.minusDays(1));
        assertThat(day.bills()).isZero();
        assertThat(day.collected()).isEqualTo(Money.ZERO);
        assertThat(day.byMode()).extracting(DayEnd.Row::name).containsExactly("Cash", "UPI", "Card");
        assertThat(day.byStaff()).isEmpty();
        assertThat(day.cancelled()).isEmpty();
    }

    @Test
    void printsToTheReceiptWidth() {
        List<String> out = DayEndPrint.format(today(), SHOP);
        assertThat(out).allMatch(l -> l.length() <= 32).allMatch(l -> !l.endsWith(" "));
        assertThat(out).startsWith("          SAI MEDICALS", "         Day end report", "Day: 17-12-2026");
        assertThat(out).contains(
                lr("Bills saved", "4"),
                lr("Collected Rs.", payable(a, b, c, fromCounter2).toPlainString()),
                "By payment", lr("Cash (2)", payable(a, fromCounter2).toPlainString()), lr("Card (0)", "0.00"),
                "By counter", lr("Counter 2 (1)", payable(fromCounter2).toPlainString()),
                "By staff", lr("Asha (2)", payable(a, c).toPlainString()),
                "Cancelled, not in the totals", lr(cancelled.billNo(), payable(cancelled).toPlainString()));
        assertThat(out).anyMatch(l -> l.startsWith("GST 18%"));
        assertThat(out).noneMatch(l -> l.startsWith("Refunds") || l.startsWith("Net "));
    }

    @Test
    void noPrintedLineIsCutAtEitherReceiptWidth() {
        DayEnd day = new DayEnd(TODAY, 312, Money.ofPaise(1_256_789_00L), Money.ofPaise(22_221_11L),
                Money.ofPaise(-4_00L), Money.ofPaise(1_234_567_89L),
                List.of(new DayEnd.Row("Cash", 200, Money.ofPaise(1_000_000_00L)),
                        new DayEnd.Row("UPI", 100, Money.ofPaise(200_000_00L)),
                        new DayEnd.Row("Card", 12, Money.ofPaise(34_567_89L))),
                List.of(new DayEnd.Row("Main counter", 300, Money.ofPaise(1_200_000_00L)),
                        new DayEnd.Row("Counter 12", 12, Money.ofPaise(34_567_89L))),
                List.of(new DayEnd.Row("Asha Lakshmi Narayanan Subramaniam", 150, Money.ofPaise(1_134_567_89L)),
                        new DayEnd.Row(DayEnd.NOBODY, 162, Money.ofPaise(100_000_00L))),
                List.of(new GstSlab(1200, Money.ofPaise(4500_00L), Money.ofPaise(270_00L), Money.ofPaise(270_00L)),
                        new GstSlab(1800, Money.ofPaise(98_765_432_10L), Money.ofPaise(8_888_888_89L),
                                Money.ofPaise(8_888_888_89L))),
                List.of(new DayEnd.Row("26-27/C12-000123", 1, Money.ofPaise(12_345_67L))),
                List.of(new DayEnd.Refund("26-27/C12-000099", TODAY.minusDays(3), PaymentMode.CARD,
                        Money.ofPaise(98_765_43L))));
        for (int w : new int[] {32, 48}) {
            ShopProfile shop = new ShopProfile("SRI VENKATESHWARA MEDICAL AND GENERAL STORES", "", "", "", "", "", w,
                    "");
            List<String> out = DayEndPrint.format(day, shop);
            assertThat(out).as("width %d", w).allMatch(l -> l.length() <= w).allMatch(l -> !l.endsWith(" "));
            assertThat(out).as("width %d", w).containsSubsequence("GST 12%", lr("  Taxable value", "4500.00", w),
                    lr("  CGST", "270.00", w), lr("  SGST", "270.00", w));
            for (String amount : amounts(day)) {
                assertThat(out).as("width %d: %s printed whole", w, amount)
                        .anyMatch(l -> l.matches(".*[ -]" + Pattern.quote(amount)));
            }
            String text = String.join(" ", out.stream().map(String::strip).toList());
            assertThat(text).as("width %d", w).contains(shop.name(), "Asha Lakshmi Narayanan Subramaniam (150)",
                    "26-27/C12-000099", "Made 14-12-2026, paid by Card", "Cancelled, not in the totals");
        }
    }

    /** Every amount the day end prints, without its sign. */
    private static List<String> amounts(DayEnd day) {
        List<Money> all = new ArrayList<>(List.of(day.gross(), day.discount(), day.roundOff(), day.collected(),
                day.refundAmount(), day.net(), day.cancelledAmount()));
        Stream.of(day.byMode(), day.byCounter(), day.byStaff(), day.cancelled(), day.netByMode())
                .flatMap(List::stream).forEach(r -> all.add(r.amount()));
        day.gst().forEach(s -> all.addAll(List.of(s.taxable(), s.cgst(), s.sgst())));
        day.refunds().forEach(r -> all.add(r.amount()));
        return all.stream().map(m -> Money.ofPaise(Math.abs(m.paise())).toPlainString()).toList();
    }

    @Test
    void csvStartsWithAByteOrderMarkForExcel() throws Exception {
        StringWriter out = new StringWriter();
        DayEndCsv.write(today(), out);
        String csv = out.toString();
        assertThat(csv).startsWith("\uFEFFSection,Name,Bills,Amount (\u20B9),Taxable value (\u20B9),CGST (\u20B9),"
                + "SGST (\u20B9)\r\n");
        assertThat(csv).contains("Day,17-12-2026,,,,,\r\n",
                "Total,Collected,4," + payable(a, b, c, fromCounter2).toPlainString() + ",,,\r\n",
                "Payment,UPI,2," + payable(b, c).toPlainString() + ",,,\r\n",
                "Staff,Not signed in,1," + payable(fromCounter2).toPlainString() + ",,,\r\n",
                "Cancelled," + cancelled.billNo() + ",1," + payable(cancelled).toPlainString() + ",,,\r\n",
                "Total,\"Cancelled, not in the totals\",1," + payable(cancelled).toPlainString() + ",,,\r\n",
                "Total,Refunds for earlier bills,0,0.00,,,\r\n",
                "Total,Net collected,," + payable(a, b, c, fromCounter2).toPlainString() + ",,,\r\n");
        assertThat(csv).containsPattern("GST,18%,,[0-9.]+,[0-9.]+,[0-9.]+,[0-9.]+\r\n");
    }

    private static String lr(String left, String right) {
        return lr(left, right, 32);
    }

    private static String lr(String left, String right, int w) {
        return left + " ".repeat(w - left.length() - right.length()) + right;
    }
}
