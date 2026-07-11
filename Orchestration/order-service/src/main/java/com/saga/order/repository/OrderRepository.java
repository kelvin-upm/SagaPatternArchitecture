package com.saga.order.repository;

import com.saga.order.domain.Order;
import com.saga.order.domain.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {
    int countByStatusNotInAndCreatedAtBefore(Collection<OrderStatus> statuses, LocalDateTime cutoff);
}
