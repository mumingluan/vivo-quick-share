package com.axuan.vivoquickshare;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.nsd.DiscoveryRequest;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Keep a running AirDrop search on mosey0 when the controller replaces its Network. */
final class DiscoveryLink extends ConnectivityManager.NetworkCallback {
    private static final String TAG = ChannelPolicy.TAG;
    private static final Map<NsdManager.DiscoveryListener, DiscoveryLink> sessions =
            new IdentityHashMap<>();
    private final Handler main;
    private final ConnectivityManager connectivity;
    private final NsdManager nsd;
    private final NsdManager.DiscoveryListener original;
    private final Network initial;
    private Supplement extra;
    private boolean closed;

    private DiscoveryLink(Context context, Network network, NsdManager.DiscoveryListener original,
                          Handler main) {
        this.main = main;
        this.original = original;
        this.initial = network;
        connectivity = context.getSystemService(ConnectivityManager.class);
        nsd = context.getSystemService(NsdManager.class);
    }

    static void install(ClassLoader loader) {
        try {
            Class<?> compat = loader.loadClass("btv");
            Class<?> listener = loader.loadClass("cbv");
            Field context = compat.getDeclaredField("d");
            Method start = compat.getDeclaredMethod("d", Network.class, listener);
            Method stop = compat.getDeclaredMethod("b", listener);
            if (!NsdManager.DiscoveryListener.class.isAssignableFrom(listener)
                    || context.getType() != Context.class || start.getReturnType() != boolean.class
                    || stop.getReturnType() != boolean.class) return;
            context.setAccessible(true);
            Handler main = new Handler(Looper.getMainLooper());
            XposedBridge.hookMethod(stop, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Object key = p.args[0];
                    main.post(() -> close(key));
                }
            });
            XposedBridge.hookMethod(start, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) throws IllegalAccessException {
                    if (!Boolean.TRUE.equals(p.getResult()) || !(p.args[0] instanceof Network)) return;
                    Context app = (Context) context.get(p.thisObject);
                    Network net = (Network) p.args[0];
                    NsdManager.DiscoveryListener key = (NsdManager.DiscoveryListener) p.args[1];
                    main.post(() -> {
                        close(key);
                        try {
                            DiscoveryLink link = new DiscoveryLink(app, net, key, main);
                            NetworkRequest request = new NetworkRequest.Builder().clearCapabilities()
                                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI_AWARE).build();
                            link.connectivity.registerNetworkCallback(request, link, main);
                            sessions.put(key, link);
                            Log.i(TAG, "Watching discovery network " + net);
                        } catch (RuntimeException e) {
                            Log.w(TAG, "Discovery watch unavailable: " + e.getClass().getSimpleName());
                        }
                    });
                }
            });
            Log.i(TAG, "Discovery watch ready");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            Log.i(TAG, "Original discovery retained: " + e.getClass().getSimpleName());
        }
    }

    // All state changes and NSD callbacks are serialized on the main looper.
    private static void close(Object key) {
        DiscoveryLink link = sessions.remove(key);
        if (link == null) return;
        link.closed = true;
        try { link.connectivity.unregisterNetworkCallback(link); }
        catch (RuntimeException ignored) { }
        link.stopExtra();
    }

    private void stopExtra() {
        Supplement old = extra;
        extra = null;
        if (old != null) {
            try { nsd.stopServiceDiscovery(old); }
            catch (RuntimeException ignored) { }
        }
    }

    @Override public void onLinkPropertiesChanged(Network net, LinkProperties properties) {
        if (closed || initial.equals(net) || !"mosey0".equals(properties.getInterfaceName())
                || (extra != null && extra.network.equals(net))) return;
        stopExtra();
        try {
            DiscoveryRequest request = new DiscoveryRequest.Builder("_airdrop._tcp")
                    .setNetwork(net).setFlags(DiscoveryRequest.FLAG_NO_PICKER).build();
            extra = new Supplement(net);
            nsd.discoverServices(request, main::post, extra);
            Log.i(TAG, "Rebinding discovery " + initial + " -> " + net);
        } catch (RuntimeException e) {
            extra = null;
            Log.w(TAG, "Discovery rebind failed: " + e.getClass().getSimpleName());
        }
    }

    @Override public void onLost(Network net) {
        if (extra != null && extra.network.equals(net)) stopExtra();
    }

    // Leave the provider's original request and multicast lock under its control.
    private final class Supplement implements NsdManager.DiscoveryListener {
        final Network network;
        Supplement(Network network) { this.network = network; }
        @Override public void onServiceFound(NsdServiceInfo info) {
            if (this == extra && network.equals(info.getNetwork())) original.onServiceFound(info);
        }
        @Override public void onServiceLost(NsdServiceInfo info) {
            if (this == extra && network.equals(info.getNetwork())) original.onServiceLost(info);
        }
        @Override public void onDiscoveryStarted(String type) { }
        @Override public void onDiscoveryStopped(String type) { }
        @Override public void onStartDiscoveryFailed(String type, int error) {
            if (this == extra) extra = null;
            Log.w(TAG, "NSD rebind rejected: " + error);
        }
        @Override public void onStopDiscoveryFailed(String type, int error) {
            Log.w(TAG, "NSD stop failed: " + error);
        }
    }
}
