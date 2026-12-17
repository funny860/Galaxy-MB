package com.medbilling.core.stockin;

import com.medbilling.core.catalog.Names;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the Pack column: {@code 1x10}, {@code 10'S}, {@code 10 CAP}, {@code 100ML}. */
public final class PackParser {
    private static final Pattern TIMES = Pattern.compile("\\d+\\s*[X*]\\s*(\\d+)");
    private static final Pattern COUNT = Pattern.compile("(\\d+)\\s*(?:'S|S|TABS?|CAPS?|NOS)?");
    private static final Pattern MEASURE = Pattern.compile("\\d+(?:\\.\\d+)?\\s*(?:ML|GM|G|KG|L|LTR)");

    private PackParser() {
    }

    public static PackInfo parse(String pack, String itemName) {
        String p = pack == null ? "" : pack.strip().toUpperCase(Locale.ROOT);
        int size;
        Matcher m;
        if (p.isEmpty()) {
            size = 1;
        } else if ((m = TIMES.matcher(p)).matches()) {
            size = Integer.parseInt(m.group(1));
        } else if (MEASURE.matcher(p).matches()) {
            size = 1;
        } else if ((m = COUNT.matcher(p)).matches()) {
            size = Integer.parseInt(m.group(1));
        } else {
            throw new IllegalArgumentException("pack '" + pack + "' not understood");
        }
        if (size <= 0) {
            throw new IllegalArgumentException("pack '" + pack + "' not understood");
        }
        return new PackInfo(size, unit(p, itemName));
    }

    private static String unit(String pack, String name) {
        List<String> words = List.of((Names.normalize(pack) + " " + Names.normalize(name)).strip().split(" "));
        if (words.contains("cap") || words.contains("caps")) {
            return "CAP";
        }
        if (words.contains("tab") || words.contains("tabs")) {
            return "TAB";
        }
        return "PCS";
    }
}
