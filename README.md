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
[![Frontend](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/frontend.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/frontend.yml)
[![End-to-end](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/e2e.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/e2e.yml)

<img src="docs/images/demo.gif" alt="On the left, a trader sends an order from a phone. On the right, the request reaches the approver at once; the approver approves it, and the trader's order turns Executed." width="880">

<sub>Neither page is refreshed: both screens update live.</sub>

</div>

---

## What is this?

**Multi-Level Approval System is an approval gate.** Some actions are too dangerous for one person to trigger alone: before they run, the right people, and the right *number* of them, have to approve them within a time limit. Banks call this *maker-checker*, or the four-eyes principle: whoever makes a request never approves it.

- Every request carries a **severity level**. The scale is configurable; the demo uses **0–5**.
- A **policy** per level decides who may approve, how many approvals are needed, how long approvers have, and what happens when time runs out.
- The request runs only after the policy is satisfied. If it is not, the request is blocked. **Nothing is ever auto-approved on timeout.**

The gate is built for two goals that pull against each other:

| Goal | What it means |
|---|---|
| **Security** | No single person, careless or with a stolen account, can push a risky request through: the requester never approves it, and the riskier it is, the more approvers it needs. |
| **Speed** | A legitimate request is not held up: approvers see it in the web app the moment it arrives and decide in a few clicks. |

The gate knows nothing about the actions it protects. Payments, production deployments, access requests, or a national emergency alert system, where one approved message reaches every phone in the country within seconds, are the kind of systems that could put their dangerous actions behind it.

**This repository shows the gate inside a stock trading platform.** A buy or sell order gets a severity level from its amount, and large orders must be approved before they are sent to the (simulated) exchange. The trading code is only a client of the gate.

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

### Running from source

To step through the code or change it, run the backend and the web app on your machine. You need Java 25 and Node.js 22 or newer. The dev server on port 4200 reloads on every change and forwards `/api` to the backend on port 8080.

**With PostgreSQL and Kafka in Docker.** If the full stack is running, stop its backend and web app first, since they use the same ports: `docker compose stop backend frontend`.

```bash
docker compose up -d postgres kafka exchange
cd backend && ./mvnw spring-boot:run
# in a second terminal
cd frontend && npm install && npm start
```

**Without Docker.**

1. In PostgreSQL (tested with 18), as a superuser:

   ```sql
   CREATE USER approval WITH PASSWORD 'approval';
   CREATE DATABASE approval OWNER approval;
   ```

   The backend creates its tables when it starts.
2. Start a single Kafka broker in KRaft mode on `localhost:9092` (tested with 4.3), as in [Kafka's quickstart](https://kafka.apache.org/quickstart). The topics are created on first use.
3. From the repository's folder, start the exchange simulator, the backend and the web app, each in a terminal of its own:

   ```bash
   java exchange-simulator/ExchangeSimulator.java
   cd backend && ./mvnw spring-boot:run
   cd frontend && npm install && npm start
   ```

For other hosts, ports or credentials, set environment variables before you start the backend; `.env.example` lists them with their defaults. The backend's tests start their own PostgreSQL and Kafka with Testcontainers, so they need Docker; the web app's tests do not.

---

## Features

**Trader**
- Places buy/sell orders. The system sets each order's severity level from its amount; the trader neither chooses nor sees it.
- Can cancel an order while it waits for approval, and send again one that expired or was not executed.
- Follows the order's status live: pending approval → approved → executed.

**Approver**
- Sees a request the moment it needs a decision: pending requests update live, with a countdown to each deadline.
- Sees who is behind each request: their recent orders and hints such as an unusual amount or an order split in several.
- Approves or rejects in the web app, with an optional reason.

**Admin**
- Follows every pending request with each eligible approver's vote, and rejects one with a mandatory reason.
- Sees the policy of each severity level: how many approvals it needs and how long approvers have.
- Browses the tamper-evident audit trail and checks the chain on demand.
- Can approve a stuck request alone (bypass) through the API, with a mandatory reason. Admins cannot bypass their own requests.

**Platform**
- Event-driven from end to end: screens follow a live stream and poll only while it is down.
- An event that does not reach its listener, because Kafka is down or the listener failed, is handed over again until it does.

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
| **Policy** | The rules for one level: how many approvals it needs (quorum) and how long approvers have (timeout). |
| **Decision** | One approver's approve/reject on one request. |
| **Outcome** | `APPROVED`, `REJECTED`, `EXPIRED` or `CANCELLED`. Expired requests never run; they can be resubmitted as a new request. |

### Key rules

The complete rules, with worked examples, are in [`docs/business-rules.md`](docs/business-rules.md). In short:

- **Hierarchical approvers.** Everyone at or above the request's level is eligible, except the requester.
- **Approved** the moment enough approvals arrive, and the request runs immediately.
- **Rejected** the moment approval becomes mathematically impossible. There is no waiting for the deadline.
- **Not enough approvers?** The quorum falls back to a majority of those available. If nobody is eligible, an admin decides. The requester is never blocked.
- **Expired requests never run**, not even with an admin's approval. They can be resubmitted.

### Default policies (trading demo)

The amounts are in the `trading_level_threshold` table and the policies in `severity_policy`, both seeded by the database migrations.

| Level | Order amount (TL) | Required approvals | Timeout |
|---|---|---|---|
| 0 | below 1,000 | none (passes automatically) | – |
| 1 | 1,000+ | 1 | 60 min |
| 2 | 10,000+ | 1 | 45 min |
| 3 | 50,000+ | 2 | 30 min |
| 4 | 250,000+ | majority of eligible approvers | 15 min |
| 5 | 1,000,000+ | all eligible approvers | 10 min |

### Request lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING_APPROVAL: submitted (level ≥ 1)
    [*] --> APPROVED: submitted (level 0)
    PENDING_APPROVAL --> APPROVED: quorum reached or admin bypass
    PENDING_APPROVAL --> REJECTED: approval impossible or admin rejection
    PENDING_APPROVAL --> EXPIRED: deadline passed
    PENDING_APPROVAL --> CANCELLED: trader cancelled
    APPROVED --> EXECUTED: exchange filled it
    APPROVED --> FAILED: exchange refused it, or never answered
```

### End-to-end flow

```mermaid
---
config:
  sequence:
    messageAlign: left
---
sequenceDiagram
    actor T as Trader
    actor A as Approvers
    participant App as Backend
    participant K as Kafka
    participant E as execution
    participant X as Exchange simulator

    T->>App: Place order
    Note over App,K: amount → level 4<br/>order and policy snapshot<br/>saved in one transaction
    App-->>A: Live update
    A->>App: Approve
    Note over App,K: quorum reached → APPROVED
    App-->>K: OrderApproved (order-events)
    K-->>E: Read
    E->>X: NEW order over TCP
    X-->>E: FILLED
    E-->>App: OrderExecuted
    App-->>T: Live update: executed
```

---

## Architecture

The backend is a **modular monolith** built with Spring Modulith: one deployable application split into modules with enforced boundaries. Modules talk to each other only through events. Events are stored in the database first (transactional outbox) and then published to Kafka; one that does not get through is handed over again until it does. The audit trail records each step of a request, from its submission through each decision to how it ended, inside the transaction that produced it; a reminder is not a step, and is not recorded. The web app hears about changes over server-sent events.

Every event of the approval engine is published to the Kafka topic `approval-events`, keyed by the subject's id, so all events about one order stay in order. Pending requests whose deadline has passed are expired by a scheduled job, and another reminds the approvers who have not decided, at half and at 90% of the time.

```mermaid
flowchart TB
    UI[Angular web app] <-->|REST + SSE| API

    subgraph Backend [Spring Boot backend]
        API[REST API]
        trading[trading<br/>orders, the demo domain]
        approval[approval<br/>the generic engine]
        policy[policy<br/>severity rules]
        identity[identity<br/>users, login]
        audit[audit<br/>hash-chained trail]
        notification[notification<br/>live updates]
        execution[execution<br/>sends orders on]
        API --> trading
        API --> approval
        trading --> approval
        approval --> policy
        approval --> identity
        approval -.-> trading
        approval -.-> audit
        approval -.-> notification
        trading -.-> notification
    end

    Backend --- DB[(PostgreSQL)]
    trading -.->|order-events| Kafka{{Kafka}}
    approval -.->|approval-events| Kafka
    Kafka -.->|order-events| execution
    execution -->|TCP| SIM[Exchange simulator]
```

Solid arrows are calls, dotted arrows events. The exchange's answer reaches `trading` as an event of `execution`.

| Module | Responsibility |
|---|---|
| `approval` | The generic engine: requests, decisions, quorum, expiry. Knows nothing about trading. |
| `policy` | Severity levels and their policies. |
| `trading` | Demo domain: orders and severity calculation from amount. |
| `execution` | Reads approved orders from Kafka and sends them to the exchange simulator over TCP. An order the exchange does not answer for is tried again through retry topics, without holding up the others, and ends on a dead-letter topic. |
| `notification` | Live updates, e-mail and SMS, reminders and admin alerts. |
| `audit` | Append-only, hash-chained record of every step of every request, written in the same transaction as the step. |
| `identity` | Users, roles, authentication. |

### Notifications

Approvers and admins are told of what concerns them in the web app, by e-mail and by SMS. Traders and requesters get no e-mail and no SMS, and a message goes only to someone whose account is active. The web app needs no setup; e-mail and SMS go out once they are set up, as below.

| Event | To | In the app | Browser | E-mail | SMS |
|---|---|---|---|---|---|
| New request | Eligible approvers | Live list and a toast | If they allowed it | ✓ | At levels with SMS |
| 50% of the time has passed | Approvers who have not decided | – | – | ✓ | At levels with SMS |
| 90% of the time has passed | Approvers who have not decided | – | – | ✓ | ✓ (every level) |
| Bypass | Every other admin | A toast | – | ✓ | ✓ |
| Quorum reduced, or no eligible approver | Every admin | A toast | – | ✓ | – |
| Request settled | Eligible approvers and admins | Live update | – | – | – |

A toast is a short notice on the screen, with a button that opens the request; on an alert to the admins, the button opens the pending requests, or the audit trail after a bypass. Browser notifications work only while the tab is open, and show only while it is out of sight; an approver turns them on from the user area of the top bar, and the browser then asks for permission.

**What a message holds.** Only the request's type, its title, its deadline and a link that opens it in the web app (`APP_URL`): no approve button, no details, no requester, no level and no counts. The link is not signed, and it still requires login; in an alert to the admins it opens the page that deals with the alert. E-mails are plain text. They are written in `NOTIFICATION_LANGUAGE` (`en` or `tr`), with the deadline in `NOTIFICATION_TIME_ZONE`.

**The test mailbox and phone.** With the demo data, an approver or an admin has a mailbox and a phone in the top bar, each with a count of what is unread among the messages it shows. Each shows that person's own messages and no one else's (the newest 50), written as they would have been sent, in the language of the screen. They need no setup, and work alongside a real sender when there is one.

**E-mail.** Set `MAIL_HOST` and `MAIL_FROM`, and the e-mails go out through that SMTP server; `MAIL_PORT` is 587 unless set. Port 465 speaks TLS from the start. Any other port upgrades with STARTTLS when the server offers it, and requires it when `MAIL_USERNAME` is set: without a user name, a server that offers no STARTTLS gets the e-mail in clear text. With `MAIL_USERNAME`, the system logs in, and then only over TLS: a server that offers no STARTTLS is refused, so the password never goes in clear text. Without `MAIL_HOST`, no e-mail is sent.

**SMS.** Set `SMS_WEBHOOK_URL`, and every SMS is `POST`ed there as JSON: `{"to": "+905551234567", "text": "…"}`. With `SMS_WEBHOOK_TOKEN`, the request carries `Authorization: Bearer <token>`, and the receiver knows the gate by that token. Over `http`, the token travels in clear text: use `https` unless the webhook is on the same machine or network. The backend logs a warning at startup when a token goes over `http` to a host that is not written as local: `localhost`, a loopback or private address, or a name without a dot. A 2xx answer counts as sent; any other answer, no answer within 10 seconds, or a redirect is a failure, and the answer's body is never read. A failure's log line and record name neither the address, which may carry the provider's key, nor the token, the number or the text.

**A provider of your own.** Where a webhook does not fit, a bean of your own that implements `SmsSender` sends the SMS instead. Marked `@Primary`, it takes the webhook's place; with no webhook set, it is the sender on its own. A `RuntimeException` says the message was not handed over, and the SMS is tried again.

```java
@Component
@Primary // takes the place of the webhook
class ProviderSmsSender implements SmsSender {

    @Override
    public void send(String phoneNumber, String text) {
        // call the provider here; throw when it does not take the message
    }
}
```

**Delivery.** One message goes to each recipient and channel. One that fails is tried again after 30 seconds, then after a minute, two, four and so on, up to ten minutes, until the next try would come after the message is of use: the request's deadline, or 24 hours after an alert to the admins was written. It is then given up. A message that was sent is not sent again, unless the outcome of its try was lost, as when the backend stops in the middle of a send: that try is made again after ten minutes, and the message may arrive twice. A message to someone whose account was closed in the meantime is dropped, not sent, and so is a new-request message or a reminder whose request was decided in the meantime, or that its recipient has decided on. A provider that fails or hangs holds up neither a decision nor the other channel.

**Webhooks and secrets.** The webhooks that tell a connected system (one that sends requests to the gate with a key of its own) how its requests ended are signed, in the headers of the Standard Webhooks scheme: `webhook-id`, `webhook-timestamp` and `webhook-signature`, an HMAC-SHA256 made with the system's secret. A receiver authenticates the gate by that signature. Unlike the SMS webhook's address, which may carry the provider's key, a connected system's webhook address holds no secret: it is shown on the list of systems and kept in the audit trail, so one with a user name or a password is refused, and a secret in its query string, which cannot be told from an ordinary parameter, would be shown and kept the same.

Another channel, a chat for example, connects in one of two places:

- **Kafka, from outside.** Every event of the approval engine is published to the `approval-events` topic. `ApprovalRequested` carries the eligible approvers' user ids and the deadline; the events after it report each decision and how the request ended, and `ApprovalReminderDue`, when half and when 90% of the time has passed, carries the user ids of the approvers who have not decided. A test checks what reaches the topic ([`KafkaExternalizationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/KafkaExternalizationTests.java)). A notification service can subscribe to the topic and send e-mail, SMS or chat messages without a change to this application.
- **A listener, inside.** A new channel is one more listener in the `notification` module, next to the ones that turn events into live updates (`LiveMessages`) and into e-mail and SMS messages (`MessagePlanner`).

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

| Decision | Why |
|---|---|
| A modular monolith, not microservices | One deployable and one database: a step, its events and its audit entry are committed together. Spring Modulith checks the module boundaries on every build, so a module can still move out into a service of its own. |
| Events through a transactional outbox | An event is stored in the same transaction as the change behind it and published after the commit, so neither a crash nor a Kafka outage loses it. |
| Kafka, not RabbitMQ | An ordered, replayable log: the events about one order keep their order, and systems outside the application can read them again later. Retry topics and a dead-letter topic keep an exchange that does not answer from holding up other orders. |
| Expired requests never run | A request that waited past its deadline may no longer be wanted. Sending it again makes a new request, with a new deadline and new approvals. |
| The audit trail is written inside each step's transaction, not read from Kafka | Events reach Kafka after the commit and in no fixed order, so a trail read from Kafka could miss a step or show an approval before the decision behind it. The full record: [ADR 0001](docs/adr/0001-hash-chained-audit-trail.md). |

---

## Security

| Threat | Countermeasure | Evidence |
|---|---|---|
| Calls from someone who is not logged in, or in the wrong role | Short-lived signed JWTs (HS256). Each endpoint checks the caller's role: only traders place orders, only approvers decide, only admins bypass. Traders see only their own orders. | [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java) |
| One person pushes a dangerous request through | Multi-party quorum. Requesters can never approve their own request. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java) |
| Stolen approver password | Passwords are stored as bcrypt hashes and tokens expire. | [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java) |
| Two approvers decide at the same moment | Optimistic locking: one decision is recorded; the other is refused, and its approver is asked to reload and decide again. No decision is counted twice. | [`ApprovalServiceTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalServiceTests.java) |
| Approvers are unreachable | The request expires and is blocked. It is never auto-approved, and an expired request cannot be revived. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`ExpiryJobTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ExpiryJobTests.java) |
| Admin bypass is abused | Mandatory reason and a flagged audit entry. Admins cannot bypass their own requests. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Too few approvers to reach the quorum | Quorum falls back to a majority of the eligible approvers, and the request shows it. | [`QuorumTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/QuorumTest.java) |
| Someone edits history afterwards | Each audit entry stores the hash of the previous one, so any change breaks the chain. The database also refuses to change or delete entries. | [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Message delivered twice | Idempotent consumers: the exchange answers an order it has seen with its first answer, and an order ignores an outcome it already has. | [`TradeOrderTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/trading/TradeOrderTest.java), [`ExchangeSimulator`](exchange-simulator/ExchangeSimulator.java) |
| Kafka is down, or a listener fails | The event waits in the database and is handed over again, a minute later at first and less often after each failure. | [`EventResubmissionTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/EventResubmissionTests.java) |
| A deployment keeps the development signing key | The backend refuses to start with it unless the demo data is on. | [`SigningKeyTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/SigningKeyTest.java) |
| Backing services reachable from the network | PostgreSQL, Kafka, the exchange simulator and the API are opened on 127.0.0.1 only. | [`docker-compose.yml`](docker-compose.yml) |

