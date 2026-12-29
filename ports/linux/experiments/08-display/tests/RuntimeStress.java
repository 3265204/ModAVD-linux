package org.modavd.unityrefresh;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Deterministic single-threaded virtual guest for the unmodified policy methods.
 * This tests callbacks, not Binder permissions, rendering throughput or real Android timing.
 */
public final class RuntimeStress {
    private static int checks;
    private static Path fixture;
    private static Device d;
    private static final String ENABLE = "modavd_unity_refresh";

    private static void check(boolean ok, String label) {
        ++checks;
        if (!ok) throw new AssertionError(label + " at t=" + d.now + " raw=" + d.raw
                + " writes=" + d.writes + " " + status());
    }

    private static String status() {
        StatusReceiver receiver = new StatusReceiver();
        receiver.onReceive(new Context(), new Intent());
        return receiver.result;
    }

    private static boolean phase(String value) { return status().startsWith("phase=" + value + " "); }
    private static boolean held() { return status().contains(" held=1 "); }

    private static final class Device {
        int raw, mode, writes, boot = 7;
        boolean failSet, failSave, locked, powerSave, interactive = true;
        boolean denyTasks, denyCounter;
        float hz = 144, peak;
        String preference;
        int displays = 1;
        long now, sequence;
        final PriorityQueue<Event> queue = new PriorityQueue<>();
        final Map<String, Object> disk = new HashMap<>();
        final Map<String, ContentObserver> observers = new HashMap<>();
        final RunningTaskInfo top = new RunningTaskInfo();
        final ApplicationInfo app = new ApplicationInfo();
        TaskStackListener tasks;
        DisplayManager.DisplayListener display;
        TaskFpsCallback counter;
        Executor executor;
        int activeCounters;
        Device(int initial, int setting) {
            raw = initial;
            mode = setting;
            app.sourceDir = fixture.toString();
        }
    }

    private static final class Event implements Comparable<Event> {
        final long time, order;
        final Runnable run;
        Event(Runnable run, long delay) {
            this.run = run;
            time = d.now + delay;
            order = d.sequence++;
        }
        @Override public int compareTo(Event other) {
            return time != other.time ? Long.compare(time, other.time) : Long.compare(order, other.order);
        }
    }

    private static void tick(long delta) {
        long until = d.now + delta;
        int budget = 1000;
        while (!d.queue.isEmpty() && d.queue.peek().time <= until) {
            if (--budget == 0) throw new AssertionError("callback storm");
            Event event = d.queue.remove();
            d.now = event.time;
            event.run.run();
        }
        d.now = until;
    }

    // Process-local state is discarded. The exact boot tag and lease survive in preferences.
    private static void restart() {
        d.queue.clear();
        d.observers.clear();
        d.tasks = null;
        d.display = null;
        d.counter = null;
        d.activeCounters = 0;
        new RefreshApp().onCreate();
        tick(100);
    }

    private static void launch(int raw, int mode) {
        d = new Device(raw, mode);
        restart();
    }

    private static void notifySetting(String key) {
        d.observers.get(key).onChange(false, new Uri(key));
        tick(100);
    }

    private static void enable(int mode) { d.mode = mode; notifySetting(ENABLE); }
    private static void focus(boolean focused) {
        d.top.isFocused = focused;
        if (d.tasks != null) d.tasks.onTaskFocusChanged(d.top.taskId, focused);
        tick(100);
    }
    private static void refresh() { d.display.onDisplayChanged(0); tick(100); }

    private static void sample(float rate) {
        TaskFpsCallback callback = d.counter;
        check(callback != null, "missing counter");
        d.executor.execute(() -> callback.onFpsReported(rate));
        tick(0);
    }

    private static void window(float rate) {
        tick(2200);
        for (int i = 0; i < 5; i++) {
            sample(rate);
            tick(300);
        }
    }

