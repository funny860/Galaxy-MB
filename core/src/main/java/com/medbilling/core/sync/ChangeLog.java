package com.medbilling.core.sync;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.settings.SettingsRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Every shared write, in the order this database saw it; other counters read it to catch up. */
public final class ChangeLog {
    private static final String COLUMNS = "seq, id, counter, kind, entity, body, created_at";

    private final Database db;

    public ChangeLog(Database db) {
        this.db = db;
    }

    /**
     * Logs a write made on this counter. Call inside the write's own transaction, so a write that rolls back leaves
     * no change behind.
     */
    public static void record(Connection c, LocalDateTime at, String kind, String entity, Object body)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement(
                "INSERT INTO changes (id, counter, kind, entity, body, created_at) VALUES (?, ?, ?, ?, ?, ?)")) {
            s.setString(1, UUID.randomUUID().toString());
            s.setInt(2, SettingsRepository.counterNumberOn(c));
            s.setString(3, kind);
            s.setString(4, entity);
            s.setString(5, Json.gson().toJson(body));
            s.setString(6, Timestamps.format(at.truncatedTo(ChronoUnit.SECONDS)));
            s.executeUpdate();
        }
    }

    /** A small JSON object body, from name/value pairs in order. */
    public static Map<String, String> fields(String... namesAndValues) {
        Map<String, String> body = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            body.put(namesAndValues[i], namesAndValues[i + 1]);
        }
        return body;
    }

    /** Changes logged after {@code seq}, made by any counter but {@code exceptCounter} (0 leaves none out). */
    public List<Change> after(long seq, int exceptCounter, int limit) {
        return select("SELECT " + COLUMNS + " FROM changes WHERE seq > ? AND (? = 0 OR counter <> ?) "
                + "ORDER BY seq LIMIT ?", seq, exceptCounter, exceptCounter, limit);
    }

    /** Changes the given counter made, logged after {@code afterSeq}. */
    public List<Change> madeBy(int counter, long afterSeq, int limit) {
        return select("SELECT " + COLUMNS + " FROM changes WHERE counter = ? AND seq > ? ORDER BY seq LIMIT ?",
                counter, afterSeq, limit);
    }

    /** One round of changes to send: as many as fit, and whether more are waiting after them. */
    public record Page(List<Change> changes, boolean more) {
    }

    /**
     * Changes logged after {@code seq} by any counter: at most {@code limit} of them, with bodies of at most about
     * {@code maxChars} characters in all, but always the first one waiting, however large.
     */
    public Page pageAfter(long seq, int limit, int maxChars) {
        return fit(select("SELECT " + COLUMNS + " FROM changes WHERE seq > ? ORDER BY seq LIMIT ?", seq, limit + 1L),
                limit, maxChars);
    }

    /** As {@link #pageAfter}, for the changes the given counter made. */
    public Page pageMadeBy(int counter, long afterSeq, int limit, int maxChars) {
        return fit(select("SELECT " + COLUMNS + " FROM changes WHERE counter = ? AND seq > ? ORDER BY seq LIMIT ?",
                counter, afterSeq, limit + 1L), limit, maxChars);
    }

    private static Page fit(List<Change> read, int limit, int maxChars) {
        int n = 0;
        long chars = 0;
        while (n < read.size() && n < limit) {
            chars += read.get(n).body().length();
            if (n > 0 && chars > maxChars) {
                break;
            }
            n++;
        }
        return new Page(List.copyOf(read.subList(0, n)), n < read.size());
    }

    /** How many changes of the kind, made by counters numbered below {@code belowCounter}, are logged after seq. */
    public int count(long afterSeq, String kind, int belowCounter) {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT COUNT(*) FROM changes WHERE seq > ? AND kind = ? AND counter < ?")) {
                s.setLong(1, afterSeq);
                s.setString(2, kind);
                s.setInt(3, belowCounter);
                try (ResultSet rs = s.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            }
        });
    }

    /** The newest change's seq, or 0 when nothing is logged. */
    public long lastSeq() {
        return db.query(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT COALESCE(MAX(seq), 0) FROM changes");
                    ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        });
    }

    /** Reads a change from a row holding seq, id, counter, kind, entity, body and created_at. */
    public static Change read(ResultSet rs) throws SQLException {
        return new Change(rs.getLong("seq"), UUID.fromString(rs.getString("id")), rs.getInt("counter"),
                rs.getString("kind"), rs.getString("entity"), rs.getString("body"),
                Timestamps.parse(rs.getString("created_at")));
    }

    private List<Change> select(String sql, long... params) {
        return db.query(c -> {
            List<Change> found = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) {
                    s.setLong(i + 1, params[i]);
                }
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        found.add(read(rs));
                    }
                }
            }
            return found;
        });
    }
}
