package com.medbilling.core.scan;

import com.medbilling.core.catalog.BarcodeRepository;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Turns whatever the scanner typed into a batch, an item, or unknown. */
public final class ScanResolver {
    private static final Pattern STICKER = Pattern.compile("MB\\d{7}");
    private static final Pattern DIGITS = Pattern.compile("\\d{8,}");

    private final BarcodeRepository codes;
    private final BatchRepository batches;

    public ScanResolver(BarcodeRepository codes, BatchRepository batches) {
        this.codes = codes;
        this.batches = batches;
    }

    public ScanResult resolve(String raw) {
        String text = raw == null ? "" : raw.strip();
        if (text.startsWith("]") && text.length() > 3) {
            text = text.substring(3);
        }
        if (STICKER.matcher(text).matches()) {
            Optional<Batch> batch = batches.findByShortCode(text);
            return batch.<ScanResult>map(b -> new ScanResult.BatchHit(b.id())).orElse(new ScanResult.Unknown(text));
        }
        Optional<Gs1Data> gs1 = Gs1Parser.parse(text);
        if (gs1.isPresent()) {
            String gtin = gs1.get().gtin();
            Optional<UUID> product = codes.findProductId(gtin);
            if (product.isEmpty() && gtin.startsWith("0")) {
                product = codes.findProductId(gtin.substring(1));
            }
            if (product.isEmpty()) {
                return new ScanResult.Unknown(gtin);
            }
            String batchNo = gs1.get().batchNo();
            if (batchNo != null) {
                Optional<Batch> batch = batches.findByProductAndBatchNo(product.get(), batchNo);
                if (batch.isPresent()) {
                    return new ScanResult.BatchHit(batch.get().id());
                }
            }
            return new ScanResult.ProductHit(product.get());
        }
        Optional<UUID> product = codes.findProductId(text);
        if (product.isEmpty() && text.length() == 13 && text.chars().allMatch(Character::isDigit)) {
            product = codes.findProductId("0" + text);
        }
        return product.<ScanResult>map(ScanResult.ProductHit::new).orElse(new ScanResult.Unknown(text));
    }

    /** True for text a scanner would type rather than a person searching by name. */
    public static boolean looksLikeCode(String text) {
        if (text == null) {
            return false;
        }
        String t = text.strip();
        if (t.isEmpty() || t.contains(" ")) {
            return false;
        }
        return DIGITS.matcher(t).matches() || STICKER.matcher(t).matches() || t.contains("://")
                || t.length() >= 16 || Gs1Parser.parse(t).isPresent();
    }
}
