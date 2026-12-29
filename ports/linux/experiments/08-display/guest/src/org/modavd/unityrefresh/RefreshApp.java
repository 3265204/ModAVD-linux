package org.modavd.unityrefresh;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityTaskManager;
import android.app.Application;
import android.app.KeyguardManager;
import android.app.TaskStackListener;
import android.app.WindowConfiguration;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;

import java.util.Arrays;
import java.util.List;

/** Optional component in the AOSP 17 system image. Runs in its own UID. */
public final class RefreshApp extends Application {
    private static final String TAG = "ModAVDRefresh";
    private static final String ENABLE = "modavd_unity_refresh";
    private static final int MAX_TASKS = 6;
    private static final int RETRIES = 3;
    private Handler worker;
    private DisplayLease lease;
    private TaskProbe probe;
    private ContentResolver resolver;
    private PowerManager power;
    private DisplayManager displays;
    private boolean listening;
    private boolean initialized;
    private int retry;
    private String lastState;
    private ApplicationInfo cached;
    private boolean cachedMatch;

    @Override public void onCreate() {
        super.onCreate();
        if (!Process.myUserHandle().isSystem()
                || (getApplicationInfo().flags & ApplicationInfo.FLAG_SYSTEM) == 0) return;
        HandlerThread thread = new HandlerThread(TAG, Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
        worker = new Handler(thread.getLooper());
        worker.post(this::initialize);
    }

    private void initialize() {
        try {
            resolver = getContentResolver();
            power = getSystemService(PowerManager.class);
            displays = getSystemService(DisplayManager.class);
            Context de = createDeviceProtectedStorageContext();
            SharedPreferences prefs = de.getSharedPreferences("display", MODE_PRIVATE);
            int boot = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1);
            if (boot < 0) throw new IllegalStateException("boot count unavailable");
            lease = new DisplayLease(new AndroidPort(prefs, boot, resolver));
            ContentObserver observer = new ContentObserver(worker) {
                @Override public void onChange(boolean self, Uri uri) {
                    if (Settings.Secure.getUriFor(Settings.Secure.MATCH_CONTENT_FRAME_RATE).equals(uri)) {
                        boolean wasHeld = lease.owned();
                        lease.externalChange();
                        if (wasHeld) suspended(); // Invalidate queued FPS reports immediately.
                    }
                    schedule();
                }
            };
            resolver.registerContentObserver(Settings.Secure.getUriFor(ENABLE), false, observer);
            resolver.registerContentObserver(Settings.Secure.getUriFor(
                    Settings.Secure.MATCH_CONTENT_FRAME_RATE), false, observer);
            resolver.registerContentObserver(Settings.System.getUriFor(
                    Settings.System.PEAK_REFRESH_RATE), false, observer);
            IntentFilter events = new IntentFilter();
            events.addAction(Intent.ACTION_SCREEN_OFF);
            events.addAction(Intent.ACTION_SCREEN_ON);
            events.addAction(Intent.ACTION_USER_PRESENT);
            events.addAction(Intent.ACTION_USER_UNLOCKED);
            events.addAction(Intent.ACTION_USER_SWITCHED);
            events.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { schedule(); }
            }, events, null, worker, Context.RECEIVER_NOT_EXPORTED);
            displays.registerDisplayListener(new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int id) { schedule(); }
                @Override public void onDisplayRemoved(int id) { schedule(); }
                @Override public void onDisplayChanged(int id) { schedule(); }
            }, worker);
            power.addThermalStatusListener(worker::post, status -> schedule());
            initialized = true;
            schedule();
        } catch (RuntimeException | LinkageError e) {
            Log.w(TAG, "system API unavailable: " + e.getClass().getSimpleName());
            if (lease != null) release();
            if (lease == null && ++retry <= RETRIES) worker.postDelayed(this::initialize, 2000);
        }
    }

    // A focus notification can precede the end of the launcher transition.
    // Re-check the settled stack a bounded number of times, without a polling loop.
    private int settlePass;
    private final Runnable settle = new Runnable() {
        @Override public void run() {
            if (!listening) return;
            schedule();
            if (++settlePass < 3) worker.postDelayed(this, settlePass == 1 ? 550 : 1200);
        }
    };

    private final Runnable restartSettling = () -> {
        if (!listening) return;
        schedule();
        settlePass = 0;
        worker.removeCallbacks(settle);
        worker.postDelayed(settle, 300);
    };

    private void activityChanged() {
        if (worker != null && !worker.hasCallbacks(restartSettling)) worker.post(restartSettling);
    }

    private final TaskStackListener tasks = new TaskStackListener() {
        @Override public void onTaskStackChanged() { activityChanged(); }
        @Override public void onTaskCreated(int id, ComponentName name) { activityChanged(); }
        @Override public void onTaskFocusChanged(int id, boolean focused) { activityChanged(); }
        @Override public void onTaskMovedToFront(RunningTaskInfo task) { activityChanged(); }
        @Override public void onTaskMovedToBack(RunningTaskInfo task) { activityChanged(); }
        @Override public void onTaskRemoved(int id) { activityChanged(); }
        @Override public void onTaskDisplayChanged(int taskId, int displayId) { activityChanged(); }
    };

    private final Runnable evaluate = this::evaluate;

    private void schedule() {
        // Binder callbacks and display changes may arrive together.
        if (worker != null && !worker.hasCallbacks(evaluate)) worker.postDelayed(evaluate, 60);
    }

    private void watch(boolean enable) {
        if (listening == enable) return;
        ActivityTaskManager atm = ActivityTaskManager.getInstance();
        if (enable) {
            atm.registerTaskStackListener(tasks);
            activityChanged();
        } else {
            atm.unregisterTaskStackListener(tasks);
            worker.removeCallbacks(settle);
            worker.removeCallbacks(restartSettling);
            cached = null;
        }
        listening = enable;
    }

    private void evaluate() {
        if (!initialized) return;
        try {
            int mode = Settings.Secure.getInt(resolver, ENABLE, 0);
            boolean enabled = mode == FrameFeedback.PIN || mode == FrameFeedback.AUTO;
            if (!enabled) mode = 0;
            float panel = activePanel();
            watch(enabled && panel > 60.1f);
            int task = listening ? unityInForeground() : -1;
            boolean eligible = task >= 0;
            if (eligible && probe == null) {
                Context context = createDisplayContext(displays.getDisplay(Display.DEFAULT_DISPLAY));
                probe = new TaskProbe(worker, context.getSystemService(WindowManager.class), this::schedule);
            }
            if (!eligible || !probe.sameSession(task, cached.uid, mode, panel)) {
                boolean sameOwner = eligible && probe.sameOwner(task, cached.uid, mode);
                if (probe != null) probe.stop();
                boolean released = sameOwner ? lease.reconcile(false) : lease.update(false);
                if (!released) {
                    suspended();
                    retry();
                    return;
                }
                if (eligible) {
                    if (!sameOwner) lease.beginSession();
                    probe.start(task, cached.uid, mode, panel);
                }
            }
            if (eligible) {
                if (!lease.reconcile(probe.wantsPanel())) {
                    suspended();
                    retry();
                    return;
                }
                if (mode == FrameFeedback.PIN && !lease.owned() && !lease.panelFixed()) {
                    suspended();
                    return;
                }
                probe.displayApplied(lease.owned());
            } else {
                String phase = !enabled ? "OFF" : listening ? "IDLE" : "STANDBY";
                StatusReceiver.publish(phase, mode, false, panel, null);
            }
            retry = 0;
            String state = !listening ? "standby" : !eligible ? "idle" :
                    lease.owned() ? "active" : "observing";
            state += " panelHz=" + panel;
            if (!state.equals(lastState)) {
                Log.i(TAG, state);
                lastState = state;
            }
        } catch (RuntimeException | LinkageError e) {
            release();
            Log.w(TAG, "policy suspended: " + e.getClass().getSimpleName());
            retry();
        }
    }

    private void retry() {
        if (++retry <= RETRIES) worker.postDelayed(evaluate, 500L * retry);
    }

    private void suspended() {
        // Drop stale task data even if the display service refuses a restore.
        if (probe != null) probe.suspend();
        StatusReceiver.publish("SUSPENDED", 0, lease.owned(), 0, null);
    }

    private void release() {
        if (probe != null) probe.stop();
        try {
            lease.update(false);
        } catch (RuntimeException | LinkageError e) {
            Log.w(TAG, "display restore pending");
        } finally {
            suspended();
        }
    }

    private float activePanel() {
        if (!power.isInteractive() || power.isPowerSaveMode()
                || power.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_MODERATE
                || !getSystemService(UserManager.class).isUserForeground()
                || getSystemService(KeyguardManager.class).isKeyguardLocked()) return 0;
        Display display = displays.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null || display.getState() != Display.STATE_ON
                || displays.getDisplays().length != 1) return 0;
        float hz = display.getMode().getRefreshRate();
        float peak = Settings.System.getFloat(resolver, Settings.System.PEAK_REFRESH_RATE, 0);
        if (!(hz >= 14.9f && hz <= 500.1f) || !Float.isFinite(peak)
                || (peak > 0 && peak + 0.1f < hz)) return 0;
        return hz;
    }

    private int unityInForeground() {
        List<RunningTaskInfo> recent = ActivityTaskManager.getInstance()
                .getTasks(MAX_TASKS, false, false, Display.DEFAULT_DISPLAY);
        if (recent.isEmpty()) return -1;
        RunningTaskInfo top = recent.get(0);
        if (top.userId != UserHandle.USER_SYSTEM || !top.isFocused || !top.isVisible
                || top.displayId != Display.DEFAULT_DISPLAY || top.topActivity == null
                || top.getWindowingMode() != WindowConfiguration.WINDOWING_MODE_FULLSCREEN) {
            return -1;
        }
        for (int i = 1; i < recent.size(); i++) {
            if (recent.get(i).isVisible) return -1;
        }
        try {
            ApplicationInfo app = getPackageManager().getApplicationInfo(
                    top.topActivity.getPackageName(), 0);
            if ((app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))
                    != 0 || app.uid < Process.FIRST_APPLICATION_UID || !app.enabled) return -1;
            if (cached == null || cached.uid != app.uid
                    || !app.packageName.equals(cached.packageName)
                    || !app.sourceDir.equals(cached.sourceDir)
                    || !java.util.Objects.equals(app.primaryCpuAbi, cached.primaryCpuAbi)
                    || !Arrays.equals(app.splitSourceDirs, cached.splitSourceDirs)) {
                cachedMatch = UnityLayout.matches(app.primaryCpuAbi, app.sourceDir, app.splitSourceDirs);
                cached = app;
            }
            return cachedMatch ? top.taskId : -1;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    private static final class AndroidPort implements DisplayLease.Port {
        private final SharedPreferences prefs;
        private final int boot;

        private final ContentResolver resolver;

        AndroidPort(SharedPreferences prefs, int boot, ContentResolver resolver) {
            this.prefs = prefs;
            this.boot = boot;
            this.resolver = resolver;
        }

        @Override public String preference() {
            return Settings.Secure.getString(resolver, Settings.Secure.MATCH_CONTENT_FRAME_RATE);
        }

        @Override public int current() {
            return DisplayManagerGlobal.getInstance().getRefreshRateSwitchingType();
        }

        @Override public void set(int value) {
            DisplayManagerGlobal.getInstance().setRefreshRateSwitchingType(value);
        }

        @Override public int saved() {
            // A stale record after a crash cannot override a new user setting.
            if (prefs.getInt("boot", -1) != boot || !prefs.contains("recordVersion")
                    || !java.util.Objects.equals(preference(), prefs.getString("preference", null))) {
                return DisplayLease.UNOWNED;
            }
            return prefs.getInt("previous", DisplayLease.UNOWNED);
        }

        @Override public boolean save(int value) {
            if (value == DisplayLease.UNOWNED) return prefs.edit().clear().commit();
            return prefs.edit().putInt("boot", boot).putInt("recordVersion", 1)
                    .putString("preference", preference()).putInt("previous", value).commit();
        }
    }
}
