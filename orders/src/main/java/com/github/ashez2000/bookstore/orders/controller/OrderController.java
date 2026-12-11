package com.github.ashez2000.bookstore.orders.controller;

import com.github.ashez2000.bookstore.orders.dto.CreateOrderDto;
import com.github.ashez2000.bookstore.orders.entity.Order;
import com.github.ashez2000.bookstore.orders.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(path = "/api/orders", produces = {MediaType.APPLICATION_JSON_VALUE})
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @GetMapping
    ResponseEntity<List<Order>> getOrders() {
        return ResponseEntity.ok(orderService.getOrders());
    }

    @GetMapping("{id}")
    ResponseEntity<Order> getOrder(@PathVariable("id") Long id) {
        return ResponseEntity.of(orderService.getOrder(id));
    }

    @PostMapping
    ResponseEntity<Order> createOrder(@Valid @RequestBody CreateOrderDto data) {
        var order = orderService.createOrder(data);
        return ResponseEntity.status(HttpStatus.CREATED).body(order);
    }
}
