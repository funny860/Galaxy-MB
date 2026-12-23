package com.medbilling.core.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatabaseTest {
    @TempDir
    Path dir;

    @Test
    void freshFileGetsSchemaAndAllTables() {
        try (Database db = Database.open(dir.resolve("m.db"))) {
            assertThat(db.schemaVersion()).isEqualTo(4);
            assertThat(tableNames(db)).contains("products", "barcodes", "batches", "customers", "purchases",
                    "purchase_lines", "bills", "bill_lines", "drafts", "draft_lines", "settings", "sequences",
                    "changes", "counters", "staff", "stock_corrections", "pack_photos");
        }
    }

    @Test
    void reopeningKeepsDataAndDoesNotRerunMigrations() {
        try (Database db = Database.open(dir.resolve("m.db"))) {
            db.inTransaction(c -> c.createStatement().executeUpdate("INSERT INTO settings VALUES ('k','v')"));
        }
        try (Database db = Database.open(dir.resolve("m.db"))) {
            assertThat(db.schemaVersion()).isEqualTo(4);
            assertThat(count(db, "settings")).isEqualTo(1);
        }
    }

    @Test
    void foreignKeysAreEnforced() {
        try (Database db = Database.inMemory()) {
            assertThatThrownBy(() -> db.inTransaction(c -> c.createStatement()
                    .executeUpdate("INSERT INTO barcodes VALUES ('123','no-such-product')")))
                    .isInstanceOf(DataAccessException.class);
        }
    }

    @Test
    void failedTransactionRollsBackIncludingNestedWork() {
        try (Database db = Database.inMemory()) {
            assertThatThrownBy(() -> db.inTransaction(c -> {
                c.createStatement().executeUpdate("INSERT INTO settings VALUES ('a','1')");
                db.inTransaction(c2 -> c2.createStatement().executeUpdate("INSERT INTO settings VALUES ('b','2')"));
                throw new IllegalStateException("boom");
            })).hasMessage("boom");
            assertThat(count(db, "settings")).isZero();
        }
    }

    @Test
    void sequencesStartAtOneAndAreIndependent() {
        try (Database db = Database.inMemory()) {
            assertThat(db.<Long>inTransaction(c -> Sequences.next(c, "x"))).isEqualTo(1L);
            assertThat(db.<Long>inTransaction(c -> Sequences.next(c, "x"))).isEqualTo(2L);
            assertThat(db.<Long>inTransaction(c -> Sequences.next(c, "y"))).isEqualTo(1L);
        }
    }

    static List<String> tableNames(Database db) {
        return db.query(c -> {
            List<String> names = new ArrayList<>();
            try (ResultSet rs = c.createStatement().executeQuery("SELECT name FROM sqlite_master WHERE type = 'table'")) {
                while (rs.next()) {
                    names.add(rs.getString(1));
                }
            }
            return names;
        });
    }

    static int count(Database db, String table) {
        return db.query(c -> {
            try (ResultSet rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM " + table)) {
                rs.next();
                return rs.getInt(1);
            }
        });
    }
}
