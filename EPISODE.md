# You are on Episode 10 — Rate Limiting at the Edge

**Branch:** `ep-10-rate-limiting` · **Video:** https://youtu.be/XPE2GFkYEWg ·
**Pattern:** [Rate limiting](docs/patterns/rate-limiting.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, in what order to read them, and how to run it.

## What this episode is about

`/api/auth/login` runs bcrypt on purpose. That slowness is what makes offline password guessing
expensive — and it means a few hundred concurrent attempts is a credential-stuffing attack and
a denial of service at the same time. Until now it had no limit at all.

But the more interesting problem is one this episode inherits. Episode 9 said the gateway does
**no lookup per request**, and named this episode as the test — because a rate limiter across
several gateway instances genuinely needs shared state.

So the question is not "how do we rate-limit". It is **why is a limiter allowed to do the thing
a revocation denylist was forbidden to do?** The answer is that their failure modes are
opposite: a denylist that fails open is a lie, while a limiter that fails open still did its job
every second the store was up.

**The proof:** hammer login and watch 200s turn into 429s. Then stop Redis and hammer it again —
**zero** 429s, reads still returning 200 in twenty milliseconds. The limiter stops limiting
instead of stopping the platform.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/rate-limiting.md](docs/patterns/rate-limiting.md) | The pattern, the seven mechanics, and the trap hiding inside "fail open" |
| 2 | [token-bucket.ts](services/gateway/src/token-bucket.ts) | **The algorithm** — and the Lua that makes it atomic, with why it is not an `INCR` |
| 3 | [rate-limit.middleware.ts](services/gateway/src/rate-limit.middleware.ts) | Budgets by cost, caller identity, and why this is permitted where a denylist was not |
| 4 | [redis.ts](services/gateway/src/redis.ts) | `disableOfflineQueue` — one line, and the reason failing open is real rather than claimed |
| 5 | [main.ts](services/gateway/src/main.ts) | Middleware order: request id, **limit**, auth, proxy |
| 6 | [token-bucket.test.ts](services/gateway/test/token-bucket.test.ts) | Burst, refill, per-caller isolation, and the fail-open contract |
| 7 | [docs/adr/0009-rate-limiting-fails-open.md](docs/adr/0009-rate-limiting-fails-open.md) | Why a limiter may sit on the request path when a denylist may not |

Tests: 13 in the gateway, 24 in identity-service, 17 in the monolith.

## Run it

Commands are written for bash — Linux, macOS, or Git Bash / WSL on Windows. The few that differ
on PowerShell are in [running on any OS](docs/running-on-any-os.md).

```bash
cd infra && docker compose --profile core up -d --wait
cd ../services/identity-service && mvn spring-boot:run                   # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8082
cd ../services/gateway && npm run build && npm start                     # 8080
```

**Hammer login.** The auth bucket holds five tokens and refills one every five seconds:

```bash
for i in $(seq 1 12); do
  curl -s -o /dev/null -w "%{http_code} " -X POST localhost:8080/api/auth/login \
    -H 'Content-Type: application/json' \
    -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
done; echo
# 200 200 200 200 200 429 429 429 429 429 429 429
```

**A refusal says when to come back:**

```bash
curl -i -X POST localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
# HTTP/1.1 429 Too Many Requests
# X-RateLimit-Limit: 5
# X-RateLimit-Remaining: 0
# Retry-After: 5
```

Reads have their own, far larger bucket, so browsing the catalogue is unaffected while login is
throttled. Wait five seconds and one token is back.

**Then the part worth watching — stop Redis and hammer it again:**

```bash
docker stop xtrimtube-redis-1

for i in $(seq 1 12); do
  curl -s -o /dev/null -w "%{http_code} " -X POST localhost:8080/api/auth/login \
    -H 'Content-Type: application/json' \
    -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
done; echo
#  not one 429 — the limiter is refusing nothing

curl -s -o /dev/null -w "%{http_code}\n" localhost:8080/api/videos    # 200, in ~0.02s
docker start xtrimtube-redis-1
```

The gateway logs the transition both ways: `limiter is failing OPEN`, then
`redis connected — limiter enforcing`.

> Those logins answer **503** while Redis is down, and not from the gateway. Logging in issues a
> refresh token, and those live in Redis since episode 8 — so this is
> [ADR-0007](docs/adr/0007-refresh-rotation-with-reuse-detection.md)'s accepted cost showing up
> on camera. The limiter passed the request through; the failure after that belongs to somebody
> else's dependency. The read path, which needs no Redis, is 200 throughout.

## What this episode deliberately does NOT do

**No denylist, still.** The limiter may consult Redis per request because it can fail open. An
authentication check cannot, which is why ADR-0008's rule stands and this is a documented
exception rather than a reversal.

**No per-user quotas or tiers.** One bucket for auth, one for everything else. Plans, quotas and
metering are a product feature, not this pattern.

**No adaptive limiting or load shedding.** The numbers are fixed and, honestly, guesses until
there is real traffic to measure — which is the observability episode.

**No distributed coordination beyond Redis.** One Redis is a single point for the limiter; that
it fails open is precisely what makes that acceptable.

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 9 | The gateway this lives in, and the rule this episode had to justify | [docs/patterns/api-gateway.md](docs/patterns/api-gateway.md) |
| Episode 8 | Redis, and the refresh tokens that explain the 503 above | [docs/patterns/refresh-token-rotation.md](docs/patterns/refresh-token-rotation.md) |
| Episode 7 | The tokens the gateway verifies after the limiter has passed a request | [docs/patterns/stateless-auth.md](docs/patterns/stateless-auth.md) |
| Episode 6 | Two databases, and the rule that services do not share one | [docs/patterns/database-per-service.md](docs/patterns/database-per-service.md) |
| Episode 4 | Compose, profiles, healthchecks | [`infra/`](infra) |
| Episode 2 | The monolith itself | [`monolith/`](monolith) |

## Where this goes next

**Episode 11 — Chunked Uploads & Presigned URLs.** Season 2 ends here and the media pipeline
begins: a FastAPI service and MinIO, and a 500MB upload that has to survive the network being
pulled out halfway through.

---

*Full series index: [README.md](README.md)*
