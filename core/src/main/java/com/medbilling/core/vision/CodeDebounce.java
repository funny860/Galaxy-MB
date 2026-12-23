package com.medbilling.core.vision;

import com.medbilling.core.scan.Gs1Data;
import com.medbilling.core.scan.Gs1Parser;
import java.time.Clock;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Lets each pack through once while it stays in front of the camera. Every code read in one frame belongs to one
 * pack (its barcode, its GS1 code, any second code on the carton), and so does a code first read beside a pack that
 * is still in view. The same pack counts again only after it has been out of view for more than 1.5 seconds. A code
 * that cannot name a pack, such as a web link in a QR code, is left out.
 */
public final class CodeDebounce {
    /** How long a pack must be out of view before showing it again adds it again. */
    public static final long AWAY_MILLIS = 1_500;

    private static final Pattern STICKER = Pattern.compile("MB\\d{7}");
    private static final Pattern NUMBER = Pattern.compile("\\d{8,14}");

    private final Clock clock;
    private final Map<String, Long> lastSeen = new HashMap<>();

    public CodeDebounce(Clock clock) {
        this.clock = clock;
    }

    /**
     * The codes of a pack that has just come into view, each pack's code once and in the order given; empty when the
     * frame shows no pack code or only a pack still in view. Every pack code in the frame counts as seen now.
     */
    public synchronized List<String> accept(Collection<String> codes) {
        long now = clock.millis();
        lastSeen.values().removeIf(at -> now - at > AWAY_MILLIS);
        Map<String, String> inFrame = new LinkedHashMap<>();
        for (String code : codes) {
            if (isPackCode(code)) {
                inFrame.putIfAbsent(packKey(code), code);
            }
        }
        boolean stillInView = inFrame.keySet().stream().anyMatch(lastSeen::containsKey);
        for (String key : inFrame.keySet()) {
            lastSeen.put(key, now);
        }
        return stillInView ? List.of() : List.copyOf(inFrame.values());
    }

    /** Forgets every code, so the next sighting of any pack counts. */
    public synchronized void reset() {
        lastSeen.clear();
    }

    /**
     * Whether the code can name a pack the way a scan does: a product number (EAN-8, UPC-A, EAN-13, GTIN-14, or a
     * shop's own number of 8 to 14 digits), a GS1 code, or the shop's own batch sticker. A web link, a serial number
     * or any other text is not.
     */
    public static boolean isPackCode(String code) {
        if (code == null) {
            return false;
        }
        String text = code.strip();
        return NUMBER.matcher(text).matches() || STICKER.matcher(text).matches() || Gs1Parser.parse(text).isPresent();
    }

    /** Whether two sets of codes share a pack's code, so they were read on the same pack. */
    public static boolean samePack(Collection<String> a, Collection<String> b) {
        return a.stream().filter(CodeDebounce::isPackCode).map(CodeDebounce::packKey)
                .anyMatch(key -> b.stream().filter(CodeDebounce::isPackCode).map(CodeDebounce::packKey)
                        .anyMatch(key::equals));
    }

    /** One key per pack: a product number as GTIN-14 (EAN-8, UPC-A, EAN-13 and GS1 alike), else the code. */
    static String packKey(String code) {
        Optional<Gs1Data> gs1 = Gs1Parser.parse(code);
        String text = gs1.map(Gs1Data::gtin).orElse(code);
        int n = text.length();
        if ((n == 8 || n == 12 || n == 13 || n == 14) && text.chars().allMatch(Character::isDigit)) {
            return "0".repeat(14 - n) + text;
        }
        return text;
    }
}
