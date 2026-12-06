package com.nexusflow.platform.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class JwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Set<GrantedAuthority> authorities = extractRoles(jwt).stream()
                .map(role -> role.startsWith("ROLE_") ? role : "ROLE_" + role)
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toSet());
        return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
    }

    public static Set<String> extractRoles(Jwt jwt) {
        Set<String> roles = new HashSet<>();
        addRoleClaim(roles, jwt.getClaim("roles"));
        Object realmAccess = jwt.getClaim("realm_access");
        if (realmAccess instanceof java.util.Map<?, ?> map) {
            addRoleClaim(roles, map.get("roles"));
        }
        Object scope = jwt.getClaim("scope");
        if (scope instanceof String scopeStr) {
            for (String token : scopeStr.split("\\s+")) {
                if (!token.isBlank()) {
                    roles.add(token.trim().toUpperCase());
                }
            }
        }
        return roles;
    }

    public static Set<Long> extractAuthorizedWarehouses(Jwt jwt) {
        Object claim = jwt.getClaim("authorized_warehouses");
        Set<Long> warehouses = new HashSet<>();
        if (claim instanceof Collection<?> col) {
            for (Object item : col) {
                if (item instanceof Number num) {
                    warehouses.add(num.longValue());
                } else if (item instanceof String str && !str.isBlank()) {
                    warehouses.add(Long.parseLong(str.trim()));
                }
            }
        }
        return Set.copyOf(warehouses);
    }

    private static void addRoleClaim(Set<String> roles, Object claim) {
        if (claim instanceof Collection<?> col) {
            for (Object item : col) {
                if (item != null) {
                    roles.add(item.toString().trim().toUpperCase());
                }
            }
        } else if (claim instanceof String str && !str.isBlank()) {
            for (String part : str.split("[,\\s]+")) {
                if (!part.isBlank()) {
                    roles.add(part.trim().toUpperCase());
                }
            }
        }
    }
}
