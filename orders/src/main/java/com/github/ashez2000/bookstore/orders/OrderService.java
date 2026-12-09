package com.github.ashez2000.bookstore.orders;

import com.github.ashez2000.bookstore.orders.dto.CreateOrderDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;

    public List<Order> getOrders() {
        return orderRepository.findAll();
    }

    public Optional<Order> getOrder(Long id) {
        return orderRepository.findById(id);
    }

    public Order createOrder(CreateOrderDto dto) {
        var order = new Order();
        order.setBookId(dto.getBookId());
        order.setPaymentPin(dto.getPin());
        order.setStatus(OrderStatus.PENDING);
        return orderRepository.save(order);
    }
}
