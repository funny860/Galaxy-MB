package com.medbilling.core.stock;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.staff.Session;
import com.medbilling.core.sync.ChangeLog;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Corrects a batch's stock by hand: a new count, or a number taken off, with a reason. Each correction is kept as the
 * batch's history and logged as a delta (change kind {@code stock-correction}), so corrections made on two counters
 * at once both count.
 */
public final class StockCorrectionService {
    private static final String COLUMNS = "id, batch_id, units_before, delta, reason, note, created_at, made_by";

    private final Database db;
    private final Clock clock;
    private final Session session;

    /** Corrections made here record nobody; for reading history, or a counter without logins. */
    public StockCorrectionService(Database db, Clock clock) {
        this(db, clock, null);
    }

    /** Corrections made here record who is signed in on the session ("" for nobody), as bills do. */
    public StockCorrectionService(Database db, Clock clock, Session session) {
        this.db = db;
        this.clock = clock;
        this.session = session;
    }

    /** Sets the batch's stock to what was counted, in units. */
    public StockCorrection setCount(UUID batchId, int newUnits, CorrectionReason reason, String note) {
        if (newUnits < 0) {
            throw new IllegalArgumentException("The count can't be below zero");
        }
        return correct(batchId, reason, note, before -> {
            if (before == newUnits) {
                throw new IllegalArgumentException("The stock is already " + before + " units. Type the count you "
                        + "found.");
            }
            return newUnits - before;
        });
    }

    /** Takes units off the batch; no more than it has. */
    public StockCorrection takeOff(UUID batchId, int units, CorrectionReason reason, String note) {
        if (units <= 0) {
            throw new IllegalArgumentException("Type how many to take off");
        }
        return correct(batchId, reason, note, before -> {
            if (units > before) {
                throw new IllegalArgumentException("Only " + Math.max(0, before) + " units are in stock. To set the "
                        + "stock, use New count.");
            }
            return -units;
        });
    }

    /** The batch's corrections, newest first. */
    public List<StockCorrection> history(UUID batchId) {
        return db.query(c -> {
            List<StockCorrection> list = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT " + COLUMNS + " FROM stock_corrections "
                    + "WHERE batch_id = ? ORDER BY created_at DESC, rowid DESC")) {
                s.setString(1, batchId.toString());
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        list.add(read(rs));
                    }
                }
            }
            return list;
        });
    }

    /** Stores a correction in the batch's history, once; the stock itself is moved by the caller. */
    public static void insert(Connection c, StockCorrection sc) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO stock_corrections (" + COLUMNS
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            s.setString(1, sc.id().toString());
            s.setString(2, sc.batchId().toString());
            s.setInt(3, sc.unitsBefore());
            s.setInt(4, sc.delta());
            s.setString(5, sc.reason().name());
            s.setString(6, sc.note());
            s.setString(7, Timestamps.format(sc.createdAt()));
            s.setString(8, sc.madeBy() == null ? "" : sc.madeBy());
            s.executeUpdate();
        }
    }

    private interface Delta {
        int from(int unitsBefore);
    }

    private StockCorrection correct(UUID batchId, CorrectionReason reason, String note, Delta delta) {
        if (reason == null) {
            throw new IllegalArgumentException("Choose a reason");
        }
        String text = note == null ? "" : note.strip();
        if (reason == CorrectionReason.OTHER && text.isEmpty()) {
            throw new IllegalArgumentException("Write what happened in the note");
        }
        return db.inTransaction(c -> {
            int before = unitsOf(c, batchId);
            LocalDateTime now = Timestamps.now(clock);
            StockCorrection sc = new StockCorrection(UUID.randomUUID(), batchId, before, delta.from(before), reason,
                    text, now, session == null ? "" : session.currentName());
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE batches SET units_in_stock = units_in_stock + ?, updated_at = ? WHERE id = ?")) {
                s.setInt(1, sc.delta());
                s.setString(2, Timestamps.format(now));
                s.setString(3, batchId.toString());
                s.executeUpdate();
            }
            insert(c, sc);
            ChangeLog.record(c, now, "stock-correction", sc.id().toString(), sc);
            return sc;
        });
    }

    private static int unitsOf(Connection c, UUID batchId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT units_in_stock FROM batches WHERE id = ?")) {
            s.setString(1, batchId.toString());
            try (ResultSet rs = s.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("This batch is not in stock any more");
                }
                return rs.getInt(1);
            }
        }
    }

    private static StockCorrection read(ResultSet rs) throws SQLException {
        return new StockCorrection(UUID.fromString(rs.getString("id")), UUID.fromString(rs.getString("batch_id")),
                rs.getInt("units_before"), rs.getInt("delta"), CorrectionReason.valueOf(rs.getString("reason")),
                rs.getString("note"), Timestamps.parse(rs.getString("created_at")), rs.getString("made_by"));
    }
}
