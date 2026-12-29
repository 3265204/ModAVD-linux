package org.modavd.unityrefresh;

/**
 * Only one full-screen task can hold the device-wide display policy. Remember the
 * raw setting (including RENDER_FRAME_RATE_ONLY) and never replace a later writer.
 * Invoked serially, off the main thread.
 */
final class DisplayLease {
    static final int NONE = 0;
    static final int UNOWNED = -1;

    interface Port {
        int current();
        String preference();
        void set(int value);
        int saved();
        boolean save(int value);
    }

    private final Port port;
    private int previous;
    private boolean blocked;
    private boolean pendingClear;
    private boolean observing;
    private int initialMode;
    private String initialPreference;

    DisplayLease(Port port) {
        this.port = port;
        int saved = port.saved();
        previous = known(saved) ? saved : UNOWNED;
    }

    static boolean known(int mode) {
        return mode >= 1 && mode <= 3;
    }

    boolean owned() {
        return previous != UNOWNED;
    }

    // A changed preference is the user's decision, including an explicit choice of NONE.
    void externalChange() {
        if (owned()) forget();
        blocked = true;
    }

    // Keep both values. A client can set the raw mode without a Settings write,
    // and a Settings observer can run later than a display evaluation.
    void beginSession() {
        initialPreference = port.preference();
        initialMode = port.current();
        observing = true;
    }

    private boolean changed(int now) {
        return observing && (initialMode != now
                || !java.util.Objects.equals(initialPreference, port.preference()));
    }

    boolean panelFixed() {
        return port.current() == NONE;
    }

    boolean update(boolean eligible) {
        if (!eligible) {
            blocked = false;
            observing = false;
        }
        return reconcile(eligible);
    }

    // A baseline, fallback, or new panel within one task doesn't end a user's choice.
    boolean reconcile(boolean eligible) {
        if (pendingClear) {
            pendingClear = !port.save(UNOWNED);
            if (pendingClear) return false;
        }
        if (!eligible && !owned()) return true;
        if (blocked) return true;
        int current = port.current();
        if (owned()) {
            // The new preference may already be visible before its observer runs.
            if (current != NONE || port.saved() != previous) {
                blocked = eligible;
                return forget();
            }
            if (eligible) return true;
            port.set(previous);
            int actual = port.current();
            if (actual == NONE) return false;
            return forget();
        }
        if (changed(current)) {
            externalChange();
            return true;
        }
        if (!known(current)) return true;
        if (!port.save(current)) return false;
        previous = current;
        if (port.current() != previous || changed(previous) || port.saved() != previous) {
            externalChange();
            return !pendingClear;
        }
        port.set(NONE);
        if (port.current() != NONE) {
            externalChange();
        }
        return !pendingClear;
    }

    private boolean forget() {
        previous = UNOWNED;
        pendingClear = !port.save(UNOWNED);
        return !pendingClear;
    }
}