---

## Using the engine in another domain

The trading module is only a client of the engine. Any other domain plugs in the same way, here with expense claims:

```java
// 1. Ask for approval
RequestId request = approvals.submit(
        SubjectRef.of("expense-claim", claimId),
        3,                            // the severity level, decided by your domain
        requester,
        "Expense claim " + claimId);  // what approvers see in their queue

// 2. React to the outcome
@ApplicationModuleListener
void on(ApprovalGranted event) {
    if (event.subject().type().equals("expense-claim")) {
        payments.pay(event.subject().id());
    }
}
```

[`ExpenseClaimTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/expenses/ExpenseClaimTests.java) runs this code: a claim is paid once two approvers have approved it. Rejections, expiry and cancellation arrive the same way, as `ApprovalRejected`, `ApprovalExpired` and `ApprovalCancelled`. A build-time test (`ApplicationModules.verify()`) fails if the `approval` module ever depends on trading code.

---

## API

Every endpoint below but login needs a bearer token. Swagger UI at `/swagger-ui.html` describes each one with its request and response, generated from the code.

| Method | Endpoint | Who | What it does |
|---|---|---|---|
| `POST` | `/api/auth/login` | anyone | Log in; returns a bearer token |
| `GET` | `/api/auth/me` | any user | Who I am |
| `POST` | `/api/orders` | trader | Place an order |
| `GET` | `/api/orders` | trader | My orders, newest first |
| `GET` | `/api/orders/{id}` | trader, staff | An order and its status; a trader sees only their own |
| `POST` | `/api/orders/{id}/cancel` | trader | Cancel an order that is waiting for approval |
| `GET` | `/api/orders/{id}/requester-context` | staff | Who is behind an order: their last ten settled orders and signals such as an unusual amount |
| `GET` | `/api/approvals/pending` | approver | Requests waiting for my decision, the most urgent first |
| `GET` | `/api/approvals/decided?since=` | approver | Requests I decided since a moment |
| `GET` | `/api/approvals/{id}` | staff | A request and its progress; votes appear once the caller has decided |
| `POST` | `/api/approvals/{id}/approve` | approver | Approve, with an optional reason |
| `POST` | `/api/approvals/{id}/reject` | approver | Reject, with an optional reason |
| `GET` | `/api/approvals?status=` | admin | Every request with a status, the most urgent first |
| `POST` | `/api/approvals/{id}/bypass` | admin | Approve alone, with a reason |
| `POST` | `/api/approvals/{id}/admin-reject` | admin | Reject alone, with a reason |
| `GET` | `/api/policies` | staff | Every severity level and its policy |
| `GET` | `/api/users` | staff | Every user, by display name |
| `GET` | `/api/live` | any user | What changed for me, as server-sent events |
| `GET` | `/api/audit` | admin | The audit trail, latest entry first |
| `GET` | `/api/audit/check` | admin | Walk the chain and recompute every hash |

Staff means approvers and admins.

---

## Testing

| Layer | What it covers | Tools |
|---|---|---|
| Unit | Quorum, expiry and severity rules, order transitions, the hash chain | JUnit 5 |
| Module | Each Spring Modulith module on its own | Spring Modulith test support |
| Integration | Real PostgreSQL and Kafka; the exchange path with its retries and dead-letter topic; events handed over again after a failure | Testcontainers |
| Architecture | Module boundaries, on every build | `ApplicationModules.verify()` |
| Web app | Components, stores and the live stream | Vitest |
| End to end | Every role in a real browser against the whole stack; axe's automated WCAG 2.2 AA checks on every page; phone width | Playwright, axe |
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

All settings come from environment variables; `.env.example` lists them with their defaults. Outside a local demo, set `JWT_SECRET` and `ENCRYPTION_KEY` to secrets of your own: with `DEMO_DATA=false` the backend refuses the development values.

The notification settings, all optional. A value that is not valid stops the backend from starting, and the message names the variable.

| Variable | Default | What it sets |
|---|---|---|
| `APP_URL` | `http://localhost:${WEB_PORT}` in `docker-compose.yml`; `http://localhost:4200` for a backend run on the host | The address of the web app, which the links in e-mails and SMS open |
| `NOTIFICATION_LANGUAGE` | `en` | `en` or `tr`: the language of e-mails and SMS |
| `NOTIFICATION_TIME_ZONE` | `UTC` | A time zone id, such as `Europe/Istanbul`: the zone their deadlines are shown in |
| `MAIL_HOST` | unset | The SMTP server; no e-mail is sent while it is unset |
| `MAIL_PORT` | `587` | `465` speaks TLS from the start; any other port upgrades with STARTTLS when the server offers it, and requires it when `MAIL_USERNAME` is set |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | unset | The login; used only over TLS |
| `MAIL_FROM` | unset | The address e-mails are sent from, such as `Approvals <approvals@example.com>`; needed with `MAIL_HOST` |
| `SMS_WEBHOOK_URL` | unset | Where every SMS is `POST`ed; a sender of your own can replace it |
| `SMS_WEBHOOK_TOKEN` | unset | Sent as `Authorization: Bearer <token>` when set |

---

## License

[MIT](LICENSE) © 2026 Yunus Can Dumlupınar
