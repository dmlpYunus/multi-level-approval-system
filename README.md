<div align="center">

# Multi-Level Approval System

**An approval gate for risky actions: a request runs only once enough of the right people have approved it in time. A stock trading platform is its demo.**

[English](README.md) · [Türkçe](README.tr.md)

![Java](https://img.shields.io/badge/Java-25-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white)
![Spring Modulith](https://img.shields.io/badge/Spring%20Modulith-6DB33F?logo=spring&logoColor=white)
![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?logo=apachekafka&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?logo=postgresql&logoColor=white)
![Angular](https://img.shields.io/badge/Angular-DD0031?logo=angular&logoColor=white)
![Docker](https://img.shields.io/badge/Docker%20Compose-2496ED?logo=docker&logoColor=white)
![License](https://img.shields.io/badge/license-MIT-blue)
[![Backend](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/backend.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/backend.yml)
[![Frontend](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/frontend.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/frontend.yml)
[![End-to-end](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/e2e.yml/badge.svg)](https://github.com/dmlpYunus/multi-level-approval-system/actions/workflows/e2e.yml)

<img src="docs/images/demo.gif" alt="Two phones side by side. On the left, a trader sends an order to buy 1,000 THYAO at ₺60.00, ₺60,000 in all, which needs two approvals. On the right, Zeynep Çelik, approver at level 3, opens it from the notification and approves it; the phone then passes to Mert Kaya, approver at level 4, who sees one of two approvals given and approves too. The trader's order moves to the order history as Executed." width="880">

<sub>No screen is refreshed: each one updates live.</sub>

</div>

## At a glance

- **2,731 tests:** 1,193 in the backend, its integration tests on real PostgreSQL and Kafka; 1,438 in the web app; 100 end to end, in a real browser against the whole stack. GitHub Actions runs them.
- **Load test:** 3,450 orders in 1 min 45 s on an Apple M1, all executed, and none of the 12,530 requests failed. From an order to its execution, 316 ms at the 95th percentile ([Testing](#testing)).
- **Nothing lost, nothing rewritten:** events go through a transactional outbox to Kafka, so neither a crash nor a Kafka outage loses one, and every step is written to a hash-chained audit trail that the database will not let anyone change.
- **Security:** a one-time code (TOTP) for approving at the riskiest levels and for every bypass, signed webhooks, and secrets sealed with AES-GCM.

---

## What is this?

**Multi-Level Approval System is an approval gate.** Some actions are too risky for one person to start alone: before they run, the right people, and the right *number* of them, have to approve them within a time limit. Banks call this *maker-checker*, or the four-eyes principle: whoever asks for an action never approves it.

- Every request carries a **severity level**, from `0` to `5`. The system that asks for approval decides it by its own rule.
- A **rule** for each level decides how many approvals it needs, how long the approvers have, and whether approving takes a one-time code.
- The request runs only once its rule is met. Otherwise it is blocked: **nothing is ever approved because time ran out.**

The gate is built for two goals that pull against each other:

| Goal | What it means |
|---|---|
| **Security** | No single person, careless or with a stolen account, can push a risky request through: the requester never approves it, the riskier it is the more approvers it needs, and at the riskiest levels each approval takes a code from the approver's phone. |
| **Speed** | A legitimate request is not held up: approvers see it in the web app the moment it arrives, are told by e-mail and SMS, and decide in a few clicks. |

The gate knows nothing about the actions it protects. Any system puts a request behind it with one HTTP call and learns the outcome from a signed webhook, from Kafka or by asking: see [Put your own system behind the gate](#put-your-own-system-behind-the-gate). Payments, production deployments, access requests, mass announcements and price changes are the kind of actions it is made for.

**This repository shows the gate with a stock trading platform as its demo.** A buy or sell order gets a severity level from its amount, and large orders must be approved before they are sent to the (simulated) exchange. Two connected demo systems, an announcement system and an online shop, send sample requests of their own: they take the same path as a call to the API, and the systems' keys work over HTTP as well. The trading code and the two systems are only clients of the gate.

---

## Table of contents

- [Quick start](#quick-start)
- [Put your own system behind the gate](#put-your-own-system-behind-the-gate)
- [Features](#features)
- [Screenshots](#screenshots)
- [How approval works](#how-approval-works)
- [Architecture](#architecture)
- [Tech stack](#tech-stack)
- [Design decisions](#design-decisions)
- [Security](#security)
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

The first run builds the images and takes a few minutes. Then open **http://localhost:4200**. The login page lists the demo people on two tabs, **Users** and **Approvers and admins**: one click logs in as that person. The web app is in English by default, with a TR/EN switch. The API is also in Swagger UI at **http://localhost:8080/swagger-ui.html**.

`docker compose down` stops everything; `docker compose down -v` also deletes the database.

If another program on your machine already uses one of the ports (4200, 8080, 5432, 9092 or 9876), `docker compose up` stops with an error naming it. Pick another with `WEB_PORT`, `BACKEND_PORT`, `DB_PORT`, `KAFKA_PORT` or `EXCHANGE_PORT`: `WEB_PORT=4300 docker compose up --build --wait` puts the web app at **http://localhost:4300**. To keep the setting, put it in a `.env` file, as in `.env.example`.

### Demo users

Every demo user's password is `demo`. For the API, log in with `POST /api/auth/login`, copy the `accessToken` into **Authorize** in Swagger UI, and call the API as that user.

| Username | Name | Role |
|---|---|---|
| `trader`, `trader2` | Deniz Yılmaz, Selin Arslan | Trader |
| `requester` | Ayşe Şahin | Requester, for whom the Duyuru sistemi asks |
| `requester2` | Burak Aksoy | Requester, for whom the Online mağaza asks |
| `approver5`, `approver5b`, `approver5c` | Elif Demir, Murat Şen, Leyla Koç | Approver, level 5 |
| `approver4` | Mert Kaya | Approver, level 4 |
| `approver3` | Zeynep Çelik | Approver, level 3 |
| `approver2` | Can Öztürk | Approver, level 2 |
| `admin` | Umut Aydın | Admin |

With these approvers, levels 1 to 5 need 1, 1, 2, 3 and 3 approvals, from 6, 6, 5, 4 and 3 eligible approvers.

### Demo systems

Two connected systems come with the demo. Their keys are public, like the password `demo`, so they exist only with the demo data.

| System | Key | Request type | Code | How it sets the level |
|---|---|---|---|---|
| Duyuru sistemi | `mlas_demo_announcements_not_a_secret` | Mass announcement · Toplu duyuru | `announcement` | Level 5 above 1.000.000 recipients, level 4 above 100.000 |
| Online mağaza | `mlas_demo_price_changes_not_a_secret` | Price change · Fiyat değişikliği | `price-change` | Level 3 for a discount over 20% and up to 35% |

Each sends its sample requests for its requester, `requester` and `requester2`. A system with nothing pending sends its next sample at startup and whenever an approver or an admin logs in, and the **Send a sample request** button on the admin's Pending requests page sends one more. The samples' titles and details are in Turkish and are never translated; every screen shows a request type in its own language. Neither system has a webhook address.

### Try the demo in two minutes

Each browser tab logs in on its own, so the trader and an approver can be open side by side. The traders are on the Users tab of the login page, the approvers and the admin on the Approvers and admins tab.

1. **Send an order.** On the Users tab, click **Deniz Yılmaz**. Under New order, enter `THYAO`, Buy, `1000` and `60.00`, and press **Send order**. At ₺60,000.00 the order is level 3, which needs two approvals. It waits under Orders awaiting approval; the trader is shown neither its level nor its votes.
2. **Two approvers.** In a second tab, click **Zeynep Çelik**. Requests awaiting approval holds the order, `THYAO Buy ₺60,000.00`, beside the Online mağaza's sample price change. Click the order, press **Approve**, then **Confirm approval**: one of two approvals is in. Log out, click **Mert Kaya**, and approve the order the same way.
3. **Executed.** In the trader's tab, the order moves to the Order history as **Executed**, with no reload: the second approval sent it to the exchange simulator, which filled it.
4. **Three approvers, each with a code.** Log out, click **Elif Demir**, and click the announcement **Planlı bakım duyurusu** from the Duyuru sistemi. It is level 5 (Critical): it needs all three level-5 approvers, and approving it asks for a one-time code. Press **Approve**, type the demo code shown beside the One-time code field, and press **Confirm approval**. Do the same as **Murat Şen** and **Leyla Koç**: the third approval approves it.

   Level 5 gives ten minutes. If they ran out before you got there, the announcement expired, and logging in as Elif Demir brings the Duyuru sistemi's next one, at level 4 or 5: these three approve it the same way.
5. **The test mailbox and phone.** In Leyla Koç's top bar, the envelope and the phone count what she has not read. The mailbox holds an e-mail for each request she was asked to decide, the order and the announcement among them, and the phone the announcement's SMS: levels 4 and 5 text their approvers too. Each message opens its request in the web app.

Then, as **Umut Aydın** (Admin): add a user under Users and log in as them at once, change a level's rule under Level rules, connect a system under Connected systems, and find each change in the Audit trail.

### Running from source

To step through the code or change it, run the backend and the web app on your machine. You need Java 25 and Node.js 22.22.2 or newer on 22, 24.15 or newer on 24, or 26 and later. The dev server on port 4200 reloads on every change and forwards `/api` to the backend on port 8080.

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

## Put your own system behind the gate

A system asks for approval with one HTTP call under a key of its own, and learns the outcome from a signed webhook, from Kafka or by asking. The gate never reads what it is asked to approve: the system sends the level by its own rule, a title and labelled details, and the approvers read them as they were sent.

```mermaid
sequenceDiagram
    participant S as Your system
    participant G as Gate
    actor A as Approvers

    S->>G: POST /api/requests (system key)
    G-->>S: 201: requestId, status, decideBy
    G-->>A: Queue, e-mail, SMS
    A->>G: Approve (with a code at levels 4 and 5)
    G->>S: Webhook: APPROVED (signed)
    S->>G: GET /api/requests/{id}, at any time
```

The demo systems' keys work as they are, and the examples use the Duyuru sistemi's. A system of your own is connected by an admin under **Connected systems**, and its key is shown once.

### Send a request

```bash
curl -s http://localhost:8080/api/requests \
  -H 'Authorization: Bearer mlas_demo_announcements_not_a_secret' \
  -H 'Content-Type: application/json' \
  -d '{
        "id": "maintenance-2026-11-20",
        "level": 5,
        "requestedBy": "requester",
        "title": "Maintenance notice, all users",
        "details": { "Recipients": "1,200,000", "Channel": "App notification" }
      }'
```

The answer is `201 Created`, with the request's address in `Location`:

```json
{"id":"maintenance-2026-11-20","requestId":"4cda2d06-0d80-4903-9705-7a7bc92e82fe","status":"PENDING_APPROVAL","decideBy":"2026-11-18T04:01:43.929250Z"}
```

The request is now in the queues of its three eligible approvers, with its title and details, and they are told by e-mail and SMS.

| Field | Rule |
|---|---|
| `id` | The system's own id, unique among its requests: 1 to 100 letters, digits and `. _ : -`, the first a letter or a digit. |
| `level` | Decided by the system's own rule: a level that has a rule, `0` to `5`. A higher level is answered `422`, and a negative one `400`. Level `0` is approved at once. |
| `requestedBy` | The username of the person the request is for: an active user of any role, or the answer is `422`. That person cannot decide on it. |
| `title` | What approvers read first: 1 to 120 characters. |
| `details` | Labelled lines under the title, optional and kept in the order sent: at most 12, each label at most 40 and each value at most 200 characters. |

- **The answer holds no level, no counts and no approvers**, and neither do the status call and the webhook below. A system may show them to the person it asked for, who must not learn how the vote is going.
- **Sending again is safe.** The same `id` with the same content opens nothing new: the answer is `200` with the request found, so a call whose answer was lost can be sent again. The same `id` with other content is `409`. After a request expired, a new `id` asks again.

### Ask where it stands, or cancel it

```bash
curl -s http://localhost:8080/api/requests/maintenance-2026-11-20 \
  -H 'Authorization: Bearer mlas_demo_announcements_not_a_secret'
```

```json
{"id":"maintenance-2026-11-20","requestId":"4cda2d06-0d80-4903-9705-7a7bc92e82fe","status":"PENDING_APPROVAL","decideBy":"2026-11-18T04:01:43.929250Z"}
```

Once the request is decided, `status` is `APPROVED`, `REJECTED`, `EXPIRED` or `CANCELLED`, and `decideBy` is gone. A system finds only its own requests: another system's id is `404`.

```bash
curl -s -X POST http://localhost:8080/api/requests/maintenance-2026-11-20/cancel \
  -H 'Authorization: Bearer mlas_demo_announcements_not_a_secret'
```

This cancels a pending request on behalf of the person it is for. The answer is `204`, and `409` once the request is no longer pending or its deadline has passed.

### Hear the outcome: the webhook

A system connected with a webhook address is told how each of its requests ended. When one is approved, rejected, expired or cancelled, the gate POSTs to the address. Here a system connected with the code `deploy` hears that its request `release-42` was approved:

```http
POST /webhook HTTP/1.1
Content-Type: application/json
webhook-id: 8ccc32c1-34a4-48b9-9eec-537caf2a6348
webhook-timestamp: 1794973921
webhook-signature: v1,BPGqOjjcnJJr2DFnPeTmOEbWBZbyPfd6IaymIR3dcsw=

{"event":"APPROVED","requestId":"8ccc32c1-34a4-48b9-9eec-537caf2a6348","type":"deploy","id":"release-42","occurredAt":"2026-11-18T03:52:01.738670Z"}
```

`event` is `APPROVED`, `REJECTED`, `EXPIRED` or `CANCELLED`, `requestId` the gate's id, `type` the system's code and `id` the system's own. The body never holds the reason, who decided, a bypass, the level or the counts.

**Check the signature.** It is the [Standard Webhooks](https://www.standardwebhooks.com/) scheme: `webhook-signature` is `v1,` and the Base64 of the HMAC-SHA256 of `webhook-id.webhook-timestamp.body`. The key is the system's signing secret (`whsec_…`) without its `whsec_` prefix, Base64-decoded: an HMAC keyed with the secret's text does not match. A Standard Webhooks library verifies it given the whole secret. By hand, in Python:

```python
import base64, hashlib, hmac, time

def verify(secret: str, headers, body: bytes, tolerance=5 * 60) -> bool:
    msg_id = headers["webhook-id"]
    timestamp = headers["webhook-timestamp"]
    if abs(time.time() - int(timestamp)) > tolerance:  # too old or too new: perhaps replayed
        return False
    key = base64.b64decode(secret.removeprefix("whsec_"))  # the key is the Base64 after whsec_, decoded
    signed = msg_id.encode() + b"." + timestamp.encode() + b"." + body
    expected = "v1," + base64.b64encode(hmac.new(key, signed, hashlib.sha256).digest()).decode()
    return any(hmac.compare_digest(expected, s) for s in headers["webhook-signature"].split())
```

Pass `body` as the bytes received, before any JSON parsing.

**Answer with a 2xx status** to take the webhook. Anything else is a failed delivery: another status, a redirect included, no answer within 10 seconds, or an address that cannot be reached. A failed delivery is sent again after a minute, then twice as long each time, at least once an hour, until it is taken. A receiver that is down holds up no other delivery.

**Delivery is at least once.** A webhook can arrive more than once. Its `webhook-id` is the gate's request id, the same on every attempt, so drop one you have seen. Each attempt has a timestamp of its own, and goes to the address, signed with the secret, that the system has when it is sent.

**The address holds no secret.** The receiver knows the gate by the signature. A webhook address is shown on the list of systems and kept in the audit trail, so one with a user name or a password is refused, and a secret in its query string, which cannot be told from an ordinary parameter, would be shown and kept the same.

The demo systems have no webhook address. To try one, connect a system of your own as the admin under Connected systems, with your receiver's address: its key and its webhook signing secret are shown that once, and the key works with the commands above. The backend runs in a container, so with Docker Desktop a receiver on your own machine is at `http://host.docker.internal:<port>/…`. The gate does not call a private address: `localhost`, a loopback, private, link-local or multicast address, or a name that resolves to one, which is refused when the system is saved or, for a name, when the webhook is sent. A name is checked when the webhook is sent, before it connects: a host whose DNS answer changes between the check and the connection is not caught. Set `WEBHOOK_ALLOW_PRIVATE=true` for receivers on your own machine or network, such as this one.

### Read every event: Kafka

Every event of the engine goes to the Kafka topic `approval-events`, keyed by the id of the request's subject:

- `ApprovalRequested`, with the level, the eligible approvers' user ids, the quorum, the deadline, the title and the details;
- `DecisionRecorded`, one approver's decision and reason;
- `ApprovalGranted`, `ApprovalRejected`, `ApprovalExpired` and `ApprovalCancelled`, how it ended;
- `ApprovalReminderDue`, at half and at 90% of the time, with the approvers who have not decided.

The `__TypeId__` header names the event. The events about one subject share a key, and with it a partition; two systems may use the same id, so a consumer tells subjects apart by their type and id. Each event is published on its own after its commit, so the topic promises no order between events, not even between those about one subject: the decision that settles a request and the outcome it brings, for one, can arrive either way round.

The topic is for the organisation's trusted internal services, such as a notification or a reporting service: it carries levels, approvers and reasons, which the requester must not see. A system that shows the outcome to its own users takes it from the webhook or the status call, which carry the outcome alone. To watch the topic:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:29092 \
  --topic approval-events --from-beginning --formatter-property print.headers=true
```

A consumer on your machine reaches the broker at `localhost:9092` (`KAFKA_PORT`). [`KafkaExternalizationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/KafkaExternalizationTests.java) checks what reaches the topic.

### Using the engine in another domain

The second way in is from inside the application, in Java, with no HTTP: the trading module asks the engine this way. Any other domain plugs in the same way, here with expense claims:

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

[`ExpenseClaimTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/expenses/ExpenseClaimTests.java) runs this code: a claim is paid once two approvers have approved it. Another overload of `submit` also takes the labelled details. Rejections, expiry and cancellation arrive the same way, as `ApprovalRejected`, `ApprovalExpired` and `ApprovalCancelled`. A build-time test (`ApplicationModules.verify()`) fails if the `approval` module ever depends on another module's code.

---

## Features

**The gate**
- **An API for any system.** One HTTP call with a system key puts a request behind the gate, and a repeat is safe. The outcome comes back as a signed webhook, on Kafka, or from a status call. ([Put your own system behind the gate](#put-your-own-system-behind-the-gate))
- **One queue for every kind of request.** Approvers see orders, announcements and price changes side by side, each with its title and its details, sorted by time left with a countdown, and updated live. Next to each one they see who it is for: their name, their role and since when.
- **Rules for each level.** The admin sets each level's rule: how many approvals it needs (a number, a majority or all of the eligible approvers), how long the approvers have (1 minute to 24 hours), whether approving takes a code, and whether the approvers are texted. A change applies to new requests.
- **One-time codes.** Approving at levels 4 and 5, by default, and every bypass take a TOTP code (RFC 6238) from the person's phone, checked on the server in the same call. So do these changes of an admin, and the other admins are told of each by e-mail and SMS: adding or reopening an approver or an admin, resetting a password or a code, changing a level's rule, connecting a system, renewing its key and reopening a closed one. A code is accepted once, and the next one is needed after it; five wrong codes in a row close code entry for 5 minutes, and each lock after it lasts twice the one before (10, 20 minutes...), up to a day; the screen says until when. In the demo the current code is shown beside the field; in real use each approver and admin links an authenticator app at the first login, with a QR code.
- **Notifications.** In the app, a live queue, a short notice and a browser notification; by e-mail, over SMTP; by SMS, through a webhook or a sender of your own. Reminders go out at half and at 90% of the time, and alerts to the admins after a bypass, a reduced quorum, a request nobody may approve, another admin's change that takes a code, a new e-mail address or phone number of an approver or an admin, or the closing of one. The demo has a test mailbox and a test phone for each approver and admin. ([Notifications](#notifications))
- **Audit trail.** Every step of every request and every change an admin makes, in one hash-chained trail that the database will not let anyone change; the admin checks the chain on demand. ([Audit trail](#audit-trail))
- **Management.** The admin adds and closes users, connects systems, renews their keys and closes them, and changes the rules of the levels.

**The demo's roles**
- **Trader.** Places buy and sell orders. The system sets each order's level from its amount; the trader neither chooses nor sees it. Can cancel an order while it waits for approval and its deadline has not passed, and send again one that expired or was not executed. Follows each order live: awaiting approval, approved, executed.
- **Requester.** Follows the requests that the connected systems sent for them in My requests: the pending ones first, then the last ten settled, with their type, title, status and deadline, and never a level, a count or an approver. The list updates live.
- **Approver.** Sees a request the moment it needs a decision, with a countdown to its deadline. Next to an order, sees who is behind it: their last ten settled orders and hints such as an unusual amount or an order split in several. Approves or rejects with an optional reason, with a code where the level asks for one. Sees the other votes only after deciding, and has a decision history.
- **Admin.** Follows every pending request with each eligible approver's vote, and a mark on one that has no eligible approver. Approves one alone (bypass) with a reason and a code, never a request of their own, and the other admins are told of it; rejects one alone with a reason, never a request of their own. Manages users, connected systems and level rules, browses the audit trail, checks its chain, and sends sample requests in the demo.

**Platform**
- Event-driven from end to end: screens follow a live stream and poll only while it is down.
- An event that does not reach its listener, because Kafka is down or the listener failed, is handed over again until it does.

---

## Screenshots

Playwright takes these from the demo data, so they match the current UI: `cd e2e && npm run screenshots` with the stack running, within ten minutes of its start, since the request card is the level-5 sample. If ffmpeg is installed, the same command records the GIF at the top of this page. It also draws the repository's social preview, `docs/images/social-preview.png`. The [Turkish README](README.tr.md#ekran-görüntüleri) shows the Turkish interface.

| Login: the demo people, one click away | Approver: orders and the systems' requests in one queue |
|---|---|
| ![The login page on the Approvers and admins tab: Elif Demir, Leyla Koç and Murat Şen at level 5, Mert Kaya at level 4, Zeynep Çelik at level 3, Can Öztürk at level 2 and Umut Aydın, admin, above the username and password form](docs/images/login.png) | ![Elif Demir's queue with three requests: a level-5 mass announcement, a level-3 price change and a level-3 order, with the order open below it: the trader's past orders, the order's facts and the Approve and Reject buttons](docs/images/approver-queue.png) |

| A connected system's request | The one-time code, with the demo code beside it |
|---|---|
| <img src="docs/images/request-card.png" alt="The card of the announcement Planlı bakım duyurusu: level 5, the countdown, the requester, the system, the approval rule 3 of 3 eligible approvers, the deadline, the one-time code, its details as the system sent them, 0 of 3 approvals and the decision buttons" width="440"> | <img src="docs/images/code-field.png" alt="The decision panel after Approve: the approvals still needed, the One-time code field with the demo code beside it, and the Back and Confirm approval buttons" width="440"> |

| Test mailbox | Test phone |
|---|---|
| ![Elif Demir's test mailbox over the dimmed desk, with the e-mail Awaiting your approval: Planlı bakım duyurusu open: its sender, recipient, date, text, link and an Open the request button](docs/images/mailbox.png) | ![Elif Demir's test phone: a lock screen with the time and the date, and the SMS for Planlı bakım duyurusu with its deadline and link](docs/images/phone-sms.png) |

| Admin: users | Admin: connected systems |
|---|---|
| ![The Users page: the eleven demo accounts with their role, level, e-mail address, phone number and status](docs/images/admin-users.png) | ![The Connected systems page: Duyuru sistemi and Online mağaza, with their request types, codes and status](docs/images/admin-systems.png) |

| Admin: level rules | Trader: orders and their progress |
|---|---|
| ![The Level rules page: levels 0 to 5 with the approvals they need, their time limit, the code, SMS and an Edit button](docs/images/admin-policies.png) | ![The trader's orders: the new order form, the last ten orders as a strip, the orders awaiting approval with the steps of one, and the order history](docs/images/trader-dashboard.png) |

| Approver: after their own decision | Admin: pending requests and every vote |
|---|---|
| ![The decision receipt: one of two approvals recorded, waiting for the other approvers, and the order in Today's decisions](docs/images/approval-detail.png) | ![The admin's pending requests, orders and samples, with each eligible approver's vote, the rejection reason and the bypass](docs/images/admin-pending.png) |

| Admin: the audit trail with its chain verified | Approver on a phone |
|---|---|
| ![The audit trail: integrity verified, and every step of every request, the latest first, with each entry's hash](docs/images/audit-trail.png) | <img src="docs/images/approver-phone.png" alt="A request on a phone: the amount, the requester, a risk signal, their last five orders and the Reject and Approve buttons" width="260"> |

---

## How approval works

### Core concepts

| Term | Meaning |
|---|---|
| **Request** | Something that needs approval before it may run: an order, an announcement, a price change. |
| **Severity level** | `0` to `5`, the levels that have a rule. The system that asks for approval decides it. Level `0` passes without approval. |
| **Approval level** | Each approver has one. Approval is hierarchical: an approver may decide on any request whose level is less than or equal to theirs. |
| **Rule (policy)** | What one level asks for: how many approvals (quorum), how long the approvers have (timeout), whether approving takes a code, and whether the approvers are texted. |
| **Decision** | One approver's approve or reject on one request. |
| **Outcome** | `APPROVED`, `REJECTED`, `EXPIRED` or `CANCELLED`. An expired request never runs; it can be submitted again, as a new request. |

### Key rules

The complete rules, with worked examples, are in [`docs/business-rules.md`](docs/business-rules.md). In short:

- **Hierarchical approvers.** Everyone at or above the request's level is eligible, except the requester. In real use, an approver must also have linked a phone for the codes.
- **Approved** the moment enough approvals arrive, and the request runs immediately.
- **Rejected** the moment approval becomes mathematically impossible. There is no waiting for the deadline.
- **Not enough approvers?** The quorum falls back to a majority of those available, every admin is alerted, and the request is marked as reduced, on its page and in its row of the admin's pending requests and of the approver's queue. If nobody is eligible, only an admin decides. The requester is never blocked.
- **Codes.** At a level whose rule asks for one, approving takes the approver's one-time code. Rejecting never does.
- **Expired requests never run**, not even with an admin's approval. They can be submitted again, as new requests.
- **The requester sees the outcome, not the vote:** never the level, the counts, the approvers or their reasons.

### Default rules (trading demo)

The order amounts are the trading module's own (`trading_level_threshold`). The rules are the ones the database migrations create (`severity_policy`); the admin changes those of levels 1 to 5 on the Level rules page.

| Level | Order amount (TL) | Required approvals | Timeout | Code | SMS | In the demo |
|---|---|---|---|---|---|---|
| 0 | below 1,000 | none (passes automatically) | – | – | – | – |
| 1 | 1,000+ | 1 | 60 min | – | – | 1 of 6 eligible |
| 2 | 10,000+ | 1 | 45 min | – | – | 1 of 6 |
| 3 | 50,000+ | 2 | 30 min | – | – | 2 of 5 |
| 4 | 250,000+ | majority of eligible approvers | 15 min | ✓ | ✓ | 3 of 4 |
| 5 | 1,000,000+ | all eligible approvers | 10 min | ✓ | ✓ | 3 of 3 |

### Request lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING_APPROVAL: submitted (level ≥ 1)
    [*] --> APPROVED: submitted (level 0)
    PENDING_APPROVAL --> APPROVED: quorum reached or admin bypass
    PENDING_APPROVAL --> REJECTED: approval impossible or admin rejection
    PENDING_APPROVAL --> EXPIRED: deadline passed
    PENDING_APPROVAL --> CANCELLED: requester cancelled
    APPROVED --> EXECUTED: an order the exchange filled
    APPROVED --> FAILED: an order the exchange refused, or never answered for
```

`EXECUTED` and `FAILED` are an order's own: the trading module adds them after the gate's outcome.

### End-to-end flow of an order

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
    Note over App,K: amount → level 3<br/>order and policy snapshot<br/>saved in one transaction
    App-->>A: Live update, e-mail
    A->>App: Approve, two of them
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

The backend is a **modular monolith** built with Spring Modulith: one deployable application split into modules with enforced boundaries. A module uses another only through its public API, and most of what happens reaches the other modules as events. Events are stored in the database first (transactional outbox) and then published to Kafka; one that does not get through is handed over again until it does. The web app hears about changes over server-sent events.

Every event of the approval engine is published to the Kafka topic `approval-events`, keyed by the subject's id. Pending requests whose deadline has passed are expired by a scheduled job, and another reminds the approvers who have not decided, at half and at 90% of the time.

```mermaid
flowchart TB
    UI[Angular web app] <-->|REST + SSE| API
    SYS[Connected systems] -->|REST, system key| API

    subgraph Backend [" "]
        API[REST API<br/>Spring Boot backend]
        integration[integration<br/>connected systems,<br/>webhooks]
        trading[trading<br/>orders, the demo domain]
        approval[approval<br/>the generic engine]
        policy[policy<br/>level rules]
        identity[identity<br/>users, login, codes]
        secrets[secrets<br/>sealed secrets]
        audit[audit<br/>hash-chained trail]
        notification[notification<br/>live updates,<br/>e-mail, SMS]
        execution[execution<br/>sends orders on]
        API --> integration
        API --> trading
        API --> approval
        integration --> approval
        trading --> approval
        approval --> policy
        approval --> identity
        integration --> secrets
        identity --> secrets
        approval -.-> integration
        approval -.-> trading
        approval -.-> audit
        approval -.-> notification
        trading -.-> notification
        identity -.-> integration
    end

    Backend --- DB[(PostgreSQL)]
    trading -.->|order-events| Kafka{{Kafka}}
    approval -.->|approval-events| Kafka
    Kafka -.->|order-events| execution
    execution -->|TCP| SIM[Exchange simulator]
    integration -->|signed webhooks| SYS
```

The box is the Spring Boot backend. Solid arrows are calls, dotted arrows events. The exchange's answer reaches `trading` as an event of `execution`. The admins' changes in `identity`, `policy` and `integration` reach `audit` as events too.

| Module | Responsibility |
|---|---|
| `approval` | The generic engine: requests, decisions, quorum, codes asked for, expiry and reminders. Knows nothing about orders, announcements or prices. |
| `policy` | Severity levels and their rules, which the admin changes. |
| `integration` | Connected systems: their keys, the system API, the webhooks, My requests, and the demo systems with their samples. |
| `identity` | Users, roles, login, one-time codes and the first admin. |
| `secrets` | Seals the secrets kept in the database, the codes' and the webhooks', with AES-GCM under `ENCRYPTION_KEY`. |
| `notification` | Live updates, e-mail and SMS, reminders and admin alerts, and the demo's test mailbox and phone. |
| `audit` | Append-only, hash-chained record of every step of every request and every admin change, written in the same transaction. |
| `trading` | Demo domain: orders, their level from the amount, and who is behind each one. |
| `execution` | Reads approved orders from Kafka and sends them to the exchange simulator over TCP. An order the exchange does not answer for is tried again through retry topics, without holding up the others, and ends on a dead-letter topic. |

### Notifications

Approvers and admins are told of what concerns them in the web app, by e-mail and by SMS. Traders and requesters follow their own in the web app, and get no e-mail and no SMS. A message goes only to someone whose account is open. The web app needs no setup; e-mail and SMS go out once they are set up, as below.

| Event | To | In the app | Browser | E-mail | SMS |
|---|---|---|---|---|---|
| New request | Eligible approvers | Live list and a toast | If they allowed it | ✓ | At levels with SMS |
| 50% of the time has passed | Approvers who have not decided | – | – | ✓ | At levels with SMS |
| 90% of the time has passed | Approvers who have not decided | – | – | ✓ | ✓ (every level) |
| Bypass | Every other admin | A toast | – | ✓ | ✓ |
| Quorum reduced, or no eligible approver | Every admin | A toast | – | ✓ | – |
| An admin's change that takes a code, a new e-mail address or phone number of an approver or an admin, or the closing of one | Every other admin | – | – | ✓ | ✓ |
| A new e-mail address or phone number of an approver or an admin | The person, where they were reached before | – | – | At the old address, if it changed | At the old number, if it changed |
| Request decided or settled | Eligible approvers and admins | Live update | – | – | – |
| Request submitted or settled | Its requester | My requests updates | – | – | – |
| Order placed or settled | Its trader | The orders update | – | – | – |
| Audit entry written | Every admin | The audit trail updates | – | – | – |

A request that needs no approval (level 0) sends no message and raises no alert. A toast is a short notice on the screen, with a button that opens the request; on an alert to the admins, the button opens the pending requests, or the audit trail after a bypass. Browser notifications work only while the tab is open, and show only while it is out of sight; an approver turns them on from the user area of the top bar, and the browser then asks for permission.

**What a message holds.** Only the request's type, its title, its deadline and a link that opens it in the web app (`APP_URL`): no approve button, no details, no requester, no level and no counts. The link is not signed, and it still requires login; in an alert to the admins it opens the page that deals with the alert. The alert of an admin's change is about no request: it holds the change, the name of the user or the system it was made to or the level's number, the name of the admin who made it, and a link to the audit trail, and never a password, a key or a code, nor the new address or number. E-mails are plain text. They are written in `NOTIFICATION_LANGUAGE` (`en` or `tr`), with the deadline in `NOTIFICATION_TIME_ZONE`.

**The test mailbox and phone.** With the demo data, an approver or an admin has a mailbox and a phone in the top bar, each with a count of what is unread among the messages it shows. Each shows that person's own messages and no one else's (the newest 50), written as they would have been sent, in the language of the screen. They need no setup, and work alongside a real sender when there is one.

**E-mail.** Set `MAIL_HOST` and `MAIL_FROM`, and the e-mails go out through that SMTP server; `MAIL_PORT` is 587 unless set. Port 465 uses TLS from the start. Any other port upgrades with STARTTLS when the server offers it, and requires it when `MAIL_USERNAME` is set: without a user name, a server that offers no STARTTLS gets the e-mail in clear text. With `MAIL_USERNAME`, the system logs in, and then only over TLS: a server that offers no STARTTLS is refused, so the password never goes in clear text. A server that uses TLS from the start on a port other than 465, such as 2465, is not supported. Without `MAIL_HOST`, no e-mail is sent. With SendGrid, for example, `MAIL_HOST` is `smtp.sendgrid.net`, `MAIL_USERNAME` is `apikey` and `MAIL_PASSWORD` is the API key.

**SMS.** Set `SMS_WEBHOOK_URL`, and every SMS is `POST`ed there as JSON: `{"to": "+905551234567", "text": "…"}`. With `SMS_WEBHOOK_TOKEN`, the request carries `Authorization: Bearer <token>`, and the receiver knows the gate by that token. Over `http`, the token travels in clear text: use `https` unless the webhook is on the same machine or network. The backend logs a warning at startup when a token goes over `http` to a host that is not written as local: `localhost`, a loopback or private address, or a name without a dot. A 2xx answer counts as sent; any other answer, no answer within 10 seconds, or a redirect is a failure, and the answer's body is never read. A failure's log line and record name neither the address, which may carry the provider's key, nor the token, the number or the text.

**A provider of your own.** Where a webhook does not fit, a bean of your own that implements `SmsSender` sends the SMS instead. Put the class in the `notification` module, beside `SmsSender`, in `backend/src/main/java/io/github/dmlpyunus/approvalsystem/notification/`. Marked `@Primary`, it takes the webhook's place; with no webhook set, it is the sender on its own. A `RuntimeException` says the message was not handed over, and the SMS is tried again.

```java
package io.github.dmlpyunus.approvalsystem.notification;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary // takes the place of the webhook
class ProviderSmsSender implements SmsSender {

    @Override
    public void send(String phoneNumber, String text) {
        // call the provider here; throw when it does not take the message
    }
}
```

**Delivery.** One message goes to each recipient and channel. One that fails is tried again after 30 seconds, then after a minute, two, four and so on, up to ten minutes, until the next try would come after the message is of use: the request's deadline, or 24 hours after an alert to the admins was written. It is then given up. A message that was sent is not sent again, unless the outcome of its try was lost, as when the backend stops in the middle of a send: that try is made again after ten minutes, and the message may arrive twice. A message to someone whose account was closed in the meantime is dropped, not sent, and so is a new-request message or a reminder whose request was decided in the meantime, or that its recipient has decided on. A message whose first try comes only after the time it is of use, as after the backend was down, is dropped too: one after the request's deadline, or more than 24 hours after an alert to the admins was written. An alert to the admins goes out whatever became of the request. A provider that fails or hangs holds up neither a decision nor the other channel.

**What is kept.** A message is a row of the `notification_message` table, sent or not, with its recipient's name and address and the request's type, title and deadline, or, for the alert of an admin's change, who made which change to what. A job deletes a row `NOTIFICATION_RETENTION` (default `90d`) after it was written, once it is settled: anything that no longer waits to be sent. A message that still waits to be sent is never deleted, however old. The test mailbox's and phone's messages are rows of the same table.

Another channel, a chat for example, connects in one of two places:

- **Kafka, from outside.** Every event of the approval engine is published to the `approval-events` topic ([Read every event: Kafka](#read-every-event-kafka)). `ApprovalRequested` carries the eligible approvers' user ids, the deadline, the title and the details; other events report each decision and how the request ended, and `ApprovalReminderDue`, when half and when 90% of the time has passed, carries the user ids of the approvers who have not decided. A chat service can subscribe to the topic and post its messages without a change to this application.
- **A listener, inside.** A new channel is one more listener in the `notification` module, next to the ones that turn events into live updates (`LiveMessages`) and into e-mail and SMS messages (`MessagePlanner`).

### Audit trail

Every step of every request, from its submission through each decision to how it ended, and every change an admin makes are written to one trail, inside the transaction that made them:

- **The engine's entries:** a request submitted, with its level, the numbers of required and of eligible approvers, its deadline, its title and its details; each decision, with its reason; approved, flagged when it was a bypass; rejected; expired; cancelled.
- **The admins' changes:** a user added, changed, closed or reopened; a password or a code reset; a level's rule changed; a system connected, changed, given a new key, closed or reopened. A change keeps the values before and after, and a change that changes nothing writes no entry.
- **Account events,** tied to no request: `ADMIN_CREATED`, the first admin made from the environment, and `ADMIN_RECOVERED`, an admin recovered from the server, both with no actor (the page shows "System"); `PASSWORD_CHANGED`, a person's own choice of a password at the first login or later; `CODE_LINKED`, a person linked a phone; and `CODE_LOCKED`, code entry closed after too many wrong codes in a row; the last three name the person as the actor. A lock is recorded and raises no alert.

No entry holds a password, a key, the hash of a key or a secret. A reminder is not a step, and is not recorded. Each entry stores the hash of the one before it, so a changed, removed or reordered entry breaks the chain from that entry on, and the database refuses to change or delete entries anyway. The admin checks the chain on the Audit trail page, which recomputes every hash and names the first entry that fails. Why the trail is not read from Kafka: [ADR 0001](docs/adr/0001-hash-chained-audit-trail.md).

---

## Tech stack

| Technology | Used for | Why |
|---|---|---|
| Java 25 | Language | Latest long-term support release: records, pattern matching, virtual threads |
| Spring Boot | Backend framework | Mature ecosystem, security, transactions |
| Spring Modulith | Module boundaries, events | Enforced boundaries and a built-in transactional outbox |
| Apache Kafka (KRaft) | Event streaming | Partitioned, replayable event log for systems outside the application |
| PostgreSQL | Database | `timestamptz`, `numeric`, strong constraints |
| Hibernate / JPA + Flyway | Persistence, schema migrations | Optimistic locking, versioned schema |
| Angular 21 + PrimeNG 21 | Frontend | Structured framework, rich data tables. PrimeNG 21 is the last MIT-licensed release; later versions need a commercial license key |
| Spring Mail (Jakarta Mail) | E-mail | Plain SMTP, so any provider that takes SMTP will do |
| springdoc-openapi | API documentation | Swagger UI generated from code |
| JUnit 5 + Testcontainers | Testing | Real PostgreSQL and Kafka in tests |
| Docker Compose | Local run | One command to start everything |
| GitHub Actions | CI | Build and test on pushes to `main` and pull requests; the backend and frontend checks run when their folder changes, the end-to-end tests on every one |

---

## Design decisions

| Decision | Why |
|---|---|
| A modular monolith, not microservices | One deployable and one database: a step, its events and its audit entry are committed together. Spring Modulith checks the module boundaries on every build, so a module can still move out into a service of its own. |
| Events through a transactional outbox | An event is stored in the same transaction as the change behind it and published after the commit, so neither a crash nor a Kafka outage loses it. |
| Kafka, not RabbitMQ | A replayable log: the events about one order share a partition, and systems outside the application can read them again later. Retry topics and a dead-letter topic keep an exchange that does not answer from holding up other orders. |
| The asking system decides the level | Only it knows what its action risks, as the trading module knows an order's amount. The engine stores the title and the details for the approvers and never reads them, so it learns no domain. |
| The webhook and the status call carry the outcome alone | A system may show them to the person it asked for. The level, the counts and the approvers would tell that person whom to press, so only Kafka, for trusted internal services, carries them. |
| One-time codes are TOTP, worked out on the server | Any authenticator app works, no outside service is called, and the code is checked in the same call as the decision, so the API cannot skip it. |
| Expired requests never run | A request that waited past its deadline may no longer be wanted. Sending it again makes a new request, with a new deadline and new approvals. |
| The audit trail is written inside each step's transaction, not read from Kafka | Events reach Kafka after the commit and in no fixed order, so a trail read from Kafka could miss a step or show an approval before the decision behind it. The full record: [ADR 0001](docs/adr/0001-hash-chained-audit-trail.md). |

---

## Security

| Threat | Countermeasure | Proof |
|---|---|---|
| Calls from someone who is not logged in, or in the wrong role | Short-lived signed JWTs (HS256). Each endpoint checks the caller's role: only traders place orders, only approvers decide, only admins bypass and manage. Traders see only their own orders. The sessions of an account that is closed, or whose password or code an admin resets, end at once, and so do the other sessions of a person who chooses a new password: their open live streams are closed, and their next call is refused. The web server that serves the app sends a content security policy (scripts only from the app's own files), refuses to be shown in a frame, and names no version in its `Server` header; it passes every `/api` path to the backend. | [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java), [`LiveUpdatesTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/LiveUpdatesTests.java), [`csp.spec.ts`](e2e/tests/csp.spec.ts) |
| A stolen password | Approving at a level that asks for a code (4 and 5 by default) and every bypass also take the person's one-time code from their phone, checked on the server in the same call: calling the API directly does not skip it. An admin's password alone does not add or reopen an approver or an admin, reset a password or a code, change a level's rule, connect a system, renew its key or reopen a closed one: each of these eight takes the admin's code too. Changing a user's details, an approver's level or a system's webhook address, and closing a user or a system, take no code. Passwords are bcrypt hashes, and tokens expire. | [`ApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/ApiTests.java), [`ApprovalServiceTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalServiceTests.java), [`UserAdministrationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/UserAdministrationTests.java), [`PolicyEditorTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/policy/PolicyEditorTests.java), [`SystemAdministrationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/SystemAdministrationTests.java), [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java) |
| A code reused or guessed | A code is accepted once: after it, that code and every earlier one are refused, and the next one is needed. Five wrong codes in a row close code entry for 5 minutes, to the right code too; each lock after it lasts twice the one before (10, 20 minutes...), up to a day. The refusal says until when (`lockedUntil`), and the screen shows it. | [`OneTimeCodesTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/OneTimeCodesTests.java), [`ApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/ApiTests.java) |
| A leaked database | Passwords are bcrypt hashes and system keys SHA-256 hashes. The code secrets and the webhook signing secrets are sealed with AES-GCM under `ENCRYPTION_KEY`, which the database does not hold. | [`SecretCipherTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/secrets/SecretCipherTest.java), [`SystemKeyTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/SystemKeyTest.java), [`OneTimeCodesTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/OneTimeCodesTests.java), [`ConnectedSystemsTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/ConnectedSystemsTests.java) |
| A forged webhook | Every webhook is signed with its system's own secret (HMAC-SHA256, Standard Webhooks) over its id, its timestamp and its body; the receiver checks the signature and the timestamp. | [`WebhookSignatureTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/WebhookSignatureTest.java), [`WebhookTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/WebhookTests.java) |
| A stolen system key | One key for each system: it opens only `/api/requests`, and there only that system's own requests. The admin renews it, and the old key stops at once, or closes the system. | [`SystemAdministrationTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/SystemAdministrationTests.java), [`RequestApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/RequestApiTests.java), [`SecurityTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/SecurityTests.java) |
| One person pushes a dangerous request through | Multi-party quorum. Requesters can never approve their own request, and an approver does not even find it. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`ApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/ApiTests.java) |
| Two approvers decide at the same moment | Optimistic locking: one decision is recorded; the other is refused, and its approver is asked to reload and decide again. No decision is counted twice. | [`ApprovalServiceTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalServiceTests.java) |
| Approvers are unreachable | The request expires and is blocked. It is never auto-approved, and an expired request cannot be revived. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`ExpiryJobTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ExpiryJobTests.java) |
| Admin bypass is abused | A mandatory reason and the admin's code, an alert to every other admin, and a flagged audit entry. Admins can neither bypass nor reject their own requests. | [`ApprovalRequestTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/ApprovalRequestTest.java), [`ApiTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/ApiTests.java), [`MessagePlannerTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/MessagePlannerTests.java), [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| An admin's change is abused | Every change that takes the admin's code, as listed for a stolen password, is told to every other admin by e-mail and SMS: who made it, which change, and to which user, system or level. So are two that take none, as either could keep the next alert from those who would read it: a new e-mail address or phone number of an approver or an admin, which the person also hears of at the address or number they had, and the closing of an approver or an admin. The other changes that take no code are told to nobody: a user's name, an approver's level, a trader's or a requester's details, adding, closing or reopening a trader or a requester, a system's name, request type or webhook address, and closing a system. The audit trail keeps every change an admin makes, with its values before and after. | [`MessagePlannerTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/MessagePlannerTests.java), [`MessageDeliveryTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/MessageDeliveryTests.java), [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Too few approvers to reach the quorum | The quorum falls back to a majority of the eligible approvers, and every admin is alerted. | [`QuorumTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/QuorumTest.java), [`MessagePlannerTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/notification/MessagePlannerTests.java) |
| Someone edits history afterwards | Each audit entry stores the hash of the previous one, so any change breaks the chain. The database also refuses to change or delete entries. | [`AuditTrailTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/audit/AuditTrailTests.java) |
| Message delivered twice | Idempotent consumers: the exchange answers an order it has seen with its first answer, and an order ignores an outcome it already has. A webhook receiver drops a `webhook-id` it has seen. | [`TradeOrderTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/trading/TradeOrderTest.java), [`ExchangeSimulator`](exchange-simulator/ExchangeSimulator.java), [`WebhookTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/integration/WebhookTests.java) |
| Kafka is down, or a listener fails | The event waits in the database and is handed over again, a minute later at first and less often after each failure. | [`EventResubmissionTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/EventResubmissionTests.java) |
| The backend stops while an event is on its way to a listener | The event is marked failed about five minutes later and handed over again like any other. | [`EventResubmissionTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/EventResubmissionTests.java) |
| A deployment keeps the development secrets | The backend refuses to start with the development `JWT_SECRET` or `ENCRYPTION_KEY` unless the demo data is on, and the message names the variable. | [`SigningKeyTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/SigningKeyTest.java), [`SecretCipherTest`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/secrets/SecretCipherTest.java) |
| The demo's public passwords and keys in real use | Without the demo data, a database that holds the demo accounts is refused at startup; with it, a database in real use is. | [`RealModeTests`](backend/src/test/java/io/github/dmlpyunus/approvalsystem/identity/RealModeTests.java) |
| Backing services reachable from the network | PostgreSQL, Kafka, the exchange simulator and the backend's own port are opened on 127.0.0.1 only. The web port (`WEB_PORT`) is open on every interface and forwards every `/api` path, so the whole API is reachable on the network over plain HTTP: real use puts HTTPS in front of it, as in [Real use](#real-use). | [`docker-compose.yml`](docker-compose.yml) |

---

## API

Swagger UI at `/swagger-ui.html` describes each endpoint with its request, its answers and its refusals, generated from the code. Every endpoint below needs a user's bearer token, except where **Who** says otherwise; `/api/requests` takes a system key and nothing else. Staff means approvers and admins. An answer is `200` unless the table says otherwise.

| Method | Endpoint | Who | What it does |
|---|---|---|---|
| `POST` | `/api/auth/login` | anyone | Log in; returns a bearer token |
| `GET` | `/api/auth/me` | any user | Who I am |
| `GET` | `/api/config` | anyone | Whether the installation runs with the demo data |
| `GET` | `/api/demo/users` | anyone, demo only | The people one click away on the login page |
| `GET` | `/api/auth/code/demo` | staff, demo only | My one-time code to use now |
| `POST` | `/api/auth/password` | any user, real use only | Choose a password of my own: the step of the first login, and open at any time after it |
| `POST` | `/api/auth/code/setup` | staff, first login | Start linking my phone: the key and its `otpauth` link |
| `POST` | `/api/auth/code/confirm` | staff, first login | Finish linking my phone with its first code |
| `POST` | `/api/requests` | system key | Put a request behind the gate: `201`, or `200` for a repeat |
| `GET` | `/api/requests/{id}` | system key | Where a request of mine stands |
| `POST` | `/api/requests/{id}/cancel` | system key | Cancel a pending request of mine: `204` |
| `GET` | `/api/my-requests` | requester | My requests: the pending ones, then the last ten settled |
| `GET` | `/api/request-types` | requester, staff | Every request type, by the name of its system |
| `POST` | `/api/orders` | trader | Place an order: `201` |
| `GET` | `/api/orders` | trader | My orders, newest first |
| `GET` | `/api/orders/{id}` | trader, staff | An order and its status; a trader sees only their own |
| `POST` | `/api/orders/{id}/cancel` | trader | Cancel an order that is waiting for approval: `204` |
| `GET` | `/api/orders/{id}/requester-context` | staff | Who is behind an order: their last ten settled orders and signals such as an unusual amount |
| `GET` | `/api/approvals/pending` | approver | Requests waiting for my decision, the most urgent first |
| `GET` | `/api/approvals/decided?since=` | approver | Requests I decided since a moment |
| `GET` | `/api/approvals/{id}` | staff | A request and its progress; votes appear once the caller has decided; an approver finds it only when they may decide on it or decided on it, and an admin finds every one |
| `POST` | `/api/approvals/{id}/approve` | approver | Approve, with an optional reason and, where the level asks, a code: `204` |
| `POST` | `/api/approvals/{id}/reject` | approver | Reject, with an optional reason: `204` |
| `GET` | `/api/approvals?status=` | admin | Requests with a status, at most 200: pending ones the most urgent first, the others the newest first |
| `POST` | `/api/approvals/{id}/bypass` | admin | Approve alone, with a reason and a code: `204` |
| `POST` | `/api/approvals/{id}/admin-reject` | admin | Reject alone, with a reason: `204` |
| `GET` | `/api/policies` | staff | Every severity level and its rule |
| `PUT` | `/api/admin/policies/{level}` | admin | Change the rule of a level, 1 to 5, with a code in `X-One-Time-Code` |
| `GET` | `/api/users` | staff | Every user, by display name |
| `GET` | `/api/admin/users` | admin | Every user, with the details an admin keeps |
| `POST` | `/api/admin/users` | admin | Add a user: `201`, with a one-time password in real use; adding an approver or an admin takes the admin's code in `X-One-Time-Code` |
| `PUT` | `/api/admin/users/{id}` | admin | Change a user's name, e-mail address, phone number or level |
| `POST` | `/api/admin/users/{id}/close` | admin | Close an account: `204` |
| `POST` | `/api/admin/users/{id}/reopen` | admin | Open an account again: `204`; opening an approver's or an admin's takes the admin's code in `X-One-Time-Code` |
| `POST` | `/api/admin/users/{id}/reset-password` | admin, real use only | Give a user a new one-time password, with a code in `X-One-Time-Code` |
| `POST` | `/api/admin/users/{id}/reset-code` | admin, real use only | Take a user's linked phone away, with a code in `X-One-Time-Code`: `204` |
| `GET` | `/api/admin/systems` | admin | Every connected system |
| `POST` | `/api/admin/systems` | admin | Connect a system, with a code in `X-One-Time-Code`: `201`, with its key and webhook secret, shown this once |
| `PUT` | `/api/admin/systems/{id}` | admin | Change a system's name, its request type's names or its webhook address |
| `POST` | `/api/admin/systems/{id}/renew-key` | admin | A new key and a new webhook secret, with a code in `X-One-Time-Code`; both are shown this once |
| `POST` | `/api/admin/systems/{id}/close` | admin | Close a system: `204` |
| `POST` | `/api/admin/systems/{id}/reopen` | admin | Open a system again, with a code in `X-One-Time-Code`: `204` |
| `POST` | `/api/admin/sample-requests` | admin, demo only | Have a demo system send its next sample: `201` |
| `GET` | `/api/inbox/{email\|sms}` | staff, demo only | My test mailbox or phone: the newest 50 |
| `GET` | `/api/inbox/unread` | staff, demo only | How many of my e-mails and SMS messages are unread |
| `POST` | `/api/inbox/email/{id}/read` | staff, demo only | Mark one of my e-mails as read: `204` |
| `POST` | `/api/inbox/sms/read` | staff, demo only | Mark my SMS messages as read: `204` |
| `GET` | `/api/live` | any user | What changed for me, as server-sent events |
| `GET` | `/api/audit` | admin | The audit trail, latest entry first |
| `GET` | `/api/audit/check` | admin | Walk the chain and recompute every hash |

"Demo only" endpoints exist only with the demo data, and answer `404` without it. "Real use only" ones answer `409` while the demo data is on. Linking a phone is a step of the first login in real use; the demo people's phones are linked already.

---

## Testing

| Layer | What it covers | Tools |
|---|---|---|
| Unit | Quorum, expiry and severity rules, order transitions, the hash chain, codes, signatures, sealed secrets | JUnit 5 |
| Module | The approval, identity, policy and trading modules, each started on its own | Spring Modulith test support |
| Integration | Real PostgreSQL and Kafka; the system API and webhooks; e-mail and SMS delivery; the exchange path with its retries and dead-letter topic; events handed over again after a failure; real use without the demo data | Testcontainers |
| Architecture | Module boundaries, on every build | `ApplicationModules.verify()` |
| Web app | Components, stores and the live stream | Vitest |
| End to end | Every role in a real browser against the whole stack: the login tabs, orders, the systems' samples, codes, the test mailbox and phone, the admin pages; axe's automated WCAG 2.2 AA checks on every page; phone width | Playwright, axe |
| Load | 50 virtual users sending orders at once, on two trader accounts | k6 |

The backend has 1,193 tests, the web app 1,438 and the end-to-end suite 100.

```bash
cd backend && ./mvnw verify                 # needs Docker, a few minutes
cd frontend && npx ng test --watch=false
docker compose up --build --wait            # then, against http://localhost:4200:
cd e2e && npm ci && npx playwright test      # needs Google Chrome installed
k6 run load/orders.js                       # leaves thousands of orders; docker compose down -v resets the demo
```

GitHub Actions runs the end-to-end suite on every push to `main` and every pull request, and the backend and web app suites on those same events when their folder changes.

**Load test.** 50 virtual users on the two demo trader accounts, each sending an order that needs no approval and following it until the exchange executes it, for 1 min 45 s, on an Apple M1 with 16 GB and Docker Desktop 4.99.0: 3,450 orders, all executed, and none of the 12,530 requests failed. From an order to its execution, through the approval engine, Kafka and the exchange simulator: median 108 ms, 95th percentile 316 ms (followed by polling every 100 ms). Placing an order: 95th percentile 46 ms.

---

## Project structure

```
multi-level-approval-system/
├── backend/                  Spring Boot application (modular monolith)
│   └── src/main/java/io/github/dmlpyunus/approvalsystem/
│       ├── approval/         The generic engine
│       ├── policy/           Severity levels and their rules
│       ├── integration/      Connected systems, the system API, webhooks, the demo systems
│       ├── identity/         Users, login, one-time codes
│       ├── secrets/          Secrets sealed with ENCRYPTION_KEY
│       ├── notification/     Live updates, e-mail, SMS, the test mailbox and phone
│       ├── audit/            The hash-chained trail
│       ├── trading/          Orders, the demo domain
│       └── execution/        Sends approved orders to the exchange
├── frontend/                 Angular web app
├── exchange-simulator/       Simulated stock exchange
├── e2e/                      End-to-end tests, the README screenshots and GIF (Playwright)
├── load/                     Load test (k6)
├── docs/
│   ├── adr/                  Architecture Decision Records
│   ├── business-rules.md
│   └── images/               Screenshots and the GIF, English (Turkish in tr/)
├── .github/workflows/        CI: backend, web app, end to end
├── docker-compose.yml
└── .env.example
```

---

## Configuration

All settings come from environment variables; `.env.example` lists them with their defaults. For these settings, a value that is not valid stops the backend from starting, with a message that names the variable:

- `APP_URL`, `NOTIFICATION_LANGUAGE`, `NOTIFICATION_TIME_ZONE`, `NOTIFICATION_RETENTION` and `SMS_WEBHOOK_URL`;
- `MAIL_PORT` and `MAIL_FROM`, when `MAIL_HOST` is set;
- `ENCRYPTION_KEY`, and the development `JWT_SECRET` without the demo data;
- the `ADMIN_*` variables, while the first admin is made from them.

| Variable | Default | What it sets |
|---|---|---|
| `DEMO_DATA` | `true` | The demo users, systems, samples, codes on screen and test boxes. `true` or `false`; any other value stops the backend. `false` is real use: see below |
| `JWT_SECRET` | a public development value | The HS256 key that signs access tokens, at least 32 bytes. The development value is refused without the demo data |
| `TOKEN_LIFETIME` | `1h` | How long an access token lasts |
| `ONE_TIME_PASSWORD_LIFETIME` | `72h` | How long a one-time password that an admin hands over works, from the moment it is given; the first admin's `ADMIN_PASSWORD` does not end. After it the person asks the admin for a new one |
| `ENCRYPTION_KEY` | a public development value | The AES-256 key that seals the secrets in the database: 32 bytes in Base64 (`openssl rand -base64 32`). The development value is refused without the demo data |
| `ADMIN_USERNAME`, `ADMIN_PASSWORD`, `ADMIN_NAME`, `ADMIN_EMAIL`, `ADMIN_PHONE` | unset | Without the demo data, the first admin, created while there is no active admin |
| `APP_URL` | `http://localhost:${WEB_PORT}` in `docker-compose.yml`; `http://localhost:4200` for a backend run on the host | The address of the web app, which the links in e-mails and SMS open |
| `NOTIFICATION_LANGUAGE` | `en` | `en` or `tr`: the language of e-mails and SMS |
| `NOTIFICATION_TIME_ZONE` | `UTC` | A time zone id, such as `Europe/Istanbul`: the zone their deadlines are shown in |
| `NOTIFICATION_RETENTION` | `90d` | A duration longer than zero, such as `90d` or `720h`: how long a message is kept after it was written, once it is settled (anything that no longer waits to be sent). A message that still waits to be sent is kept however old |
| `MAIL_HOST` | unset | The SMTP server; no e-mail is sent while it is unset |
| `MAIL_PORT` | `587` | `465` uses TLS from the start; any other port upgrades with STARTTLS when the server offers it, and requires it when `MAIL_USERNAME` is set |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | unset | The login; used only over TLS |
| `MAIL_FROM` | unset | The address e-mails are sent from, such as `Approvals <approvals@example.com>`; needed with `MAIL_HOST` |
| `SMS_WEBHOOK_URL` | unset | Where every SMS is `POST`ed; a sender of your own can replace it |
| `SMS_WEBHOOK_TOKEN` | unset | Sent as `Authorization: Bearer <token>` when set |
| `WEBHOOK_ALLOW_PRIVATE` | `false` | `true` lets the webhooks of connected systems go to private addresses, such as a receiver on your own machine or network. `false` refuses `localhost`, loopback, private, link-local and multicast addresses, and any name that resolves to one |
| `WEB_PORT`, `BACKEND_PORT` | `4200`, `8080` | The host ports of the web app and the API in `docker-compose.yml` |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | `localhost`, `5432`, `approval`, `approval`, `approval` | PostgreSQL. `docker-compose.yml`'s backend always connects to its own `postgres` service, and `DB_PORT` is that service's host port |
| `KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_PORT` | `localhost:9092`, `9092` | Kafka, for a backend run on the host, and the host port Kafka is published on |
| `EXCHANGE_HOST`, `EXCHANGE_PORT` | `localhost`, `9876` | The exchange simulator, for a backend run on the host, and its host port |
| `EXCHANGE_FAIL_RATE` | `0` | The share of the simulator's answers it loses, 0 to 1, to show the backend trying again |
| `PORT`, `FAIL_RATE`, `LATENCY_MS` | `9876`, `0`, `50` | The simulator's own settings, when you run it outside `docker-compose.yml`: its port, the share of answers it loses and its latency in milliseconds |

### Real use

Without the demo data (`DEMO_DATA=false`), nobody exists but the first admin, and nothing of the demo is there: no demo people, systems, samples, codes on screen or test boxes, and their endpoints answer `404`.

- **An empty database.** Real use starts on an empty database. Without the demo data, a database that holds the demo accounts is refused at startup; with it, a database in real use is. A stack that ran the demo needs `docker compose down -v` first.
- **Secrets of your own.** Set `JWT_SECRET` and `ENCRYPTION_KEY`: the backend refuses to start with the development values, and the message names the variable.
- **HTTPS in front.** The web port (`WEB_PORT`) is open on every interface and forwards every `/api` path, so the whole API, with the passwords, tokens and codes sent to it, is reachable on the network over plain HTTP. Put a proxy that ends TLS in front of it and set `APP_URL` to its `https` address, which the links in e-mails and SMS open. To keep the port off the network, publish it on `127.0.0.1` only, by changing its line in `docker-compose.yml` to `"127.0.0.1:${WEB_PORT:-4200}:8080"`, and let the proxy on the same machine be the only way in.
- **A database password of your own.** `DB_PASSWORD` is `approval` unless set, a value anyone who has read this page knows. Set it before the first start: the database takes it when it is created, so a stack that already ran needs `docker compose down -v` first.
- **Kafka is inside the trust boundary.** Whoever can write to the `order-events` topic can have orders executed, since the executor trusts every `OrderApproved` record it reads there, and whoever can read `approval-events` sees levels, approvers and reasons. Real use puts SASL authentication and ACLs on Kafka and keeps its port off the network.
- **The first admin.** While there is no active admin, the backend creates one from all five `ADMIN_*` variables, and does not start when one is missing or not valid. The username is lower-case letters, digits, dots, underscores and hyphens; the phone number is in international form, such as `+905551234567`. Once an active admin exists, the variables are not needed.
- **The first login.** `ADMIN_PASSWORD` is a one-time password. At the first login, the admin chooses a password of their own, of at least 10 characters and at most 72 bytes, and links a phone: an authenticator app takes a QR code, or the key typed by hand, and its first code links it. Each person an admin adds gets a one-time password, shown to the admin once, which works for 72 hours (`ONE_TIME_PASSWORD_LIFETIME`), and does the same.
- **Recovering the only admin.** The `ADMIN_*` variables act only when there is no active admin, and no other admin can reset the password of the only one. A command run on the server does: see [Recovering the only admin](#recovering-the-only-admin). Keeping a second admin is still the simpler way.
- **Keep `ENCRYPTION_KEY`.** Changing it makes every sealed secret unreadable: codes can no longer be checked, so an approval that asks for one and a bypass answer `500`, and webhooks can no longer be signed. Keep the key with the database's backups: a backup restored under another key loses its codes and webhook secrets the same way.

E-mail and SMS go out once `MAIL_*` and `SMS_*` are set, as in [Notifications](#notifications).

### Recovering the only admin

An admin who forgot their password gets a new one-time password from a command run on the server, in the folder of `docker-compose.yml`, while the stack's database is running. It works only with `DEMO_DATA=false`; give it the same environment and the same `-p` project name the stack was started with.

```bash
docker compose run --rm --no-deps backend --spring.profiles.active=recovery --app.recover-admin=<username>
```

Give the command whole: each of the two without the other is refused, with exit code `1` and a one-line reason, before the run does anything. The profile turns the web server, every job and the Kafka consumer off, so the run sends no message, opens no port and ends by itself.

- **What it does.** It prints a new one-time password once, to standard output, which expires after `ONE_TIME_PASSWORD_LIFETIME` like any other; the old password stops working, the phone is unlinked and the admin's tokens end. At the next login the admin chooses a password of their own and links a phone again. An admin whose account is closed gets a password too, and stays closed until another admin opens it.
- **The exit code.** `0` when the password was printed; `1` when the command refused, with a one-line reason on standard error: the demo data is on, or no admin has the username.
- **The running backend** is not told. The admin's old token is refused at once on every call, and an open live stream of theirs ends by itself, at the latest when its token expires.
- **The audit trail** records `ADMIN_RECOVERED`, with no actor.

---

## License

[MIT](LICENSE) © 2026 Yunus Can Dumlupınar
