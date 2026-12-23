package com.medbilling.desktop;

import java.awt.image.BufferedImage;
import java.io.IOException;

/** A camera that gives pictures: a webcam through OpenCV, or a fake in tests. */
public interface CameraSource extends AutoCloseable {
    /** Opens the camera; the exception's message tells the pharmacist what to do when it cannot. */
    void open() throws IOException;

    /** The next picture, or null when the camera gave none this time. */
    BufferedImage grab();

    @Override
    void close();
}
