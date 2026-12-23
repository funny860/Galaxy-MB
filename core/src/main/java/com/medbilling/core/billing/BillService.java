package com.medbilling.core.billing;

import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.db.Sequences;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.settings.SettingsRepository;
import com.medbilling.core.money.Money;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stock.Expiry;
import com.medbilling.core.stock.StockException;
import com.medbilling.core.sync.ChangeLog;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Saves bills, numbers them and cancels them. */
public final class BillService {
    private final Database db;
    private final BatchRepository batches;
    private final CustomerRepository customers;
    private final Clock clock;

    public BillService(Database db, BatchRepository batches, CustomerRepository customers, Clock clock) {
        this.db = db;
        this.batches = batches;
        this.customers = customers;
        this.clock = clock;
    }

    /**
     * Saves the draft as a bill under the draft's id: takes the stock, numbers it from this counter's own sequence,
     * logs it, remembers the customer and removes the stored open bill, all or nothing.
     */
    public Bill finalizeBill(BillDraft draft) {
        return finalizeBill(draft, "");
    }

    /** Saves the draft as {@link #finalizeBill(BillDraft)} does, recording who made it ("" for nobody). */
    public Bill finalizeBill(BillDraft draft, String billedBy) {
        if (draft.isEmpty()) {
            throw new IllegalStateException("Bill is empty");
        }
        List<String> missing = draft.missingPrescriptionFields();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing: " + String.join(", ", missing));
        }
        List<BillLine> lines = draft.lines();
        LocalDate today = LocalDate.now(clock);
        for (BillLine line : lines) {
            if (Expiry.isExpired(line.expiry(), today)) {
                throw new StockException("Batch " + line.batchNo() + " expired (Exp " + Expiry.format(line.expiry())
                        + ")");
            }
        }
        LocalDateTime createdAt = Timestamps.now(clock);
        return db.inTransaction(c -> {
            for (BillLine line : lines) {
                if (!batches.removeUnits(line.batchId(), line.units())) {
                    int left = batches.findById(line.batchId()).map(Batch::unitsInStock).orElse(0);
                    throw new StockException("Only " + Math.max(0, left) + " units of " + line.productName()
                            + " batch " + line.batchNo() + " left");
                }
            }
            String fy = BillNumbers.financialYear(createdAt.toLocalDate());
            int counter = SettingsRepository.counterNumberOn(c);
            String billNo = BillNumbers.format(fy, counter, Sequences.next(c, BillNumbers.sequenceName(fy, counter)));
            String name = draft.customerName().isBlank() && !draft.customerPhone().isEmpty()
                    ? customers.nameFor(draft.customerPhone()).orElse("")   // phone typed, name not looked up
                    : draft.customerName();
            Bill bill = new Bill(draft.id(), billNo, createdAt, draft.customerPhone(), name,
                    draft.prescription(), lines, BillCalculator.calculate(lines), false, draft.paymentMode(),
                    billedBy == null ? "" : billedBy.strip());
            insert(c, bill);
            ChangeLog.record(c, createdAt, "bill", bill.id().toString(), bill);
            try (PreparedStatement s = c.prepareStatement("DELETE FROM drafts WHERE id = ?")) {
                s.setString(1, draft.id().toString());
                s.executeUpdate();
            }
            if (!bill.customerPhone().isEmpty()) {
                customers.remember(bill.customerPhone(), bill.customerName());
            }
            return bill;
        });
    }

    /** Cancels a bill: its stock goes back, its number stays used, and the cancel is logged. */
    public void cancel(String billNo) {
        db.inTransaction(c -> {
            Bill bill = findByNumber(billNo).orElseThrow(() -> new IllegalArgumentException("No bill " + billNo));
            if (bill.cancelled()) {
                throw new IllegalStateException("Bill " + billNo + " is already cancelled");
            }
            for (BillLine line : bill.lines()) {
                batches.addUnits(line.batchId(), line.units());
            }
            LocalDateTime now = Timestamps.now(clock);
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE bills SET cancelled = 1, cancelled_at = ? WHERE id = ?")) {
                s.setString(1, Timestamps.format(now));
                s.setString(2, bill.id().toString());
                s.executeUpdate();
            }
            ChangeLog.record(c, now, "cancel", bill.id().toString(),
                    ChangeLog.fields("billId", bill.id().toString(), "cancelledAt", Timestamps.format(now)));
            return null;
        });
    }

    public Optional<Bill> findByNumber(String billNo) {
        List<Bill> found = select("SELECT * FROM bills WHERE bill_no = ?", billNo);
        return found.stream().findFirst();
    }

    /** The day's bills, cancelled ones included, in number order. */
    public List<Bill> billsOn(LocalDate day) {
        return select("SELECT * FROM bills WHERE created_at >= ? AND created_at < ? ORDER BY bill_no",
                Timestamps.format(day.atStartOfDay()), Timestamps.format(day.plusDays(1).atStartOfDay()));
    }

    /** A cancelled bill and when it was cancelled; {@code at} is null if it was cancelled before that was kept. */
    public record Cancellation(Bill bill, LocalDateTime at) {
    }

    /**
     * The cancelled bills a day end needs: those made on the day and those cancelled on it, whichever day they were
     * made, each with when it was cancelled, in number order.
     */
    public List<Cancellation> cancellationsFor(LocalDate day) {
        String from = Timestamps.format(day.atStartOfDay());
        String to = Timestamps.format(day.plusDays(1).atStartOfDay());
        return select("SELECT * FROM bills WHERE cancelled = 1 AND ((created_at >= ? AND created_at < ?)"
                + " OR (cancelled_at >= ? AND cancelled_at < ?)) ORDER BY bill_no",
                (c, rs) -> new Cancellation(bill(c, rs), Timestamps.parse(rs.getString("cancelled_at"))),
                from, to, from, to);
    }

    private List<Bill> select(String sql, String... params) {
        return select(sql, BillService::bill, params);
    }

    private interface RowReader<T> {
        T read(Connection c, ResultSet rs) throws SQLException;
    }

    private <T> List<T> select(String sql, RowReader<T> reader, String... params) {
        return db.query(c -> {
            List<T> result = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) {
                    s.setString(i + 1, params[i]);
                }
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        result.add(reader.read(c, rs));
                    }
                }
            }
            return result;
        });
    }

    private static Bill bill(Connection c, ResultSet rs) throws SQLException {
        UUID id = UUID.fromString(rs.getString("id"));
        List<BillLine> lines = lines(c, id);
        return new Bill(id, rs.getString("bill_no"), Timestamps.parse(rs.getString("created_at")),
                rs.getString("customer_phone"), rs.getString("customer_name"),
                new Prescription(rs.getString("patient_name"), rs.getString("patient_address"),
                        rs.getString("doctor_name"), rs.getString("doctor_address")),
                lines, BillCalculator.calculate(lines), rs.getInt("cancelled") == 1,
                PaymentMode.parse(rs.getString("payment_mode")), rs.getString("billed_by"));
    }

    private static List<BillLine> lines(Connection c, UUID billId) throws SQLException {
        List<BillLine> lines = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement(
                "SELECT * FROM bill_lines WHERE bill_id = ? ORDER BY line_no")) {
            s.setString(1, billId.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    lines.add(new BillLine(UUID.fromString(rs.getString("product_id")),
                            UUID.fromString(rs.getString("batch_id")), rs.getString("product_name"),
                            rs.getString("hsn"), rs.getString("batch_no"), YearMonth.parse(rs.getString("expiry")),
                            rs.getInt("units"), rs.getInt("pack_size"), rs.getString("unit"),
                            Money.ofPaise(rs.getLong("mrp_paise")), rs.getInt("gst_bp"), rs.getInt("discount_bp"),
                            Schedule.valueOf(rs.getString("schedule"))));
                }
            }
        }
        return lines;
    }

    /** Writes the bill's rows and nothing else: no stock, no log. Call inside a transaction. */
    public static void insert(Connection c, Bill bill) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO bills (id, bill_no, created_at, customer_phone, customer_name, patient_name,
                  patient_address, doctor_name, doctor_address, payable_paise, payment_mode, billed_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            Prescription p = bill.prescription();
            s.setString(1, bill.id().toString());
            s.setString(2, bill.billNo());
            s.setString(3, Timestamps.format(bill.createdAt()));
            s.setString(4, bill.customerPhone());
            s.setString(5, bill.customerName());
            s.setString(6, p.patientName());
            s.setString(7, p.patientAddress());
            s.setString(8, p.doctorName());
            s.setString(9, p.doctorAddress());
            s.setLong(10, bill.totals().payable().paise());
            s.setString(11, bill.paymentMode().name());
            s.setString(12, bill.billedBy());
            s.executeUpdate();
        }
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO bill_lines (bill_id, line_no, product_id, batch_id, product_name, hsn, batch_no, expiry,
                  units, pack_size, unit, mrp_paise, gst_bp, discount_bp, schedule)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            int no = 1;
            for (BillLine l : bill.lines()) {
                s.setString(1, bill.id().toString());
                s.setInt(2, no++);
                s.setString(3, l.productId().toString());
                s.setString(4, l.batchId().toString());
                s.setString(5, l.productName());
                s.setString(6, l.hsn());
                s.setString(7, l.batchNo());
                s.setString(8, l.expiry().toString());
                s.setInt(9, l.units());
                s.setInt(10, l.packSize());
                s.setString(11, l.unit());
                s.setLong(12, l.mrp().paise());
                s.setInt(13, l.gstBasisPoints());
                s.setInt(14, l.discountBasisPoints());
                s.setString(15, l.schedule().name());
                s.addBatch();
            }
            s.executeBatch();
        }
    }
}
