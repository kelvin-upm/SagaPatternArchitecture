package com.saga.orchestrator.config;

import com.saga.orchestrator.activity.KafkaPublishActivity;
import com.saga.orchestrator.workflow.FulfillmentWorkflowImpl;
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
 * Temporal configuration for the Saga Orchestrator.
 *
 * <p>Registers the {@link FulfillmentWorkflowImpl} on the {@code order-task-queue}.
 * {@link KafkaPublishActivity} is now a Local Activity — it executes in-process
 * on this worker, requiring no separate task-queue registration.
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
                                       KafkaPublishActivity.KafkaPublishActivityImpl kafkaPublishActivity) {
        factory = WorkerFactory.newInstance(client);

        WorkerOptions workerOptions = WorkerOptions.newBuilder()
                .setMaxConcurrentWorkflowTaskExecutionSize(128)
                .setMaxConcurrentActivityExecutionSize(256)
                .build();

        Worker worker = factory.newWorker("order-task-queue", workerOptions);
        worker.registerWorkflowImplementationTypes(FulfillmentWorkflowImpl.class);
        // KafkaPublishActivity is still registered here — it is used as a Local Activity
        // by the workflow (Workflow.newLocalActivityStub), but the implementation bean
        // must still be registered on the worker for Temporal to discover it.
        worker.registerActivitiesImplementations(kafkaPublishActivity);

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
