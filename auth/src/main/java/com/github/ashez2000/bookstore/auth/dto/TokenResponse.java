package com.github.ashez2000.bookstore.auth.dto;

/** {@code expiresIn} is in seconds. */
public record TokenResponse(String accessToken, long expiresIn) {
}
