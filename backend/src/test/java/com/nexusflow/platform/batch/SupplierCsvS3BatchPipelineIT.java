package com.nexusflow.platform.batch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexusflow.platform.support.AbstractMySqlIntegrationTest;
import com.nexusflow.platform.support.TestJwtHelper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class SupplierCsvS3BatchPipelineIT extends AbstractMySqlIntegrationTest {

    private static final String INBOUND_BUCKET = "nexusflow-inbound-local";
    private static final String DEADLETTER_BUCKET = "nexusflow-deadletter-local";

    @SuppressWarnings("resource")
    static final LocalStackContainer LOCALSTACK = new LocalStackContainer(
            DockerImageName.parse("localstack/localstack:3.8"))
            .withServices(LocalStackContainer.Service.S3);

    static {
        LOCALSTACK.start();
    }

    @DynamicPropertySource
    static void registerS3Properties(DynamicPropertyRegistry registry) {
        registry.add("nexusflow.aws.region", LOCALSTACK::getRegion);
        registry.add("nexusflow.aws.s3.endpoint-override",
                () -> LOCALSTACK.getEndpointOverride(LocalStackContainer.Service.S3).toString());
        registry.add("nexusflow.aws.s3.path-style-access", () -> "true");
        registry.add("nexusflow.aws.s3.access-key", LOCALSTACK::getAccessKey);
        registry.add("nexusflow.aws.s3.secret-key", LOCALSTACK::getSecretKey);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private S3Client s3Client;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Long warehouseId;
    private String warehouseCode;
    private String supplierCode;
    private Long sku1Id;
    private String sku1Code;
    private Long sku2Id;
    private String sku2Code;

    @BeforeAll
    static void createBuckets() {
        try (S3Client client = S3Client.builder()
                .region(Region.of(LOCALSTACK.getRegion()))
                .endpointOverride(LOCALSTACK.getEndpointOverride(LocalStackContainer.Service.S3))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey())))
                .build()) {
            client.createBucket(CreateBucketRequest.builder().bucket(INBOUND_BUCKET).build());
            client.createBucket(CreateBucketRequest.builder().bucket(DEADLETTER_BUCKET).build());
        }
    }

    @BeforeEach
    void seedCatalog() {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        warehouseCode = "WH-" + suffix;
        jdbcTemplate.update("INSERT INTO warehouses (warehouse_code, name, region) VALUES (?, ?, ?)",
                warehouseCode, "Batch DC", "ap-south-1");
        warehouseId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        supplierCode = "SUP-" + suffix;
        jdbcTemplate.update("INSERT INTO suppliers (supplier_code, name) VALUES (?, ?)",
                supplierCode, "Batch Supplier");

        sku1Code = "SKU1-" + suffix;
        jdbcTemplate.update("INSERT INTO skus (sku_code, name) VALUES (?, ?)", sku1Code, "Item One");
        sku1Id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        sku2Code = "SKU2-" + suffix;
        jdbcTemplate.update("INSERT INTO skus (sku_code, name) VALUES (?, ?)", sku2Code, "Item Two");
        sku2Id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Test
    void ingestsValidFileHandlesPartialSkipsDeadLettersRejectsDuplicatesAndRetriesFailed() throws Exception {
        // 1. Valid CSV ingestion
        String validCsv = String.join("\n",
                "supplier_code,sku_code,warehouse_code,delta_qty,unit_cost,lot_expiry",
                supplierCode + "," + sku1Code + "," + warehouseCode + ",25,12.50,2027-01-15",
                supplierCode + "," + sku2Code + "," + warehouseCode + ",15,30.00,"
        ) + "\n";
        String validKey = "warehouse-" + warehouseId + "/valid-" + UUID.randomUUID() + ".csv";
        uploadCsv(validKey, validCsv);

        mockMvc.perform(post("/api/v1/batch/supplier-imports/trigger")
                        .with(TestJwtHelper.bearer("wh-mgr", List.of(warehouseId), "WAREHOUSE_MANAGER"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"s3ObjectKey\":\"" + validKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.totalRows").value(2))
                .andExpect(jsonPath("$.validRows").value(2))
                .andExpect(jsonPath("$.skippedRows").value(0));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT on_hand_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, sku1Id)).isEqualTo(25);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT on_hand_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, sku2Id)).isEqualTo(15);

        // 2. Partial-fault CSV: 2 valid + 2 invalid -> COMPLETED_WITH_SKIPS + dead-letter S3 upload + presigned URL
        String partialCsv = String.join("\n",
                "supplier_code,sku_code,warehouse_code,delta_qty,unit_cost,lot_expiry",
                supplierCode + "," + sku1Code + "," + warehouseCode + ",10,12.50,2027-02-01",
                supplierCode + "," + sku1Code + "," + warehouseCode + ",-5,12.50,2027-02-01",
                supplierCode + "," + sku2Code + "," + warehouseCode + ",NOT_INT,12.50,2027-02-01",
                supplierCode + "," + sku2Code + "," + warehouseCode + ",5,12.50,2027-02-01"
        ) + "\n";
        String partialKey = "warehouse-" + warehouseId + "/partial-" + UUID.randomUUID() + ".csv";
        uploadCsv(partialKey, partialCsv);

        MvcResult partialRes = mockMvc.perform(post("/api/v1/batch/supplier-imports/trigger")
                        .with(TestJwtHelper.bearer("wh-mgr", List.of(warehouseId), "WAREHOUSE_MANAGER"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"s3ObjectKey\":\"" + partialKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED_WITH_SKIPS"))
                .andExpect(jsonPath("$.totalRows").value(4))
                .andExpect(jsonPath("$.validRows").value(2))
                .andExpect(jsonPath("$.skippedRows").value(2))
                .andReturn();

        JsonNode partialJson = objectMapper.readTree(partialRes.getResponse().getContentAsString());
        long partialRegistryId = partialJson.get("registryId").asLong();
        String deadLetterKey = partialJson.get("deadLetterS3Key").asText();
        assertThat(deadLetterKey).isNotBlank();

        // Verify balances incremented only for valid rows
        assertThat(jdbcTemplate.queryForObject(
                "SELECT on_hand_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, sku1Id)).isEqualTo(35);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT on_hand_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, sku2Id)).isEqualTo(20);

        // Verify dead-letter CSV stored in S3 & downloadable via presigned URL
        String deadLetterContent = s3Client.getObjectAsBytes(GetObjectRequest.builder()
                .bucket(DEADLETTER_BUCKET)
                .key(deadLetterKey)
                .build()).asUtf8String();
        assertThat(deadLetterContent).contains("NON_POSITIVE_DELTA_QTY").contains("INVALID_DELTA_QTY");

        MvcResult urlRes = mockMvc.perform(get("/api/v1/batch/supplier-imports/" + partialRegistryId + "/dead-letter-url")
                        .with(TestJwtHelper.bearer("analyst", List.of(warehouseId), "OPS_ANALYST"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId)))
                .andExpect(status().isOk())
                .andReturn();
        String presignedUrl = objectMapper.readTree(urlRes.getResponse().getContentAsString())
                .get("presignedUrl").asText();
        HttpResponse<String> downloaded = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder().uri(URI.create(presignedUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(downloaded.statusCode()).isEqualTo(200);
        assertThat(downloaded.body()).contains("NON_POSITIVE_DELTA_QTY");

        // 3. Duplicate file rejection (same content SHA-256)
        mockMvc.perform(post("/api/v1/batch/supplier-imports/trigger")
                        .with(TestJwtHelper.bearer("wh-mgr", List.of(warehouseId), "WAREHOUSE_MANAGER"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"s3ObjectKey\":\"" + partialKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED_DUPLICATE"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT on_hand_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, sku1Id)).isEqualTo(35);

        // 4. Retry allowed after FAILED run
        String retryCsv = "supplier_code,sku_code,warehouse_code,delta_qty,unit_cost,lot_expiry\n"
                + supplierCode + "," + sku1Code + "," + warehouseCode + ",7,12.50,2027-03-01\n";
        String retrySha = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(retryCsv.getBytes(StandardCharsets.UTF_8)));
        String retryKey = "warehouse-" + warehouseId + "/retry-" + UUID.randomUUID() + ".csv";
        uploadCsv(retryKey, retryCsv);

        jdbcTemplate.update("""
                INSERT INTO batch_file_registry
                (warehouse_id, s3_bucket, s3_object_key, file_sha256, status)
                VALUES (?, ?, ?, ?, 'FAILED')
                """, warehouseId, INBOUND_BUCKET, retryKey, retrySha);

        mockMvc.perform(post("/api/v1/batch/supplier-imports/trigger")
                        .with(TestJwtHelper.bearer("wh-mgr", List.of(warehouseId), "WAREHOUSE_MANAGER"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"s3ObjectKey\":\"" + retryKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.validRows").value(1));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT on_hand_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, sku1Id)).isEqualTo(42);
    }

    private void uploadCsv(String key, String content) {
        s3Client.putObject(
                PutObjectRequest.builder().bucket(INBOUND_BUCKET).key(key).contentType("text/csv").build(),
                RequestBody.fromString(content, StandardCharsets.UTF_8));
    }
}
