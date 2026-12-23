package com.medbilling.core.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FuzzyTest {
    @Test
    void countsEditsWithAdjacentSwapAsOne() {
        assertThat(Fuzzy.distance("paracetmol", "paracetamol")).isEqualTo(1);
        assertThat(Fuzzy.distance("azitrhal", "azithral")).isEqualTo(1);
        assertThat(Fuzzy.distance("dolo", "dolo")).isZero();
        assertThat(Fuzzy.distance("", "abc")).isEqualTo(3);
    }
}
