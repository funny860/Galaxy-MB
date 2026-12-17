package com.medbilling.core.print;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PrinterOutputTest {
    @Test
    void unknownPrinterIsReportedByName() {
        assertThatThrownBy(() -> PrinterOutput.sendRaw("No Such Printer", new byte[] {1}))
                .isInstanceOf(PrintFailedException.class).hasMessage("Printer 'No Such Printer' not found");
    }
}
