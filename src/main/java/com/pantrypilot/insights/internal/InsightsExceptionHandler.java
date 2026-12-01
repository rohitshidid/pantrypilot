package com.pantrypilot.insights.internal;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/** Answers errors as {@code {"error": "..."}}, the shape the core and AI modules use, so clients can show the reason. */
@RestControllerAdvice(basePackageClasses = InsightsExceptionHandler.class)
class InsightsExceptionHandler {

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> status(ResponseStatusException e) {
        return error(e.getStatusCode(), e.getReason() != null ? e.getReason() : defaultMessage(e.getStatusCode()));
    }

    @ExceptionHandler({
        MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class,
        HttpMessageNotReadableException.class
    })
    ResponseEntity<Map<String, String>> invalidRequest(Exception e) {
        return error(HttpStatus.BAD_REQUEST, "The request is missing a field or has an invalid value");
    }

    private static String defaultMessage(HttpStatusCode status) {
        return status.value() == 404 ? "Not found" : "Request failed";
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatusCode status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
