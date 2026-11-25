package ru.foodmanager.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import ru.foodmanager.exception.ApiErrors;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestBoundaryFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RequestBoundaryFilter.class);
    private static final int MAX_BODY = 65_536;
    private static final int MAX_DISCOVERY_BODY = 16_384;
    private final ObjectMapper json;

    public RequestBoundaryFilter(ObjectMapper json) {
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String trace = UUID.randomUUID().toString();
        MDC.put("traceId", trace);
        response.setHeader("X-Trace-Id", trace);
        long begin = System.nanoTime();
        try {
            if (request.getRequestURI().startsWith("/api/") && !request.getMethod().equals("GET") && !request.getMethod().equals("HEAD")) {
                int limit = switch (request.getRequestURI()) {
                    case "/api/v1/discovery/feed", "/api/v1/me/discovery/import-guest" -> MAX_DISCOVERY_BODY;
                    default -> MAX_BODY;
                };
                byte[] body = request.getInputStream().readNBytes(limit + 1);
                if (body.length > limit) {
                    ApiErrors.write(json, response, 413, "REQUEST_TOO_LARGE", "Запрос превышает допустимый размер");
                    return;
                }
                var wrapper = new HttpServletRequestWrapper(request) {
                    @Override
                    public ServletInputStream getInputStream() {
                        var input = new ByteArrayInputStream(body);
                        return new ServletInputStream() {
                            public int read() {
                                return input.read();
                            }

                            public int read(byte[] b, int off, int len) {
                                return input.read(b, off, len);
                            }

                            public boolean isFinished() {
                                return input.available() == 0;
                            }

                            public boolean isReady() {
                                return true;
                            }

                            public void setReadListener(ReadListener listener) {
                                throw new UnsupportedOperationException("Synchronous JSON only");
                            }
                        };
                    }

                    @Override
                    public BufferedReader getReader() {
                        return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
                    }
                };
                chain.doFilter(wrapper, response);
            } else chain.doFilter(request, response);
        } finally {
            if (request.getRequestURI().startsWith("/api/"))
                log.info("http traceId={} method={} status={} durationMs={}", trace, request.getMethod(), response.getStatus(), (System.nanoTime() - begin) / 1_000_000);
            MDC.remove("traceId");
        }
    }
}
