import com.medbilling.core.vision.OpenCvLoader;

/**
 * Run by the build against the finished jar: fails unless the camera library (OpenCV) for this operating system is
 * inside the jar and loads, so a shop never gets an installer whose camera cannot start.
 */
public class CheckCameraLibrary {
    public static void main(String[] args) {
        OpenCvLoader.require();
        System.out.println("Camera library loads: OpenCV " + org.opencv.core.Core.VERSION);
    }
}
