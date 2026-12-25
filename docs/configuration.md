# Configuration

[English](configuration.md) · [Türkçe](configuration.tr.md)

Every setting of the backend and of `docker-compose.yml`, real use without the demo data, and recovering the only admin. The demo needs none of it: see the [quick start](../README.md#quick-start).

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

## Real use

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

E-mail and SMS go out once `MAIL_*` and `SMS_*` are set, as in [Notifications](notifications.md).

## Recovering the only admin

An admin who forgot their password gets a new one-time password from a command run on the server, in the folder of `docker-compose.yml`, while the stack's database is running. It works only with `DEMO_DATA=false`; give it the same environment and the same `-p` project name the stack was started with.

```bash
docker compose run --rm --no-deps backend --spring.profiles.active=recovery --app.recover-admin=<username>
```

Give the command whole: each of the two without the other is refused, with exit code `1` and a one-line reason, before the run does anything. The profile turns the web server, every job and the Kafka consumer off, so the run sends no message, opens no port and ends by itself.

- **What it does.** It prints a new one-time password once, to standard output, which expires after `ONE_TIME_PASSWORD_LIFETIME` like any other; the old password stops working, the phone is unlinked and the admin's tokens end. At the next login the admin chooses a password of their own and links a phone again. An admin whose account is closed gets a password too, and stays closed until another admin opens it.
- **The exit code.** `0` when the password was printed; `1` when the command refused, with a one-line reason on standard error: the demo data is on, or no admin has the username.
- **The running backend** is not told. The admin's old token is refused at once on every call, and an open live stream of theirs ends by itself, at the latest when its token expires.
- **The audit trail** records `ADMIN_RECOVERED`, with no actor.
