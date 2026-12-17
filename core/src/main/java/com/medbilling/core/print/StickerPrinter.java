package com.medbilling.core.print;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.Paper;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.util.Arrays;
import java.util.List;
import javax.print.PrintService;
import javax.print.PrintServiceLookup;

/** Prints sticker images on a label printer, one 50 x 25 mm page each. */
public final class StickerPrinter {
    private static final double POINTS_PER_MM = 72 / 25.4;
    private static final double PAGE_WIDTH = 50 * POINTS_PER_MM;
    private static final double PAGE_HEIGHT = 25 * POINTS_PER_MM;

    private StickerPrinter() {
    }

    public static void print(String printerName, List<BufferedImage> labels) {
        PrintService service = Arrays.stream(PrintServiceLookup.lookupPrintServices(null, null))
                .filter(s -> s.getName().equals(printerName))
                .findFirst()
                .orElseThrow(() -> new PrintFailedException("Printer '" + printerName + "' not found"));
        if (labels.isEmpty()) {
            return;
        }
        PrinterJob job = PrinterJob.getPrinterJob();
        Paper paper = new Paper();
        paper.setSize(PAGE_WIDTH, PAGE_HEIGHT);
        paper.setImageableArea(0, 0, PAGE_WIDTH, PAGE_HEIGHT);
        PageFormat page = job.defaultPage();
        page.setPaper(paper);
        page.setOrientation(PageFormat.PORTRAIT);
        Printable printable = (graphics, format, index) -> {
            if (index >= labels.size()) {
                return Printable.NO_SUCH_PAGE;
            }
            Graphics2D g = (Graphics2D) graphics;
            g.translate(format.getImageableX(), format.getImageableY());
            g.drawImage(labels.get(index), 0, 0, (int) Math.round(PAGE_WIDTH), (int) Math.round(PAGE_HEIGHT), null);
            return Printable.PAGE_EXISTS;
        };
        try {
            job.setPrintService(service);
            job.setPrintable(printable, page);
            job.print();
        } catch (PrinterException e) {
            throw new PrintFailedException(e.getMessage(), e);
        }
    }
}
