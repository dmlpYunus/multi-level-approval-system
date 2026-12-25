# Put your own system behind the gate

[English](integration.md) · [Türkçe](integration.tr.md)

The [README](../README.md#put-your-own-system-behind-the-gate) shows a system sending its first request. This page has the rest: the rules of each field, the status call and cancelling, the webhook and how to check its signature, and the Kafka topic.

## Send a request

The body of `POST /api/requests` follows these rules; [the README](../README.md#send-a-request) has an example of a call.

| Field | Rule |
|---|---|
| `id` | The system's own id, unique among its requests: 1 to 100 letters, digits and `. _ : -`, the first a letter or a digit. |
| `level` | Decided by the system's own rule: a level that has a rule, `0` to `5`. A higher level is answered `422`, and a negative one `400`. Level `0` is approved at once. |
| `requestedBy` | The username of the person the request is for: an active user of any role, or the answer is `422`. That person cannot decide on it. |
| `title` | What approvers read first: 1 to 120 characters. |
| `details` | Labelled lines under the title, optional and kept in the order sent: at most 12, each label at most 40 and each value at most 200 characters. |

- **The answer holds no level, no counts and no approvers**, and neither do the status call and the webhook below. A system may show them to the person it asked for, who must not learn how the vote is going.
- **Sending again is safe.** The same `id` with the same content opens nothing new: the answer is `200` with the request found, so a call whose answer was lost can be sent again. The same `id` with other content is `409`. After a request expired, a new `id` asks again.

## Ask where it stands, or cancel it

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

## Hear the outcome: the webhook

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

## Read every event: Kafka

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

A consumer on your machine reaches the broker at `localhost:9092` (`KAFKA_PORT`). [`KafkaExternalizationTests`](../backend/src/test/java/io/github/dmlpyunus/approvalsystem/approval/KafkaExternalizationTests.java) checks what reaches the topic.
