package com.medbilling.core.vision;

import com.medbilling.core.settings.SettingsRepository;

/** Which camera this counter uses: 0 to 3 for camera 1 to 4, or {@link #NONE}. Kept on this counter only. */
public final class CameraSetting {
    public static final int NONE = -1;
    public static final int CAMERAS = 4;
    static final String KEY = "camera.index";

    private CameraSetting() {
    }

    /** The chosen camera; camera 1 until another is chosen, so a webcam plugged in works at once. */
    public static int get(SettingsRepository settings) {
        try {
            int i = Integer.parseInt(settings.get(KEY, "0").strip());
            return i >= 0 && i < CAMERAS ? i : NONE;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static void set(SettingsRepository settings, int index) {
        if (index != NONE && (index < 0 || index >= CAMERAS)) {
            throw new IllegalArgumentException("Choose camera 1 to " + CAMERAS + ", or no camera");
        }
        settings.put(KEY, Integer.toString(index));
    }
}