    private static void lifecycle(Random random) {
        for (int n = 0; n < 250; n++) {
            int raw = 1 + random.nextInt(3);
            launch(raw, 1);
            check(held() && d.raw == 0 && d.activeCounters == 1, "first acquire");
            TaskFpsCallback retired = d.counter;
            switch (random.nextInt(8)) {
            case 0: focus(false); break;
            case 1: d.peak = 60; refresh(); break;
            case 2: d.locked = true; refresh(); break;
            case 3: d.displays = 2; refresh(); break;
            case 4: d.powerSave = true; refresh(); break;
            case 5: d.interactive = false; refresh(); break;
            case 6: d.app.enabled = false; refresh(); break;
            default: enable(99);
            }
            check(!held() && d.raw == raw && d.activeCounters == 0, "restore on loss");
            d.top.isFocused = d.app.enabled = d.interactive = true;
            d.locked = d.powerSave = false;
            d.displays = 1;
            d.peak = 0;
            enable(2);
            check(phase("BASELINE") && d.raw == raw, "fresh session");
            tick(2100);
            for (int i = 0; i < 6; i++) { retired.onFpsReported(45); tick(300); }
            check(phase("BASELINE") && !held(), "late callback from retired task");
            enable(1);
            d.raw = random.nextInt(4);
            int external = d.raw;
            notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
            tick(3000);
            check(!held() && d.raw == external, "external writer wins");
            enable(0);
            check(!held() && d.raw == external && d.activeCounters == 0, "no stale restore");
        }
    }

    private static void recovery() {
        for (int original = 1; original <= 3; original++) {
            launch(original, 1);
            d.top.isFocused = false;
            restart();
            check(d.raw == original && !held(), "same boot process restart");
            focus(true);
            check(held() && d.raw == 0, "reacquire after restart");
            d.boot++;
            d.mode = 0;
            d.raw = 0;
            restart();
            check(d.raw == 0 && !held(), "reject lease from previous boot");
            d.raw = original;
            d.failSave = true;
            enable(1);
            check(d.raw == original && !held(), "no mutation without backup");
            d.failSave = false;
            tick(2800);
            check(d.raw == 0 && held(), "acquire retry");
            d.failSet = true;
            focus(false);
            check(d.raw == 0, "simulated restore failure");
            d.failSet = false;
            tick(2800);
            check(d.raw == original && !held(), "restore retry");
        }
    }

    private static void feedback(Random random) {
        for (int n = 0; n < 400; ++n) {
            int raw = 1 + random.nextInt(3);
            launch(raw, 2);
            float base = 15 + random.nextInt(80);
            float threshold = base + Math.max(4f, base / 10f);
            float trial = threshold + (random.nextInt(3) - 1) * 0.5f;
            if (n % 4 == 0) {
                tick(15000);
                check(phase("UNKNOWN") && d.raw == raw, "baseline timeout");
            }
            sample(Float.NaN);
            sample(500);
            sample(Float.NEGATIVE_INFINITY);
            window(base);
            check(phase("TRIAL") && held() && d.raw == 0, "stable baseline");
            if (n % 5 == 0) {
                tick(12500);
                check(phase("UNKNOWN") && !held() && d.raw == raw, "trial timeout");
                window(120);
                check(!held() && d.raw == raw, "no second trial after timeout");
            } else {
                window(trial);
                boolean gain = trial >= threshold;
                check(phase(gain ? "KEEP" : "FALLBACK") && held() == gain
                        && d.raw == (gain ? 0 : raw), "threshold " + base + " -> " + trial);
                window(40);
                tick(3500);
                check(status().contains(" task_mfps=0 "), "stale counter must not be shown");
            }
            focus(false);
            check(phase("IDLE") && d.raw == raw && d.activeCounters == 0, "leave trial");
        }
    }

    private static void noUncausedGain(int initial, boolean denied, boolean external) {
        launch(initial, 2);
        d.failSet = denied;
        window(60);
        if (external) {
            d.raw = 2;
            notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
        }
        check(!held(), "scenario has no active lease");
        int before = d.writes;
        if (d.counter != null) window(100);
        check(phase("UNKNOWN") && !held() && status().contains(" baseline_mfps=60000 "),
                "cannot attribute a gain without a lease");
        if (d.counter != null) window(120);
        check(d.writes == before && !held(), "retry after lost trial");
    }

