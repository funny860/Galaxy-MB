package com.medbilling.core.vision;

import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData;
import com.medbilling.core.TestData.MutableClock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class CodeDebounceTest {
    private final MutableClock clock = new MutableClock(TestData.CLOCK);
    private final CodeDebounce debounce = new CodeDebounce(clock);

    /** Frames every 100 ms for {@code millis}, each showing {@code codes}; returns every code let through. */
    private List<String> frames(long millis, String... codes) {
        List<String> through = new java.util.ArrayList<>();
        for (long t = 0; t < millis; t += 100) {
            through.addAll(debounce.accept(List.of(codes)));
            clock.advance(Duration.ofMillis(100));
        }
        return through;
    }

    @Test
    void aCodeHeldInViewIsLetThroughOnce() {
        assertThat(frames(10_000, "8901234567890")).containsExactly("8901234567890");
    }

    @Test
    void aCodeShownAgainAfterOneAndAHalfSecondsAwayCountsAgain() {
        frames(500, "8901234567890");
        frames(1_500);
        assertThat(frames(500, "8901234567890")).containsExactly("8901234567890");
    }

    @Test
    void aCodeAwayForLessThanOneAndAHalfSecondsIsStillTheSamePack() {
        frames(500, "8901234567890");
        frames(1_400);
        assertThat(frames(500, "8901234567890")).isEmpty();
    }

    @Test
    void frameThatMissesTheCodeDoesNotCountItTwice() {
        frames(300, "8901234567890");
        frames(200);                         // the camera blurred for two frames
        assertThat(frames(300, "8901234567890")).isEmpty();
    }

    /** Frames every 100 ms for {@code millis}, each showing {@code codes}; returns each pack let through. */
    private List<List<String>> packs(long millis, String... codes) {
        List<List<String>> through = new java.util.ArrayList<>();
        for (long t = 0; t < millis; t += 100) {
            List<String> pack = debounce.accept(List.of(codes));
            if (!pack.isEmpty()) {
                through.add(pack);
            }
            clock.advance(Duration.ofMillis(100));
        }
        return through;
    }

    @Test
    void packsShownOneAfterTheOtherAreEachLetThrough() {
        assertThat(packs(300, "8901234567890")).containsExactly(List.of("8901234567890"));
        assertThat(packs(300, "MB0000003")).containsExactly(List.of("MB0000003"));
    }

    @Test
    void codesReadTogetherAreOnePack() {
        assertThat(packs(300, "8901234567890", "18901234567897")).containsExactly(
                List.of("8901234567890", "18901234567897"));
    }

    @Test
    void aCodeFirstReadBesideAPackInViewIsPartOfThatPack() {
        packs(300, "8901234567890");
        assertThat(packs(300, "8901234567890", "18901234567897")).isEmpty();     // its second code comes into focus
        assertThat(packs(300, "18901234567897")).isEmpty();                      // and then only that one is read
    }

    @Test
    void aWebLinkInAQrCodeIsNotAPack() {
        String link = "https://verify.example.in/p?u=AB12CD34EF";
        assertThat(packs(300, link, "8901234567890")).containsExactly(List.of("8901234567890"));
        assertThat(packs(2_000)).isEmpty();
        assertThat(packs(300, link)).isEmpty();
        assertThat(packs(300, link, "8901234567890")).containsExactly(List.of("8901234567890"));
    }

    @Test
    void onlyCodesThatCanNameAPackCount() {
        assertThat(CodeDebounce.isPackCode("8901234567890")).isTrue();              // EAN-13
        assertThat(CodeDebounce.isPackCode("96385074")).isTrue();                   // EAN-8
        assertThat(CodeDebounce.isPackCode("036000291452")).isTrue();               // UPC-A
        assertThat(CodeDebounce.isPackCode("18901234567897")).isTrue();             // GTIN-14
        assertThat(CodeDebounce.isPackCode("0108901234567890" + "10DL1")).isTrue(); // GS1
        assertThat(CodeDebounce.isPackCode("MB0000003")).isTrue();                  // the shop's own sticker
        assertThat(CodeDebounce.isPackCode("https://verify.example.in/p?u=AB12CD34EF")).isFalse();
        assertThat(CodeDebounce.isPackCode("www.example.in/verify")).isFalse();
        assertThat(CodeDebounce.isPackCode("SERIAL 12345")).isFalse();
        assertThat(CodeDebounce.isPackCode("123456789012345678901")).isFalse();    // a long serial number
        assertThat(CodeDebounce.isPackCode("1234567")).isFalse();
    }

    @Test
    void codesOfOnePackAreKnownAsOnePack() {
        assertThat(CodeDebounce.samePack(List.of("0108901234567890" + "10DL1"), List.of("8901234567890")))
                .isTrue();
        assertThat(CodeDebounce.samePack(List.of("MB0000003", "96385074"), List.of("96385074"))).isTrue();
        assertThat(CodeDebounce.samePack(List.of("8901234567890"), List.of("96385074"))).isFalse();
        assertThat(CodeDebounce.samePack(List.of("8901234567890"), List.of())).isFalse();
    }

    @Test
    void theBarcodeAndTheGs1CodeOfOnePackCountOnce() {
        assertThat(frames(300, "0108901234567890" + "10DL1", "8901234567890"))
                .containsExactly("0108901234567890" + "10DL1");
        assertThat(frames(300, "8901234567890")).isEmpty();
        assertThat(frames(300, "036000291452", "0036000291452")).containsExactly("036000291452");
    }

    @Test
    void sameCodeTwiceInOneFrameCountsOnce() {
        assertThat(debounce.accept(List.of("MB0000003", "MB0000003"))).containsExactly("MB0000003");
    }
}
