package com.medbilling.core.vision;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;

/**
 * The box drawn on the camera picture. The pharmacist holds the pack inside it, and only what is inside is taught or
 * looked at, so less of the shop behind the pack gets in and the pack is seen in more detail.
 */
public final class PackBox {
    /** The box's height as a share of the picture's; it is a third wider than tall, like most cartons. */
    static final double HEIGHT_SHARE = 0.6;

    private PackBox() {
    }

    /** Where the box is in a picture of this size, in the middle. */
    public static Rectangle in(int width, int height) {
        int h = Math.max(1, (int) Math.round(height * HEIGHT_SHARE));
        int w = Math.max(1, Math.min(width, (int) Math.round(h * 4.0 / 3)));
        h = Math.min(h, height);
        return new Rectangle((width - w) / 2, (height - h) / 2, w, h);
    }

    /** A copy of what is inside the box. */
    public static BufferedImage crop(BufferedImage picture) {
        Rectangle r = in(picture.getWidth(), picture.getHeight());
        BufferedImage inside = new BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = inside.createGraphics();
        g.drawImage(picture, -r.x, -r.y, null);
        g.dispose();
        return inside;
    }
}
