package com.medbilling.core.print;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.settings.ShopProfile;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Prints on the printers chosen in Settings. */
public final class DevicePrintGateway implements PrintGateway {
    @Override
    public void printReceipt(Bill bill, ShopProfile shop) {
        if (shop.receiptPrinter().isBlank()) {
            throw new PrintFailedException("No receipt printer set. Choose one in Settings.");
        }
        PrinterOutput.sendRaw(shop.receiptPrinter(), EscPos.encode(ReceiptFormatter.format(bill, shop)));
    }

    @Override
    public void printLines(List<String> lines, ShopProfile shop) {
        if (shop.receiptPrinter().isBlank()) {
            throw new PrintFailedException("No receipt printer set. Choose one in Settings.");
        }
        PrinterOutput.sendRaw(shop.receiptPrinter(), EscPos.encode(lines));
    }

    @Override
    public void printStickers(List<StickerJob> jobs, ShopProfile shop) {
        if (shop.labelPrinter().isBlank()) {
            throw new PrintFailedException("No label printer set. Choose one in Settings.");
        }
        List<BufferedImage> labels = new ArrayList<>();
        for (StickerJob job : jobs) {
            BufferedImage image = StickerRenderer.render(job.product(), job.batch());
            for (int i = 0; i < job.copies(); i++) {
                labels.add(image);
            }
        }
        StickerPrinter.print(shop.labelPrinter(), labels);
    }
}
