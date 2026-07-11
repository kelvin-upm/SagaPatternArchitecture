package com.saga.order.activity;

import com.saga.order.domain.OrderStatus;
import com.saga.order.domain.SagaState;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface OrderActivity {

    @ActivityMethod
    void updateSagaState(String orderId, SagaState state);

    @ActivityMethod
    void updateOrderAndSaga(String orderId, OrderStatus orderStatus, SagaState sagaState);

    @ActivityMethod
    void savePaymentId(String orderId, String paymentId);

    @ActivityMethod
    void saveReservationId(String orderId, String reservationId);

    @ActivityMethod
    void markSagaFailed(String orderId, String failureReason);

    @ActivityMethod
    void startSaga(String orderId);

    @ActivityMethod
    void savePaymentResult(String orderId, String paymentId);

    @ActivityMethod
    void saveInventoryResult(String orderId, String reservationId);
}
