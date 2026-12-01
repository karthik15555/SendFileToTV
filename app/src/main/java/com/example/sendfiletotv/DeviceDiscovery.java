
package com.example.sendfiletotv;

import android.content.Context;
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
    private final Listener listener;

    private NsdManager.DiscoveryListener discoveryListener;
    private NsdManager.RegistrationListener registrationListener;

    private final AtomicBoolean discovering = new AtomicBoolean(false);
    private final AtomicBoolean registered = new AtomicBoolean(false);

    public DeviceDiscovery(Context context, Listener listener) {
        this.nsd = (NsdManager) context.getSystemService(
                Context.NSD_SERVICE);
        this.listener = listener;
    }

    public void start(int port) {
        if (nsd == null) {
            listener.onError("NSD is not available");
            return;
        }

        advertise(port);
        discover();
    }

    private void advertise(int port) {
        NsdServiceInfo service = new NsdServiceInfo();

        String deviceName = Build.MODEL == null
                ? "Android Device" : Build.MODEL;

        service.setServiceName("SendFileToTV-" + deviceName);
        service.setServiceType(SERVICE_TYPE);
        service.setPort(port);

        registrationListener =
                new NsdManager.RegistrationListener() {

            @Override
            public void onServiceRegistered(NsdServiceInfo info) {
                registered.set(true);
            }

            @Override
            public void onRegistrationFailed(
                    NsdServiceInfo info, int errorCode) {
                listener.onError(
                        "Advertising failed: " + errorCode);
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo info) {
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
        if (!discovering.compareAndSet(false, true)) return;

        discoveryListener =
                new NsdManager.DiscoveryListener() {

            @Override
            public void onDiscoveryStarted(String type) {}

            @Override
            public void onServiceFound(NsdServiceInfo service) {
                if (!SERVICE_TYPE.equals(service.getServiceType())) {
                    return;
                }

                if (service.getServiceName().startsWith(
                        "SendFileToTV-" + Build.MODEL)) {
                    return;
                }

                nsd.resolveService(
                        service,
                        new NsdManager.ResolveListener() {

                    @Override
                    public void onResolveFailed(
                            NsdServiceInfo info, int errorCode) {
                        listener.onError(
                                "Could not connect to device");
                    }

                    @Override
                    public void onServiceResolved(
                            NsdServiceInfo info) {
                        if (info.getHost() != null) {
                            listener.onDeviceFound(
                                    info.getServiceName(),
                                    info.getHost().getHostAddress(),
                                    info.getPort());
                        }
                    }
                });
            }

            @Override
            public void onServiceLost(NsdServiceInfo service) {
                listener.onDeviceLost(service.getServiceName());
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
                        "Could not stop discovery");
            }
        };

        nsd.discoverServices(
                SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                discoveryListener);
    }

    public void stop() {
        if (nsd == null) return;

        if (discovering.get() && discoveryListener != null) {
            try {
                nsd.stopServiceDiscovery(discoveryListener);
            } catch (Exception ignored) {}
        }

        if (registered.get() && registrationListener != null) {
            try {
                nsd.unregisterService(registrationListener);
            } catch (Exception ignored) {}
        }

        discovering.set(false);
        registered.set(false);
    }
}
