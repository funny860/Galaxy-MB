package com.medbilling.core.billing;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The counter's open bills: kept on disk after every change, sharing stock between them. */
public final class DraftBook implements Reservations {
    private final Database db;
    private final ProductRepository products;
    private final BatchRepository batches;
    private final Clock clock;
    private final List<BillDraft> open = new ArrayList<>();

    /** Loads the stored open bills, oldest first. */
    public DraftBook(Database db, ProductRepository products, BatchRepository batches, Clock clock) {
        this.db = db;
        this.products = products;
        this.batches = batches;
        this.clock = clock;
        open.addAll(load());
        open.forEach(d -> d.setOnChange(() -> persist(d)));
    }

    public synchronized List<BillDraft> open() {
        return List.copyOf(open);
    }

    public synchronized BillDraft newDraft() {
        BillDraft draft = new BillDraft(UUID.randomUUID(), Timestamps.now(clock), batches, this, clock);
        draft.setOnChange(() -> persist(draft));
        open.add(draft);
        return draft;
    }

    /** Takes the bill off the counter and the disk. Calling it twice is harmless. */
    public synchronized void close(BillDraft draft) {
        open.remove(draft);
        draft.setOnChange(null);
        delete(draft.id());
    }

    /** Closes every open bill unchanged for {@code maxIdle} or longer; zero keeps them all. */
    public synchronized List<BillDraft> removeIdle(Duration maxIdle) {
        if (maxIdle.isZero() || maxIdle.isNegative()) {
            return List.of();
        }
        LocalDateTime now = Timestamps.now(clock);
        List<BillDraft> idle = open.stream().filter(d -> !d.updatedAt().plus(maxIdle).isAfter(now)).toList();
        idle.forEach(this::close);
        return idle;
    }

    @Override
    public synchronized Map<UUID, Integer> heldByOthers(UUID draftId) {
        Map<UUID, Integer> held = new HashMap<>();
        for (BillDraft d : open) {
            if (!d.id().equals(draftId)) {
                d.lines().forEach(l -> held.merge(l.batchId(), l.units(), Integer::sum));
            }
        }
        return held;
    }

    private void persist(BillDraft draft) {
        if (draft.isBlank()) {
            delete(draft.id());
            return;
        }
        db.inTransaction(c -> {
            Prescription p = draft.prescription();
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO drafts (id, created_at, updated_at, customer_phone, customer_name, patient_name,
                      patient_address, doctor_name, doctor_address) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET updated_at = excluded.updated_at,
                      customer_phone = excluded.customer_phone, customer_name = excluded.customer_name,
                      patient_name = excluded.patient_name, patient_address = excluded.patient_address,
                      doctor_name = excluded.doctor_name, doctor_address = excluded.doctor_address""")) {
                s.setString(1, draft.id().toString());
                s.setString(2, Timestamps.format(draft.createdAt()));
                s.setString(3, Timestamps.format(draft.updatedAt()));
                s.setString(4, draft.customerPhone());
                s.setString(5, draft.customerName());
                s.setString(6, p.patientName());
                s.setString(7, p.patientAddress());
                s.setString(8, p.doctorName());
                s.setString(9, p.doctorAddress());
                s.executeUpdate();
            }
            deleteLines(c, draft.id());
            try (PreparedStatement s = c.prepareStatement("INSERT INTO draft_lines "
                    + "(draft_id, line_no, product_id, batch_id, units, discount_bp) VALUES (?, ?, ?, ?, ?, ?)")) {
                int no = 1;
                for (BillLine l : draft.lines()) {
                    s.setString(1, draft.id().toString());
                    s.setInt(2, no++);
                    s.setString(3, l.productId().toString());
                    s.setString(4, l.batchId().toString());
                    s.setInt(5, l.units());
                    s.setInt(6, l.discountBasisPoints());
                    s.addBatch();
                }
                s.executeBatch();
            }
            return null;
        });
    }

    private void delete(UUID draftId) {
        db.inTransaction(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM drafts WHERE id = ?")) {
                s.setString(1, draftId.toString());
                s.executeUpdate();
            }
            return null;
        });
    }

    private static void deleteLines(Connection c, UUID draftId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM draft_lines WHERE draft_id = ?")) {
            s.setString(1, draftId.toString());
            s.executeUpdate();
        }
    }

    private record StoredLine(UUID productId, UUID batchId, int units, int discount) {
    }

    private List<BillDraft> load() {
        record Stored(BillDraft draft, String phone, String name, Prescription prescription,
                LocalDateTime updatedAt) {
        }
        List<Stored> stored = db.query(c -> {
            List<Stored> rows = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT * FROM drafts ORDER BY created_at, rowid");
                    ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    BillDraft d = new BillDraft(UUID.fromString(rs.getString("id")),
                            Timestamps.parse(rs.getString("created_at")), batches, this, clock);
                    rows.add(new Stored(d, rs.getString("customer_phone"), rs.getString("customer_name"),
                            new Prescription(rs.getString("patient_name"), rs.getString("patient_address"),
                                    rs.getString("doctor_name"), rs.getString("doctor_address")),
                            Timestamps.parse(rs.getString("updated_at"))));
                }
            }
            return rows;
        });
        List<BillDraft> drafts = new ArrayList<>();
        for (Stored s : stored) {
            List<BillLine> lines = new ArrayList<>();
            for (StoredLine l : storedLines(s.draft().id())) {
                Optional<Product> product = products.findById(l.productId());
                Optional<Batch> batch = batches.findById(l.batchId());
                if (product.isPresent() && batch.isPresent()) {
                    lines.add(BillLine.of(product.get(), batch.get(), l.units()).withDiscount(l.discount()));
                }
            }
            s.draft().restore(lines, s.phone(), s.name(), s.prescription(), s.updatedAt());
            drafts.add(s.draft());
        }
        return drafts;
    }

    private List<StoredLine> storedLines(UUID draftId) {
        return db.query(c -> {
            List<StoredLine> lines = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT * FROM draft_lines WHERE draft_id = ? ORDER BY line_no")) {
                s.setString(1, draftId.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        lines.add(new StoredLine(UUID.fromString(rs.getString("product_id")),
                                UUID.fromString(rs.getString("batch_id")), rs.getInt("units"),
                                rs.getInt("discount_bp")));
                    }
                }
            }
            return lines;
        });
    }
}
