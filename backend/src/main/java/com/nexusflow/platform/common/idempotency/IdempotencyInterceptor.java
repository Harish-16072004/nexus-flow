package com.nexusflow.platform.common.idempotency;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.security.WarehouseContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.nio.charset.StandardCharsets;

@Component
public class IdempotencyInterceptor implements HandlerInterceptor {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String ATTR_RECORD_ID = IdempotencyInterceptor.class.getName() + ".RECORD_ID";

    private final IdempotencyService idempotencyService;
    private final PayloadHasher payloadHasher;

    public IdempotencyInterceptor(IdempotencyService idempotencyService, PayloadHasher payloadHasher) {
        this.idempotencyService = idempotencyService;
        this.payloadHasher = payloadHasher;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        Idempotent annotation = handlerMethod.getMethodAnnotation(Idempotent.class);
        if (annotation == null) {
            return true;
        }

        String idempotencyKey = request.getHeader(IDEMPOTENCY_HEADER);
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "MISSING_IDEMPOTENCY_KEY",
                    "Header Idempotency-Key is required for mutating endpoints");
        }

        Long warehouseId = WarehouseContext.requireWarehouseId();
        byte[] body = request instanceof IdempotencyBodyCachingFilter.CachedBodyHttpServletRequest cached
                ? cached.getCachedBody()
                : new byte[0];
        String sha256 = payloadHasher.sha256Hex(body);

        IdempotencyService.AcquisitionResult result =
                idempotencyService.acquireOrReplay(warehouseId, annotation.scope(), idempotencyKey.trim(), sha256);

        if (!result.acquired()) {
            response.setStatus(result.replayStatus());
            if (result.replayJson() != null) {
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.getWriter().write(result.replayJson());
            }
            return false;
        }

        request.setAttribute(ATTR_RECORD_ID, result.recordId());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        Object attr = request.getAttribute(ATTR_RECORD_ID);
        if (!(attr instanceof Long recordId)) {
            return;
        }

        int status = response.getStatus();
        if (ex == null && status >= 200 && status < 300) {
            String responseJson = null;
            if (response instanceof ContentCachingResponseWrapper wrapper) {
                byte[] bytes = wrapper.getContentAsByteArray();
                if (bytes.length > 0) {
                    responseJson = new String(bytes, StandardCharsets.UTF_8);
                }
            }
            idempotencyService.markCompleted(recordId, status, responseJson);
        } else {
            idempotencyService.releaseInProgress(recordId);
        }
    }
}
