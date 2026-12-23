package com.medbilling.core.print;

import java.util.Arrays;
import java.util.List;
import javax.print.DocFlavor;
import javax.print.DocPrintJob;
import javax.print.PrintException;
import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.SimpleDoc;

/** Sends raw bytes to an installed printer. */
public final class PrinterOutput {
    private PrinterOutput() {
    }

    public static void sendRaw(String printerName, byte[] data) {
        PrintService service = Arrays.stream(PrintServiceLookup.lookupPrintServices(null, null))
                .filter(s -> s.getName().equals(printerName))
                .findFirst()
                .orElseThrow(() -> new PrintFailedException("Printer '" + printerName + "' not found"));
        DocPrintJob job = service.createPrintJob();
        try {
            job.print(new SimpleDoc(data, DocFlavor.BYTE_ARRAY.AUTOSENSE, null), null);
        } catch (PrintException e) {
            throw new PrintFailedException(e.getMessage(), e);
        }
    }

    /** Names of the printers installed on this computer. */
    public static List<String> printerNames() {
        return Arrays.stream(PrintServiceLookup.lookupPrintServices(null, null)).map(PrintService::getName).toList();
    }
}
