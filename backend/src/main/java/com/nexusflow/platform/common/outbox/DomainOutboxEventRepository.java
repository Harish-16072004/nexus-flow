package com.nexusflow.platform.common.outbox;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DomainOutboxEventRepository extends JpaRepository<DomainOutboxEvent, Long> {
    List<DomainOutboxEvent> findByAggregateTypeAndAggregateIdOrderByIdAsc(String aggregateType, String aggregateId);
}
