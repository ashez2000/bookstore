package com.github.ashez2000.bookstore.books.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class BookDto {
    private Long id;
    private String isbn;
    private String title;
    private String description;
    private String author;
    private BigDecimal price;
    private String currency;
    private Integer stock;
}
