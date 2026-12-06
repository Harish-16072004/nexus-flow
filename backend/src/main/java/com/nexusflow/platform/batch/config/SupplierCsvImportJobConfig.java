package com.nexusflow.platform.batch.config;

import com.nexusflow.platform.batch.guard.Sha256DuplicateFileTasklet;
import com.nexusflow.platform.batch.io.DeadLetterS3ReportTasklet;
import com.nexusflow.platform.batch.io.S3StreamingCsvItemReader;
import com.nexusflow.platform.batch.processor.BatchLedgerItemWriter;
import com.nexusflow.platform.batch.processor.SupplierCsvRowValidationException;
import com.nexusflow.platform.batch.processor.SupplierInventoryRowValidator;
import com.nexusflow.platform.batch.processor.SupplierSkipListener;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class SupplierCsvImportJobConfig {

    @Bean
    public Step sha256GuardStep(JobRepository jobRepository,
                                PlatformTransactionManager transactionManager,
                                Sha256DuplicateFileTasklet tasklet) {
        return new StepBuilder("sha256GuardStep", jobRepository)
                .tasklet(tasklet, transactionManager)
                .build();
    }

    @Bean
    public Step ingestSupplierCsvChunkStep(JobRepository jobRepository,
                                           PlatformTransactionManager transactionManager,
                                           S3StreamingCsvItemReader reader,
                                           SupplierInventoryRowValidator validator,
                                           BatchLedgerItemWriter writer,
                                           SupplierSkipListener skipListener) {
        return new StepBuilder("ingestSupplierCsvChunkStep", jobRepository)
                .<S3StreamingCsvItemReader.RawCsvLine, SupplierInventoryRowValidator.ValidatedSupplierRow>chunk(500, transactionManager)
                .reader(reader)
                .processor(validator)
                .writer(writer)
                .faultTolerant()
                .skip(SupplierCsvRowValidationException.class)
                .skipLimit(5000)
                .listener(skipListener)
                .build();
    }

    @Bean
    public Step deadLetterS3ReportStep(JobRepository jobRepository,
                                       PlatformTransactionManager transactionManager,
                                       DeadLetterS3ReportTasklet tasklet) {
        return new StepBuilder("deadLetterS3ReportStep", jobRepository)
                .tasklet(tasklet, transactionManager)
                .build();
    }

    @Bean
    public Job supplierCsvImportJob(JobRepository jobRepository,
                                    Step sha256GuardStep,
                                    Step ingestSupplierCsvChunkStep,
                                    Step deadLetterS3ReportStep,
                                    JdbcTemplate jdbcTemplate) {
        JobExecutionListener failureRegistryUpdater = new JobExecutionListener() {
            @Override
            public void afterJob(JobExecution jobExecution) {
                if (jobExecution.getStatus() == BatchStatus.FAILED
                        && jobExecution.getExecutionContext().containsKey(Sha256DuplicateFileTasklet.CTX_REGISTRY_ID)) {
                    long registryId = jobExecution.getExecutionContext().getLong(Sha256DuplicateFileTasklet.CTX_REGISTRY_ID);
                    jdbcTemplate.update("UPDATE batch_file_registry SET status = 'FAILED' WHERE id = ?", registryId);
                }
            }
        };

        return new JobBuilder("supplierCsvImportJob", jobRepository)
                .listener(failureRegistryUpdater)
                .start(sha256GuardStep)
                    .on("DUPLICATE_FILE_REJECTED").end()
                .from(sha256GuardStep)
                    .on("*").to(ingestSupplierCsvChunkStep)
                    .next(deadLetterS3ReportStep)
                .end()
                .build();
    }
}
