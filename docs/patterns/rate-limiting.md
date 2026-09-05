# Pattern: Rate Limiting (token bucket, at the edge)

**Episode:** 10 · **Video:** https://youtu.be/XPE2GFkYEWg · **Services touched:** `services/gateway/`

## The problem (what breaks without it)

`/api/auth/login` takes a password and runs bcrypt. That slowness is deliberate — it is what
makes offline guessing expensive — but it means a few hundred concurrent attempts is
simultaneously a credential-stuffing attack **and** a denial of service, because every one of
them occupies a thread doing work you chose to make slow.

`/api/auth/refresh` is the other one: a token an attacker would very much like to guess quickly.

Neither had any limit at all. Nor did anything else, so one enthusiastic script — or one
retry loop with a bug in it — could saturate the platform without doing anything unusual.

Putting the limit inside each service does not work either. Three services would each need it,
in three languages, and none of them would see the traffic the others are refusing. Rate
limiting is the definition of a cross-cutting concern, which is exactly why it belongs at the
gateway.

## The pattern (5-line explanation)

**Give every caller a bucket of tokens that refills over time.** A request costs one token; no
tokens means `429 Too Many Requests` and a `Retry-After`.

Because the bucket holds several tokens, a genuine burst is allowed — a page loading, a client
retrying — and then the caller settles to the refill rate. The state lives in Redis so that all
gateway instances share one view of each caller.

## The mechanics that make it work

1. **A bucket, not a fixed window.** A fixed window lets a caller spend the whole budget at
   11:59:59 and the whole budget again at 12:00:00 — double the intended rate, while every
   individual window looks compliant. A bucket has no boundary to exploit.
2. **The update must be atomic.** `GET`, compute, `SET` is read-modify-write across a network:
   two instances interleave, both read the same count, and both allow the request. The limit
   quietly becomes twice what you configured, under exactly the load it exists to control. A
   Lua script runs inside Redis and cannot be interleaved.
3. **Budgets by cost, not one global number.** Login runs bcrypt; reading the catalogue is
   cheap and a browser may fire a dozen requests rendering one page. One number either
   strangles the catalogue or leaves login wide open.
4. **Identify the caller as well as you can, and know it is blunt.** Authenticated callers get
   their own bucket; everyone else shares one per IP. NAT puts a whole office behind one
   address, and an IP is only as trustworthy as the proxy reporting it. A rate limiter raises
   the cost of abuse — it is not an identity control.
5. **Limit before you authenticate.** A caller already over budget should not also cost you a
   signature verification. Refusing early is the point of refusing at the edge.
6. **Answer in the standard language.** `429`, `Retry-After`, and `X-RateLimit-*`. Every HTTP
   client already understands these; inventing your own means every caller must learn it.
7. **Fail open — and make sure it actually does.** See below, because this is the part that is
   easy to believe you have done.

## Fail open, and the mistake that hides inside it

A limiter should let requests through when its datastore is unreachable. It protects the
platform; losing it costs protection, not correctness. A limiter that takes the platform down
when Redis blinks has become the outage it existed to prevent.

That is also why a limiter may sit on the request path when a **revocation denylist** may not:

| | Revocation denylist | Rate limiter |
| --- | --- | --- |
| Answers | may this request proceed? | has this caller had too many? |
| Store down | must fail **closed**, or revocation is a lie | can fail **open** |
| Being wrong costs | a revoked session keeps working | a burst gets through |
| So the store is | a hard dependency of every request | a best-effort helper |

**Now the trap.** Writing `try { … } catch { allow() }` is not the same as failing open. In this
repo the first version did exactly that and still hung every request for as long as Redis was
down — because the client **queued** commands while disconnected and replayed them on
reconnect, so the call never rejected and the `catch` never ran. The logs cheerfully said
"failing OPEN" while nothing came back at all.

Two things make it real:

- **Reject when disconnected** (`disableOfflineQueue: true`) so the failure reaches your code.
- **A latency budget** (a 150ms timeout) for a Redis that is slow rather than dead. A limiter
  that adds a second to every call is worse than the traffic it was shaping.

## What it actually costs

**A Redis round trip on every guarded request** — small, but real, and now on the hot path.

**Approximation.** Buckets keyed by IP punish shared addresses; buckets keyed by user do
nothing about a botnet with a thousand accounts. Rate limiting buys time and raises cost; it
does not stop a determined attacker.

