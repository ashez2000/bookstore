package com.github.ashez2000.bookstore.auth.service;

import com.github.ashez2000.bookstore.auth.dto.LoginRequest;
import com.github.ashez2000.bookstore.auth.dto.RegisterRequest;
import com.github.ashez2000.bookstore.auth.dto.ServiceTokenRequest;
import com.github.ashez2000.bookstore.auth.dto.TokenResponse;
import com.github.ashez2000.bookstore.auth.dto.UserResponse;
import com.github.ashez2000.bookstore.auth.entity.User;
import com.github.ashez2000.bookstore.auth.repository.UserRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {


    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    @Value("${app.service-client.id}")
    private String serviceClientId;
    @Value("${app.service-client.secret}")
    private String serviceClientSecret;

    // Real BCrypt hash of a random value, compared against when the email is unknown.
    private String dummyHash;

    @PostConstruct
    void init() {
        dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public UserResponse register(RegisterRequest request) {
        // BCrypt only uses the first 72 bytes, so multi-byte passwords may exceed the limit.
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password is too long");
        }
        var email = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.findByEmail(email).isPresent()) {
            throw emailTaken();
        }
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setCreatedAt(Instant.now());
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Concurrent registration of the same email: the unique constraint decides.
            throw emailTaken();
        }
        return new UserResponse(user.getId(), user.getEmail());
    }

    public TokenResponse login(LoginRequest request) {
        var email = request.email().trim().toLowerCase(Locale.ROOT);
        var user = userRepository.findByEmail(email).orElse(null);
        // Always run one BCrypt check so an unknown email takes as long as a wrong password.
        var hash = user != null ? user.getPasswordHash() : dummyHash;
        boolean ok = passwordEncoder.matches(request.password(), hash);
        if (user == null || !ok) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        return tokenService.issue(user);
    }

    /** Client credentials for the one internal client (orders). Compares both values in constant time. */
    public TokenResponse serviceToken(ServiceTokenRequest request) {
        boolean idOk = MessageDigest.isEqual(bytes(request.clientId()), bytes(serviceClientId));
        boolean secretOk = MessageDigest.isEqual(bytes(request.clientSecret()), bytes(serviceClientSecret));
        if (!idOk || !secretOk) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid client credentials");
        }
        return tokenService.issueService(serviceClientId);
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static ResponseStatusException emailTaken() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
    }
}
