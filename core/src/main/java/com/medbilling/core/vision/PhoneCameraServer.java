package com.medbilling.core.vision;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import javax.imageio.ImageIO;

/**
 * Lets a phone on the shop Wi-Fi act as this counter's camera, with nothing to install: the phone opens a page
 * served here, takes a photo of a pack, and posts it back. Only addresses carrying this start's random token answer;
 * everything else is "not found". The server shows nothing of the shop: it only takes photos and answers with the
 * words the counter gives back.
 */
public final class PhoneCameraServer {
    public static final int PORT = 47802;
    /** A phone photo shrunk to 1600 px is well under 1 MB; a full-size one from a good phone is under 10 MB. */
    public static final int MAX_PHOTO_BYTES = 10 * 1024 * 1024;
    static final String NOT_FOUND = "Not found.";
    static final String TOO_LARGE = "That photo is too large. Take it again.";
    static final String NOT_A_PHOTO = "That is not a photo. Take it again.";
    static final String BUSY = "The counter is busy with the last photo. Try again.";
    static final String FAILED = "The counter could not read that photo. Take it again.";

    /** What the counter does with one photo; returns the words to show on the phone. */
    @FunctionalInterface
    public interface PhotoHandler {
        String photo(BufferedImage image, List<String> codes);
    }

    static {
        // A phone that sends its photo a few bytes at a time would hold a worker for good; give up after 30 s.
        // Read once by the JDK's HTTP server, so this must be set before the first server is made.
        if (System.getProperty("sun.net.httpserver.maxReqTime") == null) {
            System.setProperty("sun.net.httpserver.maxReqTime", "30");
        }
    }

    /** Every phone page running in this app, so closing the app can stop them all. */
    private static final java.util.Set<PhoneCameraServer> RUNNING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private final PhotoHandler handler;
    private final FrameDecoder decoder = new FrameDecoder();
    private final SecureRandom random = new SecureRandom();
    /** One photo at a time per counter: a second one while the first is handled is told to try again. */
    private final Semaphore oneAtATime = new Semaphore(1);
    private HttpServer http;
    private ExecutorService workers;
    private String token;

    public PhoneCameraServer(PhotoHandler handler) {
        this.handler = handler;
    }

    /** Starts answering on every network of this PC (0 = any free port), with a new token. */
    public synchronized void start(int port) throws IOException {
        stop();
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String newToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        workers = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "phone-camera");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(workers);
        server.createContext("/", ex -> {
            try (ex) {
                answer(ex, newToken);
            } catch (RuntimeException e) {
                send(ex, 500, "text/plain", FAILED);
            }
        });
        server.start();
        http = server;
        token = newToken;
        RUNNING.add(this);
    }

    /** Stops every phone page in this app; the app calls it as it closes. */
    public static void stopAll() {
        for (PhoneCameraServer s : List.copyOf(RUNNING)) {
            s.stop();
        }
    }

    public synchronized boolean running() {
        return http != null;
    }

    public synchronized int port() {
        return http.getAddress().getPort();
    }

    /** This start's token, or null when stopped. */
    public synchronized String token() {
        return token;
    }

    /** Stops answering and forgets the token; safe to call twice. */
    public synchronized void stop() {
        if (http != null) {
            http.stop(0);
            workers.shutdownNow();
            http = null;
            workers = null;
        }
        token = null;
        RUNNING.remove(this);
    }

    /** The phone page's address on each of the given IPv4 addresses. */
    public synchronized List<String> addresses(List<String> hosts) {
        List<String> out = new ArrayList<>();
        for (String host : hosts) {
            out.add("http://" + host + ":" + port() + "/p/" + token);
        }
        return List.copyOf(out);
    }

    /** This PC's addresses on the shop network: IPv4, private range, on a network that is up, not loopback. */
    public static List<String> lanAddresses() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback()) {
                    continue;
                }
                for (InetAddress a : Collections.list(nic.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        out.add(a.getHostAddress());
                    }
                }
            }
        } catch (SocketException e) {
            return List.of();
        }
        return List.copyOf(out);
    }

    private void answer(HttpExchange ex, String token) throws IOException {
        String path = ex.getRequestURI().getRawPath();
        String page = "/p/" + token;
        if (same(path, page) || same(path, page + "/")) {
            if (!"GET".equals(ex.getRequestMethod())) {
                send(ex, 405, "text/plain", "Use the page to send a photo.");
                return;
            }
            send(ex, 200, "text/html", pageHtml(page + "/photo"));
        } else if (same(path, page + "/photo")) {
            if (!"POST".equals(ex.getRequestMethod())) {
                send(ex, 405, "text/plain", "Use the page to send a photo.");
                return;
            }
            photo(ex);
        } else {
            send(ex, 404, "text/plain", NOT_FOUND);
        }
    }

    private void photo(HttpExchange ex) throws IOException {
        String type = ex.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("image/")) {
            send(ex, 415, "text/plain", NOT_A_PHOTO);
            return;
        }
        // Read up to the limit before refusing, so the phone gets the answer rather than a cut connection.
        byte[] body;
        try (InputStream in = ex.getRequestBody()) {
            body = in.readNBytes(MAX_PHOTO_BYTES + 1);
        }
        if (body.length > MAX_PHOTO_BYTES) {
            send(ex, 413, "text/plain", TOO_LARGE);
            return;
        }
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(body));
        } catch (IOException | RuntimeException e) {
            image = null;
        }
        if (image == null) {
            send(ex, 415, "text/plain", NOT_A_PHOTO);
            return;
        }
        if (!oneAtATime.tryAcquire()) {
            send(ex, 503, "text/plain", BUSY);
            return;
        }
        String reply;
        try {
            reply = handler.photo(image, decoder.decode(image));
        } finally {
            oneAtATime.release();
        }
        send(ex, 200, "text/plain", reply);
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(UTF_8), b.getBytes(UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, String text) throws IOException {
        byte[] bytes = text.getBytes(UTF_8);
        ex.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
    }

    static String pageHtml(String photoPath) {
        try (InputStream in = PhoneCameraServer.class.getResourceAsStream("phone-camera.html")) {
            return new String(in.readAllBytes(), UTF_8).replace("{{PHOTO_PATH}}", photoPath);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
