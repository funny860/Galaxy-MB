package com.medbilling.core.vision;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Pictures for camera tests: codes made with ZXing's writers, pack-like pictures, and what a camera does to them. */
public final class TestImages {
    private TestImages() {
    }

    /** A code as ZXing writes it, black on white with a quiet zone. */
    public static BufferedImage code(BarcodeFormat format, String text, int width, int height) {
        return code(format, text, width, height, false);
    }

    /** A GS1 code: FNC1 first, and a group separator (\u001D) between variable-length fields. */
    public static BufferedImage gs1(BarcodeFormat format, String text, int width, int height) {
        return code(format, text, width, height, true);
    }

    private static BufferedImage code(BarcodeFormat format, String text, int width, int height, boolean gs1) {
        Map<EncodeHintType, Object> hints = new HashMap<>();
        if (gs1) {
            hints.put(EncodeHintType.GS1_FORMAT, true);
        }
        try {
            BitMatrix m = new MultiFormatWriter().encode(text, format, width, height, hints);
            return withQuietZone(MatrixToImageWriter.toBufferedImage(m));
        } catch (WriterException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** The picture turned by {@code degrees} about its centre, on white, on a canvas large enough to hold it. */
    public static BufferedImage rotated(BufferedImage src, double degrees) {
        double r = Math.toRadians(degrees);
        double sin = Math.abs(Math.sin(r));
        double cos = Math.abs(Math.cos(r));
        int w = (int) Math.ceil(src.getWidth() * cos + src.getHeight() * sin);
        int h = (int) Math.ceil(src.getWidth() * sin + src.getHeight() * cos);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        smooth(g);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.translate(w / 2.0, h / 2.0);
        g.rotate(r);
        g.drawImage(src, -src.getWidth() / 2, -src.getHeight() / 2, null);
        g.dispose();
        return out;
    }

    /** The picture scaled by {@code factor}. */
    public static BufferedImage scaled(BufferedImage src, double factor) {
        int w = (int) Math.round(src.getWidth() * factor);
        int h = (int) Math.round(src.getHeight() * factor);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        smooth(g);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** Each colour multiplied by {@code factor} (below 1 darker, above 1 brighter), then camera-like noise. */
    public static BufferedImage lit(BufferedImage src, double factor, double noise, long seed) {
        Random random = new Random(seed);
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < src.getHeight(); y++) {
            for (int x = 0; x < src.getWidth(); x++) {
                int rgb = src.getRGB(x, y);
                double n = random.nextGaussian() * noise;
                int r = clamp(((rgb >> 16) & 0xFF) * factor + n);
                int gr = clamp(((rgb >> 8) & 0xFF) * factor + n);
                int b = clamp((rgb & 0xFF) * factor + n);
                out.setRGB(x, y, (r << 16) | (gr << 8) | b);
            }
        }
        return out;
    }

    /** A cluttered counter, {@code width} by {@code height}, with {@code thing} placed at (x, y). */
    public static BufferedImage onBusyBackground(BufferedImage thing, int width, int height, int x, int y,
            long seed) {
        BufferedImage out = busy(width, height, seed);
        Graphics2D g = out.createGraphics();
        g.drawImage(thing, x, y, null);
        g.dispose();
        return out;
    }

    /** A cluttered picture with nothing in it to find: shapes, lines and words in many colours. */
    public static BufferedImage busy(int width, int height, long seed) {
        Random random = new Random(seed);
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        smooth(g);
        g.setColor(new Color(150 + random.nextInt(60), 130 + random.nextInt(60), 110 + random.nextInt(60)));
        g.fillRect(0, 0, width, height);
        for (int i = 0; i < 60; i++) {
            g.setColor(new Color(random.nextInt(256), random.nextInt(256), random.nextInt(256)));
            int x = random.nextInt(width);
            int y = random.nextInt(height);
            int s = 10 + random.nextInt(90);
            switch (random.nextInt(4)) {
                case 0 -> g.fillOval(x, y, s, s * 2 / 3);
                case 1 -> g.fillRect(x, y, s, s / 2);
                case 2 -> {
                    g.setStroke(new BasicStroke(1 + random.nextInt(5)));
                    g.drawLine(x, y, x + random.nextInt(200) - 100, y + random.nextInt(200) - 100);
                }
                default -> {
                    g.setFont(new Font(Font.SERIF, Font.ITALIC, 14 + random.nextInt(20)));
                    g.drawString(WORDS[random.nextInt(WORDS.length)], x, y);
                }
            }
        }
        g.dispose();
        return out;
    }

    private static final String[] WORDS = {"Tuesday", "receipt", "rubber band", "pen", "calculator", "tea",
        "notebook", "Rs 120", "stapler", "keys", "phone", "glasses"};

    /**
     * A medicine carton's front, 640 by 400: a coloured band, the brand in large letters, the salt and maker in
     * smaller ones, a logo and a pattern. The seed makes each pack's layout its own.
     */
    public static BufferedImage pack(String brand, String salt, String maker, Color colour, long seed) {
        Random random = new Random(seed);
        int w = 640;
        int h = 400;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        smooth(g);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(colour);
        int band = 90 + random.nextInt(60);
        g.fillRect(0, h - band, w, band);
        g.fillRect(0, 0, w, 24 + random.nextInt(20));
        for (int i = 0; i < 14; i++) {               // the pack's own pattern
            g.setColor(i % 2 == 0 ? colour.darker() : colour.brighter());
            int x = random.nextInt(w);
            int y = h - band + random.nextInt(band);
            int s = 12 + random.nextInt(40);
            if (random.nextBoolean()) {
                g.fillOval(x, y, s, s);
            } else {
                g.fillPolygon(new int[] {x, x + s, x + s / 2}, new int[] {y + s, y + s, y}, 3);
            }
        }
        g.setColor(colour.darker().darker());          // logo
        int lx = 470 + random.nextInt(60);
        int ly = 60 + random.nextInt(40);
        g.setStroke(new BasicStroke(6));
        g.drawOval(lx, ly, 90, 90);
        g.drawLine(lx + 10, ly + 45, lx + 80, ly + 45);
        g.drawLine(lx + 45, ly + 10, lx + 45, ly + 80);
        g.setColor(new Color(20, 20, 20));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 72));
        g.drawString(brand, 30 + random.nextInt(20), 140 + random.nextInt(20));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 26));
        g.drawString(salt, 34, 200 + random.nextInt(10));
        g.setFont(new Font(Font.SERIF, Font.ITALIC, 22));
        g.drawString(maker, 34, 240 + random.nextInt(10));
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
        g.drawString("10 x 10 Tablets", 34, h - band / 2);
        g.dispose();
        return out;
    }

    /** What a counter camera sees of a pack: smaller or larger, turned, lit differently, noisy, on a counter. */
    public static BufferedImage photographed(BufferedImage pack, double scale, double degrees, double light,
            long seed) {
        BufferedImage turned = rotated(scaled(pack, scale), degrees);
        BufferedImage scene = onBusyBackground(turned, Math.max(800, turned.getWidth() + 120),
                Math.max(600, turned.getHeight() + 120), 60, 60, seed);
        return lit(scene, light, 6, seed);
    }

    /**
     * What a fixed webcam sees behind the counter, {@code width} by {@code height}: shelves full of medicine cartons,
     * each one different, with the shelf boards between the rows.
     */
    public static BufferedImage shelf(int width, int height, long seed) {
        Random random = new Random(seed);
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        smooth(g);
        g.setColor(new Color(120, 90, 60));
        g.fillRect(0, 0, width, height);
        int rows = 5;
        int columns = 8;
        int rowHeight = height / rows;
        int columnWidth = width / columns;
        int n = 0;
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                n++;
                Color colour = new Color(40 + random.nextInt(200), 40 + random.nextInt(200), 40 + random.nextInt(200));
                BufferedImage carton = pack(SHELF_BRANDS[random.nextInt(SHELF_BRANDS.length)] + " " + n,
                        "Tablets IP " + (5 * (1 + random.nextInt(100))) + " mg", "Pharma Ltd", colour, seed * 100 + n);
                int w = columnWidth - 6 - random.nextInt(14);
                int h = rowHeight - 14 - random.nextInt(18);
                g.drawImage(carton, column * columnWidth + 3, row * rowHeight + rowHeight - 6 - h, w, h, null);
            }
            g.setColor(new Color(90, 60, 35));
            g.fillRect(0, row * rowHeight + rowHeight - 6, width, 6);
        }
        g.dispose();
        return out;
    }

    private static final String[] SHELF_BRANDS = {"AZITHRAL", "PAN 40", "CROCIN", "ALLEGRA", "MONTEK", "LIV 52",
        "BECOSULES", "ZINCOVIT", "SHELCAL", "TELMA", "AMLOKIND", "GLYCOMET", "RANTAC", "OMEZ", "CALPOL", "DIGENE"};

    /**
     * A fixed camera's frame: the {@code background} with the pack held up in it (scaled, turned, its top-left corner
     * at x, y), lit and with camera noise of its own.
     */
    public static BufferedImage heldUp(BufferedImage background, BufferedImage pack, double scale, double degrees,
            int x, int y, long seed) {
        BufferedImage scene = new BufferedImage(background.getWidth(), background.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scene.createGraphics();
        g.drawImage(background, 0, 0, null);
        if (pack != null) {
            g.drawImage(rotated(scaled(pack, scale), degrees), x, y, null);
        }
        g.dispose();
        return lit(scene, 1.0, 6, seed);
    }

    /** A white border, as printed codes have; ZXing's Data Matrix writer leaves none. */
    private static BufferedImage withQuietZone(BufferedImage src) {
        int pad = Math.max(src.getWidth(), src.getHeight()) / 12;
        BufferedImage out = new BufferedImage(src.getWidth() + 2 * pad, src.getHeight() + 2 * pad,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.drawImage(src, pad, pad, null);
        g.dispose();
        return out;
    }

    private static void smooth(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setTransform(new AffineTransform(g.getTransform()));
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
