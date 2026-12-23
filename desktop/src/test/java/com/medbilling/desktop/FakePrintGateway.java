package com.medbilling.desktop;

import com.medbilling.core.billing.Bill;
import com.medbilling.core.print.PrintFailedException;
import com.medbilling.core.print.PrintGateway;
import com.medbilling.core.print.StickerJob;
import com.medbilling.core.settings.ShopProfile;
import java.util.ArrayList;
import java.util.List;

/** Records what would have been printed; can be told to fail. */
public final class FakePrintGateway implements PrintGateway {
    public final List<Bill> receipts = new ArrayList<>();
    public final List<StickerJob> stickerJobs = new ArrayList<>();
    public final List<List<String>> reports = new ArrayList<>();
    private String failure;

    /** Every later call throws {@link PrintFailedException} with this message. */
    public void failWith(String message) {
        failure = message;
    }

    @Override
    public void printReceipt(Bill bill, ShopProfile shop) {
        if (failure != null) {
            throw new PrintFailedException(failure);
        }
        receipts.add(bill);
    }

    @Override
    public void printLines(List<String> lines, ShopProfile shop) {
        if (failure != null) {
            throw new PrintFailedException(failure);
        }
        reports.add(List.copyOf(lines));
    }

    @Override
    public void printStickers(List<StickerJob> jobs, ShopProfile shop) {
        if (failure != null) {
            throw new PrintFailedException(failure);
        }
        stickerJobs.addAll(jobs);
    }
}
