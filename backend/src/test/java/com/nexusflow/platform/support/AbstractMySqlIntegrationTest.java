package com.nexusflow.platform.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AbstractMySqlIntegrationTest {

    @SuppressWarnings("resource")
    protected static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("nexusflow")
            .withUsername("root")
            .withPassword("root_pw")
            .withCommand(
                    "--character-set-server=utf8mb4",
                    "--collation-server=utf8mb4_0900_ai_ci",
                    "--transaction-isolation=READ-COMMITTED",
                    "--log-bin-trust-function-creators=1",
                    "--max-connections=300"
            )
            .withInitScript("db/test-init-mysql.sql");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void registerMySqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl() + "?useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true");
        registry.add("spring.datasource.username", () -> "nexus_app");
        registry.add("spring.datasource.password", () -> "local_dev_pw");
        registry.add("nexusflow.datasource.ai-readonly.url", () -> MYSQL.getJdbcUrl() + "?useSSL=false&allowPublicKeyRetrieval=true");
        registry.add("nexusflow.datasource.ai-readonly.username", () -> "nexus_ai_ro");
        registry.add("nexusflow.datasource.ai-readonly.password", () -> "local_ro_pw");
        registry.add("spring.datasource.hikari.connection-timeout", () -> "15000");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "35");
    }
}
