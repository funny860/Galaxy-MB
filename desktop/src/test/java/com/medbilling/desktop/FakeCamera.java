package com.medbilling.desktop;

import java.awt.image.BufferedImage;
import java.io.IOException;

/** A camera for tests: serves whatever picture it is shown, about 30 times a second, or fails to open. */
final class FakeCamera implements CameraSource {
    volatile BufferedImage showing = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
    volatile String openFailure;
    volatile boolean open;
    volatile int opened;

    void show(BufferedImage picture) {
        showing = picture;
    }

    @Override
    public void open() throws IOException {
        if (openFailure != null) {
            throw new IOException(openFailure);
        }
        open = true;
        opened++;
    }

    @Override
    public BufferedImage grab() {
        try {
            Thread.sleep(30);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return showing;
    }

    @Override
    public void close() {
        open = false;
    }
}
