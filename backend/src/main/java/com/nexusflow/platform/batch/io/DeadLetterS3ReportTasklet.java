package com.nexusflow.platform.batch.io;

import com.nexusflow.platform.batch.guard.Sha256DuplicateFileTasklet;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

@Component
@StepScope
public class DeadLetterS3ReportTasklet implements Tasklet {

    public static final String CTX_DEAD_LETTER_KEY = "deadLetterS3Key";

    private record SkippedRow(int lineNumber, String errorCode, String diagnosticMessage, String rawCsvRow) {}

    private final S3Client s3Client;
    private final JdbcTemplate jdbcTemplate;
    private final Long warehouseId;
    private final String deadLetterBucket;

    public DeadLetterS3ReportTasklet(
            S3Client s3Client,
            JdbcTemplate jdbcTemplate,
            @Value("#{jobParameters['warehouseId']}") Long warehouseId,
            @Value("${nexusflow.aws.s3.deadletter-bucket:nexusflow-deadletter-local}") String deadLetterBucket) {
        this.s3Client = s3Client;
        this.jdbcTemplate = jdbcTemplate;
        this.warehouseId = warehouseId;
        this.deadLetterBucket = deadLetterBucket;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        StepExecution thisStep = chunkContext.getStepContext().getStepExecution();
        long jobExecutionId = thisStep.getJobExecutionId();
        ExecutionContext jobCtx = thisStep.getJobExecution().getExecutionContext();
        long registryId = jobCtx.getLong(Sha256DuplicateFileTasklet.CTX_REGISTRY_ID);

        int readCount = 0;
        int writeCount = 0;
        for (StepExecution stepExec : thisStep.getJobExecution().getStepExecutions()) {
            if ("ingestSupplierCsvChunkStep".equals(stepExec.getStepName())) {
                readCount = (int) stepExec.getReadCount();
                writeCount = (int) stepExec.getWriteCount();
            }
        }

        List<SkippedRow> skippedRows = jdbcTemplate.query("""
                SELECT line_number, error_code, diagnostic_message, raw_csv_row
                FROM batch_skipped_rows
                WHERE job_execution_id = ?
                ORDER BY line_number ASC
                """,
                (rs, rn) -> new SkippedRow(
                        rs.getInt("line_number"),
                        rs.getString("error_code"),
                        rs.getString("diagnostic_message"),
                        rs.getString("raw_csv_row")),
                jobExecutionId);

        if (skippedRows.isEmpty()) {
            jdbcTemplate.update("""
                    UPDATE batch_file_registry
                    SET status = 'COMPLETED', total_rows = ?, valid_rows = ?, skipped_rows = 0
                    WHERE id = ?
                    """, readCount, writeCount, registryId);
            return RepeatStatus.FINISHED;
        }

        StringBuilder csv = new StringBuilder("line_number,error_code,diagnostic_message,raw_csv_row\n");
        for (SkippedRow row : skippedRows) {
            csv.append(row.lineNumber()).append(',')
                    .append(escapeCsv(row.errorCode())).append(',')
                    .append(escapeCsv(row.diagnosticMessage())).append(',')
                    .append(escapeCsv(row.rawCsvRow())).append('\n');
        }

        String objectKey = "warehouse-" + warehouseId + "/" + LocalDate.now() + "/" + jobExecutionId + "-deadletter.csv";
        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(deadLetterBucket)
                        .key(objectKey)
                        .contentType("text/csv")
                        .build(),
                RequestBody.fromString(csv.toString(), StandardCharsets.UTF_8));

        jdbcTemplate.update("""
                UPDATE batch_file_registry
                SET status = 'COMPLETED_WITH_SKIPS',
                    total_rows = ?,
                    valid_rows = ?,
                    skipped_rows = ?,
                    dead_letter_s3_key = ?
                WHERE id = ?
                """, readCount, writeCount, skippedRows.size(), objectKey, registryId);

        jobCtx.putString(CTX_DEAD_LETTER_KEY, objectKey);
        return RepeatStatus.FINISHED;
    }

    private String escapeCsv(String value) {
        if (value == null) {
            return "\"\"";
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
