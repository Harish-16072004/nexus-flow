package com.nexusflow.platform.batch.processor;

import com.nexusflow.platform.batch.io.S3StreamingCsvItemReader;
import com.nexusflow.platform.inventory.domain.Sku;
import com.nexusflow.platform.inventory.domain.Warehouse;
import com.nexusflow.platform.inventory.repository.SkuRepository;
import com.nexusflow.platform.inventory.repository.WarehouseRepository;
import com.nexusflow.platform.procurement.domain.Supplier;
import com.nexusflow.platform.procurement.repository.SupplierRepository;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

@Component
@StepScope
public class SupplierInventoryRowValidator
        implements ItemProcessor<S3StreamingCsvItemReader.RawCsvLine, SupplierInventoryRowValidator.ValidatedSupplierRow> {

    public record ValidatedSupplierRow(
            int lineNumber,
            Long warehouseId,
            Long skuId,
            Long supplierId,
            int deltaQty,
            BigDecimal unitCost
    ) {}

    private final WarehouseRepository warehouseRepository;
    private final SkuRepository skuRepository;
    private final SupplierRepository supplierRepository;
    private final Long expectedWarehouseId;

    public SupplierInventoryRowValidator(
            WarehouseRepository warehouseRepository,
            SkuRepository skuRepository,
            SupplierRepository supplierRepository,
            @Value("#{jobParameters['warehouseId']}") Long expectedWarehouseId) {
        this.warehouseRepository = warehouseRepository;
        this.skuRepository = skuRepository;
        this.supplierRepository = supplierRepository;
        this.expectedWarehouseId = expectedWarehouseId;
    }

    @Override
    public ValidatedSupplierRow process(S3StreamingCsvItemReader.RawCsvLine item) {
        String raw = item.rawLine();
        int lineNum = item.lineNumber();
        if (raw == null || raw.isBlank()) {
            throw new SupplierCsvRowValidationException(lineNum, String.valueOf(raw), "EMPTY_ROW", "Blank CSV line");
        }

        String[] cols = raw.split(",", -1);
        if (cols.length < 6) {
            throw new SupplierCsvRowValidationException(lineNum, raw, "MALFORMED_COLUMNS",
                    "Expected 6 columns: supplier_code,sku_code,warehouse_code,delta_qty,unit_cost,lot_expiry");
        }

        String supplierCode = cols[0].trim();
        String skuCode = cols[1].trim();
        String warehouseCode = cols[2].trim();
        String deltaStr = cols[3].trim();
        String costStr = cols[4].trim();
        String lotExpiryStr = cols[5].trim();

        Warehouse warehouse = warehouseRepository.findByWarehouseCode(warehouseCode)
                .orElseThrow(() -> new SupplierCsvRowValidationException(lineNum, raw, "UNKNOWN_WAREHOUSE",
                        "Warehouse code not found: " + warehouseCode));
        if (!warehouse.getId().equals(expectedWarehouseId)) {
            throw new SupplierCsvRowValidationException(lineNum, raw, "WAREHOUSE_SCOPE_MISMATCH",
                    "Row warehouse " + warehouseCode + " does not match job warehouse " + expectedWarehouseId);
        }

        Supplier supplier = supplierRepository.findBySupplierCode(supplierCode)
                .filter(Supplier::isActive)
                .orElseThrow(() -> new SupplierCsvRowValidationException(lineNum, raw, "UNKNOWN_OR_INACTIVE_SUPPLIER",
                        "Supplier not found or inactive: " + supplierCode));

        Sku sku = skuRepository.findBySkuCode(skuCode)
                .filter(Sku::isActive)
                .orElseThrow(() -> new SupplierCsvRowValidationException(lineNum, raw, "UNKNOWN_OR_INACTIVE_SKU",
                        "SKU not found or inactive: " + skuCode));

        int deltaQty;
        try {
            deltaQty = Integer.parseInt(deltaStr);
        } catch (NumberFormatException ex) {
            throw new SupplierCsvRowValidationException(lineNum, raw, "INVALID_DELTA_QTY",
                    "Non-integer delta_qty: " + deltaStr);
        }
        if (deltaQty <= 0) {
            throw new SupplierCsvRowValidationException(lineNum, raw, "NON_POSITIVE_DELTA_QTY",
                    "Supplier feed delta_qty must be positive: " + deltaQty);
        }

        BigDecimal unitCost;
        try {
            unitCost = new BigDecimal(costStr);
        } catch (NumberFormatException ex) {
            throw new SupplierCsvRowValidationException(lineNum, raw, "INVALID_UNIT_COST",
                    "Invalid decimal unit_cost: " + costStr);
        }
        if (unitCost.compareTo(BigDecimal.ZERO) < 0) {
            throw new SupplierCsvRowValidationException(lineNum, raw, "NEGATIVE_UNIT_COST",
                    "unit_cost must be non-negative: " + unitCost);
        }

        if (!lotExpiryStr.isEmpty()) {
            try {
                LocalDate.parse(lotExpiryStr);
            } catch (DateTimeParseException ex) {
                throw new SupplierCsvRowValidationException(lineNum, raw, "INVALID_LOT_EXPIRY",
                        "Invalid ISO lot_expiry date: " + lotExpiryStr);
            }
        }

        return new ValidatedSupplierRow(lineNum, warehouse.getId(), sku.getId(), supplier.getId(), deltaQty, unitCost);
    }
}
