package com.axuan.vivoquickshare;

import android.net.wifi.WifiManager;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

final class ChannelPolicy {
    static final String TAG = "VivoQuickShare";

    // Only the bundled Google extension (16753). The resident also verifies
    // its APK digest. Validate the state object layout before hooking.
    private static Field field(Class<?> c, String name, Class<?> type) throws ReflectiveOperationException {
        Field f = c.getDeclaredField(name);
        if (f.getType() != type) throw new NoSuchFieldException(name);
        f.setAccessible(true);
        return f;
    }

    static void install(ClassLoader loader) {
        try {
            Class<?> ctrl = loader.loadClass("brf");
            Class<?> info = loader.loadClass("bro");
            Class<?> state = loader.loadClass("bqs");
            Class<?> any = loader.loadClass("bqq");
            Class<?> best = loader.loadClass("bqr");
            Class<?> busy = loader.loadClass("bqp");
            Field anyInfo = field(any, "a", info);
            Field bestInfo = field(best, "a", info);
            Field busyInfo = field(busy, "c", info);
            Field freq = field(info, "b", int.class);
            Field bands = field(info, "e", List.class);
            Field manager = field(ctrl, "d", WifiManager.class);
            Method start = ctrl.getDeclaredMethod("f", List.class, state, loader.loadClass("dbp"));
            if (start.getReturnType() != Object.class) return;
            XposedBridge.hookMethod(start, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!(p.args[0] instanceof List) || p.args[1] == null) return;
                    try {
                        Object current = p.args[1];
                        Field selected = any.isInstance(current) ? anyInfo :
                                best.isInstance(current) ? bestInfo : busy.isInstance(current) ? busyInfo : null;
                        if (selected == null) return;
                        Object sta = selected.get(current);
                        if (sta == null) return;
                        WifiManager wifi = (WifiManager) manager.get(p.thisObject);
                        List<?> requested = (List<?>) p.args[0];
                        List<?> mlo = (List<?>) bands.get(sta);
                        int mhz = freq.getInt(sta);
                        if (wifi == null) return;
                        boolean dbs = wifi.isDualBandSimultaneousSupported();
                        List<?> chosen = ChannelSelection.select(mhz, mlo, requested, dbs);
                        if (chosen != requested) p.args[0] = chosen;
                        Log.i(TAG, "STA MHz=" + mhz + " DBS=" + dbs
                                + " candidates=" + requested + " direct=" + chosen);
                    } catch (Exception | LinkageError e) {
                        Log.w(TAG, "Channel policy skipped: " + e.getClass().getSimpleName());
                    }
                }
            });
            Log.i(TAG, "Channel policy ready");
        } catch (Throwable t) {
            Log.w(TAG, "Unknown provider layout: " + t.getClass().getSimpleName());
        }
    }
}