    private static void lossAfterGain() {
        launch(3, 2);
        window(60);
        window(100);
        check(phase("KEEP") && held(), "confirmed gain");
        d.raw = 2;
        notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
        check(phase("UNKNOWN") && !held() && d.raw == 2, "reported a gain after loss");
        if (d.counter != null) window(120);
        check(d.raw == 2 && !held() && d.writes == 1, "late reacquisition after KEEP");
    }

    private static void boundary() {
        launch(1, 2);
        tick(2100);
        for (int i = 0; i < 4; ++i) { sample(60); tick(250); }
        sample(60);
        // An extra queued report may precede the scheduled display reconciliation.
        sample(60);
        tick(100);
        check(phase("TRIAL") && held(), "burst before lease confirmation");
        TaskFpsCallback retired = d.counter;
        d.top.taskId++;
        refresh();
        check(phase("BASELINE") && !held() && d.raw == 1, "new task, same uid");
        tick(2100);
        for (int i = 0; i < 5; ++i) { retired.onFpsReported(60); tick(300); }
        check(phase("BASELINE") && !held(), "stale task data");
        window(50);
        check(phase("TRIAL") && held(), "replacement task");
        d.hz = 120;
        refresh();
        check(phase("BASELINE") && !held() && d.raw == 1, "panel change");
        window(119);
        check(phase("FALLBACK") && !held(), "no trial near panel");
    }

    private static void failedRegistration() {
        launch(1, 0);
        d.denyCounter = true;
        enable(2);
        tick(15000);
        check(phase("UNKNOWN") && !held() && d.writes == 0, "unavailable counter");
        d.denyCounter = false;
        focus(false);
        focus(true);
        window(60);
        check(phase("TRIAL") && held(), "registration after task loss");
    }

    private static void taskException() {
        launch(3, 1);
        d.denyTasks = true;
        refresh();
        check(phase("SUSPENDED") && !held() && d.raw == 3 && d.counter == null,
                "suspended snapshot must reflect completed rollback");
        d.denyTasks = false;
        tick(1500);
        check(phase("FIXED") && held(), "recovered after task API failure");
    }

    private static void failedRestore() {
        launch(3, 1);
        d.failSet = true;
        enable(0);
        tick(4000);
        check(phase("SUSPENDED") && held() && d.raw == 0 && d.counter == null,
                "pending restore must not show old phase");
        d.failSet = false;
        refresh();
        check(phase("OFF") && !held() && d.raw == 3, "successful later rollback");
    }

