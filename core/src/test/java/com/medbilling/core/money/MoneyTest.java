package com.medbilling.core.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {
    @Test
    void parsesRupeesAsShopsWriteThem() {
        assertThat(Money.parseRupees("1,234.50")).isEqualTo(Money.ofPaise(123450));
        assertThat(Money.parseRupees("60.4")).isEqualTo(Money.ofPaise(6040));
        assertThat(Money.parseRupees("₹ 60")).isEqualTo(Money.ofPaise(6000));
        assertThat(Money.parseRupees("Rs. 7")).isEqualTo(Money.ofPaise(700));
        assertThatThrownBy(() -> Money.parseRupees("abc")).hasMessage("amount 'abc' not understood");
        assertThatThrownBy(() -> Money.parseRupees("12.345")).hasMessage("amount '12.345' not understood");
    }

    @Test
    void formatsInIndianGroupingAndPlain() {
        assertThat(Money.ofPaise(12345650).toIndianString()).isEqualTo("1,23,456.50");
        assertThat(Money.ofPaise(99900).toIndianString()).isEqualTo("999.00");
        assertThat(Money.ofPaise(-35).toIndianString()).isEqualTo("-0.35");
        assertThat(Money.ofPaise(6040).toPlainString()).isEqualTo("60.40");
        assertThat(Money.ofPaise(-46).toPlainString()).isEqualTo("-0.46");
    }

    @Test
    void dividesRoundingHalfUp() {
        assertThat(Money.divideHalfUp(5, 2)).isEqualTo(3);
        assertThat(Money.divideHalfUp(4, 3)).isEqualTo(1);
        assertThat(Money.divideHalfUp(54_360_000, 10_500)).isEqualTo(5177);
    }

    @Test
    void addsSubtractsAndNegates() {
        assertThat(Money.ofPaise(100).plus(Money.ofPaise(50))).isEqualTo(Money.ofPaise(150));
        assertThat(Money.ofPaise(100).minus(Money.ofPaise(150))).isEqualTo(Money.ofPaise(-50));
        assertThat(Money.ofPaise(39).negate()).isEqualTo(Money.ofPaise(-39));
        assertThat(Money.ZERO.isZero()).isTrue();
        assertThat(Money.ofPaise(1).compareTo(Money.ofPaise(2))).isNegative();
    }
}
