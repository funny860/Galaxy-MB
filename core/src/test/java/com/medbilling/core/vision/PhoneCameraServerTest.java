package com.medbilling.core.vision;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.BarcodeFormat;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PhoneCameraServerTest {
    private final List<List<String>> delivered = new CopyOnWriteArrayList<>();
    private final HttpClient http = HttpClient.newHttpClient();
    private PhoneCameraServer server;

    @BeforeEach
    void start() throws IOException {
        server = new PhoneCameraServer((image, codes) -> {
            delivered.add(codes);
            return "Added " + String.join(", ", codes);
        });
        server.start(0);
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private String base() {
        return "http://127.0.0.1:" + server.port();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base() + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, byte[] body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base() + path)).header("Content-Type", "image/jpeg")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static byte[] jpegOf(String ean) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(TestImages.code(BarcodeFormat.EAN_13, ean, 600, 240), "jpg", out);
        return out.toByteArray();
    }

    @Test
    void theTokenIsLongAndNewEachStart() throws IOException {
        String first = server.token();
        server.stop();
        server.start(0);
        assertThat(first).hasSizeGreaterThanOrEqualTo(22);      // 128 bits in URL-safe base 64
        assertThat(server.token()).isNotEqualTo(first).hasSize(first.length());
    }

    @Test
    void servesThePhonePageOnlyWithTheToken() throws Exception {
        HttpResponse<String> page = get("/p/" + server.token());
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.headers().firstValue("Content-Type")).hasValueSatisfying(t -> assertThat(t).contains("text/html"));
        assertThat(page.body()).contains("Take a photo of the pack", "capture=\"environment\"",
                "/p/" + server.token() + "/photo");

        assertThat(get("/").statusCode()).isEqualTo(404);
        assertThat(get("/p/").statusCode()).isEqualTo(404);
        assertThat(get("/p/wrong-token").statusCode()).isEqualTo(404);
    }

    @Test
    void photosWithoutTheRightTokenAreNotFound() throws Exception {
        assertThat(post("/photo", jpegOf("8901234567890")).statusCode()).isEqualTo(404);
        assertThat(post("/p/wrong-token/photo", jpegOf("8901234567890")).statusCode()).isEqualTo(404);
        assertThat(delivered).isEmpty();
    }

    @Test
    void aPhotoWithAnEan13IsDeliveredOnceAndItsReplyShown() throws Exception {
        HttpResponse<String> reply = post("/p/" + server.token() + "/photo", jpegOf("8901234567890"));

        assertThat(reply.statusCode()).isEqualTo(200);
        assertThat(reply.body()).isEqualTo("Added 8901234567890");
        assertThat(delivered).containsExactly(List.of("8901234567890"));
    }

    @Test
    void aPhotoOverTenMegabytesIsRefused() throws Exception {
        HttpResponse<String> reply = post("/p/" + server.token() + "/photo",
                new byte[PhoneCameraServer.MAX_PHOTO_BYTES + 1]);

        assertThat(reply.statusCode()).isEqualTo(413);
        assertThat(reply.body()).isEqualTo("That photo is too large. Take it again.");
        assertThat(delivered).isEmpty();
    }

    @Test
    void onlyPostedImagesAreTaken() throws Exception {
        String photo = "/p/" + server.token() + "/photo";
        assertThat(get(photo).statusCode()).isEqualTo(405);
        HttpResponse<String> text = http.send(HttpRequest.newBuilder(URI.create(base() + photo))
                .header("Content-Type", "text/plain").POST(HttpRequest.BodyPublishers.ofString("hello")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(text.statusCode()).isEqualTo(415);
        assertThat(post(photo, "not a picture".getBytes(UTF_8)).statusCode()).isEqualTo(415);
        assertThat(delivered).isEmpty();
    }

    @Test
    void afterStopTheAddressNoLongerAnswers() throws Exception {
        int port = server.port();
        server.stop();

        assertThat(server.token()).isNull();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> http.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/")).build(),
                HttpResponse.BodyHandlers.ofString())).isInstanceOf(IOException.class);
    }

    @Test
    void addressesUseTheTokenAndThePort() {
        assertThat(server.addresses(List.of("192.168.1.20", "10.0.0.5"))).containsExactly(
                "http://192.168.1.20:" + server.port() + "/p/" + server.token(),
                "http://10.0.0.5:" + server.port() + "/p/" + server.token());
    }

    @Test
    void aSecondPhotoWhileOneIsHandledIsToldToTryAgain() throws Exception {
        server.stop();
        java.util.concurrent.CountDownLatch inHandler = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        server = new PhoneCameraServer((image, codes) -> {
            inHandler.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "Added";
        });
        server.start(0);
        String photo = "/p/" + server.token() + "/photo";
        var first = http.sendAsync(HttpRequest.newBuilder(URI.create(base() + photo)).header("Content-Type",
                "image/jpeg").POST(HttpRequest.BodyPublishers.ofByteArray(jpegOf("8901234567890"))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(inHandler.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        HttpResponse<String> second = post(photo, jpegOf("8901234567890"));
        release.countDown();

        assertThat(second.statusCode()).isEqualTo(503);
        assertThat(second.body()).isEqualTo("The counter is busy with the last photo. Try again.");
        assertThat(first.get().statusCode()).isEqualTo(200);
    }

    @Test
    void closingTheAppStopsEveryPhone() throws Exception {
        PhoneCameraServer other = new PhoneCameraServer((image, codes) -> "Added");
        other.start(0);

        PhoneCameraServer.stopAll();

        assertThat(server.running()).isFalse();
        assertThat(other.running()).isFalse();
        assertThat(other.token()).isNull();
    }
}
