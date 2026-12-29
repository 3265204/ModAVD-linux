package org.modavd.unityrefresh;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class PolicyTest {
    private static int checks;
    private static final String ARM = "arm64-v8a";
    private static final String PLAYER = "lib/" + ARM + "/libunity.so";
    private static final String BACKEND = "lib/" + ARM + "/libil2cpp.so";
    private static final String BOOT = "assets/bin/Data/boot.config";
    private static final String DATA = "assets/bin/Data/Managed/Metadata/global-metadata.dat";

    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }

    private static String apk(Path folder, String... names) throws IOException {
        Path file = Files.createTempFile(folder, "layout", ".apk");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(file))) {
            for (String name : names) {
                boolean empty = name.endsWith("!");
                z.putNextEntry(new ZipEntry(empty ? name.substring(0, name.length() - 1) : name));
                if (!empty) z.write(1);
                z.closeEntry();
            }
        }
        return file.toString();
    }

    private static void layouts(Path dir) throws IOException {
        String one = apk(dir, PLAYER, BACKEND, DATA);
        String boot = apk(dir, BOOT);
        String libs = apk(dir, PLAYER, BACKEND);
        String backend = apk(dir, BACKEND);
        check(UnityLayout.matches(ARM, one, null), "base");
        check(UnityLayout.matches(ARM, boot, new String[]{libs}), "apk splits");
        check(UnityLayout.matches(ARM, apk(dir, PLAYER, BOOT), new String[]{backend}), "separate ABI split");
        check(!UnityLayout.matches(ARM, one, new String[]{backend}), "duplicate backend");
        check(!UnityLayout.matches("x86_64", one, null), "other active ABI");
        check(!UnityLayout.matches(null, one, null), "unknown ABI");
        check(!UnityLayout.matches("../", one, null), "path");
        check(!UnityLayout.matches(ARM, libs, null), "no data");
        check(!UnityLayout.matches(ARM, apk(dir, PLAYER, BOOT, "lib/"+ARM+"/libmonobdwgc.so"), null), "Mono");
        check(!UnityLayout.matches(ARM, apk(dir, PLAYER, BOOT, BACKEND+"!"), null), "empty entry");
        check(!UnityLayout.matches(ARM, apk(dir, PLAYER, BOOT, BACKEND+".bak"), null), "lookalike");
        check(!UnityLayout.matches(ARM, apk(dir, PLAYER, BOOT, "lib/x86_64/libil2cpp.so"), null), "mixed ABIs");
        check(!UnityLayout.matches(ARM, one, new String[]{null}), "null split");
        check(!UnityLayout.matches(ARM, one, new String[65]), "excessive splits");
        check(!UnityLayout.matches(ARM, one, new String[]{dir.toString()}), "unreadable split");
        String corrupt = Files.writeString(dir.resolve("notzip"), "invalid").toString();
        check(!UnityLayout.matches(ARM, corrupt, null), "corrupt base");
        check(!UnityLayout.matches(ARM, one, new String[]{corrupt}), "corrupt split");
    }

    private static final class Port implements DisplayLease.Port {
        int mode, writes, saved = -1;
        boolean writeFails, storeFails;
        Port(int mode) { this.mode = mode; }
        public int current() { return mode; }
        public String preference() { return null; }
        public void set(int value) { writes++; if (!writeFails) mode = value; }
        public int saved() { return saved; }
        public boolean save(int value) {
            if (storeFails) return false;
            saved = value;
            return true;
        }
    }

    private static void transitions() {
        for (int start : new int[]{0,1,2,3,4,-1}) {
            Port p = new Port(start);
            boolean allowed = start >= 1 && start <= 3;
            DisplayLease lease = new DisplayLease(p);
            lease.update(false);
            check(p.writes == 0, "standby");
            lease.update(true);
            lease.update(true);
            check(lease.owned() == allowed && p.writes == (allowed ? 1 : 0), "idempotent");
            check(p.mode == (allowed ? 0 : start), "apply");
            lease.update(false);
            lease.update(false);
            check(p.mode == start && p.writes == (allowed ? 2 : 0) && p.saved == -1, "restore");
        }
        Port p = new Port(3);
        DisplayLease lease = new DisplayLease(p);
        lease.update(true);
        lease = new DisplayLease(p);
        lease.update(false);
        check(p.mode == 3 && !lease.owned(), "same-boot process restart");
        lease.update(true);
        p.mode = 2;
        lease.update(true);
        lease.update(true);
        check(p.mode == 2 && !lease.owned(), "external writer wins");
        lease.update(false);
        lease.update(true);
        check(p.mode == 0 && p.saved == 2, "next foreground");
        lease.externalChange();
        lease.update(false);
        check(p.mode == 0 && p.saved == -1, "explicit user preference");
        p.mode = 1;
        p.storeFails = true;
        check(!lease.update(true) && p.mode == 1, "failed backup");
        p.storeFails = false;
        p.writeFails = true;
        lease.update(true);
        check(!lease.owned() && p.mode == 1, "failed acquire");
        lease.update(false);
        p.writeFails = false;
        lease.update(true);
        p.writeFails = true;
        check(!lease.update(false) && lease.owned(), "retry restore");
        p.writeFails = false;
        check(lease.update(false) && p.mode == 1 && !lease.owned(), "restored after retry");
        lease.update(true);
        p.storeFails = true;
        p.mode = 2;
        check(!lease.update(true) && !lease.owned(), "failed journal clear");
        check(!lease.update(true) && p.mode == 2, "hold off on cleanup failure");
        p.storeFails = false;
        check(lease.update(true) && p.mode == 2 && p.saved == -1, "retry clear, writer wins");
        lease.update(false);
        lease.update(true);
        p.storeFails = true;
        check(!lease.update(false) && p.mode == 2 && !lease.owned(), "failed clear after restore");
        p.storeFails = false;
        check(lease.update(false) && p.saved == -1, "retry cleanup without changing display");
    }

    private static void feed(FrameFeedback f, long start, float... rates) {
        for (float rate : rates) {
            f.add(start, rate);
            start += 500;
        }
    }

    private static void feedback() {
        FrameFeedback fixed = new FrameFeedback(1, 144, 0);
        check(fixed.wantsPanel() && !fixed.observing(), "manual mode");
        feed(fixed, 2000, 60, 59, 59, 61, 60);
        fixed.expire(60000);
        check(fixed.median() == 60 && fixed.wantsPanel(), "fixed is independent of result");
        fixed.add(9000, 72);
        check(fixed.median() == 0, "stale samples discarded");
        FrameFeedback auto = new FrameFeedback(2, 144, 100);
        check(!auto.wantsPanel() && auto.observing(), "baseline");
        feed(auto, 100, 48, 48, 48, 48);
        feed(auto, 2100, Float.NaN, 200, 0, Float.POSITIVE_INFINITY, -1);
        check(auto.last() < 0 && auto.baseline() == 0, "warming up / invalid");
        feed(auto, 4700, 48, 49, 24, 48, 48);
        check(!auto.wantsPanel(), "unstable");
        feed(auto, 7200, 48, 48, 47);
        check(auto.baseline() == 48 && auto.wantsPanel() && auto.observing(), "start test");
        feed(auto, 10200, 71, 72, 72, 72, 73);
        check(auto.phase() == FrameFeedback.Phase.KEEP && auto.trial() == 72
                && auto.wantsPanel(), "clear gain");
        feed(auto, 15000, 55, 55, 55, 55, 55);
        check(auto.phase() == FrameFeedback.Phase.KEEP && auto.median() == 55, "no oscillation");
        for (float rate : new float[]{30, 59, 60, 65}) {
            FrameFeedback same = new FrameFeedback(2, 120, 0);
            feed(same, 2000, 60, 60, 60, 60, 60);
            feed(same, 6000, rate, rate, rate, rate, rate);
            check(!same.wantsPanel() && same.phase() == FrameFeedback.Phase.FALLBACK,
                    "inconclusive, no gain or regression");
        }
        FrameFeedback fast = new FrameFeedback(2, 144, 0);
        feed(fast, 2000, 143, 143, 143, 143, 143);
        check(!fast.wantsPanel() && !fast.observing(), "already at panel");
        FrameFeedback slow = new FrameFeedback(2, 144, 0);
        feed(slow, 2000, 24, 24, 24, 24, 24);
        feed(slow, 6000, 27, 27, 27, 27, 27);
        check(!slow.wantsPanel(), "absolute threshold");
        fixed.panelHeld(false, 10000);
        check(fixed.phase() == FrameFeedback.Phase.FIXED, "pin on pre-existing fixed display");
        FrameFeedback missing = new FrameFeedback(2, 144, 0);
        feed(missing, 2000, 60, 60, 60, 60, 60);
        missing.panelHeld(false, 4050);
        feed(missing, 6500, 120, 120, 120, 120, 120, 120);
        check(missing.phase() == FrameFeedback.Phase.UNKNOWN && missing.trial() == 0
                && !missing.wantsPanel() && missing.baseline() == 60, "no gain without acquisition");
        auto.panelHeld(true, 20000);
        check(auto.phase() == FrameFeedback.Phase.KEEP, "kept while held");
        auto.panelHeld(false, 21000);
        check(auto.phase() == FrameFeedback.Phase.UNKNOWN && !auto.wantsPanel()
                && auto.trial() == 0, "external takeover invalidates result");
        FrameFeedback timeout = new FrameFeedback(2, 144, 0);
        timeout.expire(12000);
        check(timeout.phase() == FrameFeedback.Phase.UNKNOWN && !timeout.wantsPanel(),
                "no baseline samples");
        feed(timeout, 21000, 48, 48, 48, 48);
        check(timeout.phase() == FrameFeedback.Phase.UNKNOWN && !timeout.wantsPanel(),
                "late baseline still needs a complete window");
        feed(timeout, 30000, 48, 48, 48, 48);
        check(timeout.phase() == FrameFeedback.Phase.UNKNOWN, "stale late sample");
        timeout.add(32000, 48);
        check(timeout.phase() == FrameFeedback.Phase.TRIAL && timeout.wantsPanel()
                && timeout.deadline() == 44000, "delayed startup");
        feed(timeout, 34000, 143, 144, 144, 143, 144);
        check(timeout.phase() == FrameFeedback.Phase.KEEP && timeout.wantsPanel()
                && timeout.trial() == 144, "late trial succeeded");
        FrameFeedback delayedFast = new FrameFeedback(2, 144, 0);
        delayedFast.expire(13000);
        feed(delayedFast, 19000, 143, 143, 143, 143, 143);
        check(delayedFast.phase() == FrameFeedback.Phase.FALLBACK && !delayedFast.wantsPanel(),
                "late application already near panel");
        timeout = new FrameFeedback(2, 144, 0);
        feed(timeout, 2000, 45, 45, 45, 45, 45);
        timeout.expire(16000);
        check(timeout.phase() == FrameFeedback.Phase.UNKNOWN && !timeout.wantsPanel(),
                "no trial samples");
        feed(timeout, 18000, 144, 144, 144, 144, 144);
        check(timeout.phase() == FrameFeedback.Phase.UNKNOWN && !timeout.wantsPanel(),
                "late sample");
    }

    public static void main(String[] args) throws Exception {
        layouts(Path.of(args[0]));
        transitions();
        feedback();
        System.out.println(checks + " checks passed");
        for (int i = 1; i < args.length; i++) {
            File apk = new File(args[i]);
            System.out.println("APK " + i + " arm64=" + UnityLayout.matches(ARM, apk.getPath(), null)
                    + " armv7=" + UnityLayout.matches("armeabi-v7a", apk.getPath(), null)
                    + " x86_64=" + UnityLayout.matches("x86_64", apk.getPath(), null));
        }
    }
}
