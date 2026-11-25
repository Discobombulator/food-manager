package ru.foodmanager.exception;

import org.springframework.http.HttpStatus;

import java.util.Map;

public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> details;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    public ApiException(HttpStatus status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = Map.copyOf(details);
    }

    public static ApiException invalidGuestState() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_GUEST_STATE", "Некорректные данные гостевого выбора");
    }

    public Map<String, Object> details() {
        return details;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
