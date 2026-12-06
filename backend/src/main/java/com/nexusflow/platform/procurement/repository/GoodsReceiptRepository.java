package com.nexusflow.platform.procurement.repository;

import com.nexusflow.platform.procurement.domain.GoodsReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GoodsReceiptRepository extends JpaRepository<GoodsReceipt, Long> {
    List<GoodsReceipt> findByPurchaseOrderIdOrderByReceivedAtDescIdDesc(Long purchaseOrderId);
}
