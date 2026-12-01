
package com.example.sendfiletotv;

import android.content.Context;
import android.os.Environment;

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
        this.context = context;
        this.listener = listener;
        this.pin = String.format(
                Locale.US, "%06d",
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
            File target = saveIncoming(name, rawIn, length);

            listener.onMessage(
                    "Received: " + target.getName());

            respond(out, 200,
                    "Saved as " + target.getName());

        } catch (Exception e) {
            listener.onMessage(
                    "Receive failed: " + e.getMessage());

            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private File saveIncoming(
            String name,
            InputStream in,
            long length) throws Exception {

        String safe = new File(name).getName()
                .replaceAll("[^A-Za-z0-9._ -]", "_");

        if (safe.trim().isEmpty()
                || safe.equals(".")
                || safe.equals("..")) {
            safe = "received-file";
        }

        File base = context.getExternalFilesDir(
                Environment.DIRECTORY_DOWNLOADS);

        if (base == null) {
            throw new IOException("Storage unavailable");
        }

        File dir = new File(base, "Received");

        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create receive folder");
        }

        File target = new File(
                dir, System.currentTimeMillis() + "_" + safe);

        long received = 0;
        long start = System.currentTimeMillis();

        listener.onProgress(name, 0, length, 0);

        try (OutputStream file = new BufferedOutputStream(
                new FileOutputStream(target), 256 * 1024)) {

            byte[] buffer = new byte[256 * 1024];

            while (received < length) {
                int n = in.read(
                        buffer, 0,
                        (int) Math.min(
                                buffer.length, length - received));

                if (n < 0) {
                    throw new EOFException(
                            "Connection ended before transfer finished");
                }

                file.write(buffer, 0, n);
                received += n;

                listener.onProgress(
                        name,
                        received,
                        length,
                        System.currentTimeMillis() - start);
            }

            file.flush();
        }

        return target;
    }

    private String getQueryName(String request)
            throws UnsupportedEncodingException {

        int q = request.indexOf('?');

        if (q < 0) return "received-file";

        String[] parts =
                request.substring(q + 1).split(" ");

        for (String pair : parts[0].split("&")) {
            String[] kv = pair.split("=", 2);

            if (kv.length == 2 && kv[0].equals("name")) {
                return URLDecoder.decode(kv[1], "UTF-8");
            }
        }

        return "received-file";
    }

    private String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        boolean got = false;

        while ((c = in.read()) != -1) {
            got = true;
            if (c == '\n') break;
            if (c != '\r') b.write(c);

            if (b.size() > 16384) {
                throw new IOException("HTTP header too large");
            }
        }

        if (!got && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    private void respond(
            OutputStream out,
            int code,
            String message) throws IOException {

        byte[] body = message.getBytes(StandardCharsets.UTF_8);

        String status = code == 200 ? "OK"
                : code == 403 ? "Forbidden"
                : code == 411 ? "Length Required"
                : "Not Found";

        String headers = "HTTP/1.1 " + code + " " + status
                + "\r\nContent-Type: text/plain; charset=utf-8"
                + "\r\nContent-Length: " + body.length
                + "\r\nConnection: close\r\n\r\n";

        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    public void stopServer() {
        running = false;

        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {
        }

        clients.shutdownNow();
    }
}
