package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import com.jack.publicform.service.ImageStorage;

/**
 * Exercises multipart uploads through the real servlet container (random port): the Servlet
 * multipart limits and the ApiRequestGuardFilter size checks only apply outside MockMvc,
 * whose test profile disables multipart parsing and never enforces max-file-size.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "spring.servlet.multipart.enabled=true",
        "spring.servlet.multipart.max-file-size=6MB",
        "spring.servlet.multipart.max-request-size=6MB",
        "server.tomcat.max-swallow-size=8MB",
        "portal.upload.dir=" + UploadHttpTest.UPLOAD_DIR
})
class UploadHttpTest extends HttpTestSupport {

    static final String UPLOAD_DIR = "target/test-uploads-http";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 'I', 'H', 'D', 'R'};

    @BeforeEach
    void clearUploadDir() throws IOException {
        Path dir = Path.of(UPLOAD_DIR);
        if (Files.exists(dir)) {
            try (Stream<Path> paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
        Files.createDirectories(dir);
    }

    private static byte[] pngOfSize(int size) {
        byte[] bytes = new byte[size];
        System.arraycopy(PNG, 0, bytes, 0, PNG.length);
        return bytes;
    }

    private static List<Path> uploadedFiles() throws IOException {
        try (Stream<Path> paths = Files.list(Path.of(UPLOAD_DIR))) {
            return paths.toList();
        }
    }

    private String login() throws Exception {
        HttpResponse<String> loginPage = get("/admin/login");
        assertThat(loginPage.statusCode()).isEqualTo(200);
        String masked = hiddenField(loginPage.body(), "_csrf");
        String form = "_csrf=" + URLEncoder.encode(masked, StandardCharsets.UTF_8)
                + "&username=" + ADMIN_USERNAME
                + "&password=" + URLEncoder.encode(ADMIN_PASSWORD, StandardCharsets.UTF_8);
        HttpResponse<String> login = post("/admin/login", "application/x-www-form-urlencoded", form);
        assertThat(login.statusCode()).isEqualTo(302);
        String token = cookieValue("XSRF-TOKEN");
        assertThat(token).isNotBlank();
        return token;
    }

    private static byte[] multipartBody(String boundary, String filename, byte[] content) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(content.length + 256);
        out.write(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(content);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private HttpResponse<String> upload(String token, String boundary, byte[] body, boolean chunked)
            throws Exception {
        HttpRequest.BodyPublisher publisher = chunked
                ? HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body))
                : HttpRequest.BodyPublishers.ofByteArray(body);
        HttpRequest request = HttpRequest.newBuilder(uri("/api/admin/uploads"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("X-XSRF-TOKEN", token)
                .POST(publisher)
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @Test
    void fiveMegabyteImageIsAcceptedAndServedThroughRealContainer() throws Exception {
        String token = login();
        String boundary = "----UploadHttp" + UUID.randomUUID();
        byte[] content = pngOfSize((int) ImageStorage.MAX_BYTES);

        HttpResponse<String> res = upload(token, boundary, multipartBody(boundary, "max.png", content), false);
        assertThat(res.statusCode()).isEqualTo(201);
        assertThat(header(res, "Content-Type")).contains("application/json");
        assertThat(res.body()).contains("\"size\":" + content.length, "\"contentType\":\"image/png\"");
        Matcher url = Pattern.compile("\"url\":\"(/uploads/[0-9a-f-]{36}\\.png)\"").matcher(res.body());
        assertThat(url.find()).isTrue();

        HttpResponse<byte[]> image = client.send(
                HttpRequest.newBuilder(uri(url.group(1))).GET().timeout(Duration.ofSeconds(20)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(image.statusCode()).isEqualTo(200);
        assertThat(image.body()).isEqualTo(content);
        assertThat(header(image, "Content-Type")).isEqualTo("image/png");
        assertThat(header(image, "Content-Length")).isEqualTo(String.valueOf(content.length));
        assertThat(header(image, "Cache-Control")).isEqualTo("max-age=31536000, public, immutable");
        assertThat(header(image, "X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    void oversizeUploadsReturnJson413InsteadOfTomsHtmlErrorPage() throws Exception {
        String token = login();

        // 5 MB + 1 byte passes the guard and is rejected by the 5 MB check in AdminUploadController.
        String boundary = "----UploadHttp" + UUID.randomUUID();
        HttpResponse<String> oneOver = upload(token, boundary,
                multipartBody(boundary, "over.png", pngOfSize((int) ImageStorage.MAX_BYTES + 1)), false);
        assertThat(oneOver.statusCode()).isEqualTo(413);
        assertThat(header(oneOver, "Content-Type")).contains("application/json");
        assertThat(oneOver.body()).isEqualTo("{\"message\":\"图片不能超过 5 MB\"}");

        // Above the 6 MB request cap the guard rejects before Tomcat parses the multipart body.
        String boundary2 = "----UploadHttp" + UUID.randomUUID();
        HttpResponse<String> tooBig = upload(token, boundary2,
                multipartBody(boundary2, "huge.png", pngOfSize(6 * 1024 * 1024 + 512 * 1024)), false);
        assertThat(tooBig.statusCode()).isEqualTo(413);
        assertThat(header(tooBig, "Content-Type")).contains("application/json");
        assertThat(tooBig.body()).isEqualTo("{\"message\":\"图片不能超过 5 MB\"}");

        assertThat(uploadedFiles()).isEmpty();
    }

    @Test
    void chunkedUploadWithoutContentLengthIsRejectedWithJson411() throws Exception {
        String token = login();
        String boundary = "----UploadHttp" + UUID.randomUUID();
        HttpResponse<String> res = upload(token, boundary,
                multipartBody(boundary, "tiny.png", PNG), true);

        assertThat(res.statusCode()).isEqualTo(411);
        assertThat(header(res, "Content-Type")).contains("application/json");
        assertThat(res.body()).isEqualTo("{\"message\":\"上传图片需提供 Content-Length 请求头\"}");
        assertThat(uploadedFiles()).isEmpty();
    }
}
