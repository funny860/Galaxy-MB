package com.medbilling.desktop;

import com.medbilling.core.sync.CounterInfo;
import java.io.IOException;
import java.util.List;

/** Records what the counters screen asked the app to do. */
public final class FakeCounterControl implements CounterControl {
    public boolean started;
    public boolean stopped;
    public boolean joined;
    public List<CounterInfo> counters = List.of();

    @Override
    public void startMain() throws IOException {
        started = true;
    }

    @Override
    public void stopMain() {
        stopped = true;
    }

    @Override
    public List<CounterInfo> counters() {
        return counters;
    }

    @Override
    public void joined() {
        joined = true;
    }
}
