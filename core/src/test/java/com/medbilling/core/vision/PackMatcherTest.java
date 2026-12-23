package com.medbilling.core.vision;

import static com.medbilling.core.TestData.CEFIX;
import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.COFREX;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.vision.TestImages.busy;
import static com.medbilling.core.vision.TestImages.pack;
import static com.medbilling.core.vision.TestImages.photographed;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.db.Database;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PackMatcherTest {
    static final BufferedImage DOLO_PACK = pack("DOLO 650", "Paracetamol Tablets IP 650 mg", "Micro Labs Ltd",
            new Color(25, 85, 170), 11);
    static final BufferedImage CEFIX_PACK = pack("CEFIX 200", "Cefixime Tablets IP 200 mg", "Acme Pharma",
            new Color(190, 40, 40), 22);
    static final BufferedImage COFREX_PACK = pack("COFREX", "Dextromethorphan Syrup 100 ml", "Acme Pharma",
            new Color(30, 140, 70), 33);
    static final BufferedImage UNTAUGHT_PACK = pack("METHYLPHEN", "Methylphenidate Tablets 10 mg", "Acme Pharma",
            new Color(120, 60, 150), 44);

    private final Database db = TestData.seededDb();
    private final PackPhotoRepository photos = new PackPhotoRepository(db, CLOCK);
    private final PackMatcher matcher = new PackMatcher(photos);

    @BeforeEach
    void teach() {
        photos.save(DOLO.id(), DOLO_PACK);
        photos.save(CEFIX.id(), CEFIX_PACK);
        photos.save(COFREX.id(), COFREX_PACK);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @ParameterizedTest(name = "scale {0}, turned {1}\u00b0, light {2}")
    @CsvSource({
        "1.0, 0, 1.0",
        "0.6, 0, 1.0",
        "1.4, 0, 1.0",
        "1.0, 25, 1.0",
        "1.0, 90, 1.0",
        "1.0, 0, 0.55",
        "1.0, 0, 1.35",
        "0.75, 15, 0.7",
        "1.2, -20, 1.2",
    })
    void theRightPackComesFirst(double scale, double degrees, double light) {
        List<PackSuggestion> found = matcher.match(photographed(DOLO_PACK, scale, degrees, light, 5));
        assertThat(found).isNotEmpty().hasSizeLessThanOrEqualTo(PackMatcher.MAX_SUGGESTIONS);
        assertThat(found.get(0).productId()).isEqualTo(DOLO.id());
        assertThat(found).isSortedAccordingTo(Comparator.comparingInt(PackSuggestion::points).reversed());
        assertThat(found).extracting(PackSuggestion::productId).doesNotHaveDuplicates();
    }

    @Test
    void eachTaughtPackIsKnownByItsOwnPhoto() {
        assertThat(matcher.match(photographed(CEFIX_PACK, 0.8, 10, 0.9, 6)).get(0).productId())
                .isEqualTo(CEFIX.id());
        assertThat(matcher.match(photographed(COFREX_PACK, 0.9, -12, 1.1, 7)).get(0).productId())
                .isEqualTo(COFREX.id());
    }

    @Test
    void aClearPhotoIsAStrongMatch() {
        assertThat(matcher.match(photographed(DOLO_PACK, 1.0, 5, 1.0, 8)).get(0).strength())
                .isEqualTo(PackSuggestion.Strength.STRONG);
    }

    @Test
    void anUnrelatedPictureMatchesNothing() {
        assertThat(matcher.match(busy(800, 600, 99))).isEmpty();
        assertThat(matcher.match(photographed(UNTAUGHT_PACK, 1.0, 0, 1.0, 9))).isEmpty();
        assertThat(matcher.match(new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB))).isEmpty();
    }

    /**
     * A fixed webcam sees the same shelves of cartons behind every pack. The shelves are in every taught photo and in
     * every picture, so they must not count: only the pack held up does.
     */
    @ParameterizedTest(name = "pack at {0} of its size")
    @CsvSource({"0.6", "0.9"})
    void theShelvesBehindAFixedCameraAreNotAPack(double scale) {
        Database shop = TestData.seededDb();
        try {
            PackPhotoRepository taught = new PackPhotoRepository(shop, CLOCK);
            PackMatcher shelfMatcher = new PackMatcher(taught);
            BufferedImage shelves = TestImages.shelf(1280, 720, 5);
            taught.save(DOLO.id(), TestImages.heldUp(shelves, DOLO_PACK, scale, 0, 160, 120, 1));
            taught.save(CEFIX.id(), TestImages.heldUp(shelves, CEFIX_PACK, scale, -6, 520, 260, 2));
            taught.save(COFREX.id(), TestImages.heldUp(shelves, COFREX_PACK, scale, 5, 700, 90, 3));

            assertThat(shelfMatcher.match(TestImages.heldUp(shelves, DOLO_PACK, scale, 8, 420, 230, 11)))
                    .first().extracting(PackSuggestion::productId).isEqualTo(DOLO.id());
            assertThat(shelfMatcher.match(TestImages.heldUp(shelves, CEFIX_PACK, scale, 4, 250, 160, 12)))
                    .first().extracting(PackSuggestion::productId).isEqualTo(CEFIX.id());
            assertThat(shelfMatcher.match(TestImages.heldUp(shelves, COFREX_PACK, scale, -7, 380, 280, 13)))
                    .first().extracting(PackSuggestion::productId).isEqualTo(COFREX.id());

            assertThat(shelfMatcher.match(TestImages.heldUp(shelves, null, 1, 0, 0, 0, 14)))
                    .as("nothing held up").extracting(PackSuggestion::strength)
                    .doesNotContain(PackSuggestion.Strength.STRONG, PackSuggestion.Strength.FAIR);
            assertThat(shelfMatcher.match(TestImages.heldUp(shelves, UNTAUGHT_PACK, scale, 3, 400, 200, 15)))
                    .as("a pack nobody taught").extracting(PackSuggestion::strength)
                    .doesNotContain(PackSuggestion.Strength.STRONG, PackSuggestion.Strength.FAIR);
        } finally {
            shop.close();
        }
    }

    @Test
    void aPhotoTaughtAfterwardsOrOnAnotherCounterIsFoundToo() {
        assertThat(matcher.match(photographed(UNTAUGHT_PACK, 1.0, 0, 1.0, 9))).isEmpty();
        photos.save(TestData.METHYLPHEN.id(), UNTAUGHT_PACK);
        assertThat(matcher.match(photographed(UNTAUGHT_PACK, 0.9, 8, 1.0, 9)).get(0).productId())
                .isEqualTo(TestData.METHYLPHEN.id());
    }
}
