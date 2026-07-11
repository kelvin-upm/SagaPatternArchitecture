package com.saga.order.service;

import com.saga.order.domain.*;
import com.saga.order.dto.*;
import com.saga.order.repository.OrderRepository;
import com.saga.order.repository.SagaExecutionRepository;
import com.saga.order.workflow.SagaWorkflow;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Order business logic — creates orders and delegates saga coordination
 * entirely to Temporal workflows.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final SagaExecutionRepository sagaExecutionRepository;
    private final WorkflowClient workflowClient;

    public OrderResponse createOrder(CreateOrderRequest request) {
        BigDecimal total = request.items().stream()
                .map(i -> i.price().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<OrderItem> items = request.items().stream()
                .map(i -> OrderItem.builder()
                        .productId(i.productId())
                        .productName(i.productName())
                        .quantity(i.quantity())
                        .price(i.price())
                        .build())
                .toList();

        Order order = Order.builder()
                .customerId(request.customerId())
                .totalAmount(total)
                .status(OrderStatus.PAYMENT_PROCESSING)
                .items(items)
                .build();
        order = orderRepository.save(order);
        log.info("[ORDER-SERVICE] Order {} created for customer '{}'", order.getId(), order.getCustomerId());

        // Map items to WorkflowItems
        List<SagaWorkflow.WorkflowItem> wItems = order.getItems().stream()
                .map(i -> new SagaWorkflow.WorkflowItem(
                        i.getProductId(), i.getProductName(), i.getQuantity(), i.getPrice()))
                .toList();

        // Start Saga Workflow in Temporal asynchronously
        SagaWorkflow workflow = workflowClient.newWorkflowStub(
                SagaWorkflow.class,
                WorkflowOptions.newBuilder()
                        .setTaskQueue("order-task-queue")
                        .setWorkflowId(order.getId().toString())
                        .build());

        WorkflowClient.start(workflow::executeSaga, order.getId().toString(), order.getCustomerId(), total, wItems);

        return OrderResponse.from(order, SagaState.STARTED);
    }

    public OrderResponse getOrder(UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NoSuchElementException("Order not found: " + orderId));
        SagaExecution saga = sagaExecutionRepository.findByOrderId(orderId)
                .orElseThrow(() -> new NoSuchElementException("Saga not found for order: " + orderId));
        return OrderResponse.from(order, saga.getState());
    }

    public List<OrderResponse> getAllOrders() {
        return orderRepository.findAll().stream()
                .map(order -> {
                    SagaState state = sagaExecutionRepository.findByOrderId(order.getId())
                            .map(SagaExecution::getState)
                            .orElse(SagaState.STARTED);
                    return OrderResponse.from(order, state);
                })
                .toList();
    }
}
