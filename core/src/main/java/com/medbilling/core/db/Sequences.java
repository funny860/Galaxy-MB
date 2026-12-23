package com.medbilling.core.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Named counters that never reuse a value. Call inside a transaction. */
public final class Sequences {
    private Sequences() {
    }

    /** Returns the next value of the named sequence; the first call returns 1. */
    public static long next(Connection c, String name) throws SQLException {
        try (PreparedStatement insert = c.prepareStatement(
                "INSERT OR IGNORE INTO sequences (name, next_value) VALUES (?, 1)")) {
            insert.setString(1, name);
            insert.executeUpdate();
        }
        long value;
        try (PreparedStatement read = c.prepareStatement("SELECT next_value FROM sequences WHERE name = ?")) {
            read.setString(1, name);
            try (ResultSet rs = read.executeQuery()) {
                rs.next();
                value = rs.getLong(1);
            }
        }
        try (PreparedStatement bump = c.prepareStatement(
                "UPDATE sequences SET next_value = next_value + 1 WHERE name = ?")) {
            bump.setString(1, name);
            bump.executeUpdate();
        }
        return value;
    }
}
