package com.medbilling.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.db.Database;
import com.medbilling.core.staff.StaffRepository;
import com.medbilling.core.staff.StaffRole;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResetStaffTest {
    @Test
    void resetStaffOnTheCommandLineTurnsLoginsOff() {
        try (Database db = Database.inMemory()) {
            StaffRepository staff = new StaffRepository(db, TestData.CLOCK);
            staff.add("Asha", "2580", StaffRole.OWNER);
            assertThat(MedBillingApp.resetStaffIfAsked(List.of("--smoke-test"), db, TestData.CLOCK)).isFalse();
            assertThat(staff.ownerExists()).isTrue();
            assertThat(MedBillingApp.resetStaffIfAsked(List.of("--reset-staff"), db, TestData.CLOCK)).isTrue();
            assertThat(staff.all()).isEmpty();
            assertThat(staff.ownerExists()).isFalse();
        }
    }
}
