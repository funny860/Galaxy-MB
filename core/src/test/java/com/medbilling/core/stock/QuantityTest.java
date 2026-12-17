package com.medbilling.core.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class QuantityTest {
    @Test
    void packsOrLooseUnits() {
        assertThat(Quantity.parseUnits("2", 10)).isEqualTo(20);
        assertThat(Quantity.parseUnits("15t", 10)).isEqualTo(15);
        assertThat(Quantity.parseUnits(" 15 T ", 10)).isEqualTo(15);
        assertThat(Quantity.parseUnits("1", 1)).isEqualTo(1);
        assertThatThrownBy(() -> Quantity.parseUnits("0", 10)).hasMessage("Quantity must be more than 0");
        assertThatThrownBy(() -> Quantity.parseUnits("abc", 10)).hasMessage("Type packs (2) or loose units (15t)");
    }

    @Test
    void displaysPacksWhenTheyDivideEvenly() {
        assertThat(Quantity.display(20, 10, "TAB")).isEqualTo("2x10");
        assertThat(Quantity.display(15, 10, "TAB")).isEqualTo("15 TAB");
        assertThat(Quantity.display(1, 1, "PCS")).isEqualTo("1 PCS");
    }
}
