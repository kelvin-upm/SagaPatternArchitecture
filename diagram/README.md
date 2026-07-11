# Saga Architecture & Flow Diagrams

This directory contains the system topology and transaction flow diagrams for the **Orchestration**, **Choreography**, and **Hybrid** saga patterns.

### Files:
* **Orchestration Stack**:
  * System Topology: [orchestration_architecture.mmd](file:///e:/workspace/Project%20Proposal/diagram/orchestration_architecture.mmd)
  * Sequence Flow: [orchestration_sequential.mmd](file:///e:/workspace/Project%20Proposal/diagram/orchestration_sequential.mmd)
* **Choreography Stack**:
  * System Topology: [choreography_architecture.mmd](file:///e:/workspace/Project%20Proposal/diagram/choreography_architecture.mmd)
  * Sequence Flow: [choreography_sequential.mmd](file:///e:/workspace/Project%20Proposal/diagram/choreography_sequential.mmd)
* **Hybrid Stack**:
  * System Topology: [hybrid_architecture.mmd](file:///e:/workspace/Project%20Proposal/diagram/hybrid_architecture.mmd)
  * Sequence Flow: [hybrid_sequential.mmd](file:///e:/workspace/Project%20Proposal/diagram/hybrid_sequential.mmd)

---

## 1. Orchestration Stack (Temporal)

### 1.1 System Architecture Topology
[orchestration_architecture.mmd](file:///e:/workspace/Project%20Proposal/diagram/orchestration_architecture.mmd)

```mermaid
flowchart TD
    Client_O[Client] -->|HTTP POST /api/orders via Ingress or NodePort| Order_O
    
    subgraph K8s_Cluster ["Kubernetes Cluster"]
        subgraph NS_Default ["Namespace: default"]
            Order_O[Order Service]
            Payment_O[Payment Service]
            Inventory_O[Inventory Service]
            Temp[Temporal Server]
            DB_T[(Postgres Temporal DB)]
            DB_O1[(order_db_o)]
            DB_O2[(payment_db_o)]
            DB_O3[(inventory_db_o)]
            
            Order_O <-->|gRPC Port 7233| Temp
            Temp <-->|TCP Port 5432| DB_T
            
            Order_O <-->|TCP Port 5432| DB_O1
            Payment_O <-->|TCP Port 5432| DB_O2
            Inventory_O <-->|TCP Port 5432| DB_O3
            
            Temp -.->|Workflow / Activity Tasks| Order_O
            Temp -.->|Activity Tasks| Payment_O
            Temp -.->|Activity Tasks| Inventory_O
        end
    end
```

### 1.2 Sequence Flow (Forward & Rollback)
[orchestration_sequential.mmd](file:///e:/workspace/Project%20Proposal/diagram/orchestration_sequential.mmd)

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant OrderService as Order Service
    participant Temporal as Temporal Server
    participant PaymentService as Payment Service
    participant InventoryService as Inventory Service

    Note over Client, InventoryService: FORWARD PATH (Happy Path)
    Client->>OrderService: POST /api/orders
    OrderService->>OrderService: Save Order (PAYMENT_PROCESSING)
    OrderService->>Temporal: Start Saga Workflow
    OrderService-->>Client: 201 Created (Immediate Response)
    
    Temporal->>OrderService: Activity: startSaga
    OrderService->>OrderService: Update Saga (PAYMENT_PENDING)
    
    Temporal->>PaymentService: Activity: executePayment
    PaymentService-->>Temporal: paymentId (Success)
    
    Temporal->>OrderService: Activity: savePaymentResult
    OrderService->>OrderService: Update Saga (INVENTORY_PENDING) & Order (INVENTORY_RESERVING)
    
    Temporal->>InventoryService: Activity: executeInventory
    InventoryService-->>Temporal: reservationId (Success)
    
    Temporal->>OrderService: Activity: saveInventoryResult
    OrderService->>OrderService: Update Order & Saga (COMPLETED)
    Temporal-->>OrderService: Workflow Completed

    Note over Client, InventoryService: ROLLBACK PATH (On Inventory Failure)
    Temporal->>InventoryService: Activity: executeInventory
    InventoryService-->>Temporal: Out of Stock (Failure)
    Note over Temporal: SEC triggers compensation
    Temporal->>OrderService: Activity: updateOrderAndSaga (CANCELLING, COMPENSATING_PAYMENT)
    Temporal->>PaymentService: Activity: compensatePayment (paymentId)
    PaymentService-->>Temporal: Refunded
    Temporal->>OrderService: Activity: markSagaFailed
    OrderService->>OrderService: Update Order & Saga (FAILED / CANCELLED)
```

---

## 2. Choreography Stack (Kafka Event-Driven)

### 2.1 System Architecture Topology
[choreography_architecture.mmd](file:///e:/workspace/Project%20Proposal/diagram/choreography_architecture.mmd)

```mermaid
flowchart TD
    Client_C[Client] -->|HTTP POST via Ingress or NodePort| Order_C
    
    subgraph K8s_Cluster ["Kubernetes Cluster"]
        subgraph NS_Default ["Namespace: default"]
            Order_C[Order Service]
            Payment_C[Payment Service]
            Inventory_C[Inventory Service]
            Kafka_C[[Kafka Broker]]
            DB_C1[(order_db_c)]
            DB_C2[(payment_db_c)]
            DB_C3[(inventory_db_c)]
            
            Order_C <-->|TCP Port 5432| DB_C1
            Payment_C <-->|TCP Port 5432| DB_C2
            Inventory_C <-->|TCP Port 5432| DB_C3
            
            Order_C -->|Pub: order.created| Kafka_C
            Kafka_C -->|Sub: order.created| Payment_C
            Payment_C -->|Pub: payment.processed| Kafka_C
            Kafka_C -->|Sub: payment.processed| Inventory_C
            Inventory_C -->|Pub: inventory.reserved / failed| Kafka_C
            Kafka_C -->|Sub: inventory.reserved / failed| Order_C
        end
    end
```

### 2.2 Sequence Flow (Forward & Rollback)
[choreography_sequential.mmd](file:///e:/workspace/Project%20Proposal/diagram/choreography_sequential.mmd)

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant OrderService as Order Service
    participant Kafka as Kafka Broker
    participant PaymentService as Payment Service
    participant InventoryService as Inventory Service

    Note over Client, InventoryService: FORWARD PATH (Happy Path)
    Client->>OrderService: POST /api/orders
    OrderService->>OrderService: Save Order (PENDING)
    OrderService->>Kafka: Publish "order.created"
    OrderService-->>Client: 201 Created
    
    Kafka->>PaymentService: Consumer: "order.created"
    PaymentService->>PaymentService: Process Payment
    PaymentService->>Kafka: Publish "payment.processed"
    Kafka->>InventoryService: Consumer: "payment.processed"
    InventoryService->>InventoryService: Reserve Inventory
    InventoryService->>Kafka: Publish "inventory.reserved"
    Kafka->>OrderService: Consumer: "inventory.reserved"
    OrderService->>OrderService: Update Order (COMPLETED)

    Note over Client, InventoryService: ROLLBACK PATH (On Inventory Failure)
    Kafka->>InventoryService: Consumer: "payment.processed"
    InventoryService->>InventoryService: Fail (Out of Stock)
    InventoryService->>Kafka: Publish "inventory.failed"
    par Rollback Payment
        Kafka->>PaymentService: Consumer: "inventory.failed"
        PaymentService->>PaymentService: Execute Refund
    and Cancel Order
        Kafka->>OrderService: Consumer: "inventory.failed"
        OrderService->>OrderService: Update Order (CANCELLED)
    end
```

---

## 3. Hybrid Stack (Decoupled Ingestion Edge + Standalone Orchestrator)

### 3.1 System Architecture Topology
[hybrid_architecture.mmd](file:///e:/workspace/Project%20Proposal/diagram/hybrid_architecture.mmd)

```mermaid
flowchart TD
    Client_H[Client] -->|HTTP POST /api/orders via Ingress or NodePort| Order_H
    
    subgraph K8s_Cluster ["Kubernetes Cluster"]
        subgraph NS_Default ["Namespace: default"]
            Order_H[Order Service]
            Orchestrator[Saga Orchestrator]
            Payment_H[Payment Service]
            Inventory_H[Inventory Service]
            Temp[Temporal Server]
            Kafka_H[[Kafka Broker]]
            
            DB_H1[(order_db_h)]
            DB_H2[(payment_db_h)]
            DB_H3[(inventory_db_h)]
            DB_T[(Postgres Temporal DB)]
            
            Order_H <-->|TCP Port 5432| DB_H1
            Payment_H <-->|TCP Port 5432| DB_H2
            Inventory_H <-->|TCP Port 5432| DB_H3
            Temp <-->|TCP Port 5432| DB_T
            
            Order_H -->|Pub: order.lifecycle| Kafka_H
            Kafka_H -->|Sub: order.lifecycle| Orchestrator
            
            Orchestrator <-->|gRPC Port 7233| Temp
            Temp -.->|payment-task-queue| Payment_H
            Temp -.->|inventory-task-queue| Inventory_H
            
            Orchestrator -->|Pub: completed / failed| Kafka_H
            Kafka_H -->|Sub: order.fulfillment.*| Order_H
        end
    end
```

### 3.2 Sequence Flow (Forward & Rollback)
[hybrid_sequential.mmd](file:///e:/workspace/Project%20Proposal/diagram/hybrid_sequential.mmd)

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant OrderService as Order Service
    participant Kafka as Kafka Broker
    participant Orchestrator as Saga Orchestrator
    participant Temporal as Temporal Server
    participant PaymentService as Payment Service
    participant InventoryService as Inventory Service

    Note over Client, InventoryService: FORWARD PATH (Happy Path)
    Client->>OrderService: POST /api/orders
    OrderService->>OrderService: Save Order (PENDING)
    OrderService->>Kafka: Publish "order.lifecycle"
    OrderService-->>Client: 201 Created (Immediate Response)
    
    Kafka->>Orchestrator: Consumer: "order.lifecycle"
    Orchestrator->>Temporal: Start FulfillmentWorkflow
    
    Temporal->>PaymentService: Activity: executePayment
    PaymentService->>PaymentService: Process Payment
    PaymentService-->>Temporal: paymentId (Success)
    
    Temporal->>InventoryService: Activity: executeInventory
    InventoryService->>InventoryService: Reserve Inventory
    InventoryService-->>Temporal: reservationId (Success)
    
    Temporal-->>Orchestrator: Workflow Completed
    Orchestrator->>Kafka: Publish "order.fulfillment.completed"
    
    Kafka->>OrderService: Consumer: "order.fulfillment.completed"
    OrderService->>OrderService: Update Order (COMPLETED)

    Note over Client, InventoryService: ROLLBACK PATH (On Inventory Failure)
    Temporal->>InventoryService: Activity: executeInventory
    InventoryService->>InventoryService: Fail (Out of Stock)
    InventoryService-->>Temporal: Failure
    
    Note over Temporal: Workflow engine triggers compensation
    Temporal->>PaymentService: Activity: compensatePayment (paymentId)
    PaymentService->>PaymentService: Execute Refund
    PaymentService-->>Temporal: Refunded
    
    Temporal-->>Orchestrator: Workflow Failed
    Orchestrator->>Kafka: Publish "order.fulfillment.failed"
    
    Kafka->>OrderService: Consumer: "order.fulfillment.failed"
    OrderService->>OrderService: Update Order (CANCELLED)
```
```
