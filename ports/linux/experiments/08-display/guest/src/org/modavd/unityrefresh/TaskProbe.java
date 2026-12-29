package org.modavd.unityrefresh;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;
import android.window.TaskFpsCallback;

/** One callback for the single focused task. All state is confined to the policy thread. */
final class TaskProbe {
    private final Handler worker;
    private final Runnable reevaluate;
    private final WindowManager windows;
    private TaskFpsCallback callback;
    private FrameFeedback feedback;
    private int task;
    private int uid;
    private boolean held;
    private boolean suspended;
    private final Runnable timeout = () -> {
        if (feedback == null) return;
        feedback.expire(SystemClock.elapsedRealtime());
        onBoundary();
    };

    TaskProbe(Handler worker, WindowManager windows, Runnable reevaluate) {
        this.worker = worker;
        this.windows = windows;
        this.reevaluate = reevaluate;
    }

    private void onBoundary() {
        worker.removeCallbacks(timeout);
        if (feedback.observing()) {
            worker.postDelayed(timeout, Math.max(1, feedback.deadline() - SystemClock.elapsedRealtime()));
        }
        reevaluate.run();
    }

    boolean sameOwner(int id, int appUid, int mode) {
        return feedback != null && task == id && uid == appUid && feedback.mode == mode;
    }

    boolean sameSession(int id, int appUid, int mode, float panel) {
        return sameOwner(id, appUid, mode) && Math.abs(feedback.panel - panel) < 0.01f;
    }

    void start(int id, int appUid, int mode, float panel) {
        task = id;
        uid = appUid;
        feedback = new FrameFeedback(mode, panel, SystemClock.elapsedRealtime());
        if (feedback.observing()) worker.postDelayed(timeout, FrameFeedback.TIMEOUT_MS);
        callback = new TaskFpsCallback() {
            @Override public void onFpsReported(float fps) {
                if (callback != this || suspended) return;  // retired or waiting for recovery
                FrameFeedback.Phase before = feedback.phase();
                feedback.add(SystemClock.elapsedRealtime(), fps);
                if (before != feedback.phase()) onBoundary();
                else publish(held);
            }
        };
        try {
            windows.registerTaskFpsCallback(task, worker::post, callback);
        } catch (RuntimeException | LinkageError e) {
            // A missing counter cannot justify any automatic promotion.
            callback = null;
            Log.w("ModAVDRefresh", "task counter unavailable");
        }
    }

    boolean wantsPanel() {
        return feedback != null && feedback.wantsPanel();
    }

    // A queued FPS callback may arrive before the first display re-evaluation.
    // Only a completed display decision can tell us whether the panel was acquired.
    void displayApplied(boolean owned) {
        suspended = false;
        feedback.panelHeld(owned, SystemClock.elapsedRealtime());
        if (!feedback.observing()) worker.removeCallbacks(timeout);
        publish(owned);
    }

    private void publish(boolean owned) {
        held = owned;
        StatusReceiver.publish(feedback.phase().name(), feedback.mode, held, feedback.panel, feedback);
    }

    void suspend() {
        suspended = true;
        if (feedback != null) feedback.panelHeld(false, SystemClock.elapsedRealtime());
    }

    void stop() {
        suspended = false;
        worker.removeCallbacks(timeout);
        TaskFpsCallback retired = callback;
        callback = null;
        feedback = null;
        held = false;
        if (retired != null) {
            try {
                windows.unregisterTaskFpsCallback(retired);
            } catch (RuntimeException | LinkageError e) {
                Log.w("ModAVDRefresh", "task counter already unavailable");
            }
        }
    }
}
