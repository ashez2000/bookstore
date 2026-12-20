package com.github.ashez2000.bookstore.auth.controller;

import com.github.ashez2000.bookstore.auth.dto.LoginRequest;
import com.github.ashez2000.bookstore.auth.dto.RegisterRequest;
import com.github.ashez2000.bookstore.auth.dto.ServiceTokenRequest;
import com.github.ashez2000.bookstore.auth.dto.TokenResponse;
import com.github.ashez2000.bookstore.auth.dto.UserResponse;
import com.github.ashez2000.bookstore.auth.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(path = "/api/auth", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /** Client credentials grant for internal services. */
    @PostMapping("/service-token")
    TokenResponse serviceToken(@Valid @RequestBody ServiceTokenRequest request) {
        return authService.serviceToken(request);
    }
}
