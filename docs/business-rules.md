# Business Rules

This document is the source of truth for how the approval engine decides. The code and its tests follow it. Where code and this document disagree, the code has a bug.

The engine is domain-agnostic. The trading platform is only the demo that uses it, so trading-specific rules are kept in their own section at the end.

---

## 1. Severity levels

- Every request has a **severity level** between `0` and `maxLevel`.
- `maxLevel` is **configurable**. A national alert system might use `0–10`. The trading demo uses **`0–5`**.
- Level `0` is reserved for harmless requests (such as a health check) and **passes without approval**.
- The engine computes the level from domain rules (in the demo, from the order amount). The requester may **raise** the level but can never lower it.

## 2. Approvers

- An approver has an **approval level** between `1` and `maxLevel`.
- Approval is **hierarchical**. An approver may decide on a request when their approval level is **greater than or equal to** the request's severity level. A level-5 approver can decide on a level-3 request.
- The **eligible approvers** of a request are all approvers who are active, have a high enough level and are **not the requester**. Nobody may approve their own request.
- The eligible set and the policy are **snapshotted when the request is submitted**. Later changes to approvers or policies do not affect requests that are already pending.
- **No delegation.** An approver cannot hand their authority to someone else. An admin can:
  - deactivate an approver (for example during leave), and
  - give someone a **temporary approval level** with a start and end date.

## 3. Policies

Each severity level has its own policy. Admins can edit every value.

| Field | Meaning |
|---|---|
| `quorum` | How many approvals are needed: `AUTO` (none), `COUNT(n)`, `MAJORITY` (more than half of the eligible approvers) or `ALL` (every eligible approver). |
| `timeout` | How long approvers have to decide. |
| `otpRequired` | Approvers must enter a one-time code to approve. |
| `smsEnabled` | Approvers are also notified by SMS. |

### Required approvals

Let `E` be the number of eligible approvers. The required number of approvals `R` is fixed at submission:

| Quorum | `R` |
|---|---|
| `AUTO` | `0` |
| `COUNT(n)` | `n` |
| `MAJORITY` | `⌊E / 2⌋ + 1` |
| `ALL` | `E` |

**When there are not enough approvers.** Higher levels are already included in `E` (approval is hierarchical), so this happens only when even they are not enough.

- If `R > E` and `E > 0`, then `R` falls back to a majority of the eligible approvers: `R = ⌊E / 2⌋ + 1`. All admins are notified that the quorum was reduced.
- If `E = 0`, only an admin can decide the request (see [section 6](#6-admins)). All admins are notified.
- The requester is **never** told "not enough approvers". The request always continues.

## 4. Decisions

- Each eligible approver can decide **once**: approve or reject. Decisions are **final** and cannot be changed.
- Giving a reason is **optional**, for both approval and rejection.
- **Approved:** as soon as the number of approvals reaches `R`, the request is approved and **runs immediately**. Approvers who have not decided yet are told that their decision is no longer needed.
- **Rejected:** as soon as approval becomes mathematically impossible, the request is rejected without waiting for the deadline. That happens when `rejections > E − R`.
- Decisions on a request that is no longer pending are refused.

## 5. Deadlines and reminders

- Every pending request expires at `submittedAt + timeout`.
- An **expired** request **never runs**. Nobody can approve it afterwards, admins included.
- The requester can **resubmit** an expired request with one click. This creates a new request with a fresh deadline, linked to the original one.
- Reminders go to approvers who have not decided yet:
  - when **50%** of the time has passed (the request's usual channels),
  - when **90%** of the time has passed (**SMS**, in addition to the usual channels).

## 6. Admins

- Admins manage approvers, temporary approval levels and policies.
- **Admin bypass:** an admin can approve any pending request on their own, at any level. Because this skips the multi-party rule, it is protected:
  - the admin must enter a **one-time code**,
  - a **reason is mandatory**,
  - **all other admins are notified immediately**,
  - the entry is **flagged as a bypass** in the audit trail.
- An admin cannot bypass a request they submitted themselves.
- An admin can also **reject** any pending request on their own, with a mandatory reason.
- Admins cannot approve **expired** requests. A new request has to be submitted.
- There is **no break-glass** access beyond admin bypass.

## 7. Notifications

| Channel | Used for |
|---|---|
| Email | Every notification. |
| SMS (iletimerkezi) | Levels with `smsEnabled`, and the 90% reminder. |
| Live web update | The approver's dashboard updates the moment a request arrives or changes. |

Push notifications through a mobile app are out of scope for v1.

Approvers can decide in two places:

- the **web app**, after logging in, and
- a **link** in the email or SMS. The link is signed, single-use and short-lived, and it still requires login.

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
    EXPIRED --> [*]: may be resubmitted as a new request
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
- A trader may cancel an order while it is pending approval. Pending approvals are closed and approvers are told the order was cancelled.
- After approval, the order is sent to the exchange simulator: `APPROVED → EXECUTING → EXECUTED`, or `FAILED` once retries are exhausted.

### Default policies

> Starting values. The amounts are placeholders that will be tuned; admins can change everything.

| Level | Name | Order amount (TL) | Quorum | Timeout | OTP | SMS |
|---|---|---|---|---|---|---|
| 0 | Auto | below 1,000 | `AUTO` | – | – | – |
| 1 | Low | 1,000 and above | `COUNT(1)` | 60 min | – | – |
| 2 | Moderate | 10,000 and above | `COUNT(1)` | 45 min | – | – |
| 3 | Medium | 50,000 and above | `COUNT(2)` | 30 min | – | – |
| 4 | High | 250,000 and above | `MAJORITY` | 15 min | ✓ | ✓ |
| 5 | Critical | 1,000,000 and above | `ALL` | 10 min | ✓ | ✓ |
