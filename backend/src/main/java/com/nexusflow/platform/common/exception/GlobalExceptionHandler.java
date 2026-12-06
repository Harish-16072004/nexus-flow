package com.nexusflow.platform.common.exception;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private final Tracer tracer;

    public GlobalExceptionHandler(ObjectProvider<Tracer> tracerProvider) {
        this.tracer = tracerProvider.getIfAvailable();
    }

    @ExceptionHandler(NexusFlowException.class)
    public ResponseEntity<ProblemDetail> handleNexusFlowException(NexusFlowException ex, HttpServletRequest request) {
        ProblemDetail pd = buildProblemDetail(ex.getStatus(), ex.getErrorCode(), ex.getMessage(), request);
        ex.getProperties().forEach(pd::setProperty);

        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if ("IDEMPOTENCY_REQUEST_IN_FLIGHT".equals(ex.getErrorCode())) {
            builder.header(HttpHeaders.RETRY_AFTER, "2");
        }
        return builder.body(pd);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError err : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(err.getField(), err.getDefaultMessage());
        }
        ProblemDetail pd = buildProblemDetail(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                "Request validation failed", request);
        pd.setProperty("fieldErrors", fieldErrors);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        ProblemDetail pd = buildProblemDetail(HttpStatus.FORBIDDEN, "FORBIDDEN",
                "Insufficient permissions for requested operation", request);
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, PessimisticLockingFailureException.class})
    public ResponseEntity<ProblemDetail> handleLockFailure(Exception ex, HttpServletRequest request) {
        ProblemDetail pd = buildProblemDetail(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                "Concurrent modification conflict; please retry", request);
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArg(IllegalArgumentException ex, HttpServletRequest request) {
        ProblemDetail pd = buildProblemDetail(HttpStatus.BAD_REQUEST, "INVALID_ARGUMENT", ex.getMessage(), request);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    public ProblemDetail buildProblemDetail(HttpStatus status, String errorCode, String detail, HttpServletRequest request) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(errorCode);
        pd.setType(URI.create("https://nexusflow.internal/problems/" + errorCode.toLowerCase().replace('_', '-')));
        if (request != null) {
            pd.setInstance(URI.create(request.getRequestURI()));
        }
        pd.setProperty("errorCode", errorCode);
        pd.setProperty("timestamp", Instant.now().toString());
        pd.setProperty("correlationId", currentTraceId());
        return pd;
    }

    private String currentTraceId() {
        if (tracer != null) {
            Span span = tracer.currentSpan();
            if (span != null) {
                return span.context().traceId();
            }
        }
        return null;
    }
}
