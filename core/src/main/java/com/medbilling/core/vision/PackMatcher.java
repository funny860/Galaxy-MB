package com.medbilling.core.vision;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.opencv.calib3d.Calib3d;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.DMatch;
import org.opencv.core.KeyPoint;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfDMatch;
import org.opencv.core.MatOfKeyPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.features2d.BFMatcher;
import org.opencv.features2d.ORB;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

/**
 * Suggests which taught pack a picture shows. Each photo's ORB features are matched to the picture's; matches
 * that pass the ratio test must also agree on one perspective (a RANSAC homography), and the number that do is the
 * match strength. A match found in the very same spot of the photo and the picture is left out: with a fixed camera
 * that is the shop behind the pack, which is in every photo. Up to three items are suggested, strongest first; none
 * when nothing agrees well enough.
 */
public final class PackMatcher {
    public static final int MAX_SUGGESTIONS = 3;
    /** Fewest points agreeing on one perspective for an item to be suggested at all. */
    public static final int MIN_POINTS = 20;
    static final int STRONG_POINTS = 60;
    static final int FAIR_POINTS = 35;

    private static final int FEATURES = 1000;
    private static final double RATIO = 0.75;
    private static final double RANSAC_PIXELS = 5.0;
    /**
     * A point that sits within this many pixels of the same spot in the photo and in the picture belongs to what stays
     * still behind a fixed camera (shelves, the counter), not to a pack held up by hand, so it is not counted.
     */
    static final double STILL_PIXELS = 4.0;

    private final PackPhotoRepository photos;
    private final Map<UUID, Taught> index = new LinkedHashMap<>();

    public PackMatcher(PackPhotoRepository photos) {
        this.photos = photos;
    }

    /** Items the picture looks like, strongest first, at most three. Loads OpenCV the first time. */
    public synchronized List<PackSuggestion> match(BufferedImage picture) {
        OpenCvLoader.require();
        refresh();
        Features query = features(gray(PackPhotoRepository.fit(picture)));
        try {
            Map<UUID, Integer> best = new HashMap<>();
            if (query.descriptors.rows() >= 2) {
                for (Taught t : index.values()) {
                    int points = agreeing(query, t.features);
                    if (points >= MIN_POINTS) {
                        best.merge(t.productId, points, Math::max);
                    }
                }
            }
            List<PackSuggestion> found = new ArrayList<>();
            best.forEach((product, points) -> found.add(new PackSuggestion(product, points, strength(points))));
            found.sort(Comparator.comparingInt(PackSuggestion::points).reversed());
            return List.copyOf(found.subList(0, Math.min(MAX_SUGGESTIONS, found.size())));
        } finally {
            query.release();
        }
    }

    private static PackSuggestion.Strength strength(int points) {
        if (points >= STRONG_POINTS) {
            return PackSuggestion.Strength.STRONG;
        }
        return points >= FAIR_POINTS ? PackSuggestion.Strength.FAIR : PackSuggestion.Strength.WEAK;
    }

    /** Indexes photos stored since the last look: taught here or arrived from another counter. */
    private void refresh() {
        Set<UUID> stored = new HashSet<>(photos.ids());
        index.keySet().removeIf(id -> {
            if (!stored.contains(id)) {
                index.get(id).features.release();
                return true;
            }
            return false;
        });
        for (UUID id : stored) {
            if (!index.containsKey(id)) {
                photos.find(id).ifPresent(p -> index.put(id, new Taught(p.productId(), features(decode(p.jpeg())))));
            }
        }
    }

    /** How many of the picture's features match the photo's and agree on one perspective. */
    private static int agreeing(Features query, Features photo) {
        if (photo.descriptors.rows() < 2) {
            return 0;
        }
        List<MatOfDMatch> pairs = new ArrayList<>();
        BFMatcher matcher = BFMatcher.create(Core.NORM_HAMMING, false);
        matcher.knnMatch(query.descriptors, photo.descriptors, pairs, 2);
        Map<Integer, DMatch> byPhotoPoint = new HashMap<>();      // each photo point used once, by its best match
        for (MatOfDMatch pair : pairs) {
            DMatch[] m = pair.toArray();
            pair.release();
            if (m.length == 2 && m[0].distance < RATIO * m[1].distance) {
                byPhotoPoint.merge(m[0].trainIdx, m[0], (a, b) -> a.distance <= b.distance ? a : b);
            }
        }
        List<Point> from = new ArrayList<>();
        List<Point> to = new ArrayList<>();
        for (DMatch m : byPhotoPoint.values()) {
            Point p = photo.points[m.trainIdx];
            Point q = query.points[m.queryIdx];
            if (Math.hypot(p.x - q.x, p.y - q.y) > STILL_PIXELS) {    // in the same spot: the shop, not the pack
                from.add(p);
                to.add(q);
            }
        }
        if (from.size() < MIN_POINTS) {
            return 0;
        }
        MatOfPoint2f src = new MatOfPoint2f(from.toArray(new Point[0]));
        MatOfPoint2f dst = new MatOfPoint2f(to.toArray(new Point[0]));
        Mat mask = new Mat();
        Mat h = Calib3d.findHomography(src, dst, Calib3d.RANSAC, RANSAC_PIXELS, mask);
        try {
            if (h.empty() || !plausible(h)) {
                return 0;
            }
            return Core.countNonZero(mask);
        } finally {
            src.release();
            dst.release();
            mask.release();
            h.release();
        }
    }

    /** A pack seen by a camera: not mirrored, not squashed flat, not more than about 8 times smaller or larger. */
    private static boolean plausible(Mat h) {
        double a = h.get(0, 0)[0];
        double b = h.get(0, 1)[0];
        double c = h.get(1, 0)[0];
        double d = h.get(1, 1)[0];
        double det = a * d - b * c;
        return det > 1.0 / 64 && det < 64;
    }

    private static Features features(Mat gray) {
        try {
            Imgproc.equalizeHist(gray, gray);
            ORB orb = ORB.create(FEATURES);
            MatOfKeyPoint keys = new MatOfKeyPoint();
            Mat descriptors = new Mat();
            orb.detectAndCompute(gray, new Mat(), keys, descriptors);
            KeyPoint[] found = keys.toArray();
            keys.release();
            Point[] points = new Point[found.length];
            for (int i = 0; i < found.length; i++) {
                points[i] = found[i].pt;
            }
            return new Features(points, descriptors);
        } finally {
            gray.release();
        }
    }

    /** The picture as one byte of grey per pixel. */
    static Mat gray(BufferedImage rgbPicture) {
        int w = rgbPicture.getWidth();
        int h = rgbPicture.getHeight();
        int[] rgb = rgbPicture.getRGB(0, 0, w, h, null, 0, w);
        byte[] grey = new byte[w * h];
        for (int i = 0; i < rgb.length; i++) {
            int p = rgb[i];
            grey[i] = (byte) ((((p >> 16) & 0xFF) * 299 + ((p >> 8) & 0xFF) * 587 + (p & 0xFF) * 114) / 1000);
        }
        Mat mat = new Mat(h, w, CvType.CV_8UC1);
        mat.put(0, 0, grey);
        return mat;
    }

    private static Mat decode(byte[] jpeg) {
        MatOfByte bytes = new MatOfByte(jpeg);
        try {
            return Imgcodecs.imdecode(bytes, Imgcodecs.IMREAD_GRAYSCALE);
        } finally {
            bytes.release();
        }
    }

    private record Features(Point[] points, Mat descriptors) {
        void release() {
            descriptors.release();
        }
    }

    private record Taught(UUID productId, Features features) {
    }
}
