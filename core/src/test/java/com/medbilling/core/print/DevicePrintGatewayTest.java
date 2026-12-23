package com.medbilling.core.print;

import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillCalculator;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.billing.Prescription;
import com.medbilling.core.money.Money;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.stock.Batch;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DevicePrintGatewayTest {
    private final Batch dl1 = new Batch(UUID.randomUUID(), "MB0000001", DOLO.id(), "DL1", YearMonth.of(2027, 8),
            Money.ofPaise(3020), Money.ZERO, 140);
    private final List<BillLine> lines = List.of(BillLine.of(DOLO, dl1, 20));
    private final Bill anyBill = new Bill(UUID.randomUUID(), "26-27/000001", LocalDateTime.of(2026, 12, 17, 14, 0),
            "", "", Prescription.NONE, lines, BillCalculator.calculate(lines), false);

    @Test
    void blankPrinterNamesSendPeopleToSettings() {
        var gateway = new DevicePrintGateway();
        assertThatThrownBy(() -> gateway.printReceipt(anyBill, ShopProfile.defaults()))
                .isInstanceOf(PrintFailedException.class)
                .hasMessage("No receipt printer set. Choose one in Settings.");
        assertThatThrownBy(() -> gateway.printStickers(List.of(new StickerJob(DOLO, dl1, 1)), ShopProfile.defaults()))
                .hasMessage("No label printer set. Choose one in Settings.");
    }

    @Test
    void missingStickerPrinterIsNamed() {
        assertThatThrownBy(() -> StickerPrinter.print("No Such Printer", List.of()))
                .isInstanceOf(PrintFailedException.class).hasMessage("Printer 'No Such Printer' not found");
    }
}
