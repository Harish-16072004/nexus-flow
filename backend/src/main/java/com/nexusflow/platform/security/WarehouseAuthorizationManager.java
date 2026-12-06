package com.nexusflow.platform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexusflow.platform.common.exception.GlobalExceptionHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class WarehouseAuthorizationManager extends OncePerRequestFilter {

    public static final String WAREHOUSE_HEADER = "X-Warehouse-Id";

    private final GlobalExceptionHandler exceptionHandler;
    private final ObjectMapper objectMapper;

    public WarehouseAuthorizationManager(GlobalExceptionHandler exceptionHandler, ObjectMapper objectMapper) {
        this.exceptionHandler = exceptionHandler;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/v1/") || path.startsWith("/api/v1/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            filterChain.doFilter(request, response);
            return;
        }

        String headerValue = request.getHeader(WAREHOUSE_HEADER);
        if (headerValue == null || headerValue.isBlank()) {
            writeProblem(response, request, HttpStatus.BAD_REQUEST, "MISSING_WAREHOUSE_HEADER",
                    "Header X-Warehouse-Id is required for warehouse-scoped endpoints");
            return;
        }

        long requestedWarehouseId;
        try {
            requestedWarehouseId = Long.parseLong(headerValue.trim());
        } catch (NumberFormatException ex) {
            writeProblem(response, request, HttpStatus.BAD_REQUEST, "INVALID_WAREHOUSE_HEADER",
                    "Header X-Warehouse-Id must be a valid numeric warehouse ID");
            return;
        }

        Set<Long> authorizedWarehouses = resolveAuthorizedWarehouses(authentication);
        if (!authorizedWarehouses.contains(requestedWarehouseId)) {
            writeProblem(response, request, HttpStatus.FORBIDDEN, "WAREHOUSE_ACCESS_DENIED",
                    "Caller is not authorized to access warehouse " + requestedWarehouseId);
            return;
        }

        Set<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
                .collect(Collectors.toSet());

        WarehouseContext.set(new WarehouseContext.WarehouseContextData(
                authentication.getName(),
                requestedWarehouseId,
                authorizedWarehouses,
                roles
        ));

        try {
            filterChain.doFilter(request, response);
        } finally {
            WarehouseContext.clear();
        }
    }

    private Set<Long> resolveAuthorizedWarehouses(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            return JwtAuthenticationConverter.extractAuthorizedWarehouses(jwtAuth.getToken());
        }
        return Set.of();
    }

    private void writeProblem(HttpServletResponse response,
                              HttpServletRequest request,
                              HttpStatus status,
                              String errorCode,
                              String detail) throws IOException {
        ProblemDetail pd = exceptionHandler.buildProblemDetail(status, errorCode, detail, request);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), pd);
    }
}
