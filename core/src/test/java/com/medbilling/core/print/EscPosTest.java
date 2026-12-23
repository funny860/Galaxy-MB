package com.medbilling.core.print;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class EscPosTest {
    @Test
    void encodesLinesAsAsciiThenFeedsAndCuts() {
        assertThat(EscPos.encode(List.of("AB", "₹"))).containsExactly(
                0x1B, 0x40, 'A', 'B', 0x0A, '?', 0x0A, 0x0A, 0x0A, 0x0A, 0x0A, 0x1D, 0x56, 0x42, 0x00);
    }
}
