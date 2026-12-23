package com.medbilling.core.report;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillNumbers;
import com.medbilling.core.billing.BillService;
import com.medbilling.core.billing.GstSlab;
import com.medbilling.core.billing.PaymentMode;
import com.medbilling.core.money.Money;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A day's takings for the counter to close the day: saved bills by payment mode, counter and staff member, GST by
 * slab and discount given. A bill counts on the day it was made. One cancelled that same day is listed on its own and
 * left out of every total; one cancelled on a later day stays in its own day and is a refund on the day of the
 * cancel, taken off what that day collected.
 */
public record DayEnd(LocalDate day, int bills, Money gross, Money discount, Money roundOff, Money collected,
        List<Row> byMode, List<Row> byCounter, List<Row> byStaff, List<GstSlab> gst, List<Row> cancelled,
        List<Refund> refunds) {
    /** What bills made with nobody signed in are listed under. */
    public static final String NOBODY = "Not signed in";

    /** A line of the report: a name, how many bills and what they came to. */
    public record Row(String name, int bills, Money amount) {
    }

    /** A bill made on an earlier day and cancelled on this one: its amount was handed back as it was paid. */
    public record Refund(String billNo, LocalDate madeOn, PaymentMode mode, Money amount) {
    }

    public DayEnd {
        byMode = List.copyOf(byMode);
        byCounter = List.copyOf(byCounter);
        byStaff = List.copyOf(byStaff);
        gst = List.copyOf(gst);
        cancelled = List.copyOf(cancelled);
        refunds = List.copyOf(refunds);
    }

    /** The report for {@code day} as the bills stand now. */
    public static DayEnd from(BillService bills, LocalDate day) {
        return of(day, bills.billsOn(day), bills.cancellationsFor(day));
    }

    /**
     * The report for {@code day} from that day's bills, cancelled ones included, and the cancellations of bills made
     * or cancelled on it. A cancelled bill of the day with no cancellation given counts as cancelled that day.
     */
    public static DayEnd of(LocalDate day, List<Bill> dayBills, List<BillService.Cancellation> cancellations) {
        Map<UUID, LocalDateTime> cancelledAt = new HashMap<>();
        List<Refund> refunds = new ArrayList<>();
        for (BillService.Cancellation x : cancellations) {
            cancelledAt.put(x.bill().id(), x.at());
            LocalDate madeOn = x.bill().createdAt().toLocalDate();
            if (x.at() != null && x.at().toLocalDate().equals(day) && madeOn.isBefore(day)) {
                refunds.add(new Refund(x.bill().billNo(), madeOn, x.bill().paymentMode(), x.bill().totals().payable()));
            }
        }
        Map<String, long[]> modes = new LinkedHashMap<>();
        for (PaymentMode m : PaymentMode.values()) {
            modes.put(m.label(), new long[2]);
        }
        Map<Integer, long[]> counters = new TreeMap<>();
        Map<String, long[]> staff = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        long[] nobody = new long[2];
        Map<Integer, long[]> slabs = new TreeMap<>();
        List<Row> cancelled = new ArrayList<>();
        int count = 0;
        long gross = 0;
        long discount = 0;
        long roundOff = 0;
        long collected = 0;
        for (Bill bill : dayBills) {
            long payable = bill.totals().payable().paise();
            LocalDateTime at = cancelledAt.get(bill.id());
            if (bill.cancelled() && (at == null || !at.toLocalDate().isAfter(day))) {   // no time: as before
                cancelled.add(new Row(bill.billNo(), 1, bill.totals().payable()));
                continue;
            }
            count++;
            gross += bill.totals().gross().paise();
            discount += bill.totals().discount().paise();
            roundOff += bill.totals().roundOff().paise();
            collected += payable;
            add(modes.get(bill.paymentMode().label()), payable);
            add(counters.computeIfAbsent(BillNumbers.counterOf(bill.billNo()), k -> new long[2]), payable);
            add(bill.billedBy().isBlank() ? nobody : staff.computeIfAbsent(bill.billedBy(), k -> new long[2]),
                    payable);
            for (GstSlab s : bill.totals().gstSlabs()) {
                long[] slab = slabs.computeIfAbsent(s.gstBasisPoints(), k -> new long[3]);
                slab[0] += s.taxable().paise();
                slab[1] += s.cgst().paise();
                slab[2] += s.sgst().paise();
            }
        }
        List<Row> byCounter = new ArrayList<>();
        counters.forEach((n, t) -> byCounter.add(row(n == 1 ? "Main counter" : "Counter " + n, t)));
        List<Row> byStaff = new ArrayList<>();
        staff.forEach((name, t) -> byStaff.add(row(name, t)));
        if (nobody[0] > 0) {
            byStaff.add(row(NOBODY, nobody));
        }
        List<GstSlab> gst = new ArrayList<>();
        slabs.forEach((rate, s) -> gst.add(new GstSlab(rate, Money.ofPaise(s[0]), Money.ofPaise(s[1]),
                Money.ofPaise(s[2]))));
        List<Row> byMode = new ArrayList<>();
        modes.forEach((name, t) -> byMode.add(row(name, t)));
        return new DayEnd(day, count, Money.ofPaise(gross), Money.ofPaise(discount), Money.ofPaise(roundOff),
                Money.ofPaise(collected), byMode, byCounter, byStaff, gst, cancelled, refunds);
    }

    /** What the cancelled bills came to; not part of {@link #collected()}. */
    public Money cancelledAmount() {
        return cancelled.stream().map(Row::amount).reduce(Money.ZERO, Money::plus);
    }

    /** What was handed back for earlier days' bills cancelled on this day. */
    public Money refundAmount() {
        return refunds.stream().map(Refund::amount).reduce(Money.ZERO, Money::plus);
    }

    /** What the day leaves in the drawer and the bank: collected less refunds. */
    public Money net() {
        return collected.minus(refundAmount());
    }

    /** Each payment mode's takings less what was refunded in that mode; {@code bills} is the bills saved in it. */
    public List<Row> netByMode() {
        List<Row> rows = new ArrayList<>();
        for (Row r : byMode) {
            Money back = refunds.stream().filter(x -> x.mode().label().equals(r.name())).map(Refund::amount)
                    .reduce(Money.ZERO, Money::plus);
            rows.add(new Row(r.name(), r.bills(), r.amount().minus(back)));
        }
        return rows;
    }

    private static void add(long[] total, long paise) {
        total[0]++;
        total[1] += paise;
    }

    private static Row row(String name, long[] total) {
        return new Row(name, (int) total[0], Money.ofPaise(total[1]));
    }
}
