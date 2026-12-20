package com.github.ashez2000.bookstore.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record ServiceTokenRequest(@NotBlank String clientId, @NotBlank String clientSecret) {
}
