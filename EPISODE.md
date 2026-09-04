# You are on Episode 9 — The API Gateway Pattern

**Branch:** `ep-09-api-gateway` · **Video:** https://youtu.be/OmlmqMXASRI ·
**Pattern:** [API gateway](docs/patterns/api-gateway.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, in what order to read them, and how to run it.

## What this episode is about

Three services, three ports, and a caller expected to know which is which. Videos on one,
channels and login on another — and a browser being made to understand the topology of a
system it should not have to care about.

This episode puts **one address in front of all of it**. The gateway takes port 8080 — the port
every episode since number two has used — and the monolith moves to 8082. That is episode 5's
rule applied at the edge: the thing in front keeps the address, the thing behind moves, and no
caller changes.

It is also the first service in the platform that is not Java. The gateway is NestJS, which
demonstrates something the series has claimed since episode 5 and never shown: the boundary
between services is HTTP, not a framework.

**The proof:** forge a token and send it to the gateway — refused, `"rejectedBy": "gateway"`.
Then send the *same* token straight to the monolith on 8082, going around the gateway
completely. Refused again. The gateway makes bad traffic cheap to reject; it is **not** the
reason the platform is safe.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/api-gateway.md](docs/patterns/api-gateway.md) | The pattern, the seven mechanics, and the two mistakes it invites |
| 2 | [routes.ts](services/gateway/src/routes.ts) | **The gateway's whole contract** — a table, plus a list of what must never appear in it |
| 3 | [auth.middleware.ts](services/gateway/src/auth.middleware.ts) | Verification at the edge with no lookup, and why the services still verify anyway |
| 4 | [request-id.middleware.ts](services/gateway/src/request-id.middleware.ts) | One cross-cutting concern solved once instead of three times |
| 5 | [main.ts](services/gateway/src/main.ts) | Middleware order — and why one proxy routes by table rather than one proxy per prefix |
| 6 | [monolith/application.yml](monolith/src/main/resources/application.yml) | The monolith stepping aside to 8082 |
| 7 | [routes.test.ts](services/gateway/test/routes.test.ts) | Including a guard against the god-gateway slide |
| 8 | [docs/adr/0008-gateway-takes-the-front-door.md](docs/adr/0008-gateway-takes-the-front-door.md) | Why the gateway takes 8080, and why it is never the boundary |

Tests: 7 in the gateway, 24 in identity-service, 17 in the monolith.

## Run it

Commands are written for bash — Linux, macOS, or Git Bash / WSL on Windows. The few that
differ on PowerShell are in [running on any OS](docs/running-on-any-os.md).

**Four terminals now.**

```bash
cd infra && docker compose --profile core up -d --wait          # 2x Postgres + Redis
cd ../services/identity-service && mvn spring-boot:run          # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8082 — behind the gateway
cd ../services/gateway && npm install && npm run build && npm start      # 8080 — the front door
```

**One port answers everything:**

```bash
curl localhost:8080/api/videos             # -> monolith, 8082
curl localhost:8080/api/channels           # -> identity-service, 8081
curl localhost:8080/.well-known/jwks.json  # -> identity-service
curl -X POST localhost:8080/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
```

Nothing a caller types mentions 8081 or 8082 any more. Every curl from episodes 2 to 8 still
reads `localhost:8080` and still works — it just reaches a gateway first.

**The edge rejects a forged token, and says so:**

```bash
ACCESS=$(curl -s -X POST localhost:8080/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}' \
  | grep -o '"accessToken" : "[^"]*"' | cut -d'"' -f4)
FORGED="${ACCESS%.*}.AAAAtamperedsignatureAAAA"

curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $FORGED" \
  -H "Content-Type: application/json" -d '{"title":"x","durationSeconds":60}'
#  401  "rejectedBy": "gateway",  "reason": "invalid_token"
```

**Then the part worth watching — go around the gateway:**

```bash
curl -i -X POST localhost:8082/api/videos -H "Authorization: Bearer $FORGED" \
  -H "Content-Type: application/json" -d '{"title":"x","durationSeconds":60}'
#  401 anyway — the monolith never trusted the gateway
```

**A request id, added at the edge:**

```bash
curl -i localhost:8080/api/videos | grep -i x-request-id
curl -i -H "X-Request-Id: my-trace-123" localhost:8080/api/videos | grep -i x-request-id
#  an id arriving from outside is honoured, not replaced
```

## What this episode deliberately does NOT do

**No per-request lookup — and that is a promise, not an oversight.** [ADR-0007](docs/adr/0007-refresh-rotation-with-reuse-detection.md)
said the gateway must not start checking a denylist on every request, because that reintroduces
exactly what episodes 6, 7 and 8 removed. The gateway verifies a signature against a cached key
and consults nothing.

**No response composition.** Fetching a video and its channel and merging them at the edge is
the Backend for Frontend pattern, and it is episode 23. Doing it here starts the god-gateway
slide.

**No rate limiting yet.** `/api/auth/login` and `/api/auth/refresh` are the two most attackable
endpoints in the platform and they are still unthrottled. Episode 10, at the gateway, which is
where it belongs.

**No TLS, no CORS policy, no service discovery.** The upstreams are hardcoded URLs. Discovery
is episode 16.

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 8 | Refresh rotation, and the constraint this episode had to honour | [docs/patterns/refresh-token-rotation.md](docs/patterns/refresh-token-rotation.md) |
| Episode 7 | The tokens the gateway verifies, and the JWKS it verifies them against | [docs/patterns/stateless-auth.md](docs/patterns/stateless-auth.md) |
| Episode 6 | Two databases, and the rule that services do not share one | [docs/patterns/database-per-service.md](docs/patterns/database-per-service.md) |
| Episode 5 | The facade rule this episode reuses at the edge | [docs/patterns/strangler-fig.md](docs/patterns/strangler-fig.md) |
| Episode 4 | Compose, profiles, healthchecks | [`infra/`](infra) |
| Episode 2 | The monolith itself | [`monolith/`](monolith) |

## Where this goes next

**Episode 10 — Rate Limiting at the Edge.** The gateway is the right place for it, and it is
also the first real test of this episode's rule: a rate limiter genuinely does want shared
state. The interesting part will be why that is a different trade from a revocation denylist.

---

*Full series index: [README.md](README.md)*
