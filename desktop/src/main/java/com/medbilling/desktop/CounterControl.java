package com.medbilling.desktop;

import com.medbilling.core.sync.CounterInfo;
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
}
