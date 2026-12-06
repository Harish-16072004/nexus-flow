package com.nexusflow.platform.security;

import java.util.Set;

public final class WarehouseContext {

    public record WarehouseContextData(
            String subject,
            Long activeWarehouseId,
            Set<Long> authorizedWarehouses,
            Set<String> roles
    ) {}

    private static final ThreadLocal<WarehouseContextData> CONTEXT = new ThreadLocal<>();

    private WarehouseContext() {
    }

    public static void set(WarehouseContextData data) {
        CONTEXT.set(data);
    }

    public static WarehouseContextData get() {
        return CONTEXT.get();
    }

    public static WarehouseContextData require() {
        WarehouseContextData data = CONTEXT.get();
        if (data == null || data.activeWarehouseId() == null) {
            throw new IllegalStateException("WarehouseContext is not initialized for the current request");
        }
        return data;
    }

    public static Long requireWarehouseId() {
        return require().activeWarehouseId();
    }

    public static String currentActor() {
        WarehouseContextData data = CONTEXT.get();
        return data != null && data.subject() != null ? data.subject() : "system";
    }

    public static void clear() {
        CONTEXT.remove();
    }
}
