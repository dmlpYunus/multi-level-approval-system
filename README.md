<div align="center">

# Multi-Level Approval System

**A fast, secure, multi-party approval gate for critical requests, shown on a stock trading platform.**

[English](README.md) · [Türkçe](README.tr.md)

![Java](https://img.shields.io/badge/Java-25-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![Spring Modulith](https://img.shields.io/badge/Spring%20Modulith-6DB33F?logo=spring&logoColor=white)
![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?logo=apachekafka&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?logo=postgresql&logoColor=white)
![Angular](https://img.shields.io/badge/Angular-DD0031?logo=angular&logoColor=white)
![Docker](https://img.shields.io/badge/Docker%20Compose-2496ED?logo=docker&logoColor=white)
![License](https://img.shields.io/badge/license-MIT-blue)
[![Backend](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/backend.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/backend.yml)

<img src="docs/images/demo.gif" alt="On the left, a trader sends an order from a phone. On the right, the request reaches the approver at once; the approver approves it, and the trader's order turns Executed." width="880">

<sub>Neither page is refreshed: both screens update live.</sub>

</div>

> [!NOTE]
> 🚧 **Under active development.** This README is written first and acts as the project's specification. Sections marked *planned* describe work that is not finished yet.

---

## What is this?

Some actions are too dangerous for one person to trigger alone. Before they run, the right people, and the right *number* of them, have to approve them within a time limit.

**Multi-Level Approval System** is that gate:

- Every request carries a **severity level**. The scale is configurable (a national alert system might use 0–10); the demo uses **0–5**.
- A **policy** per level decides who may approve, how many approvals are needed, how long approvers have, and what happens when time runs out.
- The request runs only after the policy is satisfied. If it is not, the request is blocked. **Nothing is ever auto-approved on timeout.**

The approval engine knows nothing about any particular business. This repository shows it on a **stock trading platform**: a buy or sell order gets a severity level from its amount, and large orders must be approved before they are sent to the (simulated) exchange. The same engine can protect payments, production deployments, access requests or public warning messages.

### Motivation

The idea comes from **national public warning systems** (cell broadcast). A message such as *"Earthquake in Istanbul"* can be pushed to every phone in the country within seconds. That leads to two hard requirements that pull against each other:

| Requirement | Why it matters |
|---|---|
| **A false alert must be impossible** | One compromised or careless operator must not be able to reach millions of people. Every message needs approval from several authorised people. |
| **A real alert must not be delayed** | During an emergency, minutes matter. Approvers must be reached instantly and decide quickly. |

So the system is built around two goals: **speed** and **security**.

---

## Table of contents

- [Quick start](#quick-start)
- [Features](#features)
- [Screenshots](#screenshots)
- [How approval works](#how-approval-works)
- [Architecture](#architecture)
- [Tech stack](#tech-stack)
- [Design decisions](#design-decisions)
- [Security](#security)
- [Using the engine in another domain](#using-the-engine-in-another-domain)
- [API](#api)
- [Testing](#testing)
- [Project structure](#project-structure)
- [Configuration](#configuration)
- [Roadmap](#roadmap)
- [License](#license)

---

## Quick start

You need Docker. One command builds and starts everything: PostgreSQL, Kafka, the exchange simulator, the backend and the web app.

```bash
git clone https://github.com/dmlpYunus/multi-level-approval-system.git
cd multi-level-approval-system
docker compose up --build --wait
```

The first run builds the images and takes a few minutes. Then open **http://localhost:4200** and log in with one click as a trader, an approver or the admin. The web app is in English by default, with a TR/EN switch. The API is also in Swagger UI at **http://localhost:8080/swagger-ui.html**.

`docker compose down` stops everything; `docker compose down -v` also deletes the database.

If another program on your machine already uses one of the ports (4200, 8080, 5432, 9092 or 9876), `docker compose up` stops with an error naming it. Pick another with `WEB_PORT`, `BACKEND_PORT`, `DB_PORT`, `KAFKA_PORT` or `EXCHANGE_PORT`: `WEB_PORT=4300 docker compose up --build --wait` puts the web app at **http://localhost:4300**. To keep the setting, put it in a `.env` file, as in `.env.example`.

Log in with `POST /api/auth/login`, copy the `accessToken` into **Authorize**, and call the API as that user. Every demo user's password is `demo`:

| Username | Name | Role |
|---|---|---|
| `trader`, `trader2` | Deniz Yılmaz, Selin Arslan | Trader |
| `approver5` | Elif Demir | Approver, level 5 |
| `approver4` | Mert Kaya | Approver, level 4 |
| `approver3` | Zeynep Çelik | Approver, level 3 |
| `approver2` | Can Öztürk | Approver, level 2 |
| `admin` | Umut Aydın | Admin |

Try it: as `trader`, `POST /api/orders` with `{"symbol":"THYAO","side":"BUY","quantity":1000,"price":60.00}` (60,000 TL, level 3; the trader does not see the level). Log in as two approvers at level 3 or above, find the request in `GET /api/approvals/pending` and approve it. Back as `trader`, `GET /api/orders/{id}` shows `EXECUTED`: the exchange simulator has filled the order.

### Development

Run PostgreSQL and Kafka in Docker, and the backend and the web app on your machine. You need Java 25 and Node.js 22 or newer.

```bash
docker compose up -d postgres kafka exchange
cd backend && ./mvnw spring-boot:run
# in a second terminal
cd frontend && npm install && npm start
```

The dev server on port 4200 reloads on every change and forwards `/api` to the backend on port 8080. If the full stack is running, stop its backend and web app first, since they use the same ports: `docker compose stop backend frontend`.

---

## Features

**Trader**
- Places buy/sell orders. The system sets each order's severity level from its amount; the trader neither chooses nor sees it.
- Can cancel an order while it waits for approval, and send again one that expired or was not executed.
- Follows the order's status live: pending approval → approved → executed.
- *Planned:* an email or SMS at every step.

**Approver**
- Sees a request the moment it needs a decision: pending requests update live, with a countdown to each deadline.
- Sees who is behind each request: their recent orders and hints such as an unusual amount or an order split in several.
- Approves or rejects in the web app, with an optional reason.
- *Planned:* email and SMS with a signed link, and a one-time code for high-severity decisions.

**Admin**
- Follows every pending request with each eligible approver's vote, and rejects one with a mandatory reason.
- Sees the policy of each severity level: quorum, timeout, one-time code, SMS.
- Browses the tamper-evident audit trail and checks the chain on demand.
- Can approve a stuck request alone (bypass) through the API, with a mandatory reason. Admins cannot bypass their own requests.
- *Planned:* managing approvers and temporary assignments (for example during someone's leave), editing policies, and bypass in the web app behind a one-time code and an instant alert to every other admin.

**Platform**
- Event-driven from end to end: screens follow a live stream and poll only while it is down.
- An event that does not reach its listener, because Kafka is down or the listener failed, is handed over again until it does.
- *Planned:* decision latency (request → final decision) measured and shown per severity level.

---

## Screenshots

Playwright takes these from the demo data, so they match the current UI: `cd e2e && npm run screenshots` with the stack running; if ffmpeg is installed, the same command records the GIF at the top of this page. The [Turkish README](README.tr.md#ekran-görüntüleri) shows the Turkish interface.

| Trader: orders and their progress | Approver: a request and who is behind it |
|---|---|
| ![Trader's orders: the new order form, the last ten orders as a strip, orders awaiting approval and the order history](docs/images/trader-dashboard.png) | ![Approver's desk: requests sorted by time left, the requester's recent orders and anomaly hints, and the decision panel](docs/images/approver-inbox.png) |

| Approver: after their own decision | Admin: pending requests and every vote |
|---|---|
| ![The decision receipt: one of two approvals recorded, the votes now visible to this approver](docs/images/approval-detail.png) | ![Admin's desk: every pending request with each eligible approver's vote, rejection and bypass](docs/images/admin-pending.png) |

| Admin: audit trail with its hash chain verified | Approver on a phone |
|---|---|
| ![The audit trail: every step of every request, latest first, with each entry's hash](docs/images/audit-trail.png) | <img src="docs/images/approver-phone.png" alt="A request on a phone: the amount, the requester, their recent orders and the decision buttons" width="260"> |

---

## How approval works

### Core concepts

| Term | Meaning |
|---|---|
| **Request** | Something that needs approval before it may run, such as a trade order. |
| **Severity level** | `0` to a configurable maximum (`5` in the demo). Decides which policy applies. Level `0` passes without approval. |
| **Approval level** | Each approver has one. Approval is hierarchical: an approver may decide on any request whose level is less than or equal to theirs. |
| **Policy** | The rules for one level: required approvals (quorum), timeout, one-time code, SMS. |
| **Decision** | One approver's approve/reject on one request. |
| **Outcome** | `APPROVED`, `REJECTED`, `EXPIRED` or `CANCELLED`. Expired requests never run; they can be resubmitted as a new request. |

### Key rules

The complete rules, with worked examples, are in [`docs/business-rules.md`](docs/business-rules.md). In short:

- **Hierarchical approvers.** Everyone at or above the request's level is eligible, except the requester.
- **Approved** the moment enough approvals arrive, and the request runs immediately.
- **Rejected** the moment approval becomes mathematically impossible. There is no waiting for the deadline.
- **Not enough approvers?** The quorum falls back to a majority of those available. If nobody is eligible, an admin decides. The requester is never blocked.
- **Expired requests never run**, not even with an admin's approval. They can be resubmitted.
- **Reminders** *(planned)* at 50% of the deadline, and by SMS at 90%.

### Default policies (trading demo)

> Starting values. The amounts will be tuned, and admins can change every value.

| Level | Order amount (TL) | Required approvals | Timeout | One-time code | SMS |
|---|---|---|---|---|---|
| 0 | below 1,000 | none (passes automatically) | – | – | – |
| 1 | 1,000+ | 1 | 60 min | – | – |
| 2 | 10,000+ | 1 | 45 min | – | – |
| 3 | 50,000+ | 2 | 30 min | – | – |
| 4 | 250,000+ | majority of eligible approvers | 15 min | ✓ | ✓ |
| 5 | 1,000,000+ | all eligible approvers | 10 min | ✓ | ✓ |

### Request lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING_APPROVAL: submitted (level ≥ 1)
    [*] --> APPROVED: submitted (level 0)
    PENDING_APPROVAL --> APPROVED: quorum reached or admin bypass
    PENDING_APPROVAL --> REJECTED: approval impossible
    PENDING_APPROVAL --> EXPIRED: deadline passed
    PENDING_APPROVAL --> CANCELLED: trader cancelled
    APPROVED --> EXECUTED: exchange filled it
    APPROVED --> FAILED: exchange refused it, or never answered
    REJECTED --> [*]
    EXPIRED --> [*]
    CANCELLED --> [*]
    EXECUTED --> [*]
    FAILED --> [*]
```

### End-to-end flow

```mermaid
sequenceDiagram
    actor T as Trader
    participant App as Backend
    participant K as Kafka
    actor A as Approvers
    participant X as Exchange simulator

    T->>App: Place order (amount → level 4)
    App->>App: Save order + policy snapshot (one transaction)
    App-->>A: Live update (email and SMS planned)
    A->>App: Approve (with one-time code)
    App->>App: Quorum reached → APPROVED
    App-->>K: OrderApproved (order-events)
    K-->>App: The execution module reads it
    App->>X: NEW order over TCP
    X-->>App: FILLED
    App-->>T: Live update: executed
```

---

## Architecture

The backend is a **modular monolith** built with Spring Modulith: one deployable application split into modules with enforced boundaries. Modules talk to each other only through events. Events are stored in the database first (transactional outbox) and then published to Kafka; one that does not get through is handed over again until it does. The audit trail records each event of the engine inside the transaction that produced it, and the web app hears about changes over server-sent events.

Every event of the approval engine is published to the Kafka topic `approval-events`, keyed by the subject's id, so all events about one order stay in order. Pending requests whose deadline has passed are expired by a scheduled job.

```mermaid
flowchart LR
    UI[Angular web app] -->|REST + SSE| API

    subgraph Backend [Spring Boot backend]
        API[REST API]
        API --> trading
        API --> approval
        trading[trading<br/>orders · demo domain]
        approval[approval<br/>generic engine]
        rules[policy<br/>severity rules]
        notification[notification]
        execution[execution]
        audit[audit]
        identity[identity]
        approval --> rules
        approval -.->|events| audit
        approval -.->|events| notification
        trading -.->|events| notification
    end

    Backend -->|outbox| DB[(PostgreSQL)]
    Backend <-->|approval-events| Kafka{{Kafka · KRaft}}
    Kafka --> execution
    execution <-->|TCP| SIM[Exchange simulator]
    notification --> Channels[Live updates · email and SMS planned]
```

| Module | Responsibility |
|---|---|
| `approval` | The generic engine: requests, decisions, quorum, expiry. Knows nothing about trading. |
| `policy` | Severity levels and their policies. |
| `trading` | Demo domain: orders and severity calculation from amount. |
| `execution` | Reads approved orders from Kafka and sends them to the exchange simulator over TCP. An order the exchange does not answer for is tried again through retry topics, without holding up the others, and ends on a dead-letter topic. |
| `notification` | Live updates in the web app, over server-sent events. Email and SMS are planned. |
| `audit` | Append-only, hash-chained record of every step of every request, written in the same transaction as the step. |
| `identity` | Users, roles, authentication. |

---

## Tech stack

| Technology | Used for | Why |
|---|---|---|
| Java 25 | Language | Latest long-term support release: records, pattern matching, virtual threads |
| Spring Boot | Backend framework | Mature ecosystem, security, transactions |
| Spring Modulith | Module boundaries, events | Enforced boundaries and a built-in transactional outbox |
| Apache Kafka (KRaft) | Event streaming | Ordered, replayable event log for systems outside the application |
| PostgreSQL | Database | `timestamptz`, `numeric`, strong constraints |
| Hibernate / JPA + Flyway | Persistence, schema migrations | Optimistic locking, versioned schema |
| Angular 21 + PrimeNG 21 | Frontend | Structured framework, rich data tables. PrimeNG 21 is the last MIT-licensed release; later versions need a commercial license key |
| springdoc-openapi | API documentation | Swagger UI generated from code |
| JUnit 5 + Testcontainers | Testing | Real PostgreSQL and Kafka in tests |
| Docker Compose | Local run | One command to start everything |
| GitHub Actions | CI | Build and test on every push |

---

## Design decisions

Each decision is recorded as an Architecture Decision Record in [`docs/adr`](docs/adr).

| ADR | Decision |
|---|---|
| 0001 | *Planned:* Modular monolith instead of microservices |
| 0002 | *Planned:* Kafka instead of RabbitMQ |
| 0003 | *Planned:* Transactional outbox via Spring Modulith |
| 0004 | *Planned:* Expired requests never run and cannot be revived |
| [0005](docs/adr/0005-hash-chained-audit-trail.md) | Hash-chained audit trail, written in the same transaction as each step |

---

## Security

| Threat | Countermeasure |
|---|---|
| Calls from someone who is not logged in, or in the wrong role | Short-lived signed JWTs (HS256). Each endpoint checks the caller's role: only traders place orders, only approvers decide, only admins bypass. Traders see only their own orders. |
| One person pushes a dangerous request through | Multi-party quorum. Requesters can never approve their own request. |
| Stolen or forwarded approval link | *Planned with the email and SMS links:* signed, single-use, short-lived tokens, and login still required. |
| Stolen approver password | Passwords are stored as bcrypt hashes and tokens expire. *Planned:* a one-time code for high-severity decisions. |
| Two approvers decide at the same moment | Optimistic locking. Every decision is counted exactly once. |
| Approvers are unreachable | The request expires and is blocked. It is never auto-approved, and an expired request cannot be revived. |
| Admin bypass is abused | Mandatory reason and a flagged audit entry. Admins cannot bypass their own requests. *Planned:* a one-time code and an instant alert to every other admin. |
| Too few approvers to reach the quorum | Quorum falls back to a majority of the eligible approvers, and the request shows it. *Planned:* notifying the admins. |
| Someone edits history afterwards | Each audit entry stores the hash of the previous one, so any change breaks the chain. The database also refuses to change or delete entries. |
| Message delivered twice | Idempotent consumers: the exchange answers an order it has seen with its first answer, and an order ignores an outcome it already has. |
| Kafka is down, or a listener fails | The event waits in the database and is handed over again, a minute later at first and less often after each failure. |
| A deployment keeps the development signing key | The backend refuses to start with it unless the demo data is on. |
| Backing services reachable from the network | `docker-compose.yml` opens PostgreSQL, Kafka, the exchange simulator and the API on 127.0.0.1 only. |

---

## Using the engine in another domain

> *API sketch, subject to change.*

The trading module is only a client of the engine. Any other domain plugs in the same way:

```java
// 1. Ask for approval
ApprovalRequest request = approvals.submit(
        SubjectRef.of("expense-claim", claim.id()),
        SeverityLevel.of(6),
        requester);

// 2. React to the outcome
@ApplicationModuleListener
void on(ApprovalGranted event) {
    if (event.subject().type().equals("expense-claim")) {
        payments.pay(event.subject().id());
    }
}
```

A build-time test (`ApplicationModules.verify()`) fails if the `approval` module ever depends on trading code.

---

## API

> *Planned.* The full, always up-to-date API reference is served by Swagger UI at `/swagger-ui.html`.

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/orders` | Place an order |
| `GET` | `/api/orders/{id}` | Order details and status history |
| `GET` | `/api/approvals/pending` | Requests waiting for my decision |
| `GET` | `/api/live` | What changed for me, as server-sent events |
| `GET` | `/api/audit` | Admin: the audit trail, latest entry first |
| `GET` | `/api/audit/check` | Admin: walk the chain and recompute every hash |
| `POST` | `/api/approvals/{id}/approve` | Approve |
| `POST` | `/api/approvals/{id}/reject` | Reject |
| `PUT` | `/api/admin/policies/{level}` | Update a severity policy |

---

## Testing

| Layer | What it covers | Tools |
|---|---|---|
| Unit | Quorum, expiry and severity rules, order transitions, the hash chain | JUnit 5 |
| Module | Each Spring Modulith module on its own | Spring Modulith test support |
| Integration | Real PostgreSQL and Kafka; the exchange path with its retries and dead-letter topic; events handed over again after a failure | Testcontainers |
| Architecture | Module boundaries, on every build | `ApplicationModules.verify()` |
| Web app | Components, stores and the live stream | Vitest |
| End to end | Every role in a real browser against the whole stack; WCAG 2.2 AA on every page; phone width | Playwright, axe |
| Load | 50 traders sending orders at once | k6 |

```bash
cd backend && ./mvnw verify                 # needs Docker, about a minute
cd frontend && npx ng test --watch=false
docker compose up --build --wait            # then, against http://localhost:4200:
cd e2e && npm ci && npx playwright test
k6 run load/orders.js                       # leaves thousands of orders; docker compose down -v resets the demo
```

GitHub Actions runs the backend, web app and end-to-end suites on every push.

**Load test.** 50 traders, each sending an order that needs no approval and following it until the exchange executes it, for 1 min 45 s on a laptop (Apple silicon, Docker Desktop): 3,525 orders, all executed, no failed requests. From an order to its execution, through the approval engine, Kafka and the exchange simulator: median 106 ms, 95th percentile 309 ms (followed by polling every 100 ms). Placing an order: 95th percentile 25 ms.

---

## Project structure

```
multi-level-approval-system/
├── backend/              Spring Boot application (modular monolith)
├── frontend/             Angular web app
├── exchange-simulator/   Simulated stock exchange
├── e2e/                  End-to-end tests, the README screenshots and GIF (Playwright)
├── load/                 Load test (k6)
├── docs/
│   ├── adr/              Architecture Decision Records
│   ├── business-rules.md
│   └── images/           Screenshots and the GIF, English (Turkish in tr/)
├── docker-compose.yml
└── .env.example
```

---

## Configuration

All settings come from environment variables; `.env.example` lists them with their defaults. Outside a local demo, set `JWT_SECRET` to a secret of your own: with `DEMO_DATA=false` the backend refuses the development secret.

---

## Roadmap

- [x] Approval engine with severity policies
- [x] Trading demo domain, through to the exchange simulator
- [x] Event flow with Kafka and outbox
- [x] Live updates in the web app (server-sent events)
- [ ] Notifications (email, SMS)
- [x] Angular web app
- [x] Hash-chained audit trail
- [x] End-to-end and load tests
- [ ] Live demo

**Out of scope for now:** FIX protocol connectivity, partial fills, market data feeds, real brokerage integration.

---

## License

[MIT](LICENSE) © 2026 Yunus Can Dumlupınar
