package com.github.ashez2000.bookstore.orders.service;

import com.github.ashez2000.bookstore.orders.dto.CreateOrderDto;
import com.github.ashez2000.bookstore.orders.entity.Order;
import com.github.ashez2000.bookstore.orders.entity.OrderStatus;
import com.github.ashez2000.bookstore.orders.repository.OrderRepository;
import com.github.ashez2000.bookstore.orders.saga.OrderSaga;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderSaga orderSaga;

    public List<Order> getOrders() {
        return orderRepository.findAll();
    }

    public Optional<Order> getOrder(Long id) {
        return orderRepository.findById(id);
    }

    /** Creates the order and runs the saga to completion. Returns the order in its final status. */
    public Order createOrder(CreateOrderDto dto, UUID userId) {
        var order = new Order();
        order.setUserId(userId);
        order.setBookId(dto.getBookId());
        order.setPaymentPin(dto.getPin());
        order.setStatus(OrderStatus.PENDING);
        order = orderRepository.save(order);

        orderSaga.start(order);

        return orderRepository.findById(order.getId()).orElseThrow();
    }
}
