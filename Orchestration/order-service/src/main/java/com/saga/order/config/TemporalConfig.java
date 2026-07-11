package com.saga.order.config;

import com.saga.order.activity.OrderActivity;
import com.saga.order.workflow.SagaWorkflowImpl;
import io.temporal.client.WorkflowClient;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import io.temporal.worker.WorkerOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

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
    public WorkerFactory workerFactory(WorkflowClient client, OrderActivity orderActivity) {
        factory = WorkerFactory.newInstance(client);

        // Tune concurrency: allow up to 128 concurrent workflow tasks and 80 concurrent activities
        // to match the Hikari DB connection pool size (80) and prevent saturation under 30 RPS load.
        WorkerOptions workerOptions = WorkerOptions.newBuilder()
                .setMaxConcurrentWorkflowTaskExecutionSize(128)
                .setMaxConcurrentActivityExecutionSize(80)
                .build();

        Worker worker = factory.newWorker("order-task-queue", workerOptions);
        worker.registerWorkflowImplementationTypes(SagaWorkflowImpl.class);
        worker.registerActivitiesImplementations(orderActivity);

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
