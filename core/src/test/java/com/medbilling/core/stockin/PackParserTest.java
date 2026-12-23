package com.medbilling.core.stockin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PackParserTest {
    @Test
    void readsPackSizesAndUnits() {
        assertThat(PackParser.parse("1x10", "DOLO 650 TAB")).isEqualTo(new PackInfo(10, "TAB"));
        assertThat(PackParser.parse("10'S", "CEFIX 200")).isEqualTo(new PackInfo(10, "PCS"));
        assertThat(PackParser.parse("10 CAP", "NEWMOX")).isEqualTo(new PackInfo(10, "CAP"));
        assertThat(PackParser.parse("100ML", "COFREX SYRUP")).isEqualTo(new PackInfo(1, "PCS"));
        assertThat(PackParser.parse("30 GM", "BETNOVATE CREAM")).isEqualTo(new PackInfo(1, "PCS"));
        assertThat(PackParser.parse("15", "DOLO 650 TAB")).isEqualTo(new PackInfo(15, "TAB"));
        assertThat(PackParser.parse("", "DOLO 650 TAB")).isEqualTo(new PackInfo(1, "TAB"));
        assertThatThrownBy(() -> PackParser.parse("STRIP", "X")).hasMessage("pack 'STRIP' not understood");
    }

    @Test
    void packsWithAWordAfterThemAreRead() {   // these used to stop the whole invoice
        assertThat(PackParser.parse("1X10'S", "DOLO 650 TAB")).isEqualTo(new PackInfo(10, "TAB"));
        assertThat(PackParser.parse("10'S STRIP", "CEFIX 200")).isEqualTo(new PackInfo(10, "PCS"));
        assertThat(PackParser.parse("10 TABLETS", "AZEE 500")).isEqualTo(new PackInfo(10, "TAB"));
        assertThat(PackParser.parse("10 Capsules", "NEWMOX")).isEqualTo(new PackInfo(10, "CAP"));
        assertThat(PackParser.parse("1 TUBE", "BETNOVATE CREAM")).isEqualTo(new PackInfo(1, "PCS"));
        assertThat(PackParser.parse("15 GM TUBE", "BETNOVATE CREAM")).isEqualTo(new PackInfo(1, "PCS"));
        assertThat(PackParser.parse("200 ML BOTTLE", "COFREX SYRUP")).isEqualTo(new PackInfo(1, "PCS"));
        assertThat(PackParser.parse("1 VIAL", "CEFTRIAXONE INJ")).isEqualTo(new PackInfo(1, "PCS"));
        assertThatThrownBy(() -> PackParser.parse("STRIP OF 10", "X")).hasMessage("pack 'STRIP OF 10' not understood");
    }
}
