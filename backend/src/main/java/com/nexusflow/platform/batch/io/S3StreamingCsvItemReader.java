package com.nexusflow.platform.batch.io;

import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@Component
@StepScope
public class S3StreamingCsvItemReader extends FlatFileItemReader<S3StreamingCsvItemReader.RawCsvLine> {

    public record RawCsvLine(int lineNumber, String rawLine) {}

    private final S3Client s3Client;
    private final String s3Bucket;
    private final String s3ObjectKey;

    public S3StreamingCsvItemReader(
            S3Client s3Client,
            @Value("#{jobParameters['s3Bucket']}") String s3Bucket,
            @Value("#{jobParameters['s3ObjectKey']}") String s3ObjectKey) {
        this.s3Client = s3Client;
        this.s3Bucket = s3Bucket;
        this.s3ObjectKey = s3ObjectKey;
        setName("s3StreamingCsvItemReader");
        setEncoding(StandardCharsets.UTF_8.name());
        setLinesToSkip(1);
        setLineMapper((line, lineNumber) -> new RawCsvLine(lineNumber, line));
    }

    @Override
    public void open(ExecutionContext executionContext) throws ItemStreamException {
        InputStream stream = s3Client.getObject(GetObjectRequest.builder()
                .bucket(s3Bucket)
                .key(s3ObjectKey)
                .build());
        setResource(new InputStreamResource(stream));
        super.open(executionContext);
    }
}
