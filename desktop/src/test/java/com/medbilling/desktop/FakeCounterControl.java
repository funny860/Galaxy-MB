package com.medbilling.desktop;

import com.medbilling.core.sync.CounterInfo;
import com.medbilling.core.sync.SyncStatus;
import java.io.IOException;
import java.util.List;

/** Records what the counters screen asked the app to do. */
public final class FakeCounterControl implements CounterControl {
    public boolean started;
    public boolean stopped;
    public boolean joined;
    public List<CounterInfo> counters = List.of();
    public SyncStatus hubStatus;
    public int hubChanges;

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

    @Override
    public SyncStatus hubStatus() {
        return hubStatus;
    }

    @Override
    public void hubChanged() {
        hubChanges++;
    }
}
