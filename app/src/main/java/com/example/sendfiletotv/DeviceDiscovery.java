
package com.example.sendfiletotv;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;

import java.util.concurrent.atomic.AtomicBoolean;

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

    private final AtomicBoolean discovering =
            new AtomicBoolean(false);

    private final AtomicBoolean registered =
            new AtomicBoolean(false);

    private volatile String ownServiceName;

    public DeviceDiscovery(Context context, Listener listener) {

        Context app = context.getApplicationContext();

        this.nsd = (NsdManager)
                app.getSystemService(Context.NSD_SERVICE);

        this.wifi = (WifiManager)
                app.getSystemService(Context.WIFI_SERVICE);

        this.listener = listener;
    }

    public void start(int port) {

        if (nsd == null || wifi == null) {
            listener.onError("Wi-Fi discovery is unavailable");
            return;
        }

        try {
            acquireMulticastLock();
            advertise(port);
            discover();

        } catch (Exception e) {
            listener.onError(
                    "Discovery startup failed: " + e.getMessage());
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

        String model = Build.MODEL == null
                ? "Android Device" : Build.MODEL;

        service.setServiceName("SendFileToTV-" + model);
        service.setServiceType(SERVICE_TYPE);
        service.setPort(port);

        registrationListener =
                new NsdManager.RegistrationListener() {

            @Override
            public void onServiceRegistered(
                    NsdServiceInfo info) {

                ownServiceName = info.getServiceName();
                registered.set(true);
            }

            @Override
            public void onRegistrationFailed(
                    NsdServiceInfo info, int errorCode) {

                listener.onError(
                        "Advertising failed: " + errorCode);
            }

            @Override
            public void onServiceUnregistered(
                    NsdServiceInfo info) {

                registered.set(false);
            }

            @Override
            public void onUnregistrationFailed(
                    NsdServiceInfo info, int errorCode) {

                listener.onError(
                        "Unregister failed: " + errorCode);
            }
        };

        nsd.registerService(
                service,
                NsdManager.PROTOCOL_DNS_SD,
                registrationListener);
    }

    private void discover() {

        if (!discovering.compareAndSet(false, true)) {
            return;
        }

        discoveryListener =
                new NsdManager.DiscoveryListener() {

            @Override
            public void onDiscoveryStarted(String type) {
                listener.onError("Searching for nearby devices...");
            }

            @Override
            public void onServiceFound(
                    NsdServiceInfo service) {

                if (!SERVICE_TYPE.equals(
                        service.getServiceType())) {
                    return;
                }

                // Ignore only this phone's own service.
                // Do not hide another phone of the same model.
                if (service.getServiceName().equals(
                        ownServiceName)) {
                    return;
                }

                try {
                    nsd.resolveService(
                            service,
                            new NsdManager.ResolveListener() {

                        @Override
                        public void onResolveFailed(
                                NsdServiceInfo info,
                                int errorCode) {

                            listener.onError(
                                    "Device resolution failed: "
                                    + errorCode);
                        }

                        @Override
                        public void onServiceResolved(
                                NsdServiceInfo info) {

                            if (info.getHost() != null) {

                                listener.onDeviceFound(
                                        info.getServiceName(),
                                        info.getHost()
                                                .getHostAddress(),
                                        info.getPort());
                            }
                        }
                    });

                } catch (Exception e) {
                    listener.onError(
                            "Resolve error: " + e.getMessage());
                }
            }

            @Override
            public void onServiceLost(
                    NsdServiceInfo service) {

                listener.onDeviceLost(
                        service.getServiceName());
            }

            @Override
            public void onDiscoveryStopped(String type) {
                discovering.set(false);
            }

            @Override
            public void onStartDiscoveryFailed(
                    String type, int errorCode) {

                discovering.set(false);

                listener.onError(
                        "Discovery failed: " + errorCode);
            }

            @Override
            public void onStopDiscoveryFailed(
                    String type, int errorCode) {

                listener.onError(
                        "Could not stop discovery: " + errorCode);
            }
        };

        nsd.discoverServices(
                SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                discoveryListener);
    }

    public void stop() {

        if (nsd != null) {

            if (discovering.get() &&
                    discoveryListener != null) {

                try {
                    nsd.stopServiceDiscovery(
                            discoveryListener);
                } catch (Exception ignored) {}
            }

            if (registered.get() &&
                    registrationListener != null) {

                try {
                    nsd.unregisterService(
                            registrationListener);
                } catch (Exception ignored) {}
            }
        }

        discovering.set(false);
        registered.set(false);

        if (multicastLock != null &&
                multicastLock.isHeld()) {

            multicastLock.release();
        }

        multicastLock = null;
    }
}
