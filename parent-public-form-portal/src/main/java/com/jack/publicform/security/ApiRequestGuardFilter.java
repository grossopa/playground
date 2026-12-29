package com.jack.publicform.security;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.LocaleResolver;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.i18n.PortalLocaleResolver;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Guards /api/* before Spring Security or MVC run: rejects non-JSON request bodies
 * (415), oversized bodies regardless of Content-Length (413), and always answers in JSON
 * instead of the HTML error page. Registered as a servlet filter for /api/* only.
 * {@code POST /api/admin/uploads} only accepts multipart/form-data and is exempt from the
 * JSON body guard: non-multipart requests get 415, requests without a Content-Length get
 * 411 and requests above {@value #MAX_UPLOAD_REQUEST_BYTES} bytes get 413 here, before
 * Tomcat parses the multipart body. Letting a Servlet multipart limit fire instead would
 * surface Tomcat's HTML error page, because no MVC handler is known yet at parse time.
 */
public class ApiRequestGuardFilter extends OncePerRequestFilter {

    private static final String UPLOAD_PATH = "/api/admin/uploads";
    /** Mirrors spring.servlet.multipart.max-request-size; larger bodies never reach Tomcat's parser. */
    public static final long MAX_UPLOAD_REQUEST_BYTES = 6L * 1024 * 1024;

    private final long maxBytes;
    private final Messages messages;
    private final LocaleResolver localeResolver;

    public ApiRequestGuardFilter(long maxBytes, Messages messages, LocaleResolver localeResolver) {
        this.maxBytes = maxBytes;
        this.messages = messages;
        this.localeResolver = localeResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if ("POST".equalsIgnoreCase(request.getMethod()) && UPLOAD_PATH.equals(request.getRequestURI())) {
            handleUpload(request, response, chain);
            return;
        }
        Locale locale = localeResolver.resolveLocale(request);
        if (hasBody(request) && !isJson(request.getContentType())) {
            ApiErrorWriter.write(response, 415, messages.get(locale, "api.jsonOnly"));
            return;
        }
        if (request.getContentLengthLong() > maxBytes) {
            ApiErrorWriter.write(response, 413, messages.get(locale, "api.payloadTooLarge"));
            return;
        }
        chain.doFilter(new LimitedRequest(request, maxBytes), response);
    }

    private void handleUpload(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Locale locale = uploadLocale(request);
        String contentType = request.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("multipart/form-data")) {
            ApiErrorWriter.write(response, 415, messages.get(locale, "api.uploadMultipartOnly"));
            return;
        }
        long length = request.getContentLengthLong();
        if (length > MAX_UPLOAD_REQUEST_BYTES) {
            ApiErrorWriter.write(response, 413, messages.get(locale, "api.uploadTooLarge"));
            return;
        }
        if (length < 0 && isChunked(request)) {
            ApiErrorWriter.write(response, 411, messages.get(locale, "api.uploadLengthRequired"));
            return;
        }
        chain.doFilter(request, response);
    }

    /**
     * Resolves the locale from the lang cookie only: {@code localeResolver.resolveLocale}
     * reads the lang request parameter, which would make Tomcat parse the multipart body
     * inside this filter, outside MVC error handling.
     */
    private Locale uploadLocale(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (PortalLocaleResolver.COOKIE_NAME.equals(cookie.getName())) {
                    Locale locale = PortalLocaleResolver.fromTag(cookie.getValue());
                    if (locale != null) {
                        return locale;
                    }
                }
            }
        }
        return PortalLocaleResolver.DEFAULT_LOCALE;
    }

    private static boolean hasBody(HttpServletRequest request) {
        if (request.getContentLengthLong() > 0) {
            return true;
        }
        return isChunked(request);
    }

    private static boolean isChunked(HttpServletRequest request) {
        String transferEncoding = request.getHeader("Transfer-Encoding");
        return transferEncoding != null && !transferEncoding.isBlank();
    }

    private static boolean isJson(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return false;
        }
        try {
            MediaType mediaType = MediaType.parseMediaType(contentType);
            return "application".equalsIgnoreCase(mediaType.getType())
                    && "json".equalsIgnoreCase(mediaType.getSubtype());
        } catch (InvalidMediaTypeException e) {
            return false;
        }
    }

    private static final class LimitedRequest extends HttpServletRequestWrapper {

        private final long maxBytes;
        private LimitedServletInputStream stream;

        LimitedRequest(HttpServletRequest request, long maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) {
                stream = new LimitedServletInputStream(super.getInputStream(), maxBytes);
            }
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }
    }

    private static final class LimitedServletInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final long maxBytes;
        private long count;

        LimitedServletInputStream(ServletInputStream delegate, long maxBytes) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int b = delegate.read();
            if (b != -1 && ++count > maxBytes) {
                throw new PayloadTooLargeException();
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = delegate.read(buffer, offset, length);
            if (n > 0) {
                count += n;
                if (count > maxBytes) {
                    throw new PayloadTooLargeException();
                }
            }
            return n;
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            delegate.setReadListener(readListener);
        }
    }
}
