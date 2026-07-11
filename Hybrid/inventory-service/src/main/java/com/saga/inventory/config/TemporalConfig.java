package com.saga.inventory.config;

import com.saga.inventory.activity.InventoryActivity;
import io.temporal.client.WorkflowClient;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import io.temporal.worker.WorkerOptions;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Temporal configuration for the Inventory Service.
 *
 * <p>Mirrors the Orchestration pattern's {@code TemporalConfig} for the Inventory Service.
 * Registers the {@link InventoryActivity} implementation on the {@code inventory-task-queue}.
 */
@Configuration
public class TemporalConfig {

    @Value("${TEMPORAL_ADDRESS:localhost:7233}")
    private String temporalAddress;

    private WorkerFactory factory;

    @Bean
    public WorkflowServiceStubs workflowServiceStubs() {
        return WorkflowServiceStubs.newServiceStubs(
                WorkflowServiceStubsOptions.newBuilder()
                        .setTarget(temporalAddress)
                        .build());
    }

    @Bean
    public WorkflowClient workflowClient(WorkflowServiceStubs stubs) {
        return WorkflowClient.newInstance(stubs);
    }

    @Bean
    public WorkerFactory workerFactory(WorkflowClient client,
                                       InventoryActivity.InventoryActivityImpl inventoryActivity) {
        factory = WorkerFactory.newInstance(client);
        WorkerOptions options = WorkerOptions.newBuilder()
                .setMaxConcurrentActivityExecutionSize(50)
                .build();
        Worker worker = factory.newWorker("inventory-task-queue", options);
        worker.registerActivitiesImplementations(inventoryActivity);
        factory.start();
        return factory;
    }

    @PreDestroy
    public void shutdown() {
        if (factory != null) {
            factory.shutdown();
        }
    }
}
