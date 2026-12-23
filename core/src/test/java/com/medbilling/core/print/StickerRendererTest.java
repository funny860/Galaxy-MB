package com.medbilling.core.print;

import static com.medbilling.core.TestData.DOLO;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.medbilling.core.money.Money;
import com.medbilling.core.stock.Batch;
import java.awt.image.BufferedImage;
import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StickerRendererTest {
    @Test
    void rendersAScannableShortCode() throws Exception {
        Batch dl1 = new Batch(UUID.randomUUID(), "MB0000001", DOLO.id(), "DL1", YearMonth.of(2027, 8),
                Money.ofPaise(3020), Money.ZERO, 140);
        BufferedImage img = StickerRenderer.render(DOLO, dl1);
        assertThat(img.getWidth()).isEqualTo(400);
        assertThat(img.getHeight()).isEqualTo(200);
        var bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(img)));
        assertThat(new MultiFormatReader().decode(bitmap).getText()).isEqualTo("MB0000001");
    }
}
