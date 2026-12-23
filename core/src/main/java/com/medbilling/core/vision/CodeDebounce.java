package com.medbilling.core.vision;

import com.medbilling.core.scan.Gs1Parser;
import com.medbilling.core.scan.Gs1Data;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Lets a code through once while it stays in front of the camera: the same pack counts again only after it has been
 * out of view for more than 1.5 seconds. A pack's barcode and its GS1 code count as one pack.
 */
public final class CodeDebounce {
    /** How long a pack must be out of view before showing it again adds it again. */
    public static final long AWAY_MILLIS = 1_500;

    private final Clock clock;
    private final Map<String, Long> lastSeen = new HashMap<>();

    public CodeDebounce(Clock clock) {
        this.clock = clock;
    }

    /** The codes in this frame that are new, in the order given; every code in it counts as seen now. */
    public synchronized List<String> accept(Collection<String> codes) {
        long now = clock.millis();
        lastSeen.values().removeIf(at -> now - at > AWAY_MILLIS);
        List<String> fresh = new ArrayList<>();
        Set<String> inFrame = new LinkedHashSet<>();
        for (String code : codes) {
            String key = packKey(code);
            if (inFrame.add(key) && !lastSeen.containsKey(key)) {
                fresh.add(code);
            }
        }
        for (String key : inFrame) {
            lastSeen.put(key, now);
        }
        return fresh;
    }

    /** Forgets every code, so the next sighting of any pack counts. */
    public synchronized void reset() {
        lastSeen.clear();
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
