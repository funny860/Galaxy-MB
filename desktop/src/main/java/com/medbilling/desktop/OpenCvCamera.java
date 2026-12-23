package com.medbilling.desktop;

import com.medbilling.core.vision.OpenCvLoader;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.util.Locale;
import java.util.Optional;
import org.opencv.core.Mat;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/** A webcam, read through OpenCV; camera 1 is index 0. */
final class OpenCvCamera implements CameraSource {
    private final int index;
    private VideoCapture capture;

    OpenCvCamera(int index) {
        this.index = index;
    }

    @Override
    public void open() throws IOException {
        Optional<String> problem = OpenCvLoader.load();
        if (problem.isPresent()) {
            throw new IOException("The camera library could not be loaded on this PC (" + problem.get()
                    + "). Scanning and typing work as usual.");
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        // DirectShow opens most USB webcams at once on Windows; the default can take several seconds
        capture = windows ? new VideoCapture(index, Videoio.CAP_DSHOW) : new VideoCapture(index);
        if (!capture.isOpened()) {
            capture.release();
            capture = null;
            throw new IOException("Camera " + (index + 1) + " did not open. Check that it is plugged in and not "
                    + "in use by another program, or choose another camera in Settings.");
        }
        capture.set(Videoio.CAP_PROP_FRAME_WIDTH, 1280);
        capture.set(Videoio.CAP_PROP_FRAME_HEIGHT, 720);
    }

    @Override
    public BufferedImage grab() {
        if (capture == null) {
            return null;
        }
        Mat frame = new Mat();
        try {
            if (!capture.read(frame) || frame.empty()) {
                return null;
            }
            int type = frame.channels() == 1 ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_3BYTE_BGR;
            BufferedImage image = new BufferedImage(frame.cols(), frame.rows(), type);
            frame.get(0, 0, ((DataBufferByte) image.getRaster().getDataBuffer()).getData());
            return image;
        } finally {
            frame.release();
        }
    }

    @Override
    public void close() {
        if (capture != null) {
            capture.release();
            capture = null;
        }
    }
}
