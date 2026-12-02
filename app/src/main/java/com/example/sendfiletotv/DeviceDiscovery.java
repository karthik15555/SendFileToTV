
package com.example.sendfiletotv;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class DeviceDiscovery {

    public interface Listener {
        void onDeviceFound(String name, String host, int port);
        void onDeviceLost(String name);
        void onError(String message);
    }

    private static final String SERVICE_TYPE = "_sftv._tcp.";

    private final NsdManager nsd;
    private final WifiManager wifi;
    private final Listener listener;

    private WifiManager.MulticastLock multicastLock;

    private NsdManager.DiscoveryListener discoveryListener;
    private NsdManager.RegistrationListener registrationListener;

    private volatile boolean discovering = false;
    private volatile boolean registered = false;
    private volatile boolean stopped = true;

    private volatile String ownServiceName;

    private final ArrayDeque<NsdServiceInfo> resolveQueue =
            new ArrayDeque<>();

    private final Set<String> queuedNames = new HashSet<>();

    private boolean resolving = false;

    public DeviceDiscovery(Context context, Listener listener) {
        Context app = context.getApplicationContext();

        nsd = (NsdManager)
                app.getSystemService(Context.NSD_SERVICE);

        wifi = (WifiManager)
                app.getSystemService(Context.WIFI_SERVICE);

        this.listener = listener;
    }

    public void start(int port) {

        if (nsd == null || wifi == null) {
            listener.onError(
                    "Wi-Fi discovery is unavailable");
            return;
        }

        if (discovering || registered) {
            return;
        }

        stopped = false;

        try {
            acquireMulticastLock();
            advertise(port);
            discover();

        } catch (Exception e) {
            listener.onError(
                    "Discovery startup failed: "
                    + e.getMessage());
            stop();
        }
    }

    private void acquireMulticastLock() {

        if (multicastLock != null &&
                multicastLock.isHeld()) {
            return;
        }

        multicastLock =
                wifi.createMulticastLock("SendFileToTV");

        multicastLock.setReferenceCounted(false);
        multicastLock.acquire();
    }

    private void advertise(int port) {

        NsdServiceInfo service = new NsdServiceInfo();

        String model = Build.MODEL;

        if (model == null || model.trim().isEmpty()) {
            model = "Android Device";
        }

        service.setServiceName(
                "SendFileToTV-" + model);

        service.setServiceType(SERVICE_TYPE);
        service.setPort(port);

        registrationListener =
                new NsdManager.RegistrationListener() {

            @Override
            public void onServiceRegistered(
                    NsdServiceInfo info) {

                ownServiceName = info.getServiceName();
                registered = true;
            }

            @Override
            public void onRegistrationFailed(
                    NsdServiceInfo info,
                    int errorCode) {

                listener.onError(
                        "Advertising failed: "
                        + errorCode);
            }

            @Override
            public void onServiceUnregistered(
                    NsdServiceInfo info) {

                registered = false;
            }

            @Override
            public void onUnregistrationFailed(
                    NsdServiceInfo info,
                    int errorCode) {

                listener.onError(
                        "Unregister failed: "
                        + errorCode);
            }
        };

        nsd.registerService(
                service,
                NsdManager.PROTOCOL_DNS_SD,
                registrationListener);
    }

    private void discover() {

        if (discovering || stopped) {
            return;
        }

        discoveryListener =
                new NsdManager.DiscoveryListener() {

            @Override
            public void onDiscoveryStarted(String type) {
                discovering = true;
            }

            @Override
            public void onServiceFound(
                    NsdServiceInfo service) {

                if (stopped) return;

                if (!isCorrectServiceType(
                        service.getServiceType())) {
                    return;
                }

                String name = service.getServiceName();

                if (name == null ||
                        name.equals(ownServiceName)) {
                    return;
                }

                synchronized (resolveQueue) {

                    if (queuedNames.contains(name)) {
                        return;
                    }

                    queuedNames.add(name);
                    resolveQueue.addLast(service);

                    resolveNext();
                }
            }

            @Override
            public void onServiceLost(
                    NsdServiceInfo service) {

                String name = service.getServiceName();

                synchronized (resolveQueue) {
                    queuedNames.remove(name);

                    resolveQueue.removeIf(
                            item -> name.equals(
                                    item.getServiceName()));
                }

                listener.onDeviceLost(name);
            }

            @Override
            public void onDiscoveryStopped(String type) {
                discovering = false;
            }

            @Override
            public void onStartDiscoveryFailed(
                    String type,
                    int errorCode) {

                discovering = false;

                listener.onError(
                        "Discovery failed: "
                        + errorCode);
            }

            @Override
            public void onStopDiscoveryFailed(
                    String type,
                    int errorCode) {

                listener.onError(
                        "Could not stop discovery: "
                        + errorCode);
            }
        };

        nsd.discoverServices(
                SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                discoveryListener);
    }

    private boolean isCorrectServiceType(String type) {

        if (type == null) return false;

        String normalized = type
                .toLowerCase(Locale.US)
                .trim();

        if (normalized.endsWith(".")) {
            normalized = normalized.substring(
                    0, normalized.length() - 1);
        }

        return normalized.equals("_sftv._tcp");
    }

    private void resolveNext() {

        if (stopped || resolving ||
                resolveQueue.isEmpty()) {
            return;
        }

        NsdServiceInfo service =
                resolveQueue.pollFirst();

        if (service == null) return;

        resolving = true;

        try {
            nsd.resolveService(
                    service,
                    new NsdManager.ResolveListener() {

                @Override
                public void onResolveFailed(
                        NsdServiceInfo info,
                        int errorCode) {

                    synchronized (resolveQueue) {
                        queuedNames.remove(
                                info.getServiceName());

                        resolving = false;
                        resolveNext();
                    }
                }

                @Override
                public void onServiceResolved(
                        NsdServiceInfo info) {

                    synchronized (resolveQueue) {

                        String name =
                                info.getServiceName();

                        queuedNames.remove(name);
                        resolving = false;

                        if (!stopped &&
                                !name.equals(ownServiceName) &&
                                info.getHost() != null) {

                            listener.onDeviceFound(
                                    name,
                                    info.getHost()
                                            .getHostAddress(),
                                    info.getPort());
                        }

                        resolveNext();
                    }
                }
            });

        } catch (Exception e) {

            synchronized (resolveQueue) {
                queuedNames.remove(
                        service.getServiceName());

                resolving = false;
                resolveNext();
            }

            listener.onError(
                    "Device resolution error: "
                    + e.getMessage());
        }
    }

    public void stop() {

        stopped = true;

        if (nsd != null) {

            if (discovering &&
                    discoveryListener != null) {

                try {
                    nsd.stopServiceDiscovery(
                            discoveryListener);
                } catch (Exception ignored) {
                }
            }

            if (registered &&
                    registrationListener != null) {

                try {
                    nsd.unregisterService(
                            registrationListener);
                } catch (Exception ignored) {
                }
            }
        }

        discovering = false;
        registered = false;
        ownServiceName = null;

        synchronized (resolveQueue) {
            resolveQueue.clear();
            queuedNames.clear();
            resolving = false;
        }

        if (multicastLock != null &&
                multicastLock.isHeld()) {

            multicastLock.release();
        }

        multicastLock = null;
    }
}
