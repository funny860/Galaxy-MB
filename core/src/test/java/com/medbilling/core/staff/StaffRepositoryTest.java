package com.medbilling.core.staff;

import static com.medbilling.core.TestData.CLOCK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.db.Database;
import com.medbilling.core.db.Timestamps;
import com.medbilling.core.sync.Change;
import com.medbilling.core.sync.ChangeLog;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class StaffRepositoryTest {
    private final Database db = Database.inMemory();
    private final StaffRepository staff = new StaffRepository(db, CLOCK);
    private final Session session = new Session(staff);

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void loginsAreOffUntilAnOwnerIsAdded() {
        assertThat(staff.ownerExists()).isFalse();
        assertThat(session.loginsOn()).isFalse();
        assertThat(session.canManage()).isTrue();
        staff.add("Ravi", "1111", StaffRole.STAFF);
        assertThat(session.loginsOn()).isFalse();
        staff.add("Asha", "2580", StaffRole.OWNER);
        assertThat(session.loginsOn()).isTrue();
        assertThat(session.canManage()).isFalse();              // nobody signed in yet
        assertThat(staff.all()).extracting(Staff::name).containsExactly("Asha", "Ravi");
    }

    @Test
    void signingInChecksThePin() {
        Staff asha = staff.add("Asha", "2580", StaffRole.OWNER);
        Staff ravi = staff.add("Ravi", "1111", StaffRole.STAFF);
        assertThat(session.signIn(asha.id(), "1111")).isFalse();
        assertThat(session.current()).isEmpty();
        assertThat(session.signIn(ravi.id(), "1111")).isTrue();
        assertThat(session.currentName()).isEqualTo("Ravi");
        assertThat(session.canManage()).isFalse();
        session.lock();
        assertThat(session.current()).isEmpty();
        assertThat(session.currentName()).isEmpty();
        assertThat(session.signIn(asha.id(), "2580")).isTrue();
        assertThat(session.canManage()).isTrue();
    }

    @Test
    void theLastOwnerCannotBeRemovedOrMadeStaff() {
        Staff asha = staff.add("Asha", "2580", StaffRole.OWNER);
        assertThatThrownBy(() -> staff.remove(asha.id()))
                .hasMessage("Asha is the only owner. Add another owner first.");
        assertThatThrownBy(() -> staff.setRole(asha.id(), StaffRole.STAFF))
                .hasMessage("Asha is the only owner. Add another owner first.");
        Staff mohan = staff.add("Mohan", "4321", StaffRole.OWNER);
        staff.remove(asha.id());
        assertThat(staff.all()).containsExactly(mohan);
        assertThat(staff.ownerExists()).isTrue();
    }

    @Test
    void namesAndPinsAreChecked() {
        staff.add("Asha", "2580", StaffRole.OWNER);
        assertThatThrownBy(() -> staff.add(" asha ", "1111", StaffRole.STAFF))
                .hasMessage("Asha is already on the staff list");
        assertThatThrownBy(() -> staff.add("  ", "1111", StaffRole.STAFF)).hasMessage("Type a name");
        assertThatThrownBy(() -> staff.add("Ravi", "11", StaffRole.STAFF)).hasMessage("Type a PIN of 4 digits");
        assertThat(staff.all()).hasSize(1);
    }

    @Test
    void changedPinIsTheOneThatWorks() {
        Staff asha = staff.add("Asha", "2580", StaffRole.OWNER);
        staff.changePin(asha.id(), "9999");
        assertThat(staff.pinMatches(asha.id(), "2580")).isFalse();
        assertThat(staff.pinMatches(asha.id(), "9999")).isTrue();
    }

    @Test
    void removingTheSignedInPersonLocksTheCounter() {
        Staff asha = staff.add("Asha", "2580", StaffRole.OWNER);
        Staff mohan = staff.add("Mohan", "4321", StaffRole.OWNER);
        session.signIn(mohan.id(), "4321");
        session.remove(mohan.id());
        assertThat(session.current()).isEmpty();
        assertThat(staff.all()).containsExactly(asha);
    }

    @Test
    void staffChangedElsewhereSignsOutSomeoneRemovedAndTellsTheWindow() {   // the change came by sync
        staff.add("Asha", "2580", StaffRole.OWNER);
        Staff ravi = staff.add("Ravi", "1111", StaffRole.STAFF);
        session.signIn(ravi.id(), "1111");
        List<String> told = new ArrayList<>();
        session.onChange(() -> told.add(session.currentName()));
        String at = Timestamps.format(Timestamps.now(CLOCK));
        db.inTransaction(c -> {
            StaffRepository.upsert(c, ravi, true, at);          // what the sync wrote: Ravi removed on another counter
            return null;
        });
        session.staffChanged();
        assertThat(told).containsExactly("");
        assertThat(session.current()).isEmpty();
        db.inTransaction(c -> {
            StaffRepository.upsert(c, ravi, false, at);         // taken back on: he still signs in again
            return null;
        });
        session.staffChanged();
        assertThat(session.current()).isEmpty();
        assertThat(told).hasSize(2);
    }

    @Test
    void addingTheFirstOwnerSignsThemIn() {
        Staff asha = session.add("Asha", "2580", StaffRole.OWNER);
        assertThat(session.current()).contains(asha);
        Staff ravi = session.add("Ravi", "1111", StaffRole.STAFF);
        assertThat(session.current()).contains(asha);
        assertThat(ravi.role()).isEqualTo(StaffRole.STAFF);
    }

    @Test
    void resetRemovesEveryoneAndTurnsLoginsOff() {
        staff.add("Asha", "2580", StaffRole.OWNER);
        staff.add("Ravi", "1111", StaffRole.STAFF);
        assertThat(staff.removeAll()).isEqualTo(2);
        assertThat(staff.all()).isEmpty();
        assertThat(staff.ownerExists()).isFalse();
    }

    @Test
    void everyChangeIsLoggedForTheOtherCountersWithoutThePin() {
        Staff asha = staff.add("Asha", "2580", StaffRole.OWNER);
        staff.changePin(asha.id(), "9999");
        assertThat(new ChangeLog(db).after(0, 0, 100)).extracting(Change::kind).containsExactly("staff", "staff");
        assertThat(new ChangeLog(db).after(0, 0, 100)).allMatch(c -> c.entity().equals(asha.id().toString())
                && !c.body().contains("2580") && !c.body().contains("9999"));
    }
}
