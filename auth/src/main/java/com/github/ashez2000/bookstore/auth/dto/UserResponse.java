package com.github.ashez2000.bookstore.auth.dto;

import java.util.UUID;

public record UserResponse(UUID id, String email) {
}
