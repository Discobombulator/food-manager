package ru.foodmanager.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@RestControllerAdvice
public class ApiErrors {
    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    public static Error error(String code, String message, Map<String, String> fields) {
        return new Error(code, message, fields, Map.of(), trace());
    }

    private static String trace() {
        return Objects.requireNonNullElseGet(MDC.get("traceId"), () -> UUID.randomUUID().toString());
    }

    public static void write(ObjectMapper json, HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(), error(code, message, Map.of()));
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Error> api(ApiException e) {
        var response = ResponseEntity.status(e.status());
        if (e.status() == HttpStatus.TOO_MANY_REQUESTS)
            response.header("Retry-After", e.details().getOrDefault("retryAfterSeconds", 60).toString());
        return response.body(new Error(e.code(), e.getMessage(), Map.of(), e.details(), trace()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Error> validation(MethodArgumentNotValidException e, HttpServletRequest request) {
        if (guestStateRequest(request)) return api(ApiException.invalidGuestState());
        var fields = new LinkedHashMap<String, String>();
        e.getBindingResult().getFieldErrors().forEach(f -> fields.put(f.getField(), f.getDefaultMessage()));
        return ResponseEntity.badRequest().body(error("VALIDATION_ERROR", "Проверьте поля формы", fields));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, IllegalArgumentException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingRequestHeaderException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class})
    ResponseEntity<Error> invalid(Exception e, HttpServletRequest request) {
        if (guestStateRequest(request)) return api(ApiException.invalidGuestState());
        return ResponseEntity.badRequest().body(error("VALIDATION_ERROR", "Неверный формат запроса", Map.of()));
    }

    private static boolean guestStateRequest(HttpServletRequest request) {
        if (!"POST".equals(request.getMethod())) return false;
        return "/api/v1/me/discovery/import-guest".equals(request.getServletPath())
                || ("/api/v1/discovery/feed".equals(request.getServletPath()) && request.getUserPrincipal() == null);
    }

    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    ResponseEntity<Error> missing(Exception e) {
        return ResponseEntity.status(404).body(error("NOT_FOUND", "Объект не найден", Map.of()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Error> unexpected(Exception e) {
        var body = error("INTERNAL_ERROR", "Не удалось выполнить запрос", Map.of());
        // Do not log request bodies, SQL parameters or exception messages containing personal data.
        log.error("Request failed traceId={} type={}", body.traceId(), e.getClass().getSimpleName());
        return ResponseEntity.internalServerError().body(body);
    }

    public record Error(String code, String message, Map<String, String> fieldErrors, Map<String, Object> details,
                        String traceId) {
    }
}
