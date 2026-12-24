package home.tv;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;

/**
 * A tiny web server for sending a photo, or the lights' settings, from a phone on the same Wi-Fi. It runs only while the QR code is on screen.
 * The address holds a random code, so another device on the network can't send anything without seeing the screen.
 */
final class PhotoServer {
    interface Receiver {
        /** Saves what the page sent. Returns null, or what is wrong with it. Called off the main thread. */
        String receive(byte[] sent);
    }

    private static final int PORT = 8765, MAX_BYTES = 12 * 1024 * 1024, MAX_HEAD = 16 * 1024;

    final String address;
    private final String path;
    private final byte[] page;
    private final Receiver receiver;
    private final ServerSocket server;

    /** Throws if the TV has no local network address. */
    PhotoServer(byte[] page, Receiver receiver) throws IOException {
        this.page = page;
        this.receiver = receiver;
        String letters = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder code = new StringBuilder("/");
        for (int i = 0; i < 8; i++) code.append(letters.charAt(random.nextInt(letters.length())));
        path = code.toString();
        InetAddress local = localAddress();
        if (local == null) throw new IOException("No local network");
        ServerSocket socket;
        try {
            socket = new ServerSocket(PORT);
        } catch (IOException taken) {
            socket = new ServerSocket(0);
        }
        server = socket;
        address = "http://" + local.getHostAddress() + ":" + server.getLocalPort() + path;
        new Thread(new Runnable() {
            @Override public void run() { accept(); }
        }, "photo-server").start();
    }

    void stop() {
        try {
            server.close();
        } catch (IOException ignored) {
            // Already closed.
        }
    }

    private static InetAddress localAddress() throws IOException {
        InetAddress other = null;
        for (NetworkInterface net : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!net.isUp() || net.isLoopback()) continue;
            for (InetAddress address : Collections.list(net.getInetAddresses())) {
                if (!(address instanceof Inet4Address) || !address.isSiteLocalAddress()) continue;
                // Skip past VPNs and Wi-Fi Direct if the home network is there too.
                if (net.getName().startsWith("wlan") || net.getName().startsWith("eth")) return address;
                other = address;
            }
        }
        return other;
    }

    private void accept() {
        while (true) {
            final Socket socket;
            try {
                socket = server.accept();
            } catch (IOException closed) {
                return;
            }
            // Browsers open spare connections that send nothing, so one must not hold up the others.
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        socket.setSoTimeout(20000);
                        answer(socket);
                    } catch (IOException ignored) {
                        // The phone hung up or went quiet.
                    } finally {
                        try {
                            socket.close();
                        } catch (IOException ignored) {
                            // Nothing left to do.
                        }
                    }
                }
            }, "photo-request").start();
        }
    }

    private void answer(Socket socket) throws IOException {
        InputStream in = new BufferedInputStream(socket.getInputStream());
        OutputStream out = socket.getOutputStream();
        String[] first = line(in).split(" ");
        long length = -1;
        int head = 0;
        for (String header = line(in); !header.isEmpty(); header = line(in)) {
            head += header.length();
            if (head > MAX_HEAD) return;
            if (header.toLowerCase().startsWith("content-length:")) {
                try {
                    length = Long.parseLong(header.substring(15).trim());
                } catch (NumberFormatException e) {
                    length = -1;
                }
            }
        }
        if (first.length < 2 || !first[1].equals(path)) {
            reply(out, "404 Not Found", "text/plain", "Not here. Scan the code on the TV again.".getBytes(StandardCharsets.UTF_8));
        } else if (first[0].equals("GET")) {
            reply(out, "200 OK", "text/html; charset=utf-8", page);
        } else if (!first[0].equals("POST") || length <= 0 || length > MAX_BYTES) {
            reply(out, "400 Bad Request", "text/plain", "The TV can't use that file.".getBytes(StandardCharsets.UTF_8));
        } else {
            byte[] sent = new byte[(int) length];
            for (int at = 0; at < sent.length; ) {
                int read = in.read(sent, at, sent.length - at);
                if (read < 0) return;
                at += read;
            }
            String problem = receiver.receive(sent);
            reply(out, problem == null ? "200 OK" : "400 Bad Request", "text/plain",
                    (problem == null ? "Saved" : problem).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0 || line.size() > MAX_HEAD) throw new IOException("Not a web request");
            if (c != '\r') line.write(c);
        }
        return line.toString("UTF-8");
    }

    private static void reply(OutputStream out, String status, String type, byte[] body) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }
}
