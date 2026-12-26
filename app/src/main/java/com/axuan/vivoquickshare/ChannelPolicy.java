package com.axuan.vivoquickshare;

import android.net.wifi.WifiManager;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

final class ChannelPolicy {
    static final String TAG = "VivoQuickShare";

    private interface StaReader {
        Object read(Object state) throws ReflectiveOperationException;
    }

    private static Field field(Class<?> c, String name, Class<?> type) throws ReflectiveOperationException {
        Field f = c.getDeclaredField(name);
        if (f.getType() != type) throw new NoSuchFieldException(name);
        f.setAccessible(true);
        return f;
    }

    static void install(ClassLoader loader) {
        try {
            try {
                installLayout(loader, true);
            } catch (ReflectiveOperationException | LinkageError mismatch) {
                installLayout(loader, false);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unknown provider layout: " + t.getClass().getSimpleName());
        }
    }

    private static StaReader legacyReader(ClassLoader loader, Class<?> info) throws ReflectiveOperationException {
        Class<?> any = loader.loadClass("bqq");
        Class<?> best = loader.loadClass("bqr");
        Class<?> busy = loader.loadClass("bqp");
        Field anyInfo = field(any, "a", info);
        Field bestInfo = field(best, "a", info);
        Field busyInfo = field(busy, "c", info);
        return current -> any.isInstance(current) ? anyInfo.get(current) :
                best.isInstance(current) ? bestInfo.get(current) :
                busy.isInstance(current) ? busyInfo.get(current) : null;
    }

    // Play build 90343 wraps states and has an extra boolean before the
    // continuation. Reuse its STA accessor so prewarming follows Google policy.
    private static void installLayout(ClassLoader loader, boolean updated) throws ReflectiveOperationException {
        Class<?> ctrl = loader.loadClass(updated ? "bzf" : "brf");
        Class<?> info = loader.loadClass(updated ? "bzp" : "bro");
        Class<?> state = loader.loadClass(updated ? "bym" : "bqs");
        Field freq = field(info, "b", int.class);
        Field bands = field(info, "e", List.class);
        Field manager = field(ctrl, updated ? "j" : "d", WifiManager.class);
        Method start;
        StaReader reader;
        if (updated) {
            Method sta = ctrl.getDeclaredMethod("p", state);
            if (!Modifier.isStatic(sta.getModifiers()) || sta.getReturnType() != info)
                throw new NoSuchMethodException("STA accessor");
            sta.setAccessible(true);
            reader = current -> sta.invoke(null, current);
            start = ctrl.getDeclaredMethod("i", List.class, state, boolean.class, loader.loadClass("due"));
        } else {
            reader = legacyReader(loader, info);
            start = ctrl.getDeclaredMethod("f", List.class, state, loader.loadClass("dbp"));
        }
        if (start.getReturnType() != Object.class || Modifier.isStatic(start.getModifiers()))
            throw new NoSuchMethodException("Controller start");
        XposedBridge.hookMethod(start, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!(p.args[0] instanceof List) || p.args[1] == null) return;
                try {
                    Object sta = reader.read(p.args[1]);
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
        Log.i(TAG, "Channel policy ready, layout=" + (updated ? "90343" : "16753"));
    }
}
