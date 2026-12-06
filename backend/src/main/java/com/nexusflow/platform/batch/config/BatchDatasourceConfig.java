package com.nexusflow.platform.batch.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

@Configuration
public class BatchDatasourceConfig {

    @Bean
    public S3Client s3Client(
            @Value("${nexusflow.aws.region:ap-south-1}") String region,
            @Value("${nexusflow.aws.s3.endpoint-override:}") String endpointOverride,
            @Value("${nexusflow.aws.s3.path-style-access:true}") boolean pathStyleAccess,
            @Value("${nexusflow.aws.s3.access-key:}") String accessKey,
            @Value("${nexusflow.aws.s3.secret-key:}") String secretKey) {
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(region))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(pathStyleAccess).build())
                .credentialsProvider(resolveCredentials(endpointOverride, accessKey, secretKey));
        if (endpointOverride != null && !endpointOverride.isBlank()) {
            builder.endpointOverride(URI.create(endpointOverride));
        }
        return builder.build();
    }

    @Bean
    public S3Presigner s3Presigner(
            @Value("${nexusflow.aws.region:ap-south-1}") String region,
            @Value("${nexusflow.aws.s3.endpoint-override:}") String endpointOverride,
            @Value("${nexusflow.aws.s3.path-style-access:true}") boolean pathStyleAccess,
            @Value("${nexusflow.aws.s3.access-key:}") String accessKey,
            @Value("${nexusflow.aws.s3.secret-key:}") String secretKey) {
        S3Presigner.Builder builder = S3Presigner.builder()
                .region(Region.of(region))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(pathStyleAccess).build())
                .credentialsProvider(resolveCredentials(endpointOverride, accessKey, secretKey));
        if (endpointOverride != null && !endpointOverride.isBlank()) {
            builder.endpointOverride(URI.create(endpointOverride));
        }
        return builder.build();
    }

    private AwsCredentialsProvider resolveCredentials(String endpointOverride, String accessKey, String secretKey) {
        if (accessKey != null && !accessKey.isBlank() && secretKey != null && !secretKey.isBlank()) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
        }
        if (endpointOverride != null && !endpointOverride.isBlank()) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local"));
        }
        return DefaultCredentialsProvider.create();
    }
}
