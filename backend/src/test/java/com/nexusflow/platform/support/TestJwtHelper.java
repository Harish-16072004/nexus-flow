package com.nexusflow.platform.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

public final class TestJwtHelper {

    private TestJwtHelper() {}

    public static SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor bearer(
            String subject, List<Long> authorizedWarehouses, String... roles) {
        GrantedAuthority[] authorities = Arrays.stream(roles)
                .map(r -> r.startsWith("ROLE_") ? r : "ROLE_" + r)
                .map(SimpleGrantedAuthority::new)
                .toArray(GrantedAuthority[]::new);

        return SecurityMockMvcRequestPostProcessors.jwt()
                .jwt(j -> j.subject(subject)
                        .claim("roles", List.of(roles))
                        .claim("authorized_warehouses", authorizedWarehouses))
                .authorities(authorities);
    }

    public static String signHs256(SecretKey secretKey, String subject, List<Long> authorizedWarehouses, String... roles) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .subject(subject)
                    .issueTime(new Date())
                    .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
                    .claim("roles", List.of(roles))
                    .claim("authorized_warehouses", authorizedWarehouses)
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(secretKey));
            return jwt.serialize();
        } catch (JOSEException ex) {
            throw new IllegalStateException("Failed to sign test JWT", ex);
        }
    }
}
