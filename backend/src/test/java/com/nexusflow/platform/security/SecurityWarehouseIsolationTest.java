package com.nexusflow.platform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexusflow.platform.common.exception.GlobalExceptionHandler;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class SecurityWarehouseIsolationTest {

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        WarehouseContext.clear();
    }

    @Test
    void jwtAuthenticationConverterExtractsRolesAndWarehouses() {
        Jwt jwt = new Jwt("tok", Instant.now(), Instant.now().plusSeconds(300),
                Map.of("alg", "HS256"),
                Map.of("sub", "ops@nexus.io",
                        "roles", List.of("OPS_ANALYST", "WAREHOUSE_MANAGER"),
                        "authorized_warehouses", List.of(101, 104)));

        var token = new JwtAuthenticationConverter().convert(jwt);
        assertThat(token).isNotNull();
        assertThat(token.getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("ROLE_OPS_ANALYST", "ROLE_WAREHOUSE_MANAGER");
        assertThat(JwtAuthenticationConverter.extractAuthorizedWarehouses(jwt)).containsExactlyInAnyOrder(101L, 104L);
    }

    @Test
    void warehouseFilterRejectsUnauthorizedWarehouseWith403() throws Exception {
        WarehouseAuthorizationManager filter = createFilter();
        setAuth(List.of(101L));

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/orders");
        req.addHeader("X-Warehouse-Id", "202");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(403);
        assertThat(res.getContentAsString()).contains("WAREHOUSE_ACCESS_DENIED");
        assertThat(WarehouseContext.get()).isNull();
    }

    @Test
    void warehouseFilterAlwaysClearsThreadLocalOnException() {
        WarehouseAuthorizationManager filter = createFilter();
        setAuth(List.of(101L));

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/orders");
        req.addHeader("X-Warehouse-Id", "101");
        MockHttpServletResponse res = new MockHttpServletResponse();

        FilterChain throwingChain = (r, s) -> {
            assertThat(WarehouseContext.requireWarehouseId()).isEqualTo(101L);
            throw new RuntimeException("boom");
        };

        assertThatThrownBy(() -> filter.doFilter(req, res, throwingChain))
                .isInstanceOf(RuntimeException.class);
        assertThat(WarehouseContext.get()).isNull();
    }

    private WarehouseAuthorizationManager createFilter() {
        @SuppressWarnings("unchecked")
        ObjectProvider<io.micrometer.tracing.Tracer> empty = mock(ObjectProvider.class);
        return new WarehouseAuthorizationManager(new GlobalExceptionHandler(empty), new ObjectMapper());
    }

    private void setAuth(List<Long> warehouses) {
        Jwt jwt = new Jwt("tok", Instant.now(), Instant.now().plusSeconds(300),
                Map.of("alg", "HS256"),
                Map.of("sub", "ops@nexus.io", "authorized_warehouses", warehouses));
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
    }
}
