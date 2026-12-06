package com.nexusflow.platform.ai.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

@Configuration
public class ReadOnlyAiDatasourceConfig {

    private HikariDataSource aiReadOnlyDataSource;

    @Bean(name = "jdbcTemplate")
    @Primary
    public JdbcTemplate primaryJdbcTemplate(DataSource primaryDataSource) {
        return new JdbcTemplate(primaryDataSource);
    }

    @Bean(name = "aiReadOnlyJdbcTemplate")
    public JdbcTemplate aiReadOnlyJdbcTemplate(
            @Value("${nexusflow.datasource.ai-readonly.url}") String url,
            @Value("${nexusflow.datasource.ai-readonly.username:nexus_ai_ro}") String username,
            @Value("${nexusflow.datasource.ai-readonly.password:local_ro_pw}") String password,
            @Value("${nexusflow.datasource.ai-readonly.driver-class-name:com.mysql.cj.jdbc.Driver}") String driverClassName,
            @Value("${nexusflow.datasource.ai-readonly.hikari.maximum-pool-size:10}") int maxPoolSize,
            @Value("${nexusflow.datasource.ai-readonly.hikari.minimum-idle:2}") int minIdle,
            @Value("${nexusflow.datasource.ai-readonly.hikari.connection-timeout:2500}") long connectionTimeout) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("nexus-ai-ro-pool");
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setDriverClassName(driverClassName);
        config.setReadOnly(true);
        config.setMaximumPoolSize(maxPoolSize);
        config.setMinimumIdle(minIdle);
        config.setConnectionTimeout(connectionTimeout);
        this.aiReadOnlyDataSource = new HikariDataSource(config);
        return new JdbcTemplate(this.aiReadOnlyDataSource);
    }

    @PreDestroy
    public void closePool() {
        if (aiReadOnlyDataSource != null && !aiReadOnlyDataSource.isClosed()) {
            aiReadOnlyDataSource.close();
        }
    }
}
