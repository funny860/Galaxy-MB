package com.medbilling.core.vision;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.ResultMetadataType;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.GenericMultipleBarcodeReader;
import com.medbilling.core.scan.Gs1Parser;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the codes in a camera frame: EAN-13, EAN-8, UPC-A, Code 128, QR and Data Matrix. Each code comes out as a
 * scanner would type it, so it goes through the same resolver as a scan; a GS1 code keeps its group separators.
 */
public final class FrameDecoder {
    private static final char GS = '\u001D';
    private static final Map<DecodeHintType, Object> HINTS = Map.of(
            DecodeHintType.POSSIBLE_FORMATS, EnumSet.of(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8,
                    BarcodeFormat.UPC_A, BarcodeFormat.CODE_128, BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX),
            DecodeHintType.TRY_HARDER, Boolean.TRUE,
            DecodeHintType.ASSUME_GS1, Boolean.TRUE);       // Code 128 then gives FNC1 separators as GS
    /** ZXing looks for a Data Matrix from the middle of the picture out; one off-centre is looked for in tiles. */
    private static final Map<DecodeHintType, Object> DATA_MATRIX_ONLY = Map.of(
            DecodeHintType.POSSIBLE_FORMATS, EnumSet.of(BarcodeFormat.DATA_MATRIX),
            DecodeHintType.TRY_HARDER, Boolean.TRUE);

    /** Every code found in the frame, each once; GS1 codes (which carry batch and expiry) first. */
    public List<String> decode(BufferedImage frame) {
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(frame)));
        Result[] results;
        try {
            results = new GenericMultipleBarcodeReader(new MultiFormatReader()).decodeMultiple(bitmap, HINTS);
        } catch (NotFoundException e) {
            results = dataMatrixInTiles(bitmap);
        }
        Set<String> codes = new LinkedHashSet<>();
        for (Result r : results) {
            String text = typed(r);
            if (!text.isEmpty()) {
                codes.add(text);
            }
        }
        List<String> found = new ArrayList<>(codes);
        found.sort(Comparator.comparing(text -> Gs1Parser.parse(text).isPresent() ? 0 : 1));
        return List.copyOf(found);
    }

    /**
     * Looks for a Data Matrix in half-size tiles whose centres are an eighth of the frame apart, so one is near the
     * code's centre wherever it is; the first found, or none.
     */
    private static Result[] dataMatrixInTiles(BinaryBitmap bitmap) {
        int w = bitmap.getWidth() / 2;
        int h = bitmap.getHeight() / 2;
        MultiFormatReader reader = new MultiFormatReader();
        reader.setHints(DATA_MATRIX_ONLY);
        for (int row = 0; row <= 4; row++) {
            for (int col = 0; col <= 4; col++) {
                try {
                    return new Result[] {reader.decodeWithState(bitmap.crop(col * w / 4, row * h / 4, w, h))};
                } catch (NotFoundException e) {
                    // not in this tile
                }
            }
        }
        return new Result[0];
    }

    /** The text as a scanner types it: no symbology prefix, no separator before the first field or after the last. */
    private static String typed(Result r) {
        String text = r.getText() == null ? "" : r.getText();
        if (text.startsWith("]C1")) {
            text = text.substring(3);
        }
        if (isGs1(r) || Gs1Parser.parse(text.replace(String.valueOf(GS), "")).isPresent()) {
            int start = 0;
            int end = text.length();
            while (start < end && text.charAt(start) == GS) {
                start++;
            }
            while (end > start && text.charAt(end - 1) == GS) {
                end--;
            }
            text = text.substring(start, end);
        }
        return text.strip();
    }

    /** Whether the symbol starts with FNC1, as GS1 codes do (symbology identifiers ]C1, ]d2, ]Q3). */
    private static boolean isGs1(Result r) {
        Object id = r.getResultMetadata() == null ? null
                : r.getResultMetadata().get(ResultMetadataType.SYMBOLOGY_IDENTIFIER);
        return id != null && List.of("]C1", "]d2", "]Q3").contains(id.toString());
    }
}
