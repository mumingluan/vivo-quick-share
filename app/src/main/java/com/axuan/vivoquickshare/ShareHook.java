package com.axuan.vivoquickshare;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.FeatureInfo;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class ShareHook implements IXposedHookLoadPackage {
    private static final String GMS = "com.google.android.gms";
    private static final String REGION_FEATURE = "cn.google.services";
    private static final String TAG = "VivoQuickShare";
    private static final AtomicBoolean queried = new AtomicBoolean();
    private static final WeakHashMap<Activity, Boolean> visible = new WeakHashMap<>();
    private static RandomAccessFile signal;
    private static FileLock held;
    private static void release() {
        if (!visible.isEmpty() || signal == null) return;
        try { signal.close(); } catch (Exception ignored) { }
        signal = null;
        held = null;
        Log.i(TAG, "Share page closed");
    }

    private static void page(Activity page, boolean started) {
        String name = page.getClass().getName();
        if (!name.equals(GMS + ".nearby.sharing.main.MainActivity")
                && !name.equals(GMS + ".nearby.sharing.receive.ReceiveActivity")) return;
        // The exported settings alias also points to MainActivity.
        Intent intent = page.getIntent();
        if (!started || (intent != null && (GMS + ".settings.SHARING").equals(intent.getAction()))) {
            visible.remove(page);
            release();
            return;
        }
        visible.put(page, Boolean.TRUE);
        if (held != null && held.isValid()) return;
        // A process death releases the lock automatically. Only a constant byte
        // is written, for the inotify wakeup, never the Intent or shared data.
        try {
            signal = new RandomAccessFile(new File(page.getFilesDir(), ".vqs-visible"), "rw");
            held = signal.getChannel().tryLock();
            if (held == null) throw new java.io.IOException();
            signal.write(1);
            Log.i(TAG, "Share page visible");
        } catch (Exception ex) {
            if (signal != null) try { signal.close(); } catch (Exception ignored) { }
            signal = null;
            held = null;
            Log.w(TAG, "Share signal unavailable: " + ex.getClass().getSimpleName());
        }
    }

    private static void recordQuery() {
        if (queried.compareAndSet(false, true)) {
            Log.i(TAG, "Play services queried the regional feature");
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam app) {
        if (Process.myUid() < 100000 && "com.google.android.mosey".equals(app.packageName)
                && app.packageName.equals(app.processName)) {
            ChannelPolicy.install(app.classLoader);
            if (android.os.Build.VERSION.SDK_INT >= 37) DiscoveryLink.install(app.classLoader);
            return;
        }
        if (!GMS.equals(app.packageName) || Process.myUid() >= 100000
                || !(GMS.equals(app.processName) || app.processName.startsWith(GMS + "."))) {
            return;
        }
        Class<?> pm = XposedHelpers.findClassIfExists("android.app.ApplicationPackageManager", null);
        if (pm == null) return;
        XposedBridge.hookAllMethods(pm, "hasSystemFeature", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length > 0 && REGION_FEATURE.equals(param.args[0])) {
                    recordQuery();
                    param.setResult(false);
                }
            }
        });
        XposedBridge.hookAllMethods(pm, "getSystemAvailableFeatures", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.getResult() instanceof FeatureInfo[])) return;
                FeatureInfo[] original = (FeatureInfo[]) param.getResult();
                ArrayList<FeatureInfo> filtered = new ArrayList<>(original.length);
                for (FeatureInfo feature : original) {
                    if (feature == null || !REGION_FEATURE.equals(feature.name)) filtered.add(feature);
                }
                if (filtered.size() != original.length) {
                    recordQuery();
                    param.setResult(filtered.toArray(new FeatureInfo[0]));
                }
            }
        });
        if ((GMS + ".ui").equals(app.processName)) {
            for (String method : new String[]{"onStart", "onStop"}) {
                XposedBridge.hookAllMethods(Activity.class, method, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        page((Activity) p.thisObject, method.equals("onStart"));
                    }
                });
            }
        }
        Log.i(TAG, "Loaded in " + app.processName);
    }
}
