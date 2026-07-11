# Hybrid Saga — Standalone Orchestrator E-commerce System

> **Reference implementation** for a Master's research project comparing Choreography, Orchestration, and Hybrid Saga pattern resilience under Chaos Engineering.
> — Kelvin Wong Chyn Yuan (GS67324), Universiti Putra Malaysia

---

## Table of Contents

1. [What is the Standalone Hybrid Saga Pattern?](#1-what-is-the-standalone-hybrid-saga-pattern)
2. [Saga Orchestrator Architecture (Decoupled Edge)](#2-saga-orchestrator-architecture-decoupled-edge)
3. [How Each Service Works](#3-how-each-service-works)
4. [Complete Message Flow](#4-complete-message-flow)
   - [Happy Path](#41-happy-path)
   - [Compensation — Payment Fails](#42-compensation-payment-fails)
   - [Compensation — Inventory Fails](#43-compensation-inventory-fails)
5. [Topic and Task Queue Design](#5-topic-and-task-queue-design)
6. [Three-Pattern Comparison](#6-three-pattern-comparison)
7. [Technology Stack](#7-technology-stack)
8. [Project Structure](#8-project-structure)
9. [Running Locally](#9-running-locally)
10. [API Reference](#10-api-reference)
11. [Testing Scenarios](#11-testing-scenarios)

---

## 1. What is the Standalone Hybrid Saga Pattern?

The Standalone Hybrid Saga splits the system into two distinct architectural zones:

| Zone | Technology | Coupling / Role |
|-------|-----------|-----------------|
| **Choreography Ingestion Edge** | Order Service + Kafka | **Zero Temporal Dependency**. Decoupled, high-throughput ingestion returning `HTTP 201 Created` instantly. |
| **Orchestration Core** | Standalone Orchestrator + Temporal | **2-Activity Workflow** (Payment + Inventory). Handles state machine execution, retries, and compensation safety. |

### Why This Is the Ultimate Resilient Architecture

1. **Failure Domain Isolation**: If the Temporal Server or `postgres-temporal` database goes down, the `order-service` continues to accept and save new orders in `PENDING` status. Kafka buffers the `order.lifecycle` events until Temporal recovers.
2. **Zero In-Flight DB Contention**: The Temporal workflow only invokes the downstream services (`payment-service` and `inventory-service`). It **never** writes to the Order Service database (`order_db_h`) during execution, removing database lock wait times.
3. **Reduced gRPC Overhead**: By removing the `OrderActivity` writes, gRPC roundtrips per saga are reduced from **11 to 5 (a 54% reduction)**, optimizing CPU usage on the orchestrator worker.

---

## 2. Saga Orchestrator Architecture (Decoupled Edge)

```
                       ┌──────────────────────────────────────────────────┐
                       │               FLOW OF DATA IN THE SYSTEM         │
                       └──────────────────────────────────────────────────┘

   Client ───POST /api/orders───► Order Service
                                     │
                        Saves order (PENDING)
                                     │
                [order.lifecycle] ───Kafka───► (returns 201 immediately)
                                     │
                                     ▼
                            [Saga Orchestrator]
                                     │
                        Starts FulfillmentWorkflow (Async)
                                     │
                                     ▼
                       ┌──────────────────────────────┐
                       │   TEMPORAL WORKFLOW ENGINE   │
                       │                              │
                       │  1. payment.execute()        │
                       │  2. inventory.execute()      │
                       │                              │
                       │  (Compensates on failure)    │
                       └──────────────┬───────────────┘
                                      │
           [fulfillment.completed]    │    [fulfillment.failed]
                     ┌────────────────┴────────────────┐
                     ▼                                 ▼
                   Kafka                             Kafka
                     │                                 │
                     ▼                                 ▼
               Order Service                     Order Service
                     │                                 │
            Updates status to                 Updates status to
               COMPLETED                         CANCELLED
```

---

## 3. How Each Service Works

### Order Service (port 8101)
* **Ingestion Only**: Saves new orders in `PENDING` status and publishes `OrderPlacedEvent` to Kafka.
* **Status Listener**: Consumes Kafka topics `order.fulfillment.completed` and `order.fulfillment.failed` to update the local order record and the `saga_executions` tracking table.
* **No Temporal SDK**: Excludes all Temporal dependencies, workers, and activity classes.

### Saga Orchestrator (port 8104) [NEW]
* **Workflow Worker**: Listens to the `order.lifecycle` topic and runs the `FulfillmentWorkflow` in Temporal.
* **Event Publisher**: Publishes a completion event to Kafka once the saga successfully terminates, or a failure event if compensations were applied.

### Payment Service (port 8102) & Inventory Service (port 8103)
* **Activity Workers**: Run their respective activities on the `payment-task-queue` and `inventory-task-queue`. They remain completely unaware of where the orchestrator is located.

---

## 4. Complete Message Flow

### 4.1 Happy Path
1. **Client** calls `POST /api/orders` $\rightarrow$ **Order Service** saves order as `PENDING`, publishes `OrderPlacedEvent` to `order.lifecycle`, and returns `HTTP 201 Created` immediately.
2. **Saga Orchestrator** consumes `OrderPlacedEvent` and starts the `FulfillmentWorkflow` asynchronously.
3. **Temporal** schedules **`paymentActivity.executePayment`** $\rightarrow$ **Payment Service** worker executes.
4. **Temporal** schedules **`inventoryActivity.executeInventory`** $\rightarrow$ **Inventory Service** worker executes.
5. Workflow completes successfully. **Saga Orchestrator** publishes a `FulfillmentCompletedEvent` to the `order.fulfillment.completed` Kafka topic.
6. **Order Service** consumes the completed event $\rightarrow$ updates order to `COMPLETED` and `saga_executions` state to `COMPLETED`.

---

### 4.2 Compensation — Payment Fails
1. **Temporal** executes **`paymentActivity.executePayment`** $\rightarrow$ returns failed result.
2. Workflow catches failure. Since no downstream actions were executed, no compensation is needed.
3. **Saga Orchestrator** publishes `FulfillmentFailedEvent` to `order.fulfillment.failed`.
4. **Order Service** consumes the event $\rightarrow$ updates order to `CANCELLED` and `saga_executions` to `FAILED`.

---

### 4.3 Compensation — Inventory Fails
1. **Temporal** executes **`paymentActivity.executePayment`** $\rightarrow$ returns successful `paymentId`.
2. **Temporal** executes **`inventoryActivity.executeInventory`** $\rightarrow$ returns failed result.
3. Workflow catches failure $\rightarrow$ runs compensation: **`paymentActivity.compensatePayment(paymentId)`** via Temporal.
4. Once refund is complete, **Saga Orchestrator** publishes `FulfillmentFailedEvent` to `order.fulfillment.failed`.
5. **Order Service** consumes the event $\rightarrow$ updates order to `CANCELLED` and `saga_executions` to `FAILED`.

---

## 5. Topic and Task Queue Design

### Kafka Topics (3 Topics)
- `order.lifecycle` (Producer: Order Service $\rightarrow$ Consumer: Saga Orchestrator)
- `order.fulfillment.completed` (Producer: Saga Orchestrator $\rightarrow$ Consumer: Order Service)
- `order.fulfillment.failed` (Producer: Saga Orchestrator $\rightarrow$ Consumer: Order Service)

### Temporal Task Queues
- `order-task-queue` (Workflow execution worker hosted in `saga-orchestrator`)
- `payment-task-queue` (Activity worker hosted in `payment-service`)
- `inventory-task-queue` (Activity worker hosted in `inventory-service`)

---

## 6. Three-Pattern Comparison

| Dimension | Choreography | **Standalone Hybrid** | Orchestration |
|---|---|---|---|
| **Client wait on POST** | Returns immediately (201) | **Returns immediately (201)** | Blocks |
| **Orchestrator role** | None | **Temporal (async)** | Temporal (sync) |
| **Sagas in-flight DB writes** | Local writes | **0 local DB writes (Temporal only)** | High DB lock contention |
| **Outage tolerance** | High (Kafka buffers) | **High (Kafka buffers + Temp retry)** | Low (HTTP timeouts) |
| **Kafka topics** | 9 | **3** | 0 |
| **gRPC roundtrips per saga** | 0 | **5 (Reduced by 54%)** | 11 |
| **Order Service Temporal coupling** | None | **None** | Coupled |

---

## 7. Technology Stack

* **Language**: Java JDK 21
* **Framework**: Spring Boot 3.2.5
* **Workflow Engine**: Temporal 1.24.0 (SDK)
* **Message Broker**: Apache Kafka (KRaft) port 9094
* **Database**: PostgreSQL 16-alpine port 5434

---

## 8. Project Structure

```
Hybrid/
│
├── Dockerfile
├── docker-compose.yml
├── README.md
│
├── order-service/                         ← Pure Choreographed Ingestion
│   └── src/main/java/com/saga/order/
│       ├── controller/OrderController.java
│       ├── domain/SagaExecution.java      ← Local mirror table for metrics
│       ├── event/inbound/                 ← FulfillmentCompletedEvent, FulfillmentFailedEvent
│       ├── event/outbound/                ← OrderPlacedEvent
│       └── service/OrderService.java      ← Listens to completion/failure events
│
├── saga-orchestrator/                     ← STANDALONE COORDINATOR [NEW]
│   └── src/main/java/com/saga/orchestrator/
│       ├── activity/                      ← PaymentActivity & InventoryActivity contracts
│       ├── config/                        ← TemporalConfig, KafkaConfig
│       ├── listener/OrchestratorListener.java  ← Consumes order.lifecycle and triggers workflow
│       └── workflow/
│           ├── FulfillmentWorkflow.java   ← 2-Activity Workflow Interface
│           └── FulfillmentWorkflowImpl.java
│
├── payment-service/                       ← Temporal Activity Worker
└── inventory-service/                     ← Temporal Activity Worker
```

---

## 9. Running Locally

```bash
cd "e:\workspace\Project Proposal\Hybrid"
docker compose up --build
```

### Health checks
```bash
curl http://localhost:8101/actuator/health       # Order Service
curl http://localhost:8102/actuator/health       # Payment Service
curl http://localhost:8103/actuator/health       # Inventory Service
curl http://localhost:8104/actuator/health       # Saga Orchestrator
```

---

## 10. Testing Scenarios

### Scenario 1 — Happy Path ✅
```bash
curl -X POST http://localhost:8101/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "customer-001",
    "items": [
      { "productId": "product-001", "productName": "MacBook Pro 16-inch", "quantity": 1, "price": 2499.99 }
    ]
  }'
```
**Expected**: `HTTP 201` returned immediately. Poll `GET http://localhost:8101/api/orders/{id}` to watch the state progress to `COMPLETED`.

---

### Scenario 2 — Payment Failure ❌
```bash
# Total = 12499.95, exceeds max 9999.99
curl -X POST http://localhost:8101/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "customer-002",
    "items": [
      { "productId": "product-001", "productName": "MacBook Pro", "quantity": 5, "price": 2499.99 }
    ]
  }'
```
**Expected**: `HTTP 201` immediately. Temporal fails payment activity $\rightarrow$ publishes failure event $\rightarrow$ order status ends up `CANCELLED`.
