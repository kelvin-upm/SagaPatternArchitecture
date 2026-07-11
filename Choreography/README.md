# Choreography Saga — E-commerce Order Processing System

> **Reference implementation** for a Master's research project comparing the **resilience** of Choreography vs. Orchestration Saga patterns using Chaos Engineering.
> — Kelvin Wong Chyn Yuan (GS67324), Universiti Putra Malaysia

---

## Table of Contents

1. [What is the Choreography Saga Pattern?](#1-what-is-the-choreography-saga-pattern)
2. [System Overview](#2-system-overview)
3. [How the Services Work](#3-how-the-services-work)
   - [Order Service](#31-order-service-port-8081)
   - [Payment Service](#32-payment-service-port-8082)
   - [Inventory Service](#33-inventory-service-port-8083)
4. [Kafka Event Flow](#4-kafka-event-flow)
   - [Happy Path](#41-happy-path-all-steps-succeed)
   - [Compensation — Payment Fails](#42-compensation-payment-fails)
   - [Compensation — Inventory Fails](#43-compensation-inventory-fails)
5. [Technology Stack](#5-technology-stack)
6. [Project Structure](#6-project-structure)
7. [Running Locally](#7-running-locally)
8. [API Reference](#8-api-reference)
9. [Testing Scenarios](#9-testing-scenarios)
10. [Seeded Inventory Data](#10-seeded-inventory-data)

---

## 1. What is the Choreography Saga Pattern?

A **Saga** is a way to manage transactions that span multiple microservices. Since each service owns its own database, you cannot use a traditional ACID transaction across them. Instead, a Saga breaks the transaction into a sequence of **local transactions**, each within one service.

In the **Choreography** approach:

- There is **no central coordinator**. Each service acts independently.
- Services communicate only through **domain events** published to a message broker (Kafka).
- When a step succeeds, the service publishes a "success" event that triggers the next step.
- When a step fails, the service publishes a "failure" event that triggers **compensating transactions** in upstream services to undo completed work.

```
✅ Advantage: Loose coupling — no single point of failure.
⚠️  Challenge: Difficult to trace the flow; decentralised failure handling.
```

This decentralised behaviour is what this research studies under **Chaos Engineering** conditions.

---

## 2. System Overview

The system implements an **E-commerce Order Processing** workflow across three microservices:

```
┌─────────────────────────────────────────────────────────────────┐
│                          KAFKA BROKER                           │
│  Topics: order.created │ payment.processed │ payment.failed     │
│          inventory.reserved │ inventory.failed │ payment.refunded│
│          inventory.released                                     │
└───────┬──────────┬──────────────┬───────────────────────────────┘
        │          │              │
   ─────▼────  ───▼──────   ─────▼──────
  │  ORDER  │ │ PAYMENT │  │ INVENTORY │
  │:8081    │ │:8082    │  │:8083      │
  │         │ │         │  │           │
  │order_db │ │payment_db  │inventory_db│
   ─────────   ─────────    ───────────
```

Each service:
- Owns its **own PostgreSQL database** (Database-per-Service pattern)
- Communicates **only via Kafka events** (no REST calls between services)
- Is independently deployable via **Docker**

---

## 3. How the Services Work

### 3.1 Order Service (port 8081)

**Responsibility**: Entry point of the saga. Accepts order requests from clients and tracks the overall saga state.

**What it does:**
1. Receives a `POST /api/orders` request with customer ID and a list of items.
2. Calculates the total amount, persists the `Order` entity with status `PAYMENT_PROCESSING`.
3. Publishes an `order.created` event to Kafka — **this starts the saga**.
4. Listens for all downstream events and updates the order status accordingly.
5. Exposes `GET /api/orders/{id}` so clients can poll the saga outcome.

**State Machine:**

```
                 ┌────────────────────────────────────────────┐
                 │      Order Status State Machine             │
                 └────────────────────────────────────────────┘

  [Client POST]
       │
       ▼
  PAYMENT_PROCESSING ──► (payment.processed) ──► PAYMENT_PROCESSED
       │                                               │
       │◄── (payment.failed) ──► CANCELLED             │
                                               (inventory.reserved)
                                                       │
                                                   COMPLETED
```

**Key files:**
- `OrderService.java` — state transition logic
- `OrderEventListener.java` — Kafka consumers for all inbound events
- `OrderController.java` — REST API

---

### 3.2 Payment Service (port 8082)

**Responsibility**: Processes payments and issues refunds as compensating transactions.

**What it does:**
1. Listens for `order.created` events.
2. Evaluates the payment:
   - If `totalAmount ≤ 9999.99` → **payment approved** → publishes `payment.processed`
   - If `totalAmount > 9999.99` → **payment declined** → publishes `payment.failed`
3. The `payment.processed` event **includes the original order items** so that the Inventory Service can reserve stock without calling the Order Service.
4. For **compensation**: listens for `inventory.failed` or `shipment.failed`, then marks the payment as `REFUNDED` and publishes `payment.refunded`.

**Idempotency**: Uses `orderId` as a unique constraint — duplicate `order.created` events are safely ignored.

**Payment Decision Rule** (configurable via `application.yml`):
```yaml
payment:
  max-allowed-amount: 9999.99  # Orders above this are declined
```

**Key files:**
- `PaymentService.java` — payment processing + compensation refund logic
- `PaymentEventListener.java` — consumers for `order.created`, `inventory.failed`, `shipment.failed`

---

### 3.3 Inventory Service (port 8083)

**Responsibility**: Reserves product stock for an order and releases it during compensation.

**What it does:**
1. Listens for `payment.processed` events (which carry the full list of ordered items).
2. Performs a **two-phase check-then-reserve** atomically within a single DB transaction:
   - **Phase 1 (Validate)**: For every item, checks if `availableQuantity >= requestedQuantity`. If any item fails, the entire reservation is rejected — **no partial state is written**.
   - **Phase 2 (Reserve)**: Atomically decrements `availableQuantity` and increments `reservedQuantity` for each item. Creates `Reservation` records per item.
3. On success: publishes `inventory.reserved`.
4. On failure: publishes `inventory.failed` (which triggers compensation in Payment + Order services).
5. For **compensation**: listens for `shipment.failed`, releases all reservations for the order, and publishes `inventory.released`.

**Seeded Data**: On startup, `DataInitializer` seeds 8 sample products (e.g., MacBook Pro, iPhone 15 Pro) unless the table is already populated (idempotent).

**Inventory Item fields:**
```
productId          — unique product identifier
productName        — display name
availableQuantity  — units ready to be ordered
reservedQuantity   — units currently held by active orders
```

**Key files:**
- `InventoryService.java` — reservation + two-phase check + release logic
- `InventoryItem.java` — domain entity with `reserve()` and `release()` methods
- `DataInitializer.java` — startup seed data
- `InventoryEventListener.java` — consumers for `payment.processed`, `shipment.failed`



---

## 4. Kafka Event Flow

### 4.1 Happy Path (all steps succeed)

```
Client ──POST /api/orders──► Order Service
                                  │
                     [order.created] ──────────────────────────────────┐
                                  │                                    │
                                  ▼                                    ▼
                           Payment Service                      (no other listener)
                                  │
                [payment.processed + items] ──────────────────────────┐
                                  │                                    │
                                  ▼                                    ▼
                           Order Service                       Inventory Service
                       (status → PAYMENT_PROCESSED)                    │
                                                      [inventory.reserved] ────┐
                                                                │               │
                                                                ▼               ▼
                                                         Order Service    (no other listener)
                                                      (status → COMPLETED) ✅
```

**Event chain summary:**
```
order.created → payment.processed → inventory.reserved → [DONE]
```

---

### 4.2 Compensation — Payment Fails

Triggered when `totalAmount > 9,999.99`.

```
order.created
     │
     ▼
Payment Service ── payment.failed ──► Order Service
                                       (status → CANCELLED) ❌
```

Only 1 compensating step needed — no inventory was reserved, no shipment was created.

---

### 4.3 Compensation — Inventory Fails

Triggered when a product is out of stock or not found.

```
payment.processed
     │
     ▼
Inventory Service ── inventory.failed ──────────────┐
                              │                      │
                              ▼                      ▼
                       Order Service          Payment Service
                  (status → CANCELLED)      (payment → REFUNDED)
                            ❌                publishes payment.refunded
```

Two compensating steps run **in parallel** (independently), both triggered by the single `inventory.failed` event.

---



---

## 5. Technology Stack

| Layer | Technology | Version | Notes |
|---|---|---|---|
| Language | Java | **JDK 21 (LTS)** | Virtual Threads, Records, Pattern Matching |
| Framework | Spring Boot | **3.2.5** | First release with production JDK 21 support |
| Message Broker | Apache Kafka | via `cp-kafka:7.6.0` (Kafka 3.6) | KRaft mode — no Zookeeper |
| Database | PostgreSQL | **16-alpine** | One DB per service |
| ORM | Spring Data JPA + Hibernate | via Spring Boot 3.2 | `ddl-auto: update` for dev |
| Build | Maven | **3.9** (in Docker) | `maven:3.9-eclipse-temurin-21-alpine` |
| Runtime Image | Eclipse Temurin | `21-jre-alpine` | Minimal footprint |
| JVM GC | ZGC Generational | JDK 21+ | Enabled via Dockerfile `ENTRYPOINT` |
| Virtual Threads | Project Loom | JDK 21 | `spring.threads.virtual.enabled: true` |
| Observability | Spring Actuator | via Spring Boot | `/actuator/health`, `/actuator/metrics` |

### JDK 21 Features Used

| Feature | Where Used |
|---|---|
| **Records** | All event classes (`OrderCreatedEvent`, `PaymentProcessedEvent`, etc.) |
| **Virtual Threads** | All Tomcat request threads + Kafka listener threads |
| **`List.of()` / `toList()`** | Immutable collections throughout services |
| **Text blocks** | Log message formatting |
| **`var` (local type inference)** | Kafka listener deserialization |
| **Generational ZGC** | JVM startup flags in all Dockerfiles |

---

## 6. Project Structure

```
Choreography/
│
├── docker-compose.yml              ← Start all 3 services + Kafka + PostgreSQL
├── README.md                       ← This file
│
├── postgres/
│   └── init-db.sql                 ← Creates order_db, payment_db, inventory_db
│
├── order-service/
│   ├── Dockerfile
│   ├── pom.xml                     ← Spring Boot 3.2.5, Java 21
│   └── src/main/java/com/saga/order/
│       ├── OrderServiceApplication.java
│       ├── config/
│       │   └── KafkaConfig.java    ← Topic constants + producer/consumer factory beans
│       ├── domain/
│       │   ├── Order.java          ← JPA entity (aggregate root)
│       │   ├── OrderItem.java      ← @Embeddable value object
│       │   └── OrderStatus.java    ← State machine enum
│       ├── dto/
│       │   ├── CreateOrderRequest.java
│       │   ├── OrderItemRequest.java
│       │   └── OrderResponse.java
│       ├── event/
│       │   ├── outbound/
│       │   │   └── OrderCreatedEvent.java
│       │   └── inbound/
│       │       ├── PaymentProcessedEvent.java
│       │       ├── PaymentFailedEvent.java
│       │       ├── InventoryReservedEvent.java
│       │       ├── InventoryFailedEvent.java
│       │       ├── ShipmentCreatedEvent.java
│       │       └── ShipmentFailedEvent.java
│       ├── repository/
│       │   └── OrderRepository.java
│       ├── service/
│       │   └── OrderService.java
│       ├── controller/
│       │   └── OrderController.java
│       └── listener/
│           └── OrderEventListener.java
│
├── payment-service/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main/java/com/saga/payment/
│       ├── domain/           (Payment, PaymentStatus)
│       ├── event/inbound/    (OrderCreated, InventoryFailed, ShipmentFailed)
│       ├── event/outbound/   (PaymentProcessed, PaymentFailed, PaymentRefunded)
│       ├── repository/       (PaymentRepository)
│       ├── service/          (PaymentService)
│       ├── controller/       (PaymentController)
│       └── listener/         (PaymentEventListener)
│
├── inventory-service/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main/java/com/saga/inventory/
│       ├── domain/           (InventoryItem, Reservation, ReservationStatus)
│       ├── event/inbound/    (PaymentProcessed, ShipmentFailed)
│       ├── event/outbound/   (InventoryReserved, InventoryFailed, InventoryReleased)
│       ├── init/             (DataInitializer — seeds 8 products)
│       ├── repository/       (InventoryItemRepository, ReservationRepository)
│       ├── service/          (InventoryService)
│       ├── controller/       (InventoryController)
│       └── listener/         (InventoryEventListener)
│

```

---

## 7. Running Locally

### Prerequisites

- [Docker Desktop](https://www.docker.com/products/docker-desktop/) ≥ 4.x
- Docker Compose v2 (bundled with Docker Desktop)
- At least **4 GB RAM** allocated to Docker

### Start Everything

```bash
# From the Choreography folder
cd "e:\workspace\Project Proposal\Choreography"

# Build images and start all containers
docker compose up --build
```

This starts:

| Container | Image | Port |
|---|---|---|
| `choreography-kafka` | `confluentinc/cp-kafka:7.6.0` | 9092 |
| `choreography-postgres` | `postgres:16-alpine` | 5432 |
| `order-service` | Built from `./order-service` | 8081 |
| `payment-service` | Built from `./payment-service` | 8082 |
| `inventory-service` | Built from `./inventory-service` | 8083 |

> **Tip**: First build takes ~3–5 minutes as Maven downloads dependencies inside Docker.
> Subsequent builds use the layer cache and are much faster.

### Check Health

```bash
curl http://localhost:8081/actuator/health   # Order Service
curl http://localhost:8082/actuator/health   # Payment Service
curl http://localhost:8083/actuator/health   # Inventory Service
```

### Stop Everything

```bash
docker compose down              # Stop and remove containers
docker compose down -v           # Also remove named volumes (clears DB data)
```

---

## 8. API Reference

### Order Service — `http://localhost:8081`

#### Create Order (start the saga)
```http
POST /api/orders
Content-Type: application/json

{
  "customerId": "customer-001",
  "items": [
    {
      "productId":   "product-001",
      "productName": "MacBook Pro 16-inch",
      "quantity":    1,
      "price":       2499.99
    },
    {
      "productId":   "product-002",
      "productName": "iPhone 15 Pro",
      "quantity":    2,
      "price":       999.99
    }
  ]
}
```

#### Get Order Status
```http
GET /api/orders/{orderId}
GET /api/orders
```

**Possible response statuses:**

| `status` | Meaning |
|---|---|
| `PAYMENT_PROCESSING` | Order saved, awaiting payment result |
| `PAYMENT_PROCESSED` | Payment approved |
| `INVENTORY_RESERVED` | Stock reserved for all items |
| `COMPLETED` | Saga complete ✅ |
| `CANCELLED` | Saga failed at some step — compensation triggered ❌ |

---

### Payment Service — `http://localhost:8082`

```http
GET /api/payments                    # All payments
GET /api/payments/order/{orderId}    # Payment for a specific order
GET /api/payments/{paymentId}        # Payment by payment ID
```

---

### Inventory Service — `http://localhost:8083`

```http
GET /api/inventory                         # All products + stock levels
GET /api/inventory/reservations/{orderId}  # Active reservations for an order
```

---



## 9. Testing Scenarios

### Scenario 1 — Happy Path ✅

Place an order with total amount **below 9,999.99**:

```bash
curl -X POST http://localhost:8081/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "customer-001",
    "items": [
      { "productId": "product-001", "productName": "MacBook Pro 16-inch", "quantity": 1, "price": 2499.99 }
    ]
  }'
```

**Expected result:**
1. Order status progresses: `PAYMENT_PROCESSING` → `PAYMENT_PROCESSED` → `INVENTORY_RESERVED` → `COMPLETED`

---

### Scenario 2 — Payment Compensation ❌

Place an order with total amount **≥ 10,000**:

```bash
curl -X POST http://localhost:8081/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "customer-002",
    "items": [
      { "productId": "product-001", "productName": "MacBook Pro 16-inch", "quantity": 5, "price": 2499.99 }
    ]
  }'
```

Total = **12,499.95** → Payment declined.

**Expected result:**
- Order status → `CANCELLED`
- Payment status → `FAILED`
- No inventory reserved

---

### Scenario 3 — Inventory Compensation ❌

Order a product that does not exist in inventory:

```bash
curl -X POST http://localhost:8081/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "customer-003",
    "items": [
      { "productId": "NONEXISTENT-999", "productName": "Ghost Product", "quantity": 1, "price": 99.99 }
    ]
  }'
```

**Expected result:**
- Order status → `CANCELLED`
- Payment status → `REFUNDED` (compensation triggered)

---



### Scenario 5 — Inventory Shortage ❌

First, exhaust the stock of a product by placing many orders, then place one more.

Or directly set `availableQuantity = 0` via a DB query:
```sql
-- Connect to inventory_db
UPDATE inventory_items SET available_quantity = 0 WHERE product_id = 'product-002';
```

Then try to order `product-002`. Expected: `inventory.failed` → compensation chain.

---

## 10. Seeded Inventory Data

The Inventory Service automatically seeds the following products on first startup:

| Product ID | Product Name | Available Qty |
|---|---|---|
| `product-001` | MacBook Pro 16-inch | 50 |
| `product-002` | iPhone 15 Pro | 100 |
| `product-003` | iPad Air 5th Gen | 75 |
| `product-004` | AirPods Pro (2nd Gen) | 200 |
| `product-005` | Apple Watch Series 9 | 150 |
| `product-006` | Samsung Galaxy S24 | 80 |
| `product-007` | Sony WH-1000XM5 | 120 |
| `product-008` | Dell XPS 15 | 40 |

---

## Research Context

This implementation serves as the **Choreography reference system** for the following research:

> *A Comparative Resilience Analysis of Choreography vs. Orchestration Sagas using Chaos Engineering*
> — Kelvin Wong Chyn Yuan (GS67324), Master of Software Engineering, UPM

The following chaos experiments are planned using **Chaos Mesh** on Kubernetes:

| Experiment | Fault Type | Target Service | Key Metric |
|---|---|---|---|
| EXP-01 | Pod Failure | Payment / Inventory | Transaction Success Rate, RTO |
| EXP-02 | Network Latency | Kafka (Message Broker) | End-to-End Saga Duration |
| EXP-04 | Resource Exhaustion | Order Service | Error Rate (5xx), Saturation |

Results from this system will be compared against the Orchestration implementation
(in the `Orchestration/` folder) using the same experiments to evaluate resilience trade-offs.
