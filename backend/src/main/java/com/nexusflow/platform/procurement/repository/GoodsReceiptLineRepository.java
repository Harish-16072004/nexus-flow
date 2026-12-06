package com.nexusflow.platform.procurement.repository;

import com.nexusflow.platform.procurement.domain.GoodsReceiptLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GoodsReceiptLineRepository extends JpaRepository<GoodsReceiptLine, Long> {
    List<GoodsReceiptLine> findByGoodsReceiptId(Long goodsReceiptId);
}
