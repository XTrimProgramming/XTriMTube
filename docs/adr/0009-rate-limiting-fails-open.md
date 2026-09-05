# ADR-0009: The gateway rate-limits with shared state, and fails open

**Status:** accepted · **Date:** 2026-09-04 (episode 10)

## Context

`/api/auth/login` runs bcrypt deliberately, so concurrent guessing is a credential-stuffing
attack and a denial of service at the same time. `/api/auth/refresh` is the other endpoint an
attacker wants to hit fast. Neither had a limit.

This ADR also has to resolve something the previous one set up.
[ADR-0008](0008-gateway-takes-the-front-door.md) stated that the gateway performs **no lookup of
any kind per request**, and named episode 10 as the test of that rule — because a rate limiter
across more than one gateway instance genuinely needs shared state.

So the question is not whether to rate-limit. It is **why a limiter may sit on the request path
when a revocation denylist was refused**, given both want Redis on every call.

## Decision

**1. Rate limiting is allowed to consult a store on every request, because its failure mode is
the opposite of a denylist's.**

| | Revocation denylist (refused, ADR-0007/0008) | Rate limiter (this ADR) |
| --- | --- | --- |
| Answers | may this request proceed? | has this caller had too many? |
| Store unreachable | must fail **closed**, or revocation is a lie | may fail **open** |
| Cost of being wrong | a revoked session keeps working | a burst gets through |
| So the store is | a hard dependency of every request | a best-effort helper |

A denylist that fails open does not do its job at all. A limiter that fails open did its job
every second the store was up. That difference — not necessity, not convenience — is the
justification, and it is why one may be best-effort and the other may not.

**2. Token bucket, not a fixed window.** A fixed window permits the full budget on either side
of the boundary, which is double the intended rate while every window looks compliant. A bucket
refills continuously and allows a real burst, which is also how clients behave.

**3. The Redis update is a Lua script.** `GET`, compute, `SET` is read-modify-write across a
network; two gateway instances interleave and both allow the request, so the configured limit
silently doubles under exactly the load it exists to control. Lua is atomic inside Redis.

Rejected: `INCR` with `EXPIRE`. That is a fixed window with the boundary bug, and it cannot
express refill.

**4. Budgets are set by what an endpoint costs.** Auth gets a burst of 5 and one token per 5
seconds; everything else gets 60 and 5 per second. A single global number would either strangle
the catalogue or leave login unprotected.

**5. Callers are identified by token subject, else by IP — and this is acknowledged as blunt.**
NAT shares one address across an office; an IP is only as trustworthy as the proxy reporting it
(hence `trust proxy` in the gateway). Rate limiting raises the cost of abuse and is not an
identity control.

**6. It fails open, and the implementation had to be made to actually do that.**

The first version was a `try/catch` returning `allowed` — and with Redis stopped, every guarded
request **hung indefinitely** instead. node-redis queues commands while disconnected and
replays them on reconnect, so the call never rejected, the catch never ran, and the gateway
logged "failing OPEN" while returning nothing at all.

Fixed with `disableOfflineQueue: true` so a disconnected client rejects immediately, plus a
150ms timeout for a Redis that is slow rather than dead. **Writing a catch block is not the
same as failing open**; the call has to be able to fail.

**7. Limiting runs before authentication.** A caller already over budget should not also cost a
signature verification.

Rejected: an in-memory limiter per instance. It needs no Redis and fails open by construction,
but with N gateways the real limit is N times the configured one — acceptable as coarse
protection, dishonest if the number is quoted to anyone.

Rejected: a library such as `rate-limiter-flexible`. The correct production choice, and it would
hide the two things worth teaching here — the atomicity problem and the fail-open trap.

## Consequences

**What we gained.** The two most attackable endpoints in the platform now cost an attacker
something. Measured, with the auth bucket at 5:

| | Redis up | Redis down |
| --- | --- | --- |
| 12 rapid logins | 5 pass, **7 × 429** | **0 × 429** |
| `GET /api/videos` ×8 | 200 | 200, in ~0.02s |

**What we gave up, precisely:**

- **A Redis round trip on every guarded request**, bounded at 150ms by the latency budget.
- **Enforcement during a Redis outage.** By choice. The window is exactly as long as the outage.
- **Precision.** Shared IPs are punished together; a botnet with many accounts is barely
  inconvenienced.
- **A tuning burden.** Too tight breaks a mobile client on a bad connection; too loose is
  decoration. These numbers will need revisiting with real traffic.

**What this obliges us to do later.** The numbers are guesses until there is traffic to measure
(observability, episode 55). And `X-RateLimit-*` headers are now a public contract — changing
them is a client-visible change.

**A consequence worth naming because it appears on camera.** With Redis down, login returns
**503** — from identity-service, not the gateway, because ADR-0007 put refresh tokens in Redis
and logging in issues one. The limiter passed the request through; the failure after that is a
different, previously accepted dependency. The read path, which needs no Redis, returns 200
throughout.
