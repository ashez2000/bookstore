package com.github.ashez2000.bookstore.books.service;

import com.github.ashez2000.bookstore.books.dto.CreateBookDto;
import com.github.ashez2000.bookstore.books.entity.Book;
import com.github.ashez2000.bookstore.books.repository.BookRepository;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@AllArgsConstructor
public class BookService {

    private BookRepository bookRepository;

    public List<Book> getBooks() {
        return bookRepository.findAll();
    }

    public Optional<Book> getBook(Long id) {
        return bookRepository.findById(id);
    }

    public Book createBook(CreateBookDto dto) {
        var book = new Book();
        book.setIsbn(dto.getIsbn());
        book.setTitle(dto.getTitle());
        book.setDescription(dto.getDescription());
        book.setAuthor(dto.getAuthor());
        book.setPrice(dto.getPrice());
        book.setCurrency(dto.getCurrency());
        book.setStock(dto.getStock());
        return bookRepository.save(book);
    }

    public void deleteBook(Long id) {
        bookRepository.deleteById(id);
    }
}
