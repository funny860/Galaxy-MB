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

    @Test
    void differentPacksAreEachLetThrough() {
        assertThat(frames(300, "8901234567890", "MB0000003")).containsExactly("8901234567890", "MB0000003");
        assertThat(frames(300, "MB0000003", "96385074")).containsExactly("96385074");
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
