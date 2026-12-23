package com.medbilling.core.db;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.catalog.ProductRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackupsTest {
    private final Database db = Database.inMemory();

    @TempDir
    Path dir;

    BackupsTest() {
        new ProductRepository(db, CLOCK).save(DOLO);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void backsUpTodayAndKeepsTheNewestThirty() throws IOException {
        Path file = Backups.backupNow(db, dir, TODAY);
        assertThat(file.getFileName().toString()).isEqualTo("medbilling-2026-12-17.db");
        try (Database copy = Database.open(file)) {
            assertThat(new ProductRepository(copy, CLOCK).findAll()).containsExactly(DOLO);
        }
        Backups.backupNow(db, dir, TODAY); // same day: replaced, no error
        for (int i = 0; i < 35; i++) { // 2026-10-01 … 2026-11-04
            Files.createFile(dir.resolve("medbilling-" + LocalDate.of(2026, 10, 1).plusDays(i) + ".db"));
        }
        Backups.prune(dir, 30);
        try (var files = Files.list(dir)) {
            assertThat(files.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(".db")).sorted().toList())
                    .hasSize(30).doesNotContain("medbilling-2026-10-01.db").contains("medbilling-2026-12-17.db");
        }
    }

    @Test
    void createsTheFolderWhenMissing() {
        Path file = Backups.backupNow(db, dir.resolve("backups"), TODAY);
        assertThat(file).exists();
    }
}
