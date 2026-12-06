package com.nexusflow.platform.batch.processor;

import com.nexusflow.platform.batch.io.S3StreamingCsvItemReader;
import org.springframework.batch.core.SkipListener;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@StepScope
public class SupplierSkipListener implements SkipListener<S3StreamingCsvItemReader.RawCsvLine, SupplierInventoryRowValidator.ValidatedSupplierRow> {

    private final JdbcTemplate jdbcTemplate;
    private final Long warehouseId;
    private final Long jobExecutionId;

    public SupplierSkipListener(
            JdbcTemplate jdbcTemplate,
            @Value("#{jobParameters['warehouseId']}") Long warehouseId,
            @Value("#{stepExecution.jobExecutionId}") Long jobExecutionId) {
        this.jdbcTemplate = jdbcTemplate;
        this.warehouseId = warehouseId;
        this.jobExecutionId = jobExecutionId;
    }

    @Override
    public void onSkipInProcess(S3StreamingCsvItemReader.RawCsvLine item, Throwable t) {
        if (t instanceof SupplierCsvRowValidationException ex) {
            String diagnostic = ex.getMessage() != null && ex.getMessage().length() > 500
                    ? ex.getMessage().substring(0, 500)
                    : String.valueOf(ex.getMessage());
            jdbcTemplate.update("""
                    INSERT INTO batch_skipped_rows
                    (job_execution_id, warehouse_id, line_number, raw_csv_row, error_code, diagnostic_message)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    jobExecutionId, warehouseId, ex.getLineNumber(), ex.getRawCsvRow(), ex.getErrorCode(), diagnostic);
        }
    }
}
