package com.medbilling.core.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PinsTest {
    @Test
    void rightPinMatchesAndWrongOneDoesNot() {
        String stored = Pins.hash("2580");
        assertThat(stored).startsWith("pbkdf2-sha256$").doesNotContain("2580");
        assertThat(Pins.matches("2580", stored)).isTrue();
        assertThat(Pins.matches("2581", stored)).isFalse();
        assertThat(Pins.matches("", stored)).isFalse();
        assertThat(Pins.matches("2580", "garbage")).isFalse();
    }

    @Test
    void theSamePinIsSaltedDifferentlyEachTime() {
        assertThat(Pins.hash("1234")).isNotEqualTo(Pins.hash("1234"));
    }

    @Test
    void aPinIsFourDigits() {
        for (String bad : new String[] {"123", "12345", "12a4", " 1234", ""}) {
            assertThatThrownBy(() -> Pins.hash(bad)).hasMessage("Type a PIN of 4 digits");
        }
    }
}