    private static void revokedLease() {
        launch(3, 1);
        d.failSave = true;
        notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE); // explicit user preference NONE
        d.failSave = false;
        tick(4000);
        d.mode = 0;
        restart();
        check(d.raw == 0 && !held(), "revocation lost after transient persistence error");
    }

    private static void delayedAcquisition() {
        launch(1, 2);
        d.failSave = true;
        window(60);  // baseline ended at 3500, but every attempted backup fails
        tick(1800);
        for (int i = 0; i < 5; i++) {
            if (d.counter != null) sample(100);
            if (i < 4) tick(200);
        }
        check(d.writes == 0, "pinned despite backup failure");
        d.failSave = false;
        refresh();
        tick(300);
        check(!phase("KEEP"), "credited samples from before first successful acquire");
    }

    private static void rapidSwitches(Random random) {
        launch(3, 1);
        for (int i = 0; i < 100; i++) {
            int chosen = 1 + random.nextInt(3);
            for (int j = 0; j < 15; j++) {
                d.raw = 1 + random.nextInt(3);
                d.preference = Integer.toString(d.raw);
                String key = Settings.Secure.MATCH_CONTENT_FRAME_RATE;
                d.observers.get(key).onChange(false, new Uri(key));
                d.tasks.onTaskStackChanged();
                tick(random.nextInt(7));
            }
            d.raw = chosen;
            d.preference = Integer.toString(chosen);
            notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
            tick(2400);
            check(!held() && d.raw == chosen, "last external writer lost during burst");
            focus(false);
            focus(true);
            check(held() && d.raw == 0, "did not reacquire in new session");
            focus(false);
            check(!held() && d.raw == chosen, "new lease restored a stale value");
            focus(true);
        }
    }

    private static void changedPreference() {
        launch(3, 1);
        d.mode = 0;
        d.preference = "0"; // process dies before delivery of the change notification
        restart();
        check(!held() && d.raw == 0, "overrode explicit NONE on restart");
    }

    private static void delayedPreferenceRelease() {
        launch(3, 1);
        check(held() && d.raw == 0 && d.writes == 1, "lease acquired");
        d.preference = "0"; // Settings changed; its asynchronous callback is still queued.
        focus(false);       // A previously scheduled evaluation runs before the observer.
        notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
        tick(2500);
        check(!held() && d.raw == 0 && d.writes == 1, "overrode newer explicit NONE on release");
    }

    private static void externalBeforeTrial() {
        launch(3, 2);
        d.preference = "2";
        d.raw = 2;
        notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
        window(60);
        window(100);
        check(!held() && d.raw == 2 && d.writes == 0 && !phase("KEEP"),
                "overrode user preference selected during AUTO baseline");
        focus(false);
        focus(true);
        window(60);
        check(phase("TRIAL") && held(), "new session cannot start a trial");
    }

    private static void deferredObserver() {
        // A settings write may already be visible before its callback is queued.
        launch(1, 2);
        d.preference = "3";
        d.raw = 3;
        window(60);
        check(!held() && d.writes == 0 && d.raw == 3, "lost preference just before trial");
        notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
        window(120);
        check(!held() && !phase("KEEP"), "late notification counted as a successful trial");
    }

    private static void directBaselineWriter() {
        launch(1, 2);
        d.raw = 2; // Another DisplayManager client, no Settings write.
        window(60);
        check(!held() && d.writes == 0 && d.raw == 2, "replaced a new display mode");
        focus(false);
        focus(true);
        window(60);
        check(held() && phase("TRIAL"), "new session remained blocked");
        focus(false);
        check(!held() && d.raw == 2, "incorrect restore after a new session");
    }

    private static void invalidModeWire() {
        launch(1, 1);
        for (int invalid : new int[]{7,-1,Integer.MAX_VALUE}) {
            enable(invalid);
            check(phase("OFF") && !held() && d.raw == 1 && status().contains(" mode=0 "),
                    "unknown mode leaked to status incompatible with manager");
        }
    }

    private static void silentDeny() {
        launch(1, 0);
        d.failSet = true;
        enable(1);
        tick(3000);
        check(!phase("FIXED") && !held() && d.raw == 1, "denied pin appears as FIXED");
        check(d.writes <= 4, "unbounded retries");
    }

    private static void externalBeforeDisplay() {
        launch(2, 2);
        tick(2200);
        for (int i = 0; i < 4; i++) { sample(60); tick(300); }
        sample(60); // trial requested, but first display decision is still pending
        d.preference = "3";
        d.raw = 3;
        notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
        window(110);
        check(!held() && d.raw == 3 && d.writes == 0 && !phase("KEEP"),
                "overrode explicit user preference in queue before trial");
    }

    private static void writerAndPanel() {
        launch(3, 1);
        d.preference = "2";
        d.raw = 2;
        d.hz = 120;
        notifySetting(Settings.Secure.MATCH_CONTENT_FRAME_RATE);
        tick(2000);
        check(!held() && d.raw == 2 && d.writes == 1, "panel change re-enabled blocked lease");
    }

    private static void lockAndLateSample() {
        launch(3, 2);
        window(60);
        d.locked = true;
        refresh();
        d.locked = false;
        refresh();
        window(60);
        check(phase("TRIAL") && held(), "expected single new trial after lock");
        for (int j=0; j<250; ++j) { refresh(); if(d.counter!=null) sample(60); }
        check(!held() && d.writes == 4 && phase("FALLBACK"), "unexpected extra trial");
    }

    private static void stalePendingStatus() {
        launch(2, 2);
        window(60);
        tick(2100);
        for (int i = 0; i < 4; i++) { sample(100); tick(300); }
        d.preference = "3";
        d.raw = 3;
        String key = Settings.Secure.MATCH_CONTENT_FRAME_RATE;
        d.observers.get(key).onChange(false, new Uri(key));
        // A pair of reports queued before the 60 ms reconciliation must not
        // publish KEEP for a display whose ownership has already been revoked.
        sample(100);
        sample(100);
        check(!phase("KEEP") && !held(), "stale successful trial after observed revocation");
        tick(100);
        check(phase("UNKNOWN") && !held() && d.raw == 3, "did not settle after revocation");
    }

    private static int failures;
    private static void run(String name, Runnable test) {
        int before = checks;
        try {
            test.run();
            System.out.println("PASS " + name + " (" + (checks - before) + " assertions)");
        } catch (AssertionError failure) {
            failures++;
            System.err.println("FAIL " + name + ": " + failure.getMessage());
        }
    }

    public static void main(String[] args) throws IOException {
        long seed = args.length > 1 ? Long.decode(args[1]) : 793L;
        System.out.println("Offline seed=" + seed);
        fixture = Path.of(args[0], "synthetic.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(fixture))) {
            for (String path : List.of("lib/x86_64/libunity.so", "lib/x86_64/libil2cpp.so",
                    "assets/bin/Data/boot.config")) {
                out.putNextEntry(new ZipEntry(path));
                out.write(1);
                out.closeEntry();
            }
        }
        run("foreground, stale callback, external settings", () -> lifecycle(new Random(seed)));
        run("process, boot and retry", RuntimeStress::recovery);
        run("adaptive feedback", () -> feedback(new Random(~seed)));
        run("pre-existing NONE", () -> noUncausedGain(0, false, false));
        run("denied trial", () -> noUncausedGain(1, true, false));
        run("external writer during trial", () -> noUncausedGain(1, false, true));
        run("external writer after gain", RuntimeStress::lossAfterGain);
        run("bursts, task and panel replacement", RuntimeStress::boundary);
        run("unavailable task counter", RuntimeStress::failedRegistration);
        run("task API exception", RuntimeStress::taskException);
        run("restore error", RuntimeStress::failedRestore);
        run("revocation retry", RuntimeStress::revokedLease);
        run("pre-acquisition sample rejection", RuntimeStress::delayedAcquisition);
        run("rapid external changes", () -> rapidSwitches(new Random(seed)));
        run("changed preference on restart", RuntimeStress::changedPreference);
        run("delayedPreferenceRelease", RuntimeStress::delayedPreferenceRelease);
        run("externalBeforeTrial", RuntimeStress::externalBeforeTrial);
        run("deferredObserver", RuntimeStress::deferredObserver);
        run("directBaselineWriter", RuntimeStress::directBaselineWriter);
        run("invalidModeWire", RuntimeStress::invalidModeWire);
        run("silentDeny", RuntimeStress::silentDeny);
        run("externalBeforeDisplay", RuntimeStress::externalBeforeDisplay);
        run("writerAndPanel", RuntimeStress::writerAndPanel);
        run("lockAndLateSample", RuntimeStress::lockAndLateSample);
        run("stalePendingStatus", RuntimeStress::stalePendingStatus);
        System.out.println("assertions=" + checks + " failures=" + failures);
        if (failures != 0) throw new AssertionError("failed scenarios: " + failures);
    }

    // Android host doubles. They have no file access except the three-entry synthetic ZIP.
    static class Handler {
        Handler(Object looper) {}
        boolean post(Runnable r) { return postDelayed(r, 0); }
        boolean postDelayed(Runnable r, long delay) { return d.queue.add(new Event(r, delay)); }
        boolean hasCallbacks(Runnable r) { return d.queue.stream().anyMatch(e -> e.run == r); }
        void removeCallbacks(Runnable r) { d.queue.removeIf(e -> e.run == r); }
    }
    static class HandlerThread {
        HandlerThread(String tag, int priority) {}
        void start() {}
        Object getLooper() { return this; }
    }
    static class SystemClock { static long elapsedRealtime() { return d.now; } }
    static class Log {
        static void w(String tag, String text) {}
        static void i(String tag, String text) {}
    }
    static class Process {
        static final int THREAD_PRIORITY_BACKGROUND = 10, FIRST_APPLICATION_UID = 10000;
        static UserHandle myUserHandle() { return new UserHandle(); }
    }
    static class UserHandle {
        static final int USER_SYSTEM = 0;
        boolean isSystem() { return true; }
    }
    static class Context {
        static final int MODE_PRIVATE = 0, RECEIVER_NOT_EXPORTED = 4;
        ContentResolver getContentResolver() { return new ContentResolver(); }
        Context createDeviceProtectedStorageContext() { return this; }
        Context createDisplayContext(Display ignored) { return this; }
        SharedPreferences getSharedPreferences(String name, int mode) { return new SharedPreferences(); }
        PackageManager getPackageManager() { return new PackageManager(); }
        <T> T getSystemService(Class<T> type) {
            try { return type.getDeclaredConstructor().newInstance(); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        }
        void registerReceiver(BroadcastReceiver r, IntentFilter f, Object p, Handler w, int flags) {}
    }
    static class Application extends Context {
        public void onCreate() {}
        ApplicationInfo getApplicationInfo() {
            ApplicationInfo info = new ApplicationInfo();
            info.flags = ApplicationInfo.FLAG_SYSTEM;
            return info;
        }
    }
    static class SharedPreferences {
        final Map<String, Object> pending = new HashMap<>();
        boolean contains(String key) { return d.disk.containsKey(key); }
        int getInt(String key, int fallback) { return (int)d.disk.getOrDefault(key, fallback); }
        String getString(String key, String fallback) { return (String)d.disk.getOrDefault(key, fallback); }
        SharedPreferences edit() { pending.clear(); pending.putAll(d.disk); return this; }
        SharedPreferences clear() { pending.clear(); return this; }
        SharedPreferences putInt(String key, int value) { pending.put(key, value); return this; }
        SharedPreferences putString(String key, String value) {
            if (value == null) pending.remove(key); else pending.put(key, value);
            return this;
        }
        boolean commit() {
            if (d.failSave) return false;
            d.disk.clear(); d.disk.putAll(pending);
            return true;
        }
    }
    static class Settings {
        static class Global {
            static final String BOOT_COUNT = "boot";
            static int getInt(ContentResolver c, String key, int fallback) { return d.boot; }
        }
        static class Secure {
            static final String MATCH_CONTENT_FRAME_RATE = "match";
            static String getString(ContentResolver c, String key) { return d.preference; }
            static int getInt(ContentResolver c, String key, int fallback) { return d.mode; }
            static Uri getUriFor(String key) { return new Uri(key); }
        }
        static class System {
            static final String PEAK_REFRESH_RATE = "peak";
            static float getFloat(ContentResolver c, String key, float fallback) { return d.peak; }
            static Uri getUriFor(String key) { return new Uri(key); }
        }
    }
    static class Uri {
        final String key;
        Uri(String key) { this.key = key; }
        @Override public boolean equals(Object o) { return o instanceof Uri && key.equals(((Uri)o).key); }
        @Override public int hashCode() { return key.hashCode(); }
    }
    static class ContentResolver {
        void registerContentObserver(Uri key, boolean nested, ContentObserver o) { d.observers.put(key.key, o); }
    }
    abstract static class ContentObserver {
        ContentObserver(Handler h) {}
        public abstract void onChange(boolean self, Uri uri);
    }
    abstract static class BroadcastReceiver {
        String result;
        public abstract void onReceive(Context c, Intent i);
        boolean isOrderedBroadcast() { return true; }
        void setResult(int code, String text, Object extras) { result = text; }
    }
    static class Intent {
        static final String ACTION_SCREEN_OFF="", ACTION_SCREEN_ON="", ACTION_USER_PRESENT="",
                ACTION_USER_UNLOCKED="", ACTION_USER_SWITCHED="";
        String getAction() { return "org.modavd.unityrefresh.STATUS"; }
    }
    static class IntentFilter { void addAction(String action) {} }
    static class ApplicationInfo {
        static final int FLAG_SYSTEM=1, FLAG_UPDATED_SYSTEM_APP=128;
        int flags, uid=10001;
        boolean enabled = true;
        String sourceDir, packageName="fixture", primaryCpuAbi="x86_64";
        String[] splitSourceDirs;
    }
    static class PackageManager {
        static class NameNotFoundException extends Exception {}
        ApplicationInfo getApplicationInfo(String pkg, int flags) throws NameNotFoundException { return d.app; }
    }
    static class KeyguardManager { boolean isKeyguardLocked() { return d.locked; } }
    static class UserManager { boolean isUserForeground() { return true; } }
    static class PowerManager {
        static final String ACTION_POWER_SAVE_MODE_CHANGED = "power";
        static final int THERMAL_STATUS_MODERATE = 2;
        boolean isInteractive() { return d.interactive; }
        boolean isPowerSaveMode() { return d.powerSave; }
        int getCurrentThermalStatus() { return 0; }
        void addThermalStatusListener(Executor e, IntConsumer listener) {}
    }
    static class DisplayManagerGlobal {
        static DisplayManagerGlobal getInstance() { return new DisplayManagerGlobal(); }
        int getRefreshRateSwitchingType() { return d.raw; }
        void setRefreshRateSwitchingType(int value) { ++d.writes; if (!d.failSet) d.raw = value; }
    }
    static class DisplayManager {
        interface DisplayListener {
            void onDisplayAdded(int id);
            void onDisplayRemoved(int id);
            void onDisplayChanged(int id);
        }
        void registerDisplayListener(DisplayListener l, Handler worker) { d.display = l; }
        Display getDisplay(int id) { return new Display(); }
        Display[] getDisplays() { return new Display[d.displays]; }
    }
    static class Display {
        static final int DEFAULT_DISPLAY=0, STATE_ON=2;
        int getState() { return STATE_ON; }
        Display getMode() { return this; }
        float getRefreshRate() { return d.hz; }
    }
    static class ComponentName { String getPackageName() { return d.app.packageName; } }
    static class WindowConfiguration { static final int WINDOWING_MODE_FULLSCREEN=1; }
    static class RunningTaskInfo {
        int userId, displayId, taskId=1;
        boolean isFocused=true, isVisible=true;
        ComponentName topActivity=new ComponentName();
        int getWindowingMode() { return 1; }
    }
    static class TaskStackListener {
        public void onTaskStackChanged() {}
        public void onTaskCreated(int id, ComponentName n) {}
        public void onTaskFocusChanged(int id, boolean focused) {}
        public void onTaskMovedToFront(RunningTaskInfo task) {}
        public void onTaskMovedToBack(RunningTaskInfo task) {}
        public void onTaskRemoved(int id) {}
        public void onTaskDisplayChanged(int taskId, int displayId) {}
    }
    static class ActivityTaskManager {
        static ActivityTaskManager getInstance() { return new ActivityTaskManager(); }
        void registerTaskStackListener(TaskStackListener listener) { d.tasks = listener; }
        void unregisterTaskStackListener(TaskStackListener listener) { d.tasks = null; }
        List<RunningTaskInfo> getTasks(int max, boolean visible, boolean extra, int display) {
            if (d.denyTasks) throw new SecurityException();
            return List.of(d.top);
        }
    }
    abstract static class TaskFpsCallback { public abstract void onFpsReported(float fps); }
    static class WindowManager {
        void registerTaskFpsCallback(int task, Executor executor, TaskFpsCallback callback) {
            if (d.denyCounter) throw new SecurityException();
            d.counter = callback;
            d.executor = executor;
            check(++d.activeCounters == 1, "duplicate callback");
        }
        void unregisterTaskFpsCallback(TaskFpsCallback callback) {
            check(d.counter == callback, "wrong callback unregistered");
            d.counter = null;
            --d.activeCounters;
        }
    }
}
