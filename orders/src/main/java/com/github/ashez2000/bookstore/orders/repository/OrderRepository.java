package com.github.ashez2000.bookstore.orders.repository;

import com.github.ashez2000.bookstore.orders.entity.Order;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, Long> {
}
