package com.nexusflow.platform.batch.guard;

import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectTaggingRequest;
import software.amazon.awssdk.services.s3.model.Tag;
import software.amazon.awssdk.services.s3.model.Tagging;

import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.Objects;

@Component
@StepScope
public class Sha256DuplicateFileTasklet implements Tasklet {

    public static final String CTX_REGISTRY_ID = "registryId";
    public static final String CTX_FILE_SHA256 = "fileSha256";
    public static final String CTX_DUPLICATE_REJECTED = "duplicateRejected";
    public static final ExitStatus DUPLICATE_REJECTED_EXIT = new ExitStatus("DUPLICATE_FILE_REJECTED");

    private final S3Client s3Client;
    private final JdbcTemplate jdbcTemplate;
    private final Long warehouseId;
    private final String s3Bucket;
    private final String s3ObjectKey;
    private final String correlationId;

    public Sha256DuplicateFileTasklet(
            S3Client s3Client,
            JdbcTemplate jdbcTemplate,
            @Value("#{jobParameters['warehouseId']}") Long warehouseId,
            @Value("#{jobParameters['s3Bucket']}") String s3Bucket,
            @Value("#{jobParameters['s3ObjectKey']}") String s3ObjectKey,
            @Value("#{jobParameters['correlationId']}") String correlationId) {
        this.s3Client = s3Client;
        this.jdbcTemplate = jdbcTemplate;
        this.warehouseId = warehouseId;
        this.s3Bucket = s3Bucket;
        this.s3ObjectKey = s3ObjectKey;
        this.correlationId = correlationId;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[65536];
        try (InputStream s3Stream = s3Client.getObject(GetObjectRequest.builder()
                .bucket(s3Bucket)
                .key(s3ObjectKey)
                .build());
             DigestInputStream dis = new DigestInputStream(s3Stream, digest)) {
            while (dis.read(buffer) != -1) {
                // Stream digest without loading entire object into JVM heap
            }
        }
        String sha256Hex = HexFormat.of().formatHex(digest.digest());
        long jobExecutionId = chunkContext.getStepContext().getStepExecution().getJobExecutionId();
        ExecutionContext jobCtx = chunkContext.getStepContext().getStepExecution().getJobExecution().getExecutionContext();
        jobCtx.putString(CTX_FILE_SHA256, sha256Hex);

        try {
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbcTemplate.update(con -> {
                PreparedStatement ps = con.prepareStatement("""
                        INSERT INTO batch_file_registry
                        (warehouse_id, s3_bucket, s3_object_key, file_sha256, job_execution_id, correlation_id, status)
                        VALUES (?, ?, ?, ?, ?, ?, 'PROCESSING')
                        """, Statement.RETURN_GENERATED_KEYS);
                ps.setLong(1, warehouseId);
                ps.setString(2, s3Bucket);
                ps.setString(3, s3ObjectKey);
                ps.setString(4, sha256Hex);
                ps.setLong(5, jobExecutionId);
                ps.setString(6, correlationId);
                return ps;
            }, keyHolder);
            Long registryId = Objects.requireNonNull(keyHolder.getKey()).longValue();
            jobCtx.putLong(CTX_REGISTRY_ID, registryId);
            jobCtx.put(CTX_DUPLICATE_REJECTED, false);
            return RepeatStatus.FINISHED;
        } catch (DuplicateKeyException ex) {
            try {
                s3Client.putObjectTagging(PutObjectTaggingRequest.builder()
                        .bucket(s3Bucket)
                        .key(s3ObjectKey)
                        .tagging(Tagging.builder()
                                .tagSet(Tag.builder().key("nexus-status").value("DUPLICATE_FILE_REJECTED").build())
                                .build())
                        .build());
            } catch (RuntimeException ignored) {
                // Tagging is best-effort metadata enrichment
            }
            jobCtx.put(CTX_DUPLICATE_REJECTED, true);
            chunkContext.getStepContext().getStepExecution().setExitStatus(DUPLICATE_REJECTED_EXIT);
            return RepeatStatus.FINISHED;
        }
    }
}
