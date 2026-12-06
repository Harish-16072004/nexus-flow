package com.nexusflow.platform.ordering.domain;

public enum OrderStatus {
    RESERVED,
    HELD_FOR_REVIEW,
    ALLOCATED_FOR_PICK,
    SHIPPED,
    CANCELLED
}
