package com.medbilling.core.print;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.settings.ShopProfile;
import java.util.List;

/** Where receipts and stickers go. */
public interface PrintGateway {
    void printReceipt(Bill bill, ShopProfile shop);

    void printStickers(List<StickerJob> jobs, ShopProfile shop);

    /** Prints ready-made lines, such as the day-end report, on the receipt printer. */
    default void printLines(List<String> lines, ShopProfile shop) {
        throw new PrintFailedException("This printer cannot print reports");
    }
}
