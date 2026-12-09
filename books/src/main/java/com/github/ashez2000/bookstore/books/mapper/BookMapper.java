package com.github.ashez2000.bookstore.books.mapper;

import com.github.ashez2000.bookstore.books.dto.BookDto;
import com.github.ashez2000.bookstore.books.entity.Book;

public class BookMapper {
    public static BookDto toBookDto(Book b) {
        var d = new BookDto();
        d.setId(b.getId());
        d.setIsbn(b.getIsbn());
        d.setPrice(b.getPrice());
        d.setCurrency(b.getCurrency());
        d.setTitle(b.getTitle());
        d.setDescription(b.getDescription());
        d.setAuthor(b.getAuthor());
        d.setStock(b.getStock());
        return d;
    }
}
