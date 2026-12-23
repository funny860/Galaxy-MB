package com.medbilling.desktop;

import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.settings.CounterRole.JOINED;
import static com.medbilling.core.settings.CounterRole.MAIN;
import static com.medbilling.core.settings.CounterRole.STANDALONE;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.sync.SyncStatus;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class StatusTextTest {
    private static LocalDateTime at(int h, int m) {
        return TODAY.atTime(h, m);
    }

    private static LocalDateTime yesterday(int h, int m) {
        return TODAY.minusDays(1).atTime(h, m);
    }

    @Test
    void standaloneShowsTheLastBackup() {
        assertThat(StatusText.of(STANDALONE, 1, 0, null, at(9, 12), TODAY)).isEqualTo("Backed up today at 9:12 am");
        assertThat(StatusText.of(STANDALONE, 1, 0, null, yesterday(18, 5), TODAY))
                .isEqualTo("Backed up 16 Dec, 6:05 pm");
        assertThat(StatusText.of(STANDALONE, 1, 0, null, null, TODAY)).isEqualTo("Not backed up yet");
    }

    @Test
    void mainCounterCountsWhoJoined() {
        assertThat(StatusText.of(MAIN, 1, 2, null, at(9, 12), TODAY)).isEqualTo("Main counter · 2 counters joined");
        assertThat(StatusText.of(MAIN, 1, 1, null, at(9, 12), TODAY)).isEqualTo("Main counter · 1 counter joined");
        assertThat(StatusText.of(MAIN, 1, 0, null, at(9, 12), TODAY))
                .isEqualTo("Main counter · No counters joined yet");
    }

    @Test
    void joinedCounterShowsItsSync() {
        assertThat(StatusText.of(JOINED, 2, 0, null, at(9, 12), TODAY)).isEqualTo("Counter 2");
        assertThat(StatusText.of(JOINED, 2, 0, new SyncStatus(true, at(14, 0), 0, ""), at(9, 12), TODAY))
                .isEqualTo("Counter 2 · In sync");
        assertThat(StatusText.of(JOINED, 2, 0,
                new SyncStatus(false, at(10, 40), 3, "Main counter not reachable"), at(9, 12), TODAY))
                .isEqualTo("Main counter not reachable since 10:40 am. Billing continues. 3 bills to send.");
        assertThat(StatusText.of(JOINED, 2, 0,
                new SyncStatus(false, yesterday(18, 5), 1, "Main counter not reachable"), at(9, 12), TODAY))
                .isEqualTo("Main counter not reachable since 16 Dec, 6:05 pm. Billing continues. 1 bill to send.");
        assertThat(StatusText.of(JOINED, 2, 0,
                new SyncStatus(false, at(10, 40), 0, "Main counter not reachable"), at(9, 12), TODAY))
                .isEqualTo("Main counter not reachable since 10:40 am. Billing continues.");
        assertThat(StatusText.of(JOINED, 2, 0, new SyncStatus(false, at(10, 40), 0, "Wrong shop key"), at(9, 12),
                TODAY)).isEqualTo("Counter 2 · Wrong shop key. Enter the new key in Settings › Counters.");
    }

    @Test
    void otherSyncProblemsAreNamed() {
        assertThat(StatusText.of(JOINED, 3, 0, new SyncStatus(false, at(10, 40), 0,
                "Counter software versions differ. Update every counter to the same MedBilling version."), at(9, 12),
                TODAY))
                .isEqualTo("Counter 3 · Counter software versions differ. Update every counter to the same MedBilling version.");
        assertThat(StatusText.of(JOINED, 2, 0, new SyncStatus(false, null, 2, "Main counter not reachable"),
                at(9, 12), TODAY)).isEqualTo("Main counter not reachable. Billing continues. 2 bills to send.");
    }
}
