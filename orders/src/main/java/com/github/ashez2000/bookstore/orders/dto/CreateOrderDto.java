package com.github.ashez2000.bookstore.orders.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CreateOrderDto {

    @NotNull
    private Long bookId;

    @NotBlank
    private String pin;
}
