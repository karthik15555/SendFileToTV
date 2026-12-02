
package com.example.sendfiletotv;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

public class TransferServer {

    public interface Listener {
        void onMessage(String message);

        default void onProgress(
                String name,
                long received,
                long total,
                long elapsedMillis) {
        }
    }

    private final Context context;
    private final Listener listener;

    private final ExecutorService clients =
            Executors.newCachedThreadPool();

    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private final String pin;

    public TransferServer(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;

        this.pin = String.format(
                Locale.US,
                "%06d",
                new SecureRandom().nextInt(1000000));
    }

    public String getPin() {
        return pin;
    }

    public void startServer() throws IOException {
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(8765));

        running = true;

        acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket socket = serverSocket.accept();
                    clients.execute(() -> handle(socket));
                } catch (IOException e) {
                    if (running) {
                        listener.onMessage(
                                "Receiver error: " + e.getMessage());
                    }
                }
            }
        }, "SFTV-Accept");

        acceptThread.start();
    }

    public String getIpAddress() throws IOException {
        Enumeration<NetworkInterface> interfaces =
                NetworkInterface.getNetworkInterfaces();

        while (interfaces.hasMoreElements()) {
            NetworkInterface ni = interfaces.nextElement();

            if (!ni.isUp() || ni.isLoopback()) continue;

            Enumeration<InetAddress> addresses =
                    ni.getInetAddresses();

            while (addresses.hasMoreElements()) {
                InetAddress address = addresses.nextElement();

                if (address instanceof Inet4Address
                        && !address.isLoopbackAddress()) {
                    return address.getHostAddress();
                }
            }
        }

        return "Find the device IP in Wi-Fi settings";
    }

    private void handle(Socket socket) {
        try (Socket s = socket;
             InputStream rawIn = new BufferedInputStream(
                     s.getInputStream(), 256 * 1024);
             OutputStream out = new BufferedOutputStream(
                     s.getOutputStream())) {

            String request = readLine(rawIn);

            if (request == null ||
                    !request.startsWith("POST /upload")) {
                respond(out, 404, "Invalid upload request");
                return;
            }

            Map<String, String> headers = new HashMap<>();
            String line;

            while ((line = readLine(rawIn)) != null
                    && !line.isEmpty()) {

                int colon = line.indexOf(':');

                if (colon > 0) {
                    headers.put(
                            line.substring(0, colon)
                                    .trim().toLowerCase(Locale.US),
                            line.substring(colon + 1).trim());
                }
            }

            if (!pin.equals(headers.get("x-transfer-pin"))) {
                respond(out, 403, "Incorrect device PIN");
                return;
            }

            long length;

            try {
                length = Long.parseLong(
                        headers.getOrDefault("content-length", "-1"));
            } catch (NumberFormatException e) {
                length = -1;
            }

            if (length < 0) {
                respond(out, 411,
                        "File size is required. Please retry.");
                return;
            }

            String name = getQueryName(request);

            String savedName = saveIncoming(name, rawIn, length);

            listener.onMessage("Received: " + savedName);

            respond(out, 200, "Saved as " + savedName);

        } catch (Exception e) {
            listener.onMessage(
                    "Receive failed: " + e.getMessage());

            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private String saveIncoming(
            String originalName,
            InputStream input,
            long totalBytes) throws IOException {

        String safeName = originalName
                .replaceAll("[\\\\/:*?\"<>|]", "_")
                .trim();

        if (safeName.isEmpty()) {
            safeName = "received_file";
        }

        Uri uri = null;
        OutputStream output = null;
        File legacyFile = null;

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {

                ContentValues values = new ContentValues();
                values.put(
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        safeName);
                values.put(
                        MediaStore.MediaColumns.MIME_TYPE,
                        "application/octet-stream");
                values.put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS
                                + "/SendFileToTV");
                values.put(
                        MediaStore.MediaColumns.IS_PENDING,
                        1);

                uri = context.getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        values);

                if (uri == null) {
                    throw new IOException(
                            "Could not create Downloads file");
                }

                output = context.getContentResolver()
                        .openOutputStream(uri);

            } else {
                File folder = new File(
                        Environment.getExternalStoragePublicDirectory(
                                Environment.DIRECTORY_DOWNLOADS),
                        "SendFileToTV");

                if (!folder.exists() && !folder.mkdirs()) {
                    throw new IOException(
                            "Could not create Downloads folder");
                }

                legacyFile = new File(folder, safeName);
                output = new FileOutputStream(legacyFile);
            }

            if (output == null) {
                throw new IOException("Could not open output file");
            }

            byte[] buffer = new byte[64 * 1024];
            long received = 0;
            long startTime = System.currentTimeMillis();

            try (OutputStream fileOut = output) {
                while (received < totalBytes) {
                    int wanted = (int) Math.min(
                            buffer.length,
                            totalBytes - received);

                    int count = input.read(buffer, 0, wanted);

                    if (count == -1) {
                        throw new EOFException(
                                "Connection ended before file completed");
                    }

                    fileOut.write(buffer, 0, count);
                    received += count;

                    long elapsed =
                            System.currentTimeMillis() - startTime;

                    listener.onProgress(
                            safeName,
                            received,
                            totalBytes,
                            elapsed);
                }

                fileOut.flush();
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues finished = new ContentValues();
                finished.put(
                        MediaStore.MediaColumns.IS_PENDING, 0);

                context.getContentResolver().update(
                        uri, finished, null, null);
            }

            return safeName;

        } catch (Exception e) {

            if (uri != null) {
                context.getContentResolver().delete(
                        uri, null, null);
            }

            if (legacyFile != null && legacyFile.exists()) {
                legacyFile.delete();
            }

            if (e instanceof IOException) {
                throw (IOException) e;
            }

            throw new IOException(
                    "Could not save received file", e);
        }
    }

    private String getQueryName(String request) {
        try {
            String path = request.split(" ")[1];
            String query = path.substring(
                    path.indexOf('?') + 1);

            for (String item : query.split("&")) {
                String[] pair = item.split("=", 2);

                if (pair.length == 2
                        && pair[0].equals("name")) {
                    return java.net.URLDecoder.decode(
                            pair[1], "UTF-8");
                }
            }
        } catch (Exception ignored) {
        }

        return "received_file";
    }

    private String readLine(InputStream input)
            throws IOException {

        ByteArrayOutputStream buffer =
                new ByteArrayOutputStream();

        int value;

        while ((value = input.read()) != -1) {
            if (value == '\n') break;

            if (value != '\r') {
                buffer.write(value);
            }

            if (buffer.size() > 16384) {
                throw new IOException("HTTP header too large");
            }
        }

        if (value == -1 && buffer.size() == 0) {
            return null;
        }

        return buffer.toString("UTF-8");
    }

    private void respond(
            OutputStream output,
            int status,
            String message) throws IOException {

        String statusText = status == 200 ? "OK"
                : status == 403 ? "Forbidden"
                : status == 404 ? "Not Found"
                : status == 411 ? "Length Required"
                : "Error";

        byte[] body = message.getBytes(
                StandardCharsets.UTF_8);

        String headers =
                "HTTP/1.1 " + status + " " + statusText + "\r\n"
                + "Content-Type: text/plain; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";

        output.write(headers.getBytes(
                StandardCharsets.UTF_8));
        output.write(body);
        output.flush();
    }

    public void stopServer() {
        running = false;

        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }

        clients.shutdownNow();
    }
}
