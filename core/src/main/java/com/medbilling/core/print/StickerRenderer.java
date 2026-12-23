package com.medbilling.core.print;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.Expiry;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Map;

/** Draws a 50 x 25 mm shop sticker: item name, a Code 128 barcode of the short code, and the batch details. */
public final class StickerRenderer {
    public static final int WIDTH_PX = 400;
    public static final int HEIGHT_PX = 200;
    private static final int MARGIN = 12;
    private static final int BARCODE_WIDTH = 360;
    private static final int BARCODE_HEIGHT = 90;

    private StickerRenderer() {
    }

    public static BufferedImage render(Product product, Batch batch) {
        BufferedImage img = new BufferedImage(WIDTH_PX, HEIGHT_PX, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, WIDTH_PX, HEIGHT_PX);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            g.setColor(Color.BLACK);

            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
            FontMetrics nameMetrics = g.getFontMetrics();
            g.drawString(fit(product.name(), nameMetrics, WIDTH_PX - 2 * MARGIN), MARGIN,
                    MARGIN + nameMetrics.getAscent());

            int barcodeTop = MARGIN + nameMetrics.getHeight() + 6;
            BitMatrix bars = new Code128Writer().encode(batch.shortCode(), BarcodeFormat.CODE_128, BARCODE_WIDTH,
                    BARCODE_HEIGHT, Map.of(EncodeHintType.MARGIN, 10));
            int left = (WIDTH_PX - bars.getWidth()) / 2;
            for (int x = 0; x < bars.getWidth(); x++) {
                for (int y = 0; y < bars.getHeight(); y++) {
                    if (bars.get(x, y)) {
                        img.setRGB(left + x, barcodeTop + y, 0x000000);
                    }
                }
            }

            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));
            FontMetrics detailMetrics = g.getFontMetrics();
            String details = batch.shortCode() + "  B:" + batch.batchNo() + "  EXP " + Expiry.format(batch.expiry())
                    + "  MRP " + batch.mrp().toPlainString();
            g.drawString(fit(details, detailMetrics, WIDTH_PX - 2 * MARGIN), MARGIN,
                    barcodeTop + bars.getHeight() + 4 + detailMetrics.getAscent());
        } finally {
            g.dispose();
        }
        return img;
    }

    private static String fit(String text, FontMetrics metrics, int width) {
        if (metrics.stringWidth(text) <= width) {
            return text;
        }
        String cut = text;
        while (!cut.isEmpty() && metrics.stringWidth(cut) > width) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut;
    }
}
