package com.example.sendfiletotv;

import android.app.Activity;
import android.os.Bundle;
import android.os.Environment;
import android.os.StrictMode;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_FILE = 42;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView status, ipText, selectedText;
    private EditText ipInput, pinInput;
    private Button serverButton, chooseButton, sendButton;
    private TransferServer server;
    private Uri selectedUri;
    private String selectedName = "file";
    private long selectedSize = -1;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(24), dp(22), dp(24));
        root.setBackgroundColor(0xFF101820);
        scroll.addView(root);

        TextView title = text("SEND FILE TO TV", 27, 0xFFFFFFFF, true);
        root.addView(title);
        TextView subtitle = text("Fast local Wi-Fi sharing • No internet needed", 14, 0xFFB8C6D1, false);
        addGap(root, 5); root.addView(subtitle);

        addGap(root, 22);
        TextView receiveTitle = text("1. RECEIVE ON THIS DEVICE", 17, 0xFF67D5C2, true);
        root.addView(receiveTitle);
        TextView receiveHint = text("Open this app on your Android TV, then start the receiver. Keep this screen open.", 14, 0xFFDCE5EA, false);
        addGap(root, 8); root.addView(receiveHint);
        serverButton = button("START TV RECEIVER");
        addGap(root, 12); root.addView(serverButton);
        ipText = text("Receiver is stopped.", 15, 0xFFFFFFFF, true);
        addGap(root, 8); root.addView(ipText);
        serverButton.setOnClickListener(v -> toggleServer());

        addGap(root, 28);
        root.addView(text("2. SEND FROM THIS DEVICE", 17, 0xFF67D5C2, true));
        addGap(root, 8);
        root.addView(text("On your phone, choose a file and enter the IP address and PIN shown on the TV.", 14, 0xFFDCE5EA, false));
        ipInput = edit("TV IP address (example: 192.168.1.25)");
        addGap(root, 12); root.addView(ipInput);
        pinInput = edit("6-digit TV PIN");
        addGap(root, 8); root.addView(pinInput);
        chooseButton = button("CHOOSE FILE");
        addGap(root, 12); root.addView(chooseButton);
        selectedText = text("No file selected", 14, 0xFFB8C6D1, false);
        addGap(root, 8); root.addView(selectedText);
        sendButton = button("SEND FILE");
        sendButton.setEnabled(false);
        addGap(root, 12); root.addView(sendButton);
        chooseButton.setOnClickListener(v -> pickFile());
        sendButton.setOnClickListener(v -> sendFile());

        addGap(root, 22);
        status = text("Ready. Connect both devices to the same Wi-Fi network.", 14, 0xFFFFFFFF, false);
        root.addView(status);
        addGap(root, 18);
        root.addView(text("Tip: For best speed, use a 5 GHz Wi-Fi network. Actual speed depends on your router and devices.", 12, 0xFF9EADB8, false));

        setContentView(scroll);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(null, 1);
        return t;
    }
    private EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true); e.setTextColor(0xFFFFFFFF); e.setHintTextColor(0xFF9EADB8);
        e.setHint(hint); e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setBackgroundColor(0xFF263541);
        return e;
    }
    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label); b.setTextColor(0xFF101820);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF67D5C2));
        return b;
    }
    private void addGap(LinearLayout l, int h) {
        View v = new View(this); l.addView(v, new LinearLayout.LayoutParams(1, dp(h)));
    }
    private int dp(int n) { return (int)(n * getResources().getDisplayMetrics().density + 0.5f); }

    private void toggleServer() {
        if (server != null) {
            server.stopServer(); server = null;
            serverButton.setText("START TV RECEIVER");
            ipText.setText("Receiver is stopped.");
            status.setText("Receiver stopped.");
            return;
        }
        try {
            server = new TransferServer(getApplicationContext(), msg -> runOnUiThread(() -> status.setText(msg)));
            server.startServer();
            serverButton.setText("STOP TV RECEIVER");
            ipText.setText("TV IP: " + server.getIpAddress() + "\nPIN: " + server.getPin() + "\nPort: 8765");
            status.setText("Receiver ready. Enter the TV IP and PIN on your phone.");
        } catch (Exception e) {
            server = null;
            status.setText("Could not start receiver: " + e.getMessage());
        }
    }

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent, PICK_FILE);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_FILE && resultCode == RESULT_OK && data != null) {
            selectedUri = data.getData();
            if (selectedUri == null) return;
            getContentResolver().takePersistableUriPermission(selectedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            selectedName = queryName(selectedUri);
            selectedSize = querySize(selectedUri);
            selectedText.setText(selectedName + (selectedSize >= 0 ? " • " + human(selectedSize) : ""));
            sendButton.setEnabled(true);
        }
    }

    private String queryName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {}
        return "shared-file";
    }
    private long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0) return c.getLong(i);
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private void sendFile() {
        if (selectedUri == null) return;
        String host = ipInput.getText().toString().trim();
        String pin = pinInput.getText().toString().trim();
        if (host.isEmpty() || pin.isEmpty()) { status.setText("Enter the TV IP address and PIN first."); return; }
        if (host.contains("://") || host.contains("/") || host.contains(":")) {
            status.setText("Enter only the TV IP address, without http:// or a port."); return;
        }
        sendButton.setEnabled(false);
        status.setText("Connecting…");
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String encodedName = URLEncoder.encode(selectedName, "UTF-8");
                URL url = new URL("http://" + host + ":8765/upload?name=" + encodedName);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(10000); conn.setReadTimeout(0);
                conn.setRequestMethod("POST"); conn.setDoOutput(true);
                conn.setRequestProperty("X-Transfer-Pin", pin);
                conn.setRequestProperty("Content-Type", "application/octet-stream");
                if (selectedSize >= 0) conn.setFixedLengthStreamingMode(selectedSize);
                else conn.setChunkedStreamingMode(1024 * 256);
                try (InputStream in = getContentResolver().openInputStream(selectedUri);
                     OutputStream out = new BufferedOutputStream(conn.getOutputStream(), 256 * 1024)) {
                    if (in == null) throw new IOException("Cannot open selected file");
                    byte[] buffer = new byte[256 * 1024];
                    int n; long sent = 0; long last = 0;
                    while ((n = in.read(buffer)) != -1) {
                        out.write(buffer, 0, n); sent += n;
                        long now = System.currentTimeMillis();
                        if (now - last > 500) {
                            long current = sent;
                            runOnUiThread(() -> status.setText("Sending… " + human(current) + " transferred"));
                            last = now;
                        }
                    }
                    out.flush();
                }
                int code = conn.getResponseCode();
                InputStream response = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                String message = readText(response);
                String result = code == 200 ? "Transfer complete: " + message : "Transfer failed (" + code + "): " + message;
                runOnUiThread(() -> { status.setText(result); sendButton.setEnabled(true); });
            } catch (Exception e) {
                String msg = "Transfer error: " + e.getMessage();
                runOnUiThread(() -> { status.setText(msg); sendButton.setEnabled(true); });
            } finally { if (conn != null) conn.disconnect(); }
        });
    }

    private String readText(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[1024]; int n;
        while ((n = in.read(buf)) != -1) b.write(buf, 0, n);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L*1024) return String.format(Locale.US, "%.1f KB", bytes/1024.0);
        if (bytes < 1024L*1024*1024) return String.format(Locale.US, "%.1f MB", bytes/(1024.0*1024));
        return String.format(Locale.US, "%.2f GB", bytes/(1024.0*1024*1024));
    }

    @Override protected void onDestroy() {
        if (server != null) server.stopServer();
        executor.shutdownNow();
        super.onDestroy();
    }
}
