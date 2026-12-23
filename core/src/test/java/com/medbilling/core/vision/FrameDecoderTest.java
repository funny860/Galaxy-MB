package com.medbilling.core.vision;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.vision.TestImages.busy;
import static com.medbilling.core.vision.TestImages.code;
import static com.medbilling.core.vision.TestImages.gs1;
import static com.medbilling.core.vision.TestImages.lit;
import static com.medbilling.core.vision.TestImages.onBusyBackground;
import static com.medbilling.core.vision.TestImages.rotated;
import static com.medbilling.core.vision.TestImages.scaled;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.BarcodeFormat;
import com.medbilling.core.TestData;
import com.medbilling.core.catalog.BarcodeRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.scan.ScanResolver;
import com.medbilling.core.scan.ScanResult;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FrameDecoderTest {
    private final FrameDecoder decoder = new FrameDecoder();

    @ParameterizedTest
    @CsvSource({
        "QR_CODE, https://example.com/rx/42, 300, 300",
        "DATA_MATRIX, MB0000003, 200, 200",
        "EAN_13, 8901234567890, 400, 160",
        "EAN_8, 96385074, 300, 140",
        "UPC_A, 036000291452, 400, 160",
        "CODE_128, MB0000003, 400, 140",
    })
    void readsEachKindOfCode(BarcodeFormat format, String text, int width, int height) {
        assertThat(decoder.decode(code(format, text, width, height))).containsExactly(text);
    }

    @ParameterizedTest
    @CsvSource({
        "QR_CODE, https://example.com/rx/42, 30",
        "QR_CODE, https://example.com/rx/42, 160",
        "DATA_MATRIX, MB0000003, 90",
        "DATA_MATRIX, MB0000003, 20",
        "EAN_13, 8901234567890, 90",
        "EAN_13, 8901234567890, 6",
        "CODE_128, MB0000003, 270",
    })
    void readsTurnedCodes(BarcodeFormat format, String text, double degrees) {
        BufferedImage turned = rotated(code(format, text, 400, format.toString().startsWith("EAN")
                || format == BarcodeFormat.CODE_128 ? 160 : 400), degrees);
        assertThat(decoder.decode(turned)).containsExactly(text);
    }

    @ParameterizedTest
    @CsvSource({
        "QR_CODE, https://example.com/rx/42, 260, 260",
        "DATA_MATRIX, MB0000003, 180, 180",
        "EAN_13, 8901234567890, 380, 150",
        "CODE_128, MB0000003, 380, 130",
    })
    void readsCodesOnABusyCounterInDimLight(BarcodeFormat format, String text, int width, int height) {
        BufferedImage small = scaled(code(format, text, width, height), 0.8);
        BufferedImage frame = lit(onBusyBackground(small, 640, 480, 150, 140, 7), 0.75, 5, 7);
        assertThat(decoder.decode(frame)).containsExactly(text);
    }

    @Test
    void aPictureWithNoCodeGivesNothing() {
        assertThat(decoder.decode(busy(640, 480, 3))).isEmpty();
    }

    @Test
    void gs1DataMatrixReadsAsTheScannerWouldType() {
        String typed = "0108901234567890172708311" + "0DL2";
        BufferedImage frame = onBusyBackground(gs1(BarcodeFormat.DATA_MATRIX, typed, 200, 200), 640, 480, 200,
                120, 11);
        assertThat(decoder.decode(frame)).containsExactly(typed);
    }

    @Test
    void gs1DataMatrixFromTheCameraBillsTheRightBatch() {
        try (Database db = TestData.seededDb()) {
            BatchRepository batches = new BatchRepository(db, CLOCK);
            Batch dl2 = TestData.batch(batches, DOLO, "DL2", "2027-09", 3020, 50);   // later than DL1's 2027-08
            ScanResolver resolver = new ScanResolver(new BarcodeRepository(db, CLOCK), batches);
            String gtinBatchExpiry = "0108901234567890" + "10DL2\u001D" + "17270930";
            BufferedImage frame = gs1(BarcodeFormat.DATA_MATRIX, gtinBatchExpiry, 200, 200);

            String read = decoder.decode(frame).get(0);

            assertThat(resolver.resolve(read)).isEqualTo(new ScanResult.BatchHit(dl2.id()));
        }
    }

    @Test
    void gs1Code128ReadsWithItsSeparators() {
        String typed = "0108901234567890" + "10DL2\u001D" + "17270930";
        assertThat(decoder.decode(gs1(BarcodeFormat.CODE_128, "\u00f1" + "0108901234567890" + "10DL2\u00f1"
                + "17270930", 600, 160))).containsExactly(typed);
    }

    @Test
    void aGs1CodeComesBeforeAPlainOneInTheSameFrame() {
        BufferedImage frame = onBusyBackground(code(BarcodeFormat.EAN_13, "8901234567890", 380, 150), 800, 480,
                20, 160, 5);
        java.awt.Graphics2D g = frame.createGraphics();
        g.drawImage(gs1(BarcodeFormat.DATA_MATRIX, "0108901234567890" + "10DL1", 200, 200), 520, 140, null);
        g.dispose();
        assertThat(decoder.decode(frame)).containsExactly("0108901234567890" + "10DL1", "8901234567890");
    }
}
