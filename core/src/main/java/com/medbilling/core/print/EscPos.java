package com.medbilling.core.print;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Plain ESC/POS for thermal receipt printers. */
public final class EscPos {
    private static final byte[] INIT = {0x1B, 0x40};
    private static final byte[] CUT = {0x1D, 0x56, 0x42, 0x00};
    private static final int FEED_BEFORE_CUT = 4;

    private EscPos() {
    }

    /** Resets the printer, prints each line as ASCII (anything else as '?'), feeds and cuts. */
    public static byte[] encode(List<String> lines) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(INIT);
        for (String line : lines) {
            for (int i = 0; i < line.length(); i++) {
                char ch = line.charAt(i);
                out.write(ch >= 0x20 && ch < 0x7F ? ch : '?');
            }
            out.write(0x0A);
        }
        for (int i = 0; i < FEED_BEFORE_CUT; i++) {
            out.write(0x0A);
        }
        out.writeBytes(CUT);
        return out.toByteArray();
    }
}
