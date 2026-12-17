package com.medbilling.desktop;

import com.medbilling.core.settings.CounterRole;
import com.medbilling.core.sync.SyncStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The line at the foot of the rail: which counter this is and how it is keeping up. */
public final class StatusText {
    static final String NOT_REACHABLE = "Main counter not reachable";
    static final String WRONG_KEY = "Wrong shop key";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM, ", Locale.ENGLISH);

    private StatusText() {
    }

    /** {@code sync} is null before the first sync; {@code lastBackup} null when there is none. */
    public static String of(CounterRole role, int counterNumber, int joinedCounters, SyncStatus sync,
            LocalDateTime lastBackup, LocalDate today) {
        return switch (role) {
            case STANDALONE -> lastBackup == null ? "Not backed up yet"
                    : lastBackup.toLocalDate().equals(today) ? "Backed up today at " + time(lastBackup)
                    : "Backed up " + when(lastBackup, today);
            case MAIN -> "Main counter · " + switch (joinedCounters) {
                case 0 -> "No counters joined yet";
                case 1 -> "1 counter joined";
                default -> joinedCounters + " counters joined";
            };
            case JOINED -> joined(counterNumber, sync, today);
        };
    }

    private static String joined(int number, SyncStatus sync, LocalDate today) {
        String counter = "Counter " + number;
        if (sync == null) {
            return counter;
        }
        if (sync.connected()) {
            return counter + " · In sync";
        }
        if (NOT_REACHABLE.equals(sync.problem())) {
            String text = NOT_REACHABLE + (sync.lastContact() == null ? "" : " since " + when(sync.lastContact(), today))
                    + ". Billing continues.";
            return switch (sync.unsentBills()) {
                case 0 -> text;
                case 1 -> text + " 1 bill to send.";
                default -> text + " " + sync.unsentBills() + " bills to send.";
            };
        }
        if (WRONG_KEY.equals(sync.problem())) {
            return counter + " · Wrong shop key. Enter the new key in Settings › Counters.";
        }
        return counter + " · " + sync.problem();
    }

    /** {@code 2:00 pm} on {@code today}, {@code 16 Dec, 6:05 pm} on another day. */
    static String when(LocalDateTime time, LocalDate today) {
        return time.toLocalDate().equals(today) ? time(time) : DAY.format(time) + time(time);
    }

    private static String time(LocalDateTime time) {
        return TIME.format(time).toLowerCase(Locale.ENGLISH);
    }
}
