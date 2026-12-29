package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.jack.publicform.model.FieldWidth;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.LayoutBlock;
import com.jack.publicform.model.LayoutBlockKind;
import com.jack.publicform.service.ImageStorage;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "portal.upload.dir=target/test-uploads")
class TitleImageFlowTest extends IntegrationTestSupport {

    private static final Path UPLOAD_DIR = Path.of("target/test-uploads");
    private static final String URL_PATTERN =
            "^/uploads/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.%s$";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 'I', 'H', 'D', 'R', 0x00, 0x00, 0x00, 0x01};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
            0x00, 0x10, 'J', 'F', 'I', 'F', 0x00, 0x01};
    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 0x24, 0x00, 0x00, 0x00,
            'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};

    @BeforeEach
    void clearUploadDir() throws IOException {
        if (Files.exists(UPLOAD_DIR)) {
            try (Stream<Path> paths = Files.walk(UPLOAD_DIR)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
        Files.createDirectories(UPLOAD_DIR);
    }

    private static MockMultipartFile file(String name, String contentType, byte[] bytes) {
        return new MockMultipartFile("file", name, contentType, bytes);
    }

    private static MockMultipartHttpServletRequestBuilder uploadRequest(MockMultipartFile file) {
        MockMultipartHttpServletRequestBuilder builder = multipart("/api/admin/uploads");
        builder.contentType(MediaType.MULTIPART_FORM_DATA);
        if (file != null) {
            builder.file(file);
        }
        return builder;
    }

    private static List<Path> uploadedFiles() throws IOException {
        try (Stream<Path> paths = Files.list(UPLOAD_DIR)) {
            return paths.toList();
        }
    }

    @Test
    void uploadedImageIsStoredServedAndRenderedInForm() throws Exception {
        AdminClient admin = loginAsAdmin();
        MvcResult upload = mockMvc.perform(asAdmin(admin, uploadRequest(
                        file("banner.png", "image/png", PNG))))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.size").value(PNG.length))
                .andExpect(jsonPath("$.contentType").value("image/png"))
                .andReturn();
        String url = (String) parseMap(upload).get("url");
        assertThat(url).matches(URL_PATTERN.formatted("png"));
        Path stored = UPLOAD_DIR.resolve(url.substring("/uploads/".length()));
        assertThat(Files.readAllBytes(stored)).isEqualTo(PNG);

        mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=31536000, public, immutable"))
                .andExpect(content().bytes(PNG));

        String json = """
                {
                  "title": "活动海报",
                  "slug": "poster-form",
                  "settings": {"submitButtonLabel": "提交", "successMessage": "好"},
                  "schema": {
                    "fields": [{"key": "name", "type": "TEXT", "label": "姓名", "required": true}],
                    "layout": [
                      {"kind": "IMAGE", "width": "FULL", "title": "春季活动海报", "alt": "海报描述",
                       "image": "%s"},
                      {"kind": "IMAGE", "width": "HALF", "title": "<b onmouseover=alert(1)>标题</b>",
                       "alt": "<script>alert(2)</script>", "image": "%s"},
                      {"kind": "FIELD", "key": "name", "width": "FULL"}
                    ]
                  }
                }
                """.formatted(url, url);
        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", json)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("poster-form"));

        FormDefinition stored2 = formService.findBySlug("poster-form").orElseThrow();
        LayoutBlock first = stored2.schema().layout().get(0);
        assertThat(first.kind()).isEqualTo(LayoutBlockKind.IMAGE);
        assertThat(first.image()).isEqualTo(url);
        assertThat(first.title()).isEqualTo("春季活动海报");
        assertThat(first.alt()).isEqualTo("海报描述");
        assertThat(stored2.schema().layout().get(1).width()).isEqualTo(FieldWidth.HALF);

        formService.publish(stored2.id(), "test-admin", "iphash");
        String body = openPublicForm("poster-form").html();
        assertThat(body)
                .contains("<figure class=\"pf-image w-full\">",
                        "<figure class=\"pf-image w-half\">",
                        "src=\"" + url + "\"",
                        "alt=\"海报描述\"",
                        "<figcaption>春季活动海报</figcaption>",
                        "alt=\"&lt;script&gt;alert(2)&lt;/script&gt;\"",
                        "&lt;b onmouseover=alert(1)&gt;标题&lt;/b&gt;")
                .doesNotContain("<script>alert(2)</script>", "<b onmouseover");
        assertThat(body.indexOf("pf-image w-full")).isLessThan(body.indexOf("name=\"f_name\""));

        MvcResult edit = mockMvc.perform(asAdmin(admin, get("/admin/forms/" + stored2.id() + "/edit")))
                .andExpect(status().isOk()).andReturn();
        String editHtml = html(edit);
        assertThat(editHtml)
                .contains("&quot;kind&quot;:&quot;IMAGE&quot;",
                        "&quot;image&quot;:&quot;" + url + "&quot;",
                        "id=\"btn-add-image\"",
                        "id=\"img-file\"",
                        "id=\"image-form\"")
                .doesNotContain("<script>alert(2)</script>", "<b onmouseover");
    }

    @SuppressWarnings("unchecked")
    @Test
    void invalidImageReferencesAreRejectedWithValidationErrors() throws Exception {
        AdminClient admin = loginAsAdmin();
        String json = """
                {"title":"坏图片","slug":"bad-image","schema":{
                  "fields":[{"key":"a","type":"TEXT","label":"A","required":true}],
                  "layout":[
                    {"kind":"FIELD","key":"a","width":"FULL"},
                    {"kind":"IMAGE","image":"https://evil.example/x.png"},
                    {"kind":"IMAGE","image":"data:image/svg+xml;base64,PHN2Zy8+"},
                    {"kind":"IMAGE","image":"/uploads/../123e4567-e89b-42d3-a456-426614174000.png"},
                    {"kind":"IMAGE","image":"/uploads/123e4567-e89b-42d3-a456-426614174000.svg"},
                    {"kind":"IMAGE"}
                  ]}}
                """;
        MvcResult res = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", json)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("表单配置校验失败"))
                .andReturn();
        List<String> errors = (List<String>) parseMap(res).get("errors");
        assertThat(errors).containsExactly(
                "布局元素 #2：图片无效，请重新上传 PNG、JPEG、WebP 图片",
                "布局元素 #3：图片无效，请重新上传 PNG、JPEG、WebP 图片",
                "布局元素 #4：图片无效，请重新上传 PNG、JPEG、WebP 图片",
                "布局元素 #5：图片无效，请重新上传 PNG、JPEG、WebP 图片",
                "布局元素 #6：请选择图片");
        assertThat(countRows("form_def")).isZero();
    }

    @Test
    void uploadRejectsAnonymousMissingCsrfAndInvalidFiles() throws Exception {
        CsrfPair anonymous = anonymousCsrf();
        mockMvc.perform(uploadRequest(file("a.png", "image/png", PNG))
                        .cookie(anonymous.cookie()).header("X-XSRF-TOKEN", anonymous.raw()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("未登录或会话已过期"));

        AdminClient admin = loginAsAdmin();
        mockMvc.perform(uploadRequest(file("a.png", "image/png", PNG))
                        .session(admin.session()).cookie(admin.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("CSRF 校验失败"));

        mockMvc.perform(asAdmin(admin, uploadRequest(
                        file("note.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("仅支持 PNG、JPEG、WebP 图片"));

        mockMvc.perform(asAdmin(admin, uploadRequest(
                        file("logo.svg", "image/svg+xml", "<svg/>".getBytes(StandardCharsets.UTF_8)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("仅支持 PNG、JPEG、WebP 图片"));

        mockMvc.perform(asAdmin(admin, uploadRequest(file("empty.png", "image/png", new byte[0]))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请选择要上传的图片"));

        mockMvc.perform(asAdmin(admin, uploadRequest(null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请选择要上传的图片"));

        byte[] tooBig = new byte[(int) ImageStorage.MAX_BYTES + 1];
        System.arraycopy(PNG, 0, tooBig, 0, PNG.length);
        mockMvc.perform(asAdmin(admin, uploadRequest(file("big.png", "image/png", tooBig))))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.message").value("图片不能超过 5 MB"));

        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/uploads", "{}")))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value("请使用 multipart/form-data 上传图片"));

        mockMvc.perform(asAdmin(admin, post("/api/admin/uploads")
                        .contentType(MediaType.TEXT_PLAIN).content("hello")))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value("请使用 multipart/form-data 上传图片"));

        assertThat(uploadedFiles()).isEmpty();
    }

    @Test
    void uploadDetectsImageTypeFromMagicBytesNotFileName() throws Exception {
        AdminClient admin = loginAsAdmin();

        MvcResult jpeg = mockMvc.perform(asAdmin(admin, uploadRequest(
                        file("photo.png", "image/png", JPEG))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.size").value(JPEG.length))
                .andReturn();
        String jpegUrl = (String) parseMap(jpeg).get("url");
        assertThat(jpegUrl).matches(URL_PATTERN.formatted("jpg"));

        MvcResult webp = mockMvc.perform(asAdmin(admin, uploadRequest(
                        file("photo.bin", "application/octet-stream", WEBP))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/webp"))
                .andReturn();
        String webpUrl = (String) parseMap(webp).get("url");
        assertThat(webpUrl).matches(URL_PATTERN.formatted("webp"));

        mockMvc.perform(get(jpegUrl))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(content().bytes(JPEG));
        mockMvc.perform(get(webpUrl))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/webp"))
                .andExpect(content().bytes(WEBP));
        assertThat(uploadedFiles()).hasSize(2);
    }

    @Test
    void unknownOrMalformedUploadNamesReturnNotFound() throws Exception {
        AdminClient admin = loginAsAdmin();
        MvcResult upload = mockMvc.perform(asAdmin(admin, uploadRequest(
                        file("banner.png", "image/png", PNG))))
                .andExpect(status().isCreated()).andReturn();
        String name = ((String) parseMap(upload).get("url")).substring("/uploads/".length());

        for (String path : List.of(
                "/uploads/00000000-0000-4000-8000-000000000000.png",
                "/uploads/not-a-uuid.png",
                "/uploads/" + name.replace(".png", ".gif"),
                "/uploads/" + name.toUpperCase(Locale.ROOT))) {
            mockMvc.perform(get(path)).andExpect(status().isNotFound());
        }
    }
}
