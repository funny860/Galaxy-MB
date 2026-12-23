package com.medbilling.desktop;

import com.medbilling.core.sync.CounterInfo;
import com.medbilling.core.sync.SyncStatus;
import java.io.IOException;
import java.util.List;

/** What the counters screen asks the app to do. */
public interface CounterControl {
    /** Starts answering other counters as the main counter. */
    void startMain() throws IOException;

    void stopMain();

    /** The counters that joined this main counter. */
    List<CounterInfo> counters();

    /** This PC just joined a main counter: rebuild the screens over the copied data and start syncing. */
    void joined();

    /** How the main counter's last sync with the shop hub went; null before the first. */
    default SyncStatus hubStatus() {
        return null;
    }

    /** Sync with the shop hub was turned on or off: act on it now rather than at the next round. */
    default void hubChanged() {
    }
}
