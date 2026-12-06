package com.nexusflow.platform.batch.web;

import com.nexusflow.platform.batch.guard.Sha256DuplicateFileTasklet;
import com.nexusflow.platform.batch.io.DeadLetterS3ReportTasklet;
import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.idempotency.Idempotent;
import com.nexusflow.platform.common.outbox.TraceCorrelationProvider;
import com.nexusflow.platform.security.WarehouseContext;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/batch/supplier-imports")
public class BatchImportController {

    public record TriggerBatchRequest(String s3Bucket, String s3ObjectKey) {}
    public record BatchImportRunView(
            Long registryId,
            Long warehouseId,
            String s3ObjectKey,
            Long jobExecutionId,
            String status,
            int totalRows,
            int validRows,
            int skippedRows,
            String deadLetterS3Key,
            Instant processedAt
    ) {}
    public record DeadLetterUrlResponse(Long registryId, String deadLetterS3Key, String presignedUrl, Instant expiresAt) {}

    private final JobLauncher jobLauncher;
    private final Job supplierCsvImportJob;
    private final JdbcTemplate jdbcTemplate;
    private final S3Presigner s3Presigner;
    private final TraceCorrelationProvider traceCorrelationProvider;
    private final String defaultInboundBucket;
    private final String deadLetterBucket;
    private final long presignedTtlMinutes;

