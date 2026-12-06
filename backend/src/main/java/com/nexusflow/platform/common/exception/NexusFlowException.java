package com.nexusflow.platform.common.exception;

import org.springframework.http.HttpStatus;

import java.util.Collections;
import java.util.Map;

public class NexusFlowException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    private final Map<String, Object> properties;

    public NexusFlowException(HttpStatus status, String errorCode, String message) {
        this(status, errorCode, message, Collections.emptyMap());
    }

    public NexusFlowException(HttpStatus status, String errorCode, String message, Map<String, Object> properties) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
        this.properties = properties == null ? Collections.emptyMap() : Map.copyOf(properties);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }
}
