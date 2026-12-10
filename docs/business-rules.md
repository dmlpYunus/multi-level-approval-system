# Business Rules

This document is the source of truth for how the gate decides. The code and its tests follow it. Where code and this document disagree, the code has a bug.

The engine is domain-agnostic. It knows a request by its type and id, a title and labelled details, and never reads them. The trading platform and the two connected systems of the demo only use it, so their rules are kept apart: the trading demo in [section 10](#10-trading-demo), the demo as a whole in [section 16](#16-demo-and-real-use).

---

## 1. Severity levels

- Every request has a **severity level**. The levels that exist are the ones that have a policy ([section 3](#3-policies)). The database migrations create levels `0` to `5`.
- Level `0` is for harmless requests and **passes without approval**. Its rule cannot be changed.
- The level comes from the rules of the system that asks for approval: the trading demo takes it from the order amount ([section 10](#10-trading-demo)), and a connected system sends it with each request ([section 12](#12-connected-systems)). A request at a level that has no policy is refused.
- The person a request is for never chooses its level: they can neither set, raise nor lower it, and cannot ask for extra review.

## 2. Approvers

- An approver has an **approval level**, from `1` to the highest level that has a policy. Nobody else has one.
- Approval is **hierarchical**. An approver may decide on a request when their approval level is **greater than or equal to** the request's severity level. A level-5 approver can decide on a level-3 request.
- The **eligible approvers** of a request are the approvers who:
  - have an open account;
  - have a high enough approval level;
  - have linked a phone for their one-time codes ([section 14](#14-one-time-codes));
  - are **not the requester**. Nobody may approve their own request.
- In the demo every approver's code is ready, so this leaves nobody out. In real use, an approver who has not linked a phone is not eligible for new requests until they do: a new approver, or one whose code an admin reset.
- Admins are not eligible approvers. They decide alone, through the bypass and the rejection of [section 6](#6-admins).
- The eligible set and the policy are **snapshotted when the request is submitted**. Later changes to approvers or policies, a closed account or a reset code included, do not affect requests that are already pending.
- **No delegation.** An approver cannot hand their authority to someone else. An admin can close an approver's account, for example during leave, and open it again ([section 15](#15-user-management)).

## 3. Policies

Each severity level has its own policy. Admins change the rule of every level but `0`. Levels are neither added nor removed, and their names stay as they are.

| Field | Meaning | What an admin may set |
|---|---|---|
| `quorum` | How many approvals are needed: `AUTO` (none), `COUNT(n)`, `MAJORITY` (more than half of the eligible approvers) or `ALL` (every eligible approver). | `COUNT(n)` with `n` of at least 1, `MAJORITY` or `ALL`. `AUTO` is level 0's alone. |
| `timeout` | How long approvers have to decide. | 1 minute to 24 hours. |
| `otpRequired` | Approving asks for the approver's one-time code. | On or off. |
| `smsEnabled` | Approvers are also told by SMS of a new request and of the first reminder. | On or off. |

- A change applies to the requests submitted after it. A pending request keeps the policy it was submitted under.
- A change asks for the admin's one-time code ([section 14](#14-one-time-codes)).
- Each change goes into the audit trail with the values before and after. Saving the rule a level already has records nothing.

### Required approvals

Let `E` be the number of eligible approvers. The required number of approvals `R` is fixed at submission:

| Quorum | `R` |
|---|---|
| `AUTO` | `0` |
| `COUNT(n)` | `n` |
| `MAJORITY` | `⌊E / 2⌋ + 1` |
| `ALL` | `E` |

**When there are not enough approvers.** Higher levels are already included in `E` (approval is hierarchical), so this happens only when even they are not enough.

- If `R > E` and `E > 0`, then `R` falls back to a majority of the eligible approvers: `R = ⌊E / 2⌋ + 1`. All admins are notified that the quorum was reduced, and the request is marked as reduced.
- If `E = 0`, only an admin can decide the request (see [section 6](#6-admins)). All admins are notified.
- The requester is **never** told "not enough approvers". The request always continues.

## 4. Decisions

- Each eligible approver can decide **once**: approve or reject. Decisions are **final** and cannot be changed.
- Giving a reason is **optional**, for both approval and rejection, and a reason has at most 500 characters.
- Approving at a level with `otpRequired` takes the approver's one-time code. Rejecting never does ([section 14](#14-one-time-codes)).
- **Approved:** as soon as the number of approvals reaches `R`, the request is approved and may **run immediately**. It leaves the queues of the approvers who had not decided, and an e-mail or SMS still waiting to ask them for a decision is not sent.
- **Rejected:** as soon as approval becomes mathematically impossible, the request is rejected without waiting for the deadline. That happens when `rejections > E − R`.
- Decisions on a request that is no longer pending, or whose deadline has passed, are refused.
- Only the requester can **cancel** a request, and only while it is pending and before its deadline: a trader cancels their own order ([section 10](#10-trading-demo)), and a connected system cancels on behalf of the person it asked for ([section 12](#12-connected-systems)). Once the deadline has passed, a cancellation is refused (409, `DEADLINE_PASSED`), as a decision is; the request then expires.

### What an approver sees before deciding

Multi-party approval is only worth something when the approvals are **independent**. So:

- **Counts are always visible:** approvals, rejections and how many are needed (for example "1 of 2 approvals, 0 rejections"). An approver needs this to judge urgency, such as being the last vote with six minutes left.
- **Who decided what stays hidden until the approver has decided.** Seeing that a more senior approver already approved invites agreeing without a real review, which would turn several approvals into one.
- After their own decision, the approver sees every decision on the request: who, what, when and the reason given.
- Next to every request, approvers see who it is for: their name, their role and since when they have used the system. Next to an order they see more, the requester context of [section 10](#10-trading-demo).
- **An approver reads only the requests that are theirs to decide:** those they are an eligible approver of (in the request's snapshot of approvers, [section 2](#2-approvers)) and those they have decided. Any other request is not found for them (404), as one that does not exist.
- Admins always see everything.

### What the requester sees

The requester learns the state of their request, not how the vote is going. They read it on the trader's screens, in "My requests" ([section 13](#13-requesters-and-requests-by-staff)), and through a connected system, which learns it from the system API and the webhook ([section 12](#12-connected-systems)). None of these shows more than this:

- **While it is pending:** that it is awaiting approval, and the time by which it is decided at the latest, which is its deadline. They do **not** see how many approvals or rejections it has, how many it needs, or who can approve it.
- **Never:** the request's severity level, the level thresholds or the policies. Knowing them would let a requester split a request to stay below a threshold.
- **Why:** in a small team, "1 of 2 approvals" tells the requester who has not decided yet, and invites them to press that person. That would break the independence above.
- **Once it is decided:** the outcome only: approved, rejected, expired or cancelled.
- **Never:** who approved or rejected, or the reason an approver gave. Reasons are written for the other approvers and admins, not for the requester; showing them would invite arguing with a decision instead of escalating it.

## 5. Deadlines and reminders

- Every pending request expires at `submittedAt + timeout`.
- An **expired** request **never runs**. Nobody can approve it afterwards, admins included.
- An expired request can be submitted again. That is **a new request**, with a fresh deadline. A trader sends an expired order again with one click ([section 10](#10-trading-demo)); a connected system sends a new id ([section 12](#12-connected-systems)).
- Reminders go to the eligible approvers who have not decided yet:
  - when **50%** of the time has passed, by e-mail, and by SMS too at a level with `smsEnabled`;
  - when **90%** of the time has passed, by e-mail and by **SMS**, at every level.
- Each reminder goes once. A check that comes after 90% sends the second reminder alone. A request with nobody left to remind reminds nobody.

## 6. Admins

- Admins manage users ([section 15](#15-user-management)), connected systems ([section 12](#12-connected-systems)) and the rules of the levels ([section 3](#3-policies)).
- A change that asks for the admin's one-time code ([section 14](#14-one-time-codes)) is told to every other admin, by e-mail and by SMS ([section 7](#7-notifications)). So are two that ask for none: a new e-mail address or phone number of an approver or an admin, which the person is also told of at the address or number they had, and the closing of an approver or an admin. Either could otherwise keep the next alert from those who would read it.
- Admins see every request, their own included.
- **Admin bypass:** an admin can approve any pending request on their own, at any level. Because this skips the multi-party rule, it is protected:
  - the admin must enter a **one-time code**, whatever the request's level;
  - a **reason is mandatory**;
  - **all other admins are notified immediately**, by e-mail, by SMS and in the app;
  - the entry is **flagged as a bypass** in the audit trail.
- An admin cannot bypass a request they submitted themselves.
- An admin can also **reject** any pending request on their own, with a mandatory reason. No code is asked. An admin cannot reject a request they submitted themselves (403, `OWN_REQUEST`), and the admin desk offers neither the bypass nor the rejection on an admin's own request.
- Admins cannot approve **expired** requests. A new request has to be submitted.
- There is **no break-glass** access beyond admin bypass.

## 7. Notifications

| What happened | Who is told | In the app | E-mail | SMS |
|---|---|---|---|---|
| A request arrives | its eligible approvers | the queue updates, a short notice shows, and a browser notification where the approver allowed it | ✓ | at a level with `smsEnabled` |
| 50% of its time has passed | the eligible approvers who have not decided | – | ✓ | at a level with `smsEnabled` |
| 90% of its time has passed | the eligible approvers who have not decided | – | ✓ | ✓ |
| An admin bypassed | every other admin | an alert | ✓ | ✓ |
| The quorum was reduced, or nobody is eligible | every admin | an alert | ✓ | – |
| An admin made a change that asks for their one-time code ([section 14](#14-one-time-codes)), changed the e-mail address or phone number of an approver or an admin, or closed one | every other admin | – | ✓ | ✓ |
| An admin changed the e-mail address or phone number of an approver or an admin | the person, where they were reached before | – | at the old address, if it changed | at the old number, if it changed |
| A request arrives, gets a decision or closes | its eligible approvers and every admin | the screens update | – | – |
| A request is submitted or closes | its requester | their list updates | – | – |
| An order is placed or settles | its trader | their orders update | – | – |
| An audit entry is written | every admin | the trail updates | – | – |

A request that needs no approval (level `0`) asks nobody: it sends no message and raises no alert.

### In the app

- A live update names only what changed, a request or an order, never its content. The screen then loads it through the API, so the rules of [What an approver sees](#what-an-approver-sees-before-deciding) and [What the requester sees](#what-the-requester-sees) apply unchanged.
- The requester hears when their request is submitted and when it closes, never when someone decides on it. Their update names no request: the screen loads their list again.
- A browser notification is for an approver, of a new request, while their tab is open but out of sight. The permission is asked from a button, never when a page opens.
- An alert shows an admin a short notice that opens the page that deals with it. The admin who bypassed is not alerted of their own bypass.
- There are no push notifications through a mobile app.

### E-mail and SMS

- An e-mail or SMS goes only to an approver or an admin whose account is open: requesters and traders get none.
- It holds the request's type, its title, its deadline and a link, with the recipient's name: no details, no requester, no level and no counts.
- The alert of an admin's change is about no request. It holds the change, the name of the user or the system it was made to or the level's number, the name of the admin who made it and a link, with the recipient's name, and never a password, a key or a code, nor a new e-mail address or phone number: the audit trail keeps those.
- Approvers decide in the **web app**, after logging in. The **link** opens the request in the web app; for an alert to the admins, it opens the page that deals with it: the pending requests, or the audit trail after a bypass or an admin's change. The link is not signed, and it still requires login.
- E-mail goes out through the installation's SMTP server (`MAIL_HOST`). SMS goes out through the SMS webhook (`SMS_WEBHOOK_URL`), which is POSTed `{"to": "+90…", "text": "…"}`, or through a sender of one's own. A channel without one sends nothing. The live updates need no setup.
- Messages are written in the installation's language, English or Turkish (`NOTIFICATION_LANGUAGE`), with the deadline in its time zone (`NOTIFICATION_TIME_ZONE`). The demo's test mailbox and phone show them in the language and the time zone of the screen. A request's title and a system's name are never translated.
- Each recipient gets one message for each channel. A message recorded as sent is not sent again; only a try whose outcome was lost is made again, as the last point says. One that failed is tried again, 30 seconds later and then twice as long each time, up to 10 minutes apart, until another try would come too late: after the deadline for a new request or a reminder, after 24 hours for an alert.
- A message is not sent once it is of no use: its recipient's account was closed, or it asks for a decision that the request no longer waits for, as the request is no longer pending (approved, rejected, expired or cancelled), its deadline has passed or the recipient has decided. That holds for the first try too: a message whose first try comes after the request's deadline, or more than 24 hours after an alert was written, as after the application was down, is dropped. An alert to the admins goes out whatever became of the request.
- A provider that fails or hangs holds up neither the other channel nor a decision.
- A try whose outcome was lost, as when the application stops in the middle of a send, is made again, so a message can arrive twice.

## 8. Request lifecycle

```mermaid
stateDiagram-v2
    [*] --> APPROVED: level 0
    [*] --> PENDING_APPROVAL: level ≥ 1
    PENDING_APPROVAL --> APPROVED: approvals ≥ R, or admin bypass
    PENDING_APPROVAL --> REJECTED: rejections > E − R, or admin rejection
    PENDING_APPROVAL --> EXPIRED: deadline passed
    PENDING_APPROVAL --> CANCELLED: requester cancelled
    APPROVED --> [*]
    REJECTED --> [*]
    EXPIRED --> [*]: may be submitted again as a new request
    CANCELLED --> [*]
```

## 9. Worked examples

| Situation | `E` | Quorum | `R` | What happens |
|---|---|---|---|---|
| 5 eligible approvers, policy needs 2 | 5 | `COUNT(2)` | 2 | 2nd approval → approved. 4th rejection (`4 > 5 − 2`) → rejected. |
| Policy needs 3, only 2 eligible approvers | 2 | `COUNT(3)` | 2 (fallback) | Admins notified that the quorum was reduced. Both must approve. |
| Majority of 4 eligible approvers | 4 | `MAJORITY` | 3 | 3rd approval → approved. 2nd rejection (`2 > 4 − 3`) → rejected. |
| All of 3 eligible approvers | 3 | `ALL` | 3 | The first rejection rejects the request (`1 > 3 − 3`). |
| No eligible approvers | 0 | any | – | Only an admin can decide. Admins notified. |
| Requester is also a level-5 approver | – | – | – | They are left out of `E` for their own request. |

---

## 10. Trading demo

These rules belong to the demo domain, not to the engine.

- The severity level comes from the order's total amount (quantity × price).
- An order asks for approval with a title such as `GARAN BUY 1000 @ 60.00`, and its symbol, side, quantity, price and amount as details.
- A trader may cancel an order while it is pending approval and its deadline has not passed. The request closes: it leaves the approvers' queues at once, a request an approver has open shows that it was cancelled, and the e-mails and SMS that ask approvers for a decision on it and have not gone out are not sent.
- **Requester context.** Next to an order, approvers and admins see who placed it, to judge whether the order is normal for that person:
  - **who:** name, role and since when they have used the system;
  - **recent orders:** their last 10 settled orders with amount, status and date;
  - **anomaly hints:** how this order compares to their own history, for example "6 times their average order" or "first buy order in this symbol";
  - **other pending orders:** their other orders waiting for approval right now, without the id of their requests: an approver opens one only from their own queue, where it is when it is theirs to decide;
  - **order splitting:** how many orders they placed within an hour of this one and their total, and the level that total would have had as a single order when it is higher, so that splitting an order to stay below a threshold shows.

  Only approvers and admins see the requester context. A trader sees none, not even their own.
- After approval, the order is sent to the exchange simulator: `APPROVED → EXECUTED`, or `FAILED` when the exchange refuses it or has not answered by the last attempt. Unanswered attempts are retried later, each wait twice the one before.
- The order's id goes to the exchange as its client order id, and the exchange answers the same id with the same answer, so an order sent twice is executed once.
- An answer can be lost after the exchange executed the order. So before an unanswered order is given up, the exchange is asked what became of it: executed, refused, or never received. Only if it cannot even be asked is the order reported as not executed without that answer, and logged to be reconciled with the exchange's records.
- An exchange answer that arrives after the order was reported as not executed is still recorded: the exchange filled it after all, so the order becomes executed. A late report that it was not executed never undoes an execution.
- An order that expired or was not executed can be sent again with one click, as a new order.

### Default policies

> The values the database migrations create. Admins change the rule of levels 1 to 5 ([section 3](#3-policies)). The order amounts are the trading module's own, and are not changed on screen.

| Level | Name | Order amount (TL) | Quorum | Timeout | OTP | SMS |
|---|---|---|---|---|---|---|
| 0 | Auto | below 1,000 | `AUTO` | – | – | – |
| 1 | Very low | 1,000 and above | `COUNT(1)` | 60 min | – | – |
| 2 | Low | 10,000 and above | `COUNT(1)` | 45 min | – | – |
| 3 | Medium | 50,000 and above | `COUNT(2)` | 30 min | – | – |
| 4 | High | 250,000 and above | `MAJORITY` | 15 min | ✓ | ✓ |
| 5 | Critical | 1,000,000 and above | `ALL` | 10 min | ✓ | ✓ |

### Demo approvers

The demo has six approvers:

| Approval level | Approvers |
|---|---|
| 5 | `approver5` (Elif Demir), `approver5b` (Murat Şen), `approver5c` (Leyla Koç) |
| 4 | `approver4` (Mert Kaya) |
| 3 | `approver3` (Zeynep Çelik) |
| 2 | `approver2` (Can Öztürk) |

With the default policies, a riskier request never needs fewer approvals:

| Level | Eligible approvers (`E`) | Quorum | Required approvals (`R`) |
|---|---|---|---|
| 1 | 6 | `COUNT(1)` | 1 |
| 2 | 6 | `COUNT(1)` | 1 |
| 3 | 5 | `COUNT(2)` | 2 |
| 4 | 4 | `MAJORITY` | 3 |
| 5 | 3 | `ALL` | 3 |

## 11. Audit trail

Every step of every request, every change an admin makes and every account event is written to the audit trail, in order:

| Entry | Who | What it keeps |
|---|---|---|
| Submitted | the requester | level, the number of required and of eligible approvers, deadline, title and details |
| Decided | the approver | approve or reject, the reason |
| Approved | nobody (quorum or automatic), or the admin who bypassed | the reason of a bypass, **flagged** |
| Rejected | nobody (approval became impossible), or the admin who rejected alone | the admin's reason |
| Expired | nobody | – |
| Cancelled | the requester | – |
| User added | the admin | the user, and the values they begin with |
| User changed | the admin | the user, and the values before and after |
| User closed or reopened, password or code reset | the admin | the user |
| Rule changed | the admin | the level, and the values before and after |
| System added | the admin | the system, and the values it begins with |
| System changed | the admin | the system, and the values before and after |
| System given a new key, closed or reopened | the admin | the system |
| Admin created (`ADMIN_CREATED`) | nobody: the first admin, made from the environment | the user |
| Admin recovered (`ADMIN_RECOVERED`) | nobody: the recovery command run on the server | the user |
| Password chosen (`PASSWORD_CHANGED`) | the person, at the first login or later | the user |
| Phone linked (`CODE_LINKED`) | the person | the user |
| Code entry locked (`CODE_LOCKED`) | the person: too many wrong codes in a row | the user |

- The five account events are not tied to a request. None of them raises an alert: a lock, for one, is only recorded. The audit page shows an entry with no actor, the first two above, as "System".
- A change that changes nothing writes no entry.
- An entry never holds a password, a key, the hash of a key or a secret.
- An entry is written in the same transaction as the step or the change: neither is committed without its entry.
- Entries are never changed or removed; the database refuses both.
- Each entry stores the hash of the one before it, so a changed, removed or reordered entry breaks the chain from that entry on. The hash covers a submission's title and details, and a change's values. Checking the chain recomputes every hash and names the first entry that fails.
- Only admins read the trail and check it.

## 12. Connected systems

A connected system is another application that puts its requests behind the gate over HTTP.

### Connecting a system

- An admin connects a system with:
  - a **name**, such as "Online mağaza", of at most 60 characters;
  - a **request type**, what its requests are called, in Turkish, in English or both, such as "Fiyat değişikliği" and "Price change", each of at most 60 characters. A screen or a message shows the name in its own language, or the other one when that one is missing;
  - a **code**, such as `price-change`: 2 to 40 lower-case letters, digits and hyphens, the first a letter. The system's requests are filed under it, and events and webhooks carry it as `type`. It is unique, it never changes, and a closed system keeps it. `trade-order` is reserved for the trading demo;
  - a **webhook address**, optional: an `http` or `https` address with a host, without a user name or a password. The gate does not call a private address: a loopback, private, link-local, unique-local, carrier-grade NAT, multicast or unspecified one. Such an address written as an IP address, or `localhost`, is refused when the system is saved (400, `WEBHOOK_PRIVATE`), and a name that resolves to one when the webhook is sent, as a failed delivery. `WEBHOOK_ALLOW_PRIVATE=true` allows them, for receivers on the gate's own network.
- **One request type per system.** A request carries no type: the key tells the system, and the system its type. The type has a name in Turkish, in English or in both.
- When the system is connected, it gets a **key** and a **webhook signing secret**, shown that once. The key is `mlas_` and 256 random bits, and the database keeps only its SHA-256 hash. The secret is kept encrypted.
- The key is accepted under `/api/requests` and nowhere else, and nothing else is accepted there, a user's token included.
- An admin can:
  - change the name, the request type's names and the webhook address;
  - **renew the key**: a new key and a new secret together, shown once. The old ones stop working at once;
  - **close** the system, and open it again with the same code and the same key.
- Connecting a system, renewing its key and opening a closed system again ask for the admin's one-time code ([section 14](#14-one-time-codes)): opening one brings back the key it had. Opening a system that is open already changes nothing and asks for none.
- A closed system's key is refused on every call: it can send no request, ask after none and cancel none. Its pending requests go on, and their outcomes still reach its webhook.
- Renewing the key or closing the system changes no pending request.
- A key that cannot be checked at all, as when the database cannot be reached, is answered 503, not 401: the system tries again later instead of taking its key for revoked.

### Sending a request

A system sends `POST /api/requests` with its key as `Authorization: Bearer <key>`:

| Field | Rule |
|---|---|
| `id` | The system's own id, unique among its requests: 1 to 100 letters, digits and `. _ : -`, the first a letter or a digit. |
| `level` | The system decides it by its own rule. It must have a policy (422 otherwise). Level `0` is approved at once. |
| `requestedBy` | The username of the person the request is for: an active user of any role (422 otherwise). That person cannot decide on it. |
| `title` | What approvers read first: 1 to 120 characters. |
| `details` | Labelled lines under the title, optional and kept in the order sent: at most 12, each label at most 40 and each value at most 200 characters, both text and not blank. |

- The answer is 201, with the gate's id for the request, its status and, while it is pending, its deadline. It holds no level, counts or approvers.
- **The same id again.** The gate keeps a fingerprint of each request: its level, `requestedBy`, title and details, in order. The same id with the same fingerprint opens nothing new: the answer is 200 with the request found, so a call whose answer was lost can be sent again. The same id with another fingerprint is 409. The same id from another system is another request.
- To try again after its request expired, a system sends a new id.
- `GET /api/requests/{id}` answers with the status and, while the request is pending, its deadline.
- `POST /api/requests/{id}/cancel` cancels a pending request on behalf of the person it is for. A request that is no longer pending, or whose deadline has passed, answers 409.
- A system finds only its own requests: another system's request is not found (404).

### Learning the outcome

- **Webhook.** When a request of a system with a webhook address is approved, rejected, expired or cancelled, the gate POSTs to the address the event (`APPROVED`, `REJECTED`, `EXPIRED` or `CANCELLED`), the gate's request id, the system's code as `type`, the system's own `id` and the time. Never the reason, who decided, a bypass, the level or the counts.
- **Signature.** A webhook is signed as the Standard Webhooks scheme signs: the headers `webhook-id`, `webhook-timestamp` and `webhook-signature`, which is `v1,` and the Base64 of the HMAC-SHA256 of `id.timestamp.body`. The key is the system's secret without its `whsec_` prefix, Base64-decoded. The receiver knows the gate by the signature; the address holds no secret.
- **Retries.** A receiver answers 2xx to take a webhook. Anything else is a failed delivery: another status, a redirect included, no answer within 10 seconds, or an address that cannot be reached. A failed delivery is sent again later, first after a minute and then twice as long each time, at least once an hour, until it is taken. A receiver that is down holds up no other delivery.
- **At least once.** A webhook can arrive more than once. Its `webhook-id` is the gate's request id, the same on every attempt, so a receiver drops one it has seen.
- A delivery goes to the address, and is signed with the secret, that the system has when it is sent: a retry after an address change or a key renewal follows them.
- **Kafka.** The topic `approval-events` carries every event of the engine, keyed by the id of the request's subject. Each event is published on its own after its commit, so the topic promises no order between events, not even between those about one request. A new request's event carries its title and details. The topic is for the organisation's trusted internal services: it carries levels, approvers and reasons, which the requester must not see ([section 4](#what-the-requester-sees)).
- **Asking.** A system without Kafka or a webhook asks `GET /api/requests/{id}`.

## 13. Requesters and requests by staff

- **Requester** is the role of the people that connected systems send requests for. A requester neither decides nor places orders.
- A requester follows their requests in **"My requests"**: the pending ones first, the closest deadline first, then the last 10 settled ones, the latest submitted first. Each shows its type, its title, its status and, while it is pending, its deadline. None shows a level, counts, approvers or reasons.
- "My requests" has no cancel or new-request button: requests come from the systems.
- A requester's list updates live when one of their requests is submitted or closes.
- **Requests by staff.** Any active user can be the person a request is for, whatever their role. So a person who is also an approver needs no second account to make requests, and has none to approve their own with.
- An approver never decides on their own request and never sees it in their queue. The approver's endpoints answer 404 for it, as for a request that does not exist, and so they do for any request the approver may not decide and has not decided ([section 4](#what-an-approver-sees-before-deciding)).
- An admin sees every request, their own included, and cannot bypass their own.
- "My requests" is for the Requester role alone. Staff follow their own requests in the system that sent them.

## 14. One-time codes

- A code is a TOTP code (RFC 6238): HMAC-SHA1, 6 digits, steps of 30 seconds. The server works it out itself, from a secret it shares with the person's phone, and calls no outside service.
- **When a code is asked:**
  - when an approver approves at a level with `otpRequired` (4 and 5 by default);
  - on every bypass, whatever the request's level;
  - when an admin adds an approver or an admin, opens the closed account of one again, resets a password or a code, changes the rule of a level, connects a system, renews a system's key or opens a closed system again. A stolen password alone does not add an approver or an admin, bring a closed one back, take an account over, weaken a level, connect a system or bring back a closed system's key. Every other admin is told of each such change, by e-mail and by SMS ([section 7](#7-notifications)).
- Rejecting asks for none, an admin's rejection included. Neither do adding or reopening a trader or a requester, opening an account or a system that is open already, and an admin's other changes, such as a user's details, an approver's level, closing a user or a system, or a system's webhook address. Of these, a new e-mail address or phone number of an approver or an admin and the closing of one are told to the other admins all the same ([section 6](#6-admins)).
- The code is checked on the server, in the same call as the decision or the change; an admin's change takes it in the `X-One-Time-Code` header. Calling the API directly does not skip it.
- The code of the current step is accepted, and so is the code of the step before or after it, for a phone whose clock is a little off. Spaces in a code are ignored.
- **One use.** A code is accepted once. After it, that code and every earlier one are refused as used, and the next code is needed. A used code is not counted as a wrong one.
- **The lock.** Five wrong codes in a row close code entry for that person for five minutes, to the right code too. Each lock after it lasts twice the one before (10, 20 minutes…), at most a day. A right code starts the count again, and the next lock lasts five minutes. Every answer while code entry is closed (429, `CODE_LOCKED`) says in `lockedUntil` when it opens again, and the screen shows that time.
- A decision that cannot be made is refused before the code is looked at, so the code is neither used up nor counted: a request that is not pending or is past its deadline, an approver who is not eligible or has decided already, or a person's own request. A code that is accepted stays used even when the decision then fails, for example because the request was decided meanwhile. A wrong code stays counted whatever becomes of the decision.
- An admin's change that cannot be made is refused the same way, before the code is looked at: a value that is not valid, a user, a level or a system that is not there, level 0, a username or a system's code that is taken, a private webhook address, an account or a system of the demo, a reset with the demo data on, or a code reset for someone who has no phone. A code that is accepted stays used when the change then fails, for example because another admin took the same username at the same moment.
- Only approvers and admins have codes. The secrets are made by the server and kept encrypted, and nobody is shown one after it is set up.
- **In the demo,** every approver and admin has a code that is ready. The screen shows the current code beside the field. It comes from an endpoint that exists only with the demo data and gives each person their own code alone.
- **In real use,** an approver or an admin links a phone at their first login: an authenticator app takes a QR code, or a key typed by hand, and the first right code links it. No other screen opens until then. Linking follows the same rules: the tolerance, one use and the lock. A linked phone is not replaced by a new setup; an admin takes it away with a code reset ([section 15](#15-user-management)).

## 15. User management

- The roles are Trader, Requester, Approver and Admin.
- An admin adds a user with a name (at most 80 characters), a username (3 to 32 lower-case letters, digits, dots, underscores and hyphens, the first a letter or a digit, unique), an e-mail address (at most 120 characters), a phone number in international form (`+90…`), a role and, for an approver, an approval level.
- Adding an approver or an admin asks for the admin's one-time code ([section 14](#14-one-time-codes)); adding a trader or a requester does not.
- An admin can change a user's name, e-mail address, phone number and approval level. The username and the role never change. A new e-mail address or phone number of an approver or an admin is told to every other admin, and to the person at the address or number they had ([section 7](#7-notifications)).
- In the demo, a user an admin adds logs in at once with the password `demo`, with a code that is ready. In real use, the admin is shown a one-time password once. At their first login the person chooses a password of their own, of at least 10 characters and at most 72 bytes, and an approver or an admin links a phone.
- **A one-time password expires** after `ONE_TIME_PASSWORD_LIFETIME` (default `72h`), whether an admin gave it, on adding a user or on a reset, or the recovery command printed it ([section 16](#16-demo-and-real-use)). A login with one that has expired is refused (401, `ONE_TIME_PASSWORD_EXPIRED`), and so is choosing a password with it in a session opened before it expired; the login page tells the person to ask an admin for a new one. The first admin's password from the environment does not expire. A one-time password issued before the expiry existed has no end until it is reset.
- **Closing an account:**
  - the person can no longer log in;
  - every session they have ends at once: an open live stream is closed, and any other call is refused, not when its token expires;
  - a closed approver is not eligible for new requests, and messages to a closed person are not sent;
  - the pending requests keep their snapshot ([section 2](#2-approvers));
  - closing an approver or an admin is told to every other admin ([section 7](#7-notifications)).
- **Opening it again:** the person logs in again. The sessions that ended stay ended. Opening the account of an approver or an admin again asks for the admin's one-time code ([section 14](#14-one-time-codes)); opening one that is open already changes nothing and asks for none.
- An admin cannot close their own account, and the last active admin cannot be closed.
- **In real use only:**
  - **Choosing a new password** (the demo refuses this step, as its people share a password) ends the person's other sessions, as a reset does: an open live stream is closed, and any other call with an older token is refused. The session that chose it goes on with the token in the answer.
  - **Reset the password:** the admin is shown a new one-time password once, which expires as any other. The old password stops working, the person's sessions end (an open live stream is closed), and they choose a password of their own at their next login.
  - **Reset the code:** the person's phone is taken away and their sessions end (an open live stream is closed). They link a phone again at their next login, and an approver is not eligible for new requests until they have.
  - Both resets ask for the admin's one-time code ([section 14](#14-one-time-codes)).
- While the demo data is on, the demo's own accounts stay as they were shipped: they cannot be changed, closed or reopened. The people an admin adds can.
- Every change goes into the audit trail ([section 11](#11-audit-trail)).

## 16. Demo and real use

The demo is the default (`DEMO_DATA=true`). Real use is `DEMO_DATA=false`. The web app learns which way the installation runs from an endpoint open to everyone.

| | Demo | Real use |
|---|---|---|
| People | the demo users, with the password `demo` ([section 10](#demo-approvers) for the approvers) | the first admin, from the environment; admins add everyone else |
| Login screen | two tabs, users and approvers with admins, each person one click away, above the username and password form | the username and password form alone |
| A user an admin adds | logs in at once with the password `demo` and a ready code | gets a one-time password, which expires after `ONE_TIME_PASSWORD_LIFETIME`, chooses their own at the first login and, as an approver or an admin, links a phone |
| One-time code | shown beside the field | the person's authenticator app |
| E-mail and SMS | a test mailbox and a test phone for each approver and admin, in the app | the SMTP server and the SMS webhook, where they are set up |
| Connected systems | the two demo systems, with fixed keys that are public | admins connect them |
| Sample requests | sent by the demo systems on their own and from the admin's button | none |
| Password and code resets | not available | available |
| Secrets | the development values are accepted | `JWT_SECRET` and `ENCRYPTION_KEY` are required; the backend does not start with the development values |

- What exists only for the demo is not there without the demo data, and its endpoints answer 404: the people on the login screen, the demo code, the test mailbox and phone, and the sample button.
- The test mailbox and phone work whenever the demo data is on. A real sender works when it is set up. Both can be on at once.
- The demo and real use never share a database. Without the demo data, a database that holds the demo accounts is refused at startup; with it, a database in real use is. Real use starts on an empty database.
- **The first admin.** In real use, when there is no active admin, the first one is created at startup from `ADMIN_USERNAME`, `ADMIN_PASSWORD`, `ADMIN_NAME`, `ADMIN_EMAIL` and `ADMIN_PHONE`. When one of them is missing or not valid, the backend does not start, and says which. The password is a one-time one that does not expire: the admin chooses their own and links a phone at the first login. Once an active admin exists, the variables are not needed.
- **Recovering an admin.** An admin who forgot their password, the only one included, gets a new one-time password from a command run on the server with the stack's database running: `docker compose run --rm --no-deps backend --spring.profiles.active=recovery --app.recover-admin=<username>`. It works only without the demo data, and on an admin whose account is active or closed: it opens no account. The password is printed once, to standard output, and expires after `ONE_TIME_PASSWORD_LIFETIME` as any other one-time password. The old password stops working, the phone is unlinked, the admin's tokens end, and at their next login they choose a password of their own and link a phone again. The run opens no port and starts no job, no delivery of messages and no Kafka consumer; it ends by itself, with exit code 0 when done and 1 when refused, with a one-line reason. The running backend is not told: the old token is refused at once on every call, and an open live stream of that admin ends by itself, at the latest when its token expires. The entry is `ADMIN_RECOVERED`, with no actor.
- **Message retention.** A notification message, a test mailbox or phone message included, is deleted `NOTIFICATION_RETENTION` (default `90d`) after it was written, once it is settled (anything that no longer waits to be sent). A message that still waits to be sent is never deleted, however old.
- **The demo systems.** "Duyuru sistemi" sends mass announcements (`announcement`) for `requester` (Ayşe Şahin), and "Online mağaza" sends price changes (`price-change`) for `requester2` (Burak Aksoy). While the demo data is on, both stay as they were shipped.
- **Sample requests:**
  - each demo system that has no request pending sends one at startup, and again when an approver or an admin logs in;
  - on the admin's pending requests page, "Send a sample request" has the system that has sent fewer send its next one;
  - samples go through the same path as a system's own call to the API;
  - announcements are at level 4 or 5, price changes at level 3;
  - samples are in Turkish and hold no personal data. Their titles and details are never translated;
  - a closed system, or a system whose requester is closed, sends none.
- No pending order is ever created by itself. The demo traders have a history of settled orders, and a visitor starts the order flow by placing one as a trader.
