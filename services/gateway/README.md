# gateway

The front door. One address — **port 8080** — in front of every service in the platform.

Added in episode 9 ([API gateway](../../docs/patterns/api-gateway.md),
[ADR-0008](../../docs/adr/0008-gateway-takes-the-front-door.md)). It is also the first service
here that is not Java: NestJS and TypeScript, which is what the roadmap always intended for the
edge and the realtime work, and which demonstrates that the boundary between these services is
HTTP rather than a framework.

## What it does

| Concern | Where |
| --- | --- |
| Routing to the right upstream | [`src/routes.ts`](src/routes.ts) — a table, and nothing else |
| Verifying the token at the edge | [`src/auth.middleware.ts`](src/auth.middleware.ts) |
| A request id per call, forwarded | [`src/request-id.middleware.ts`](src/request-id.middleware.ts) |
| Rate limiting, per caller, per route class | [`src/rate-limit.middleware.ts`](src/rate-limit.middleware.ts) and [`src/token-bucket.ts`](src/token-bucket.ts) |

## What it must never do

Compose responses from two services, hold a business rule, or read a database. Each is how a
gateway becomes the thing every team has to change in order to ship — a distributed monolith
with a load balancer in front. `routes.ts` says this in the file itself, where the temptation
will actually arise.

**Authentication** performs no lookup of any kind per request: verification is a signature
check against a cached JWKS. That restraint is a promise
[ADR-0007](../../docs/adr/0007-refresh-rotation-with-reuse-detection.md) made out loud, and the
gateway is the easiest place in the architecture to break it quietly.

The **rate limiter** added in episode 10 does consult Redis on every request it guards, and
[ADR-0009](../../docs/adr/0009-rate-limiting-fails-open.md) explains why that is a documented
exception rather than a reversal: a limiter can fail open and lose only protection, where an
authentication check that fails open loses correctness. It is an exception with a reason, not a
precedent.

## It is not the security boundary

Every service behind this one verifies every token for itself, and will keep doing so. The
gateway's check is an optimisation — bad traffic gets refused early and cheaply — not a
guarantee. Anything that can reach the network can reach those services directly.

The episode proves it instead of claiming it: a forged token is refused here, and refused again
when sent straight to the monolith on 8082.

## Run it

```bash
npm install
npm run build
npm start            # 8080
```

It expects identity-service on 8081, the monolith on 8082 and media-service on 8083.
Override with `IDENTITY_URL`, `MONOLITH_URL`, `MEDIA_URL`, `IDENTITY_JWKS_URI`,
`JWT_ISSUER` and `PORT`.

```bash
curl localhost:8080/api/videos             # -> monolith
curl localhost:8080/api/channels           # -> identity-service
curl localhost:8080/api/uploads            # -> media-service (control plane only)
curl -i localhost:8080/api/videos | grep -i x-request-id
```

## Tests

```bash
npm test
```

Fifteen tests over the routing table, run with `node --test` and no running services —
including one that fails if the set of upstreams changes without anyone noticing, or if a
route is added that cannot explain why it exists. (Episode 11 added media-service as the
third upstream, which is that test doing its job.) The behaviour needing real processes (proxying, token rejection, and the bypass) is
verified against the live stack; the commands are in
[EPISODE.md](../../EPISODE.md) on the `ep-09-api-gateway` branch.
