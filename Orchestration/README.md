# Orchestration Saga (Temporal Edition) — E-commerce Order Processing System

> **Reference implementation** for a Master's research project comparing the **resilience** of Choreography vs. Orchestration Saga patterns using Chaos Engineering.
> — Kelvin Wong Chyn Yuan (GS67324), Universiti Putra Malaysia

---

## Table of Contents

1. [What is the Orchestration Saga Pattern?](#1-what-is-the-orchestration-saga-pattern)
2. [How This Implementation Works](#2-how-this-implementation-works)
3. [The Saga Orchestrator — Core Logic](#3-the-saga-orchestrator--core-logic)
4. [How Each Service Works](#4-how-each-service-works)
   - [Order Service / Orchestrator Client](#41-order-service--orchestrator-client-port-8091)
   - [Payment Service](#42-payment-service-port-8092)
   - [Inventory Service](#43-inventory-service-port-8093)
5. [Workflow & Activity Execution Flow](#5-workflow--activity-execution-flow)
   - [Happy Path](#51-happy-path)
   - [Compensation — Payment Fails](#52-compensation-payment-fails)
   - [Compensation — Inventory Fails](#53-compensation-inventory-fails)
6. [Choreography vs. Orchestration (Temporal) — Key Differences](#6-choreography-vs-orchestration-temporal--key-differences)
7. [Technology Stack](#7-technology-stack)
8. [Project Structure](#8-project-structure)
9. [Running Locally](#9-running-locally)
10. [API Reference](#10-api-reference)
11. [Testing Scenarios](#11-testing-scenarios)
12. [Seeded Inventory Data](#12-seeded-inventory-data)

---

## 1. What is the Orchestration Saga Pattern?

A **Saga** manages a distributed transaction across multiple microservices, each with its own database. Since traditional ACID transactions cannot span service boundaries, a Saga breaks the operation into a sequence of local transactions with **compensating transactions** for rollback.

In the **Orchestration** approach:
- A **central coordinator** (the Orchestrator) owns the saga state machine and knows the complete workflow.
- The Orchestrator **explicitly drives** each participant service by scheduling tasks and handling their results.
- Participant services are **dumb activity workers** — they only execute tasks assigned to them. They have **no knowledge** of the overall workflow structure.

```
✅ Advantage: Explicit control flow, native support for timeouts, retries, and sequential compensation.
⚠️ Challenge: Single point of failure (resolved here by hosting the orchestrator on a resilient Temporal cluster).
```

---

## 2. How This Implementation Works

This implementation uses **Temporal** for orchestration. It replaces custom database-backed state machine tracking and Kafka topics with **Temporal Workflows and Activities**:

```
[Order Service (Client)] ─── startWorkflow() ───► [Temporal Server]
                                                       │
                                                 Dispatch tasks
                                                       ▼
                                            [Activity Workers (gRPC)]
```

Instead of Kafka topics, coordination is handled using **Task Queues**:

| Service / Role | Task Queue | Activity / Workflow |
|---|---|---|
| **Order Service** | `order-task-queue` | `SagaWorkflow` (Workflow), `OrderActivity` (Activity) |
| **Payment Service** | `payment-task-queue` | `PaymentActivity` (Activity) |
| **Inventory Service** | `inventory-task-queue` | `InventoryActivity` (Activity) |

### 2.1 Performance & Concurrency Tuning

To handle high-throughput concurrent loads, prevent database contention/deadlocks, and avoid database connection pool starvation under strict resource limits (0.5 CPU core limit per pod), the orchestration implementation uses the following optimizations:

1. **Local Activities for Order Management**: `OrderActivity` is registered as a **Local Activity** stub (`Workflow.newLocalActivityStub`). Because it runs in the same JVM process as `SagaWorkflow` (`order-service`), it executes order/saga database writes locally, completely eliminating Temporal Server gRPC task-routing latency and event history serialization bloat.
2. **Database Connection Release (Transactional Optimization)**: The `@Transactional` annotation was removed from the `OrderService.createOrder` method. The order is saved and its transaction is fully committed to the database *before* initiating the asynchronous Temporal workflow. This prevents client HTTP threads from holding database connection slots open during Temporal's remote gRPC workflow initiation, preventing HikariCP pool starvation.
3. **Worker Concurrency Alignment**:
   - Worker concurrency (`maxConcurrentActivityExecutionSize`) in the `payment-service` and `inventory-service` workers is configured to **10** in `TemporalConfig.java` to match their respective HikariCP connection pool sizes.
   - The `order-service` worker concurrency is tuned to **10** for workflows, activities, and local activities.
   This limits the active thread footprint per pod under high concurrent loads to prevent worker task scheduling failures and CPU starvation on CPU-limited containers.
4. **Sorted Pessimistic Locking in Inventory**: The `InventoryItemRepository` uses a query method `findByProductIdForUpdate` annotated with `@Lock(LockModeType.PESSIMISTIC_WRITE)` to acquire pessimistic write locks (`SELECT ... FOR UPDATE`) during inventory validation. To prevent database deadlocks under high concurrency, the incoming workflow items are sorted alphabetically by `productId` in `InventoryActivityImpl` before lock acquisition.

---

## 3. The Saga Orchestrator — Core Logic

The orchestration flow is defined in `SagaWorkflowImpl.java` using Temporal's native Java SDK. It utilizes Temporal's built-in `Saga` helper to register compensations and roll back completed steps in reverse order if a step fails.

### Orchestrator State Machine

```
                            ┌─────────────────────┐
                            │   SAGA STATE MACHINE │
                            └─────────────────────┘

[createOrder()]
      │
      ▼
   STARTED
      │ execute PaymentActivity
      ▼
PAYMENT_PENDING ──[SUCCESS]──► PAYMENT_SUCCEEDED
      │                              │ execute InventoryActivity
      │ [FAILURE]                    ▼
      ▼                      INVENTORY_PENDING ──[SUCCESS]──► COMPLETED ✅
    FAILED                         │
  (CANCELLED) ◄──[FAILURE]─────────┘
      ▲               compensatePayment()
      │                 → then FAILED
      │
      └────── COMPENSATING_PAYMENT
                   (refund)
```

---

## 4. How Each Service Works

### 4.1 Order Service / Orchestrator Client (port 8091)

**Dual role**: Order manager + Workflow client & worker.

* **As Order Manager:** Exposes REST endpoints to create and query orders.
* **As Workflow Client:** Triggers the Temporal `SagaWorkflow` asynchronously on order creation.
* **As Activity Worker:** Runs a worker on `order-task-queue` that hosts `SagaWorkflow` and executes `OrderActivity` (updating order/saga status in Postgres and recording Micrometer Prometheus metrics).

**Key files:**
* `SagaWorkflow.java` / `SagaWorkflowImpl.java`: Defines the Orchestration workflow and compensation steps.
* `OrderActivity.java` / `OrderActivityImpl.java`: Local database updates and metrics collection.
* `TemporalConfig.java`: Registers client beans and starts the `order-task-queue` worker.
* `OrderService.java`: Creates orders and starts Temporal workflow.

---

### 4.2 Payment Service (port 8092)

**Role**: Activity worker — processes or refunds payments.

* Runs an activity worker on `payment-task-queue` hosting `PaymentActivityImpl`.
* **executePayment:** Approves payments if the amount ≤ 9,999.99, saving a `COMPLETED` payment record in PostgreSQL, otherwise saves a `FAILED` payment.
* **compensatePayment:** Refunds payments by changing the status in PostgreSQL to `REFUNDED`.

---

### 4.3 Inventory Service (port 8093)

**Role**: Activity worker — reserves or releases stock.

* Runs an activity worker on `inventory-task-queue` hosting `InventoryActivityImpl`.
* **executeInventory:** Performs check-then-reserve validation and saves `RESERVED` stock items in PostgreSQL.
* **compensateInventory:** Releases reserved stock in PostgreSQL by changing the status to `RELEASED`.

---

## 5. Workflow & Activity Execution Flow

### 5.1 Happy Path

```
Client ──POST /api/orders──► Order Service
                                 │
                      starts SagaWorkflow (Temporal)
                                 │
                                 ▼
                     OrderActivity: updateSagaState(STARTED)
                                 │
                     PaymentActivity: executePayment() (payment-task-queue)
                                 │ (Saves Payment COMPLETED)
                                 ▼
                     OrderActivity: updateOrderAndSaga(PAYMENT_PROCESSED)
                                 │
                     InventoryActivity: executeInventory() (inventory-task-queue)
                                 │ (Reserves stock)
                                 ▼
                     OrderActivity: updateOrderAndSaga(COMPLETED) ✅
```

---

### 5.2 Compensation — Payment Fails

```
Order Service
      │
starts SagaWorkflow (Temporal)
      │
      ▼
PaymentActivity: executePayment()
      │ (Payment declined: amount > 9999.99)
      ▼
OrderActivity: markSagaFailed() ❌
(No compensation needed — payment failed, no inventory reserved)
```

---

### 5.3 Compensation — Inventory Fails

```
Order Service
      │
starts SagaWorkflow (Temporal)
      │
      ▼
PaymentActivity: executePayment() (SUCCESS)
      │
InventoryActivity: executeInventory()
      │ (FAILURE — Insufficient stock)
      ▼
OrderActivity: updateOrderAndSaga(CANCELLING, COMPENSATING_PAYMENT)
      │
PaymentActivity: compensatePayment()
      │ (Refunds payment)
      ▼
OrderActivity: markSagaFailed() ❌
```

---

## 6. Choreography vs. Orchestration (Temporal) — Key Differences

| Dimension | Choreography | Orchestration (Temporal) |
|---|---|---|
| **Coordination** | Decentralised (no brain) | Centralised (`SagaWorkflow` in Temporal) |
| **Communication** | Domain events (Kafka pub/sub) | gRPC-based Task Queues (Client-pull) |
| **Saga State Storage** | Distributed across services | Durable event history log in Temporal |
| **Compensation Trigger** | Parallel domain events | Sequential workflow execution |
| **Observability** | Correlation of tracing IDs | Central Temporal Web UI |
| **Database Contention**| High (on retry/lock conflict) | Low (event-sourced history, no table lock updates) |
| **Single Point of Failure**| No | Mitigated (Temporal cluster is highly available) |

---

## 7. Technology Stack

| Layer | Technology | Version |
|---|---|---|
| Language | Java | **JDK 21 (LTS)** |
| Framework | Spring Boot | **3.2.5** |
| Orchestrator | Temporal | **v1.24.2** (auto-setup) |
| Database | PostgreSQL | **16-alpine** |
| JDK 21 Virtual Threads| Project Loom | `spring.threads.virtual.enabled=true` |
| JVM GC | Generational ZGC | `-XX:+UseZGC -XX:+ZGenerational` |
| Ports | All services | 8091 (Order), 8092 (Payment), 8093 (Inventory) |

---

## 8. Project Structure

```
Orchestration/
│
├── docker-compose.yml              ← Deploy stack + Temporal Server + Postgres
├── README.md                       ← This file
├── postgres/
│   └── init-db.sql
│
├── order-service/                  ← Order manager + Saga Workflow Client & Worker
│   ├── Dockerfile / pom.xml
│   └── src/main/java/com/saga/order/
│       ├── activity/               ← OrderActivity, PaymentActivity, InventoryActivity
│       ├── workflow/               ← SagaWorkflow, SagaWorkflowImpl
│       ├── config/TemporalConfig.java ← Temporal worker and client config
│       ├── domain/                 ← Order, OrderItem, OrderStatus, SagaExecution, SagaState
│       ├── repository/             ← OrderRepository, SagaExecutionRepository
│       └── service/OrderService.java
│
├── payment-service/                ← Payment Activity Worker
│   └── src/main/java/com/saga/payment/
│       ├── activity/               ← PaymentActivity, PaymentActivityImpl
│       ├── config/TemporalConfig.java
│       └── domain/                 ← Payment, PaymentStatus
│
└── inventory-service/              ← Inventory Activity Worker
    └── src/main/java/com/saga/inventory/
        ├── activity/               ← InventoryActivity, InventoryActivityImpl
        ├── config/TemporalConfig.java
        └── domain/                 ← InventoryItem, Reservation, ReservationStatus
```

---

## 9. Running Locally

### Start All Services

```bash
cd "e:\workspace\Project Proposal\Orchestration"
docker compose up --build
```

| Container | Port |
|---|---|
| `orchestration-temporal` | **7233** (gRPC server) |
| `orchestration-temporal-ui` | **8080** (Web Console) |
| `orchestration-postgres` | **5433** (external SQL access) |
| `orch-order-service` | **8091** |
| `orch-payment-service` | **8092** |
| `orch-inventory-service` | **8093** |

### Web UIs
* **Temporal Web Console:** [http://localhost:8080](http://localhost:8080)
* **Grafana:** [http://localhost:33001](http://localhost:33001)

---

## 10. API Reference

Same as the baseline Orchestrator API definitions. The database query endpoints on `http://localhost:8091/api/orders/{orderId}` return both the `orderStatus` and `sagaState` to maintain compatibility with benchmarking scripts.

---

## 11. Testing Scenarios

Same as baseline, but executions can now be visualized step-by-step in the **Temporal Web Console (8080)**.

---

## Research Context

This system is the **resilient Orchestration reference implementation** using **Temporal**:

> *A Comparative Resilience Analysis of Choreography vs. Orchestration Sagas using Chaos Engineering*
> — Kelvin Wong Chyn Yuan (GS67324), Master of Software Engineering, UPM

**Resilience Hypothesis with Temporal:** Under pod-failure experiments (killing `order-service` container), Temporal retains the active workflow state in the database cluster. When the `order-service` restarts, the worker polls the `order-task-queue` and resumes the saga *exactly* from where it left off, avoiding unresolved/zombie states and providing complete consistency guarantees.
