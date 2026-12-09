package com.github.ashez2000.bookstore.books.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class CreateBookDto {

    @NotBlank(message = "Isbn is required")
    @Size(max = 20, message = "Isbn must be at most 20 characters")
    private String isbn;

    @NotBlank(message = "Title is required")
    private String title;

    @NotBlank(message = "Description is required")
    private String description;

    @NotBlank(message = "Author is required")
    private String author;

    @NotNull(message = "Price is required")
    @DecimalMin(value = "0.01", message = "Price must be positive")
    @Digits(integer = 10, fraction = 2, message = "Price must have at most 2 decimals")
    private BigDecimal price;

    @Pattern(regexp = "[A-Z]{3}", message = "Currency must be a 3 letter code")
    private String currency = "INR";

    @PositiveOrZero(message = "Stock cannot be negative")
    private Integer stock = 10;
}