**Tuning, forever.** Too tight and you break a legitimate mobile client on a bad connection;
too loose and you are decorative. The numbers are a product decision wearing an engineering hat.

**A new failure mode to reason about.** "The limiter is down" is now a state your platform can
be in, and you had to decide in advance what it means.

## Real systems

- **Stripe** publishes its limiter design and returns `429` with `Retry-After`; their write-up
  of token buckets and load shedding is the canonical public reference.
- **GitHub** returns `X-RateLimit-Limit`, `-Remaining` and `-Reset` on every API response —
  which is why those header names are worth copying rather than inventing.
- **Cloudflare** and **AWS API Gateway** sell this at the edge as a product, before traffic
  reaches anything you run.
- **Envoy** has a global rate-limit service for exactly the shared-state problem this pattern
  hits the moment you run more than one gateway.

## Where it lives in this repo

| File | What it shows |
| --- | --- |
| [`token-bucket.ts`](../../services/gateway/src/token-bucket.ts) | The algorithm and the Lua that makes it atomic — plus why it is not an `INCR` |
| [`rate-limit.middleware.ts`](../../services/gateway/src/rate-limit.middleware.ts) | Budgets by cost, caller identity, and why this is allowed where a denylist was not |
| [`redis.ts`](../../services/gateway/src/redis.ts) | `disableOfflineQueue` — the line that makes failing open real |
| [`main.ts`](../../services/gateway/src/main.ts) | Middleware order: id, limit, auth, proxy |
| [`token-bucket.test.ts`](../../services/gateway/test/token-bucket.test.ts) | Burst, refill, isolation, and the fail-open contract |

## How to see it work

```bash
cd infra && docker compose --profile core up -d --wait
cd ../services/identity-service && mvn spring-boot:run                   # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8082
cd ../services/gateway && npm run build && npm start                     # 8080
```

**Hammer login.** The bucket holds five:

```bash
for i in $(seq 1 12); do
  curl -s -o /dev/null -w "%{http_code} " -X POST localhost:8080/api/auth/login \
    -H 'Content-Type: application/json' \
    -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
done
# 200 200 200 200 200 429 429 429 429 429 429 429
```

**Look at a refusal:**

```bash
curl -i -X POST localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
# HTTP/1.1 429 Too Many Requests
# X-RateLimit-Limit: 5
# X-RateLimit-Remaining: 0
# Retry-After: 5
```

Reads use a different bucket and are unaffected, and waiting for the refill lets you back in.

**Then the part that matters — stop Redis and hammer it again:**

```bash
docker stop xtrimtube-redis-1
for i in $(seq 1 12); do curl -s -o /dev/null -w "%{http_code} " -X POST localhost:8080/api/auth/login ... ; done
#  zero 429s — the limiter is refusing nothing
curl -s -o /dev/null -w "%{http_code}\n" localhost:8080/api/videos    # 200, in ~0.02s
docker start xtrimtube-redis-1
```

The gateway logs the transition both ways: `limiter is failing OPEN`, then
`redis connected — limiter enforcing`.

> Those logins return **503** while Redis is down, and not from the gateway. Login issues a
> refresh token, which lives in Redis since episode 8 — so that is
> [ADR-0007](../adr/0007-refresh-rotation-with-reuse-detection.md)'s accepted cost showing up.
> The limiter passed the request through; what happened next was somebody else's dependency.

## When NOT to use it

- **On internal service-to-service calls you control.** You have better tools: connection
  pools, concurrency limits, backpressure. A 429 between your own services usually means the
  capacity planning is wrong.
- **As a security control on its own.** It raises cost. It does not stop credential stuffing
  from a botnet, and treating it as if it does is how people skip the controls that would.
- **Before you have any idea of normal traffic.** A limit set by guessing is a limit that will
  page you at 3am for a legitimate client.
- **Per instance, if you have several.** In-memory limiting with N gateways means the real
  limit is N times the configured one — fine as coarse protection, wrong if you are quoting
  the number to anyone.

## Interview soundbite

"I put rate limiting at the gateway because it is a cross-cutting concern — doing it per
service means three implementations that cannot see each other's traffic. I use a token bucket
rather than a fixed window so a caller cannot double the rate across a window boundary, and the
Redis update is a Lua script because read-modify-write across a network lets two instances both
say yes. And it fails open: a limiter protects the platform, so losing it should cost
protection rather than availability — which means making sure the client actually rejects when
the store is down instead of quietly queueing the command."
