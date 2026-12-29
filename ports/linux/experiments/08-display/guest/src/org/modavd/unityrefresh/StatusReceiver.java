package org.modavd.unityrefresh;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/** DUMP-gated, read-only, instantaneous status. No package names or retained history. */
public final class StatusReceiver extends BroadcastReceiver {
    private static final String ACTION = "org.modavd.unityrefresh.STATUS";
    private static volatile StatusReceiver.Snapshot latest =
            new Snapshot("STARTING", 0, false, 0, null);

    private static final class Snapshot {
        final String state;
        final int task;
        final long last;

        Snapshot(String phase, int mode, boolean owned, float panel, FrameFeedback f) {
            state = "phase=" + phase + " mode=" + mode + " held=" + (owned ? 1 : 0)
                    + " panel_mhz=" + Math.round(1000 * panel)
                    + " baseline_mfps=" + (f == null ? 0 : Math.round(1000 * f.baseline()))
                    + " trial_mfps=" + (f == null ? 0 : Math.round(1000 * f.trial()));
            task = f == null ? 0 : Math.round(1000 * f.median());
            last = f == null ? -1 : f.last();
        }

        String format() {
            long age = last < 0 ? -1 : SystemClock.elapsedRealtime() - last;
            int current = age < 0 || age > FrameFeedback.STALE_MS ? 0 : task;
            return state + " task_mfps=" + current + " age_ms=" + age;
        }
    }

    static void publish(String phase, int mode, boolean held, float panel, FrameFeedback f) {
        latest = new Snapshot(phase, mode, held, panel, f);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (ACTION.equals(intent.getAction()) && isOrderedBroadcast()) {
            setResult(0, latest.format(), null);
        }
    }
}
