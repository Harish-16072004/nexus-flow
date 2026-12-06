package com.nexusflow.platform.common.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxEventPublisher {

    private final DomainOutboxEventRepository repository;
    private final ObjectMapper objectMapper;
    private final TraceCorrelationProvider traceCorrelationProvider;

    public OutboxEventPublisher(DomainOutboxEventRepository repository,
                                ObjectMapper objectMapper,
                                TraceCorrelationProvider traceCorrelationProvider) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.traceCorrelationProvider = traceCorrelationProvider;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public DomainOutboxEvent publish(Long warehouseId,
                                     String aggregateType,
                                     String aggregateId,
                                     String eventType,
                                     Object payload) {
        try {
            String json = payload instanceof String s ? s : objectMapper.writeValueAsString(payload);
            DomainOutboxEvent event = new DomainOutboxEvent(
                    warehouseId,
                    aggregateType,
                    aggregateId,
                    eventType,
                    json,
                    traceCorrelationProvider.currentCorrelationId()
            );
            return repository.save(event);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox payload for " + eventType, ex);
        }
    }
}
