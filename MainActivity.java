
package com.example.sendfiletotv;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int PICK_FILE = 42;
    private static final int PORT = 8765;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private TextView status, ipText, selectedText;
    private EditText ipInput, pinInput;
    private Button chooseButton, sendButton;
    private LinearLayout devicesContainer;

    private TransferServer server;
    private DeviceDiscovery discovery;

    private Uri selectedUri;
    private String selectedName = "file";
    private long selectedSize = -1;

    private final LinkedHashMap<String, String> devices =
            new LinkedHashMap<>();

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        startReceiver();
        startDiscovery();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(24), dp(22), dp(24));
        root.setBackgroundColor(0xFF101820);
        scroll.addView(root);

        root.addView(text("SEND FILE TO TV", 27, 0xFFFFFFFF, true));
        addGap(root, 5);
        root.addView(text(
                "Discover and share files over Wi-Fi",
                14, 0xFFB8C6D1, false));

        addGap(root, 24);
        root.addView(text(
                "NEARBY DEVICES", 18, 0xFF67D5C2, true));

        addGap(root, 8);
        root.addView(text(
                "Compatible devices running SendFileToTV will appear here.",
                14, 0xFFDCE5EA, false));

        devicesContainer = new LinearLayout(this);
        devicesContainer.setOrientation(LinearLayout.VERTICAL);
        addGap(root, 10);
        root.addView(devicesContainer);

        addGap(root, 24);
        root.addView(text(
                "RECEIVE ON THIS DEVICE", 17, 0xFF67D5C2, true));

        ipText = text(
                "Starting receiver...",
                15, 0xFFFFFFFF, true);

        addGap(root, 10);
        root.addView(ipText);

        addGap(root, 24);
        root.addView(text(
                "SEND A FILE", 17, 0xFF67D5C2, true));

        addGap(root, 8);
        root.addView(text(
                "Select a nearby device above, then enter its PIN.",
                14, 0xFFDCE5EA, false));

        ipInput = edit("Device IP address");
        addGap(root, 10);
        root.addView(ipInput);

        pinInput = edit("6-digit device PIN");
        addGap(root, 10);
        root.addView(pinInput);

        chooseButton = button("CHOOSE FILE");
        addGap(root, 12);
        root.addView(chooseButton);

        selectedText = text(
                "No file selected",
                14, 0xFFB8C6D1, false);

        addGap(root, 8);
        root.addView(selectedText);

        sendButton = button("SEND FILE");
        sendButton.setEnabled(false);

        addGap(root, 12);
        root.addView(sendButton);

        addGap(root, 22);
        status = text(
                "Searching for nearby devices...",
                14, 0xFFFFFFFF, false);
        root.addView(status);

        chooseButton.setOnClickListener(v -> pickFile());
        sendButton.setOnClickListener(v -> sendFile());

        setContentView(scroll);
    }

    private TextView text(
            String value, int size, int color, boolean bold) {

        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);

        if (bold) {
            t.setTypeface(null, 1);
        }

        return t;
    }

    private EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextColor(0xFFFFFFFF);
        e.setHintTextColor(0xFF9EADB8);
        e.setHint(hint);
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setBackgroundColor(0xFF263541);
        return e;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(0xFF101820);
        b.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(
                        0xFF67D5C2));
        return b;
    }

    private void addGap(LinearLayout l, int h) {
        View v = new View(this);
        l.addView(v, new LinearLayout.LayoutParams(1, dp(h)));
    }

    private int dp(int n) {
        return (int) (n *
                getResources().getDisplayMetrics().density + 0.5f);
    }

    private void startReceiver() {
        try {
            server = new TransferServer(
                    getApplicationContext(),
                    msg -> runOnUiThread(() ->
                            status.setText(msg)));

            server.startServer();

            ipText.setText(
                    "This device is ready to receive\n" +
                    "IP: " + server.getIpAddress() +
                    "\nPIN: " + server.getPin() +
                    "\nPort: " + PORT);

        } catch (Exception e) {
            server = null;
            ipText.setText("Receiver could not start.");
            status.setText(
                    "Receiver error: " + e.getMessage());
        }
    }

    private void startDiscovery() {
        try {
            discovery = new DeviceDiscovery(
                    getApplicationContext(),
                    new DeviceDiscovery.Listener() {

                @Override
                public void onDeviceFound(
                        String name, String host, int port) {

                    runOnUiThread(() ->
                            addDevice(name, host, port));
                }

                @Override
                public void onDeviceLost(String name) {
                    runOnUiThread(() -> removeDevice(name));
                }

                @Override
                public void onError(String message) {
                    runOnUiThread(() ->
                            status.setText(message));
                }
            });

            discovery.start(PORT);

        } catch (Exception e) {
            status.setText(
                    "Discovery error: " + e.getMessage());
        }
    }

    private void addDevice(
            String name, String host, int port) {

        String key = name + "|" + host + "|" + port;

        if (devices.containsKey(key)) {
            return;
        }

        devices.put(key, name);

        Button deviceButton = button(
                name + "\n" + host + ":" + port);

        deviceButton.setOnClickListener(v -> {
            ipInput.setText(host);
            status.setText(
                    "Selected " + name +
                    ". Enter the PIN shown on that device.");
        });

        devicesContainer.addView(deviceButton);

        status.setText("Nearby device found: " + name);
    }

    private void removeDevice(String name) {
        devices.entrySet().removeIf(
                entry -> entry.getValue().equals(name));

        devicesContainer.removeAllViews();

        for (String key : devices.keySet()) {
            String[] parts = key.split("\\|", -1);

            if (parts.length == 3) {
                addDeviceButton(
                        parts[0], parts[1], parts[2]);
            }
        }
    }

    private void addDeviceButton(
            String name, String host, String port) {

        Button b = button(name + "\n" + host + ":" + port);

        b.setOnClickListener(v -> {
            ipInput.setText(host);
            status.setText(
                    "Enter the PIN shown on " + name);
        });

        devicesContainer.addView(b);
    }

    private void pickFile() {
        Intent intent =
                new Intent(Intent.ACTION_OPEN_DOCUMENT);

        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);

        startActivityForResult(intent, PICK_FILE);
    }

    @Override
    protected void onActivityResult(
            int requestCode, int resultCode, Intent data) {

        super.onActivityResult(
                requestCode, resultCode, data);

        if (requestCode == PICK_FILE &&
                resultCode == RESULT_OK &&
                data != null) {

            selectedUri = data.getData();

            if (selectedUri == null) return;

            try {
                getContentResolver()
                        .takePersistableUriPermission(
                                selectedUri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}

            selectedName = queryName(selectedUri);
            selectedSize = querySize(selectedUri);

            selectedText.setText(
                    selectedName +
                    (selectedSize >= 0
                            ? " • " + human(selectedSize)
                            : ""));

            sendButton.setEnabled(true);
        }
    }

    private String queryName(Uri uri) {
        try (Cursor c = getContentResolver().query(
                uri, null, null, null, null)) {

            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(
                        OpenableColumns.DISPLAY_NAME);

                if (i >= 0) return c.getString(i);
            }

        } catch (Exception ignored) {}

        return "shared-file";
    }

    private long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(
                uri, null, null, null, null)) {

            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(
                        OpenableColumns.SIZE);

                if (i >= 0) return c.getLong(i);
            }

        } catch (Exception ignored) {}

        return -1;
    }

    private void sendFile() {
        if (selectedUri == null) return;

        String host = ipInput.getText().toString().trim();
        String pin = pinInput.getText().toString().trim();

        if (host.isEmpty() || pin.isEmpty()) {
            status.setText(
                    "Enter the device IP and PIN first.");
            return;
        }

        if (host.contains("://") ||
                host.contains("/") ||
                host.contains(":")) {

            status.setText(
                    "Enter only the IP address, without a port.");
            return;
        }

        final Uri fileUri = selectedUri;
        final String fileName = selectedName;
        final long fileSize = selectedSize;

        sendButton.setEnabled(false);
        status.setText("Connecting...");

        executor.execute(() -> {
            HttpURLConnection conn = null;

            try {
                String encodedName =
                        URLEncoder.encode(fileName, "UTF-8");

                URL url = new URL(
                        "http://" + host + ":" + PORT +
                        "/upload?name=" + encodedName);

                conn = (HttpURLConnection) url.openConnection();

                conn.setConnectTimeout(10000);
                conn.setReadTimeout(0);
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);

                conn.setRequestProperty(
                        "X-Transfer-Pin", pin);

                conn.setRequestProperty(
                        "Content-Type",
                        "application/octet-stream");

                if (fileSize >= 0) {
                    conn.setFixedLengthStreamingMode(fileSize);
                } else {
                    conn.setChunkedStreamingMode(262144);
                }

                try (InputStream in =
                             getContentResolver()
                                     .openInputStream(fileUri);

                     OutputStream out =
                             new BufferedOutputStream(
                                     conn.getOutputStream(),
                                     262144)) {

                    if (in == null) {
                        throw new IOException(
                                "Cannot open selected file");
                    }

                    byte[] buffer = new byte[262144];
                    int n;
                    long sent = 0;
                    long last = 0;

                    while ((n = in.read(buffer)) != -1) {
                        out.write(buffer, 0, n);
                        sent += n;

                        long now = System.currentTimeMillis();

                        if (now - last > 500) {
                            long current = sent;

                            runOnUiThread(() ->
                                    status.setText(
                                            "Sending... " +
                                            human(current) +
                                            " transferred"));

                            last = now;
                        }
                    }

                    out.flush();
                }

                int code = conn.getResponseCode();

                InputStream response =
                        code >= 400
                                ? conn.getErrorStream()
                                : conn.getInputStream();

                String message = readText(response);

                String result = code == 200
                        ? "Transfer complete: " + message
                        : "Transfer failed (" +
                          code + "): " + message;

                runOnUiThread(() -> {
                    status.setText(result);
                    sendButton.setEnabled(true);
                });

            } catch (Exception e) {
                String msg =
                        "Transfer error: " + e.getMessage();

                runOnUiThread(() -> {
                    status.setText(msg);
                    sendButton.setEnabled(true);
                });

            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    private String readText(InputStream in)
            throws IOException {

        if (in == null) return "";

        ByteArrayOutputStream b =
                new ByteArrayOutputStream();

        byte[] buf = new byte[1024];
        int n;

        while ((n = in.read(buf)) != -1) {
            b.write(buf, 0, n);
        }

        return new String(
                b.toByteArray(),
                StandardCharsets.UTF_8);
    }

    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";

        if (bytes < 1024L * 1024) {
            return String.format(
                    Locale.US, "%.1f KB",
                    bytes / 1024.0);
        }

        if (bytes < 1024L * 1024 * 1024) {
            return String.format(
                    Locale.US, "%.1f MB",
                    bytes / (1024.0 * 1024));
        }

        return String.format(
                Locale.US, "%.2f GB",
                bytes / (1024.0 * 1024 * 1024));
    }

    @Override
    protected void onDestroy() {
        if (discovery != null) {
            discovery.stop();
        }

        if (server != null) {
            server.stopServer();
        }

        executor.shutdownNow();

        super.onDestroy();
    }
}
