# 0001. Hash-chained audit trail, written in the same transaction as each step

## Context

An approval system is only as trustworthy as its record of who decided what. Admins need to see every step of every request, and anyone reviewing that record later needs to know it has not been edited.

The engine already publishes an event for each step, and Spring Modulith externalizes those events to the `approval-events` Kafka topic. The first design had the audit module read that topic, like any outside consumer. Two facts ruled it out:

- Externalization happens after the commit, on separate threads, so two events from one transaction can reach Kafka in either order. The trail could show a request as approved before the decision that approved it.
- A consumer runs after the fact. If it is down or behind, a step is committed with no entry yet, and the trail is only eventually complete.

## Decision

The audit module listens to the engine's events synchronously and appends an entry inside the transaction that published the event.

- **One transaction.** A step and its entry are committed together or not at all.
- **One order.** Appends take a PostgreSQL advisory lock that is held until commit, so entries follow the order in which transactions commit, and `seq` has no gaps.
- **Hash chain.** Each entry stores the SHA-256 of its own fields and of the previous entry's hash. The fields are hashed as a JSON array in a fixed order, so anyone holding the rows can recompute it. A test pins the format with a hash computed outside the code base.
- **Append-only table.** Triggers refuse `UPDATE`, `DELETE` and `TRUNCATE` on `audit_entry`. `previous_hash` is unique, so the chain cannot fork, and each fact has a unique key: one submission, one decision per approver and one outcome per request.
- **Check.** `GET /api/audit/check` walks the chain, recomputes every hash and names the first entry that is missing or no longer matches.

Events now carry who acted and when (`requester`, `reason`, `cancelledBy`, `occurredAt`), and an automatic approval is announced as a submission followed by a grant, so the trail shows who asked for it too.

The admins' changes to users, connected systems and the rules of the levels are appended the same way, in the transaction that makes each change (`AdminChangesRecorder`).

## Consequences

- Every write to the engine waits for the audit lock. At this system's volume that is invisible; a much busier one would move the trail to its own store and accept eventual completeness.
- Whoever disables the triggers can still edit a row, but the chain breaks at that row, and the check says so. Rewriting every later hash would hide it; writing the latest hash down elsewhere, for example in a daily report, reveals that too, including entries cut from the end.
- The Kafka topic stays the feed for systems outside the application, and no module of the application reads it. The exchange execution reads `order-events`, which the trading module publishes.
