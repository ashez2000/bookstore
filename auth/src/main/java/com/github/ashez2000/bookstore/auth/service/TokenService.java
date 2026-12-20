package com.github.ashez2000.bookstore.auth.service;

import com.github.ashez2000.bookstore.auth.dto.TokenResponse;
import com.github.ashez2000.bookstore.auth.entity.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class TokenService {

    private final JwtEncoder jwtEncoder;
    private final Duration ttl;
    private final Duration serviceTtl;

    public TokenService(JwtEncoder jwtEncoder,
                        @Value("${app.jwt.ttl}") Duration ttl,
                        @Value("${app.jwt.service-ttl}") Duration serviceTtl) {
        this.jwtEncoder = jwtEncoder;
        this.ttl = ttl;
        this.serviceTtl = serviceTtl;
    }

    public TokenResponse issue(User user) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .claim("roles", List.of("ROLE_" + user.getRole()))
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .build();
        return new TokenResponse(encode(claims), ttl.toSeconds());
    }

    /** Short-lived token for a service, for example {@code sub=orders}, {@code roles=[ROLE_SERVICE]}. */
    public TokenResponse issueService(String clientId) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .subject(clientId)
                .claim("roles", List.of("ROLE_SERVICE"))
                .issuedAt(now)
                .expiresAt(now.plus(serviceTtl))
                .build();
        return new TokenResponse(encode(claims), serviceTtl.toSeconds());
    }

    private String encode(JwtClaimsSet claims) {
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
