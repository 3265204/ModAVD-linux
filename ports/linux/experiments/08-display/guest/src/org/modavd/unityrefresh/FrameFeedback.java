package org.modavd.unityrefresh;

import java.util.Arrays;

/**
 * A bounded probe for one uninterrupted foreground session. Mode 1 requests the
 * panel immediately. Mode 2 tests a single promotion after a stable baseline.
 * A source rate, e.g. 60 FPS at 120 Hz, is never inferred from display Hz.
 */
final class FrameFeedback {
    static final int PIN = 1;
    static final int AUTO = 2;
    static final int WINDOW = 5;
    static final long STALE_MS = 3000;
    static final long WARMUP_MS = 2000;
    static final long TIMEOUT_MS = 12000;

    enum Phase { FIXED, BASELINE, TRIAL, KEEP, FALLBACK, UNKNOWN }

    final int mode;
    final float panel;
    private final float[] samples = new float[WINDOW];
    private int count;
    private long since;
    private long last = -1;
    private float baseline;
    private float trial;
    private Phase phase;

    FrameFeedback(int mode, float panel, long now) {
        this.mode = mode;
        this.panel = panel;
        change(mode == PIN ? Phase.FIXED : Phase.BASELINE, now);
    }

    private void change(Phase next, long now) {
        phase = next;
        since = now;
        count = 0;
        last = -1;
    }

    Phase phase() { return phase; }

    boolean wantsPanel() {
        return phase == Phase.FIXED || phase == Phase.TRIAL || phase == Phase.KEEP;
    }

    boolean observing() {
        return phase == Phase.BASELINE || phase == Phase.TRIAL;
    }

    long deadline() { return since + TIMEOUT_MS; }

    void expire(long now) {
        if (observing() && now >= deadline()) change(Phase.UNKNOWN, now);
    }

    // An automatic comparison is valid only if the display actually changed
    // under our control. An external preference, already fixed display, or a
    // failed acquisition cannot be credited for a faster scene.
    void panelHeld(boolean owned, long now) {
        if (!owned && (phase == Phase.TRIAL || phase == Phase.KEEP)) {
            trial = 0;
            change(Phase.UNKNOWN, now);
        }
    }

    long last() { return last; }
    float baseline() { return baseline; }
    float trial() { return trial; }

    float median() {
        if (count < WINDOW) return 0;
        float[] sorted = samples.clone();
        Arrays.sort(sorted);
        return sorted[WINDOW / 2];
    }

    void add(long now, float fps) {
        expire(now);
        if (now - since < WARMUP_MS || !Float.isFinite(fps)
                || fps < 1f || fps > panel * 1.1f) return;
        if (last >= 0 && now - last < 200) return;
        if (last >= 0 && now - last > STALE_MS) count = 0;
        last = now;
        samples[count % WINDOW] = fps;
        count++;
        // A splash screen can outlast the baseline timeout. Reuse the same
        // passive counter if a stable scene eventually appears. Once a trial
        // ran (baseline > 0), never repeat it for the same session.
        boolean canStart = phase == Phase.BASELINE || (phase == Phase.UNKNOWN && baseline == 0);
        if (count < WINDOW || (!canStart && phase != Phase.TRIAL)) return;
        float center = median();
        // Avoid judging scene transitions from one short window.
        for (float rate : samples) {
            if (Math.abs(rate - center) > Math.max(4f, center * 0.15f)) return;
        }
        if (canStart) {
            baseline = center;
            change(center >= panel * 0.95f ? Phase.FALLBACK : Phase.TRIAL, now);
        } else {
            trial = center;
            change(trial >= baseline + Math.max(4f, baseline * 0.10f) ? Phase.KEEP : Phase.FALLBACK, now);
        }
    }
}
