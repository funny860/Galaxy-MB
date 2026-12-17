package com.medbilling.core.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PercentTest {
    @Test
    void parsesDiscounts() {
        assertThat(Percent.parse("10")).isEqualTo(1000);
        assertThat(Percent.parse("12.5%")).isEqualTo(1250);
        assertThat(Percent.parse(" 0 ")).isEqualTo(0);
        assertThatThrownBy(() -> Percent.parse("101")).hasMessage("Discount must be between 0% and 100%");
        assertThatThrownBy(() -> Percent.parse("ten")).hasMessage("Type a discount like 10 or 12.5");
    }

    @Test
    void formatsWithoutTrailingZeros() {
        assertThat(Percent.format(500)).isEqualTo("5");
        assertThat(Percent.format(1250)).isEqualTo("12.5");
        assertThat(Percent.format(1800)).isEqualTo("18");
    }
}
