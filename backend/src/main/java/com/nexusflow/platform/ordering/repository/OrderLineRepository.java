package com.nexusflow.platform.ordering.repository;

import com.nexusflow.platform.ordering.domain.OrderLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderLineRepository extends JpaRepository<OrderLine, Long> {
    List<OrderLine> findByOrderIdOrderBySkuIdAsc(Long orderId);
}