    public BatchImportController(
            JobLauncher jobLauncher,
            Job supplierCsvImportJob,
            JdbcTemplate jdbcTemplate,
            S3Presigner s3Presigner,
            TraceCorrelationProvider traceCorrelationProvider,
            @Value("${nexusflow.aws.s3.inbound-bucket:nexusflow-inbound-local}") String defaultInboundBucket,
            @Value("${nexusflow.aws.s3.deadletter-bucket:nexusflow-deadletter-local}") String deadLetterBucket,
            @Value("${nexusflow.aws.s3.presigned-url-ttl-minutes:15}") long presignedTtlMinutes) {
        this.jobLauncher = jobLauncher;
        this.supplierCsvImportJob = supplierCsvImportJob;
        this.jdbcTemplate = jdbcTemplate;
        this.s3Presigner = s3Presigner;
        this.traceCorrelationProvider = traceCorrelationProvider;
        this.defaultInboundBucket = defaultInboundBucket;
        this.deadLetterBucket = deadLetterBucket;
        this.presignedTtlMinutes = presignedTtlMinutes;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OPS_ANALYST','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    public List<BatchImportRunView> listImports() {
        Long warehouseId = WarehouseContext.requireWarehouseId();
        return jdbcTemplate.query("""
                SELECT id, warehouse_id, s3_object_key, job_execution_id, status,
                       total_rows, valid_rows, skipped_rows, dead_letter_s3_key, processed_at
                FROM batch_file_registry
                WHERE warehouse_id = ?
                ORDER BY processed_at DESC, id DESC
                """,
                (rs, rn) -> new BatchImportRunView(
                        rs.getLong("id"),
                        rs.getLong("warehouse_id"),
                        rs.getString("s3_object_key"),
                        (Long) rs.getObject("job_execution_id"),
                        rs.getString("status"),
                        rs.getInt("total_rows"),
                        rs.getInt("valid_rows"),
                        rs.getInt("skipped_rows"),
                        rs.getString("dead_letter_s3_key"),
                        rs.getTimestamp("processed_at").toInstant()),
                warehouseId);
    }

    @PostMapping("/trigger")
    @PreAuthorize("hasAnyRole('WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    @Idempotent(scope = "TRIGGER_SUPPLIER_BATCH")
    public BatchImportRunView triggerImport(@RequestBody TriggerBatchRequest request) throws Exception {
        if (request.s3ObjectKey() == null || request.s3ObjectKey().isBlank()) {
            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "MISSING_S3_KEY", "s3ObjectKey is required");
        }
        Long warehouseId = WarehouseContext.requireWarehouseId();
        String bucket = (request.s3Bucket() == null || request.s3Bucket().isBlank())
                ? defaultInboundBucket
                : request.s3Bucket().trim();
        String correlationId = traceCorrelationProvider.currentCorrelationId();

        JobParameters params = new JobParametersBuilder()
                .addLong("warehouseId", warehouseId)
                .addString("s3Bucket", bucket)
                .addString("s3ObjectKey", request.s3ObjectKey().trim())
                .addString("actor", WarehouseContext.currentActor())
                .addString("correlationId", correlationId == null ? UUID.randomUUID().toString() : correlationId)
                .addString("runNonce", UUID.randomUUID().toString())
                .toJobParameters();

        JobExecution execution = jobLauncher.run(supplierCsvImportJob, params);
        if (execution.getStatus() == org.springframework.batch.core.BatchStatus.FAILED) {
            throw new NexusFlowException(HttpStatus.UNPROCESSABLE_ENTITY, "BATCH_JOB_FAILED",
                    "Batch job execution " + execution.getId() + " failed");
        }
        boolean duplicateRejected = Boolean.TRUE.equals(
                execution.getExecutionContext().get(Sha256DuplicateFileTasklet.CTX_DUPLICATE_REJECTED));
        if (duplicateRejected) {
            return new BatchImportRunView(
                    null, warehouseId, request.s3ObjectKey().trim(), execution.getId(),
                    "REJECTED_DUPLICATE", 0, 0, 0, null, Instant.now());
        }

        Long registryId = execution.getExecutionContext().containsKey(Sha256DuplicateFileTasklet.CTX_REGISTRY_ID)
                ? execution.getExecutionContext().getLong(Sha256DuplicateFileTasklet.CTX_REGISTRY_ID)
                : null;
        if (registryId == null) {
            throw new NexusFlowException(HttpStatus.INTERNAL_SERVER_ERROR, "BATCH_JOB_FAILED",
                    "Batch job did not create registry entry");
        }

        return jdbcTemplate.queryForObject("""
                SELECT id, warehouse_id, s3_object_key, job_execution_id, status,
                       total_rows, valid_rows, skipped_rows, dead_letter_s3_key, processed_at
                FROM batch_file_registry
                WHERE id = ? AND warehouse_id = ?
                """,
                (rs, rn) -> new BatchImportRunView(
                        rs.getLong("id"),
                        rs.getLong("warehouse_id"),
                        rs.getString("s3_object_key"),
                        (Long) rs.getObject("job_execution_id"),
                        rs.getString("status"),
                        rs.getInt("total_rows"),
                        rs.getInt("valid_rows"),
                        rs.getInt("skipped_rows"),
                        rs.getString("dead_letter_s3_key"),
                        rs.getTimestamp("processed_at").toInstant()),
                registryId, warehouseId);
    }

    @GetMapping("/{id}/dead-letter-url")
    @PreAuthorize("hasAnyRole('OPS_ANALYST','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    public DeadLetterUrlResponse getDeadLetterUrl(@PathVariable Long id) {
        Long warehouseId = WarehouseContext.requireWarehouseId();
        List<String> keys = jdbcTemplate.query("""
                SELECT dead_letter_s3_key
                FROM batch_file_registry
                WHERE id = ? AND warehouse_id = ?
                """,
                (rs, rn) -> rs.getString("dead_letter_s3_key"),
                id, warehouseId);

        if (keys.isEmpty()) {
            throw new NexusFlowException(HttpStatus.NOT_FOUND, "BATCH_IMPORT_NOT_FOUND",
                    "Batch import " + id + " not found in warehouse " + warehouseId);
        }
        String deadLetterKey = keys.getFirst();
        if (deadLetterKey == null || deadLetterKey.isBlank()) {
            throw new NexusFlowException(HttpStatus.NOT_FOUND, "DEAD_LETTER_NOT_AVAILABLE",
                    "No dead-letter report exists for batch import " + id);
        }

        Duration ttl = Duration.ofMinutes(presignedTtlMinutes);
        String presignedUrl = s3Presigner.presignGetObject(GetObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .getObjectRequest(GetObjectRequest.builder()
                                .bucket(deadLetterBucket)
                                .key(deadLetterKey)
                                .build())
                        .build())
                .url()
                .toString();

        return new DeadLetterUrlResponse(id, deadLetterKey, presignedUrl, Instant.now().plus(ttl));
    }
}
