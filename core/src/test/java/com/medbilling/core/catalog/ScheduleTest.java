package com.medbilling.core.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ScheduleTest {
    @Test
    void whatEachScheduleNeeds() {
        assertThat(Schedule.NONE.needsPrescription()).isFalse();
        assertThat(Schedule.H.needsPrescription()).isTrue();
        assertThat(Schedule.H.needsRegister()).isFalse();
        assertThat(Schedule.H1.needsRegister()).isTrue();
        assertThat(Schedule.H1.needsPatientAddress()).isFalse();
        assertThat(Schedule.X.needsPatientAddress()).isTrue();
    }
}
