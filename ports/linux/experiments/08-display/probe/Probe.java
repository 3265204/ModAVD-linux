package org.modavd.lab.hardware;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import org.json.JSONObject;

public final class Probe extends Activity {
    private static native String measure();

    @Override protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        try {
            System.loadLibrary("measure");
            String[] result = measure().split("\n");
            JSONObject out = new JSONObject();
            out.put("manufacturer", Build.MANUFACTURER);
            out.put("model", Build.MODEL);
            out.put("soc_manufacturer", Build.SOC_MANUFACTURER);
            out.put("soc_model", Build.SOC_MODEL);
            out.put("abi", result[0]);
            out.put("gl_vendor", result[1]);
            out.put("gl_renderer", result[2]);
            out.put("gl_version", result[3]);
            out.put("pixel", result[4]);
            Log.i("ModAVDProbe", out.toString());
        } catch (Throwable failure) {
            Log.e("ModAVDProbe", "device probe failed", failure);
        }
        finish();
    }
}
