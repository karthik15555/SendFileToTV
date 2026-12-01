
package com.example.sendfiletotv;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.animation.*;
import android.graphics.Color;
import android.graphics.Typeface;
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

    private LinearLayout root, devicesContainer;
    private TextView status, ipText, selectedText, radar;
    private TextView receiveDetails, sendDetails;
    private EditText ipInput, pinInput;
    private Button chooseButton, sendButton;
    private ProgressBar progress, receiveProgress;

    private TransferServer server;
    private DeviceDiscovery discovery;

    private Uri selectedUri;
    private String selectedName = "file";
    private long selectedSize = -1;

    private final LinkedHashMap<String, String[]> devices =
            new LinkedHashMap<>();

    private int dp(int n) {
        return (int) (n *
                getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        startRadar();
        startReceiver();
        startDiscovery();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(24), dp(22), dp(24));
        root.setBackgroundColor(Color.rgb(16, 24, 32));

        scroll.addView(root);

        root.addView(text(
                "SEND FILE TO TV", 27, Color.WHITE, true));

        gap(6);
        root.addView(text(
                "Fast wireless file sharing",
                15, 0xFFB8C6D1, false));

        gap(22);

        radar = text("◉", 55, 0xFF67D5C2, true);
        radar.setGravity(1);
        root.addView(radar);

        root.addView(text(
                "SEARCHING FOR DEVICES...",
                14, 0xFF67D5C2, true));

        gap(22);
        root.addView(text(
                "NEARBY DEVICES",
                18, 0xFF67D5C2, true));

        gap(10);

        devicesContainer = new LinearLayout(this);
        devicesContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(devicesContainer);

        gap(24);
        root.addView(text(
                "RECEIVE ON THIS DEVICE",
                17, 0xFF67D5C2, true));

        gap(10);

        ipText = text(
                "Starting receiver...", 15, Color.WHITE, true);
        root.addView(ipText);

        gap(10);

        receiveProgress = new ProgressBar(
                this, null,
                android.R.attr.progressBarStyleHorizontal);
        receiveProgress.setMax(100);
        receiveProgress.setProgress(0);
        root.addView(receiveProgress);

        gap(6);

        receiveDetails = text(
                "Waiting for incoming files...",
                13, 0xFFB8C6D1, false);
        root.addView(receiveDetails);

        gap(24);
        root.addView(text(
                "SEND A FILE",
                17, 0xFF67D5C2, true));

        gap(8);

        ipInput = edit("Device IP address");
        root.addView(ipInput);

        gap(10);

        pinInput = edit("6-digit device PIN");
        root.addView(pinInput);

        gap(12);

        chooseButton = button("CHOOSE FILE");
        root.addView(chooseButton);

        gap(8);

        selectedText = text(
                "No file selected", 14, 0xFFB8C6D1, false);
        root.addView(selectedText);

        gap(12);

        sendButton = button("SEND FILE");
        sendButton.setEnabled(false);
        root.addView(sendButton);

        gap(18);

        progress = new ProgressBar(
                this, null,
                android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgress(0);
        progress.setVisibility(View.GONE);
        root.addView(progress);

        gap(8);

        sendDetails = text(
                "Elapsed: 00:00 | Remaining: --",
                13, 0xFFB8C6D1, false);
        root.addView(sendDetails);

        gap(10);

        status = text(
                "Ready to share", 14, Color.WHITE, false);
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

        if (bold) t.setTypeface(null, Typeface.BOLD);

        return t;
    }

    private EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextColor(Color.WHITE);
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

    private void gap(int height) {
        View v = new View(this);
        root.addView(v,
                new LinearLayout.LayoutParams(1, dp(height)));
    }

    private void startRadar() {
        Animation pulse = new ScaleAnimation(
                0.85f, 1.15f,
                0.85f, 1.15f,
                Animation.RELATIVE_TO_SELF, 0.5f,
                Animation.RELATIVE_TO_SELF, 0.5f);

        pulse.setDuration(1000);
        pulse.setRepeatMode(Animation.REVERSE);
        pulse.setRepeatCount(Animation.INFINITE);
        pulse.setInterpolator(
                new AccelerateDecelerateInterpolator());

        radar.startAnimation(pulse);
    }

    private void animateDevice(View view) {
        Animation pulse = new AlphaAnimation(0.65f, 1f);
        pulse.setDuration(800);
        pulse.setRepeatMode(Animation.REVERSE);
        pulse.setRepeatCount(Animation.INFINITE);
        view.startAnimation(pulse);
    }

    private void startReceiver() {
        try {
            server = new TransferServer(
                    getApplicationContext(),
                    new TransferServer.Listener() {

                @Override
                public void onMessage(String msg) {
                    runOnUiThread(() -> {
                        status.setText(msg);

                        if (msg.startsWith("Received:")) {
                            receiveProgress.setProgress(100);
                            receiveDetails.setText(
                                    receiveDetails.getText()
                                    + "\nTransfer completed!");
                        }
                    });
                }

                @Override
                public void onProgress(
                        String name,
                        long received,
                        long total,
                        long elapsedMillis) {

                    runOnUiThread(() -> {
                        int percent = total > 0
                                ? (int) Math.min(
                                        100, received * 100 / total)
                                : 0;

                        double seconds = Math.max(
                                0.001, elapsedMillis / 1000.0);

                        double speed = received / seconds;

                        String remaining = "--";

                        if (total > 0 && speed > 0) {
                            long left = (long)
                                    ((total - received) / speed);
                            remaining = formatDuration(left);
                        }

                        receiveProgress.setProgress(percent);

                        receiveDetails.setText(
                                name + "\n" +
                                percent + "% received\n" +
                                "Elapsed: " +
                                formatDuration(elapsedMillis / 1000)
                                + " | Remaining: " + remaining +
                                "\nSpeed: " + formatSpeed(speed));
                    });
                }
            });

            server.startServer();

            ipText.setText(
                    "READY TO RECEIVE\n" +
                    "IP: " + server.getIpAddress() +
                    "\nPIN: " + server.getPin() +
                    "\nPort: " + PORT);

        } catch (Exception e) {
            server = null;
            ipText.setText("Receiver could not start");
            status.setText("Receiver error: " + e.getMessage());
        }
    }

    private void startDiscovery() {
        if (server == null) return;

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
                    runOnUiThread(() -> status.setText(message));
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
        if (devices.containsKey(key)) return;

        devices.put(key, new String[]{
                name, host, String.valueOf(port)
        });

        rebuildDeviceList();
        status.setText("Device found: " + name);
    }

    private void removeDevice(String name) {
        devices.entrySet().removeIf(
                entry -> entry.getValue()[0].equals(name));
        rebuildDeviceList();
    }

    private void rebuildDeviceList() {
        devicesContainer.removeAllViews();

        for (String[] device : devices.values()) {
            String name = device[0];
            String host = device[1];

            Button b = button("●  " + name + "\n" + host);
            animateDevice(b);

            b.setOnClickListener(v -> {
                ipInput.setText(host);
                status.setText(
                        "Selected " + name + ". Enter its PIN.");
            });

            devicesContainer.addView(b);
        }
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

        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == PICK_FILE &&
                resultCode == RESULT_OK &&
                data != null) {

            selectedUri = data.getData();
            if (selectedUri == null) return;

            try {
                getContentResolver().takePersistableUriPermission(
                        selectedUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }

            selectedName = queryName(selectedUri);
            selectedSize = querySize(selectedUri);

            selectedText.setText("Selected: " + selectedName);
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
        } catch (Exception ignored) {
        }

        return "shared-file";
    }

    private long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(
                uri, null, null, null, null)) {

            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) {
                    return c.getLong(i);
                }
            }
        } catch (Exception ignored) {
        }

        return -1;
    }

    private void sendFile() {
        if (selectedUri == null) return;

        String host = ipInput.getText().toString().trim();
        String pin = pinInput.getText().toString().trim();

        if (host.isEmpty() || pin.isEmpty()) {
            status.setText("Enter IP and PIN first");
            return;
        }

        if (host.contains(":") || host.contains("/")
                || host.contains("://")) {
            status.setText("Enter only the IP address");
            return;
        }

        Uri fileUri = selectedUri;
        String fileName = selectedName;
        long fileSize = selectedSize;

        sendButton.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        progress.setProgress(0);
        sendDetails.setText("Connecting...");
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
                conn.setRequestProperty("X-Transfer-Pin", pin);
                conn.setRequestProperty(
                        "Content-Type", "application/octet-stream");

                if (fileSize >= 0) {
                    conn.setFixedLengthStreamingMode(fileSize);
                } else {
                    conn.setChunkedStreamingMode(262144);
                }

                long start = SystemClock.elapsedRealtime();

                try (InputStream in =
                             getContentResolver().openInputStream(fileUri);
                     OutputStream out = new BufferedOutputStream(
                             conn.getOutputStream(), 262144)) {

                    if (in == null) {
                        throw new IOException(
                                "Cannot open selected file");
                    }

                    byte[] buffer = new byte[65536];
                    int n;
                    long sent = 0;

                    while ((n = in.read(buffer)) != -1) {
                        out.write(buffer, 0, n);
                        sent += n;

                        final long elapsed =
                                SystemClock.elapsedRealtime() - start;

                        final int percent = fileSize > 0
                                ? (int) Math.min(
                                        100, sent * 100 / fileSize)
                                : 0;

                        double seconds = Math.max(
                                0.001, elapsed / 1000.0);
                        double speed = sent / seconds;

                        String remaining = "--";

                        if (fileSize > 0 && speed > 0) {
                            remaining = formatDuration(
                                    (long) ((fileSize - sent) / speed));
                        }

                        final String elapsedText =
                                formatDuration(elapsed / 1000);
                        final String remainingText = remaining;
                        final String speedText = formatSpeed(speed);

                        runOnUiThread(() -> {
                            progress.setProgress(percent);
                            status.setText(
                                    "Sending... " + percent + "%");

                            sendDetails.setText(
                                    "Elapsed: " + elapsedText +
                                    " | Remaining: " + remainingText +
                                    "\nSpeed: " + speedText);
                        });
                    }

                    out.flush();
                }

                int code = conn.getResponseCode();

                InputStream response = code >= 400
                        ? conn.getErrorStream()
                        : conn.getInputStream();

                String message = readText(response);

                if (code == 200) {
                    runOnUiThread(() -> {
                        progress.setProgress(100);
                        sendDetails.setText(
                                sendDetails.getText() +
                                "\nTransfer completed!");
                        status.setText("TRANSFER COMPLETE!");
                        successAnimation();
                    });
                } else {
                    runOnUiThread(() ->
                            status.setText(
                                    "Transfer failed (" +
                                    code + "): " + message));
                }

            } catch (Exception e) {
                runOnUiThread(() ->
                        status.setText(
                                "Transfer error: " + e.getMessage()));

            } finally {
                if (conn != null) conn.disconnect();

                runOnUiThread(() ->
                        sendButton.setEnabled(true));
            }
        });
    }

    private String formatDuration(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;

        if (hours > 0) {
            return String.format(
                    Locale.US, "%02d:%02d:%02d",
                    hours, minutes, secs);
        }

        return String.format(
                Locale.US, "%02d:%02d", minutes, secs);
    }

    private String formatSpeed(double bytesPerSecond) {
        if (bytesPerSecond >= 1024 * 1024) {
            return String.format(
                    Locale.US, "%.2f MB/s",
                    bytesPerSecond / (1024 * 1024));
        }

        return String.format(
                Locale.US, "%.1f KB/s",
                bytesPerSecond / 1024);
    }

    private void successAnimation() {
        ScaleAnimation scale = new ScaleAnimation(
                0.5f, 1.2f,
                0.5f, 1.2f,
                Animation.RELATIVE_TO_SELF, 0.5f,
                Animation.RELATIVE_TO_SELF, 0.5f);

        scale.setDuration(450);
        scale.setRepeatCount(1);
        scale.setRepeatMode(Animation.REVERSE);
        status.startAnimation(scale);
    }

    private String readText(InputStream in) throws IOException {
        if (in == null) return "";

        try (InputStream input = in;
             ByteArrayOutputStream b = new ByteArrayOutputStream()) {

            byte[] buf = new byte[1024];
            int n;

            while ((n = input.read(buf)) != -1) {
                b.write(buf, 0, n);
            }

            return new String(
                    b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    @Override
    protected void onDestroy() {
        if (discovery != null) discovery.stop();
        if (server != null) server.stopServer();

        executor.shutdownNow();
        super.onDestroy();
    }
}
