package com.github.ashez2000.bookstore.books.controller;

import com.github.ashez2000.bookstore.books.message.Messages.*;
import com.github.ashez2000.bookstore.books.service.ReservationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Thin REST wrapper over the saga command handlers. */
@RestController
@RequestMapping(path = "/api/reservations", produces = {MediaType.APPLICATION_JSON_VALUE})
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;

    @PostMapping
    public ResponseEntity<Reply> reserve(@RequestBody ReserveBook command) {
        var reply = reservationService.handle(command);
        var status = reply instanceof ReserveFailed ? HttpStatus.CONFLICT : HttpStatus.OK;
        return ResponseEntity.status(status).body(reply);
    }

    @PostMapping("/{orderId}/confirm")
    public ResponseEntity<Reply> confirm(@PathVariable Long orderId) {
        return ResponseEntity.ok(reservationService.handle(new ConfirmBook(orderId)));
    }

    @PostMapping("/{orderId}/release")
    public ResponseEntity<Reply> release(@PathVariable Long orderId) {
        return ResponseEntity.ok(reservationService.handle(new ReleaseBook(orderId)));
    }
}
