package org.modavd.unityrefresh;

import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads exact central-directory entries only. No loading or unpacking any game code. */
final class UnityLayout {
    private static final int MAX_SPLITS = 64;

    private UnityLayout() {}

    static boolean matches(String abi, String base, String[] splits) {
        if (!isSupported(abi) || base == null || (splits != null && splits.length > MAX_SPLITS)) {
            return false;
        }
        String prefix = "lib/" + abi + "/";
        int player = 0, backend = 0;
        boolean data = false;
        int n = splits == null ? 0 : splits.length;
        for (int i = 0; i <= n; i++) {
            String path = i == 0 ? base : splits[i - 1];
            if (path == null) return false;
            try (ZipFile zip = new ZipFile(path)) {
                if (has(zip, prefix + "libunity.so")) player++;
                if (has(zip, prefix + "libil2cpp.so")) backend++;
                data |= has(zip, "assets/bin/Data/boot.config")
                        || has(zip, "assets/bin/Data/Managed/Metadata/global-metadata.dat");
            } catch (IOException | IllegalArgumentException | SecurityException invalid) {
                return false;
            }
        }
        return player == 1 && backend == 1 && data;
    }

    private static boolean isSupported(String abi) {
        return "arm64-v8a".equals(abi) || "armeabi-v7a".equals(abi)
                || "x86_64".equals(abi) || "x86".equals(abi);
    }

    private static boolean has(ZipFile zip, String name) {
        ZipEntry entry = zip.getEntry(name);
        return entry != null && !entry.isDirectory() && entry.getSize() > 0;
    }
}
