# Pattern: API Gateway

**Episode:** 9 · **Video:** https://youtu.be/OmlmqMXASRI · **Services touched:** `services/gateway/` (new), `monolith/`

## The problem (what breaks without it)

There are three services now, and a caller has to know all of them. Videos are on one port,
channels and login on another. A browser that wants to sign in and then list videos is being
made to understand the topology of a system it should not have to care about — and every time
that topology changes, every client changes with it.

It gets worse the moment anything applies to *all* of them. TLS, CORS, a rate limit, a request
id for tracing, an IP allowlist: none of these belong to any single service, so without
somewhere to put them they get implemented three times, in three codebases, in however many
languages, and drift apart. The fourth service arrives and does two of the five, subtly
differently.

And clients end up holding knowledge that should have been ours: which host serves what, which
ones are internal, what the retry policy should be.

## The pattern (5-line explanation)

**Put one address in front of all of them.** Callers talk to the gateway; the gateway forwards
each request to whichever service actually owns it, using a routing table.

Because everything passes through one place, the concerns that belong to no single service —
authentication, request ids, rate limits, CORS — get solved once instead of once per service.
The services stop being individually addressable to the outside world, and the topology behind
the gateway becomes yours to change.

## The mechanics that make it work

1. **The gateway takes the address callers already use.** In this repo it took port 8080 and
   the monolith moved to 8082 — the same rule as
   [ADR-0004](../adr/0004-facade-keeps-the-monolith-address.md), applied at the edge. A front
   door that nobody is required to use is not a front door.
2. **Routing is a table, not code.** Path prefix in, upstream out. The moment routing needs
   `if` statements about business state, the gateway has started becoming an application.
3. **Longest prefix wins.** Otherwise a short route silently shadows a longer one and the
   failure looks like a routing bug in the wrong service.
4. **Do not rewrite paths without a reason.** If the gateway strips or renames prefixes, its
   logs no longer line up with the upstream's, and every incident starts with translation.
5. **Authenticate at the edge — and keep authenticating behind it.** The gateway rejects
   obvious rubbish cheaply, before it costs a service a thread. It is a layer, not the
   boundary. See below.
6. **Add cross-cutting context, pass it down.** A request id generated at the edge and
   forwarded is the cheapest possible version of this, and it is the seed of tracing.
7. **Keep it stateless and lookup-free.** A gateway that consults a store on every request has
   put a network call in front of every request in the platform — and made that store something
   that can take the whole system down.

## The mistake this pattern invites

**Treating the gateway as the security boundary.** It is the most common production error in
this shape, and it fails quietly: everything works, the tests pass, and the system is one
misrouted path or one internal caller away from being wide open.

Anything that can reach your network can reach the services directly. So the services must
verify for themselves — the gateway's check is an optimisation, not a guarantee. This repo
demonstrates that rather than asserting it: a forged token is refused at the gateway *and*
refused again when sent straight to the monolith on 8082, bypassing the gateway entirely.

The second mistake is slower and more comfortable: **the god gateway.** It starts with "just
merge these two responses here" and ends as the service every team must change to ship
anything — a distributed monolith with a load balancer in front. Composing responses for a
particular client is a real pattern, but it is [Backend for Frontend](../../README.md) and it
belongs in its own service.

## What it actually costs

**A hop.** Every request now crosses one extra process. On localhost that is sub-millisecond;
across an availability zone it is not free, and it is paid by every call.

**A thing that can fail.** The gateway is on the path of everything. It needs to be as boring
and as replicated as the load balancer in front of it, and "deploying the gateway" becomes a
whole-platform event.

**A place for complexity to accumulate.** Every cross-cutting concern is a candidate for it,
and each one is individually reasonable. The discipline is in what you refuse.

## Real systems

- **Netflix** built and open-sourced **Zuul** for exactly this, and their edge is where auth,
  routing and resilience live rather than in each service.
- **AWS API Gateway**, **Kong** and **Apigee** are the same pattern sold as a product: routing,
  auth, rate limiting and metering at the edge.
- **Envoy** — as an ingress and as a sidecar — is the pattern taken to its conclusion, and is
  what most Kubernetes clusters are quietly doing.
- **Nginx** is the honest counterexample. If all you need is routing and TLS, a config file
  beats a service you have to maintain, and reaching for a framework instead is how a team
  acquires an application it did not need.

## Where it lives in this repo

| File | What it shows |
| --- | --- |
| [`routes.ts`](../../services/gateway/src/routes.ts) | The routing table — and a comment listing what must never appear in it |
| [`auth.middleware.ts`](../../services/gateway/src/auth.middleware.ts) | Verification at the edge, from JWKS, with no lookup — and why the services still verify |
| [`request-id.middleware.ts`](../../services/gateway/src/request-id.middleware.ts) | One cross-cutting concern, solved once instead of three times |
| [`main.ts`](../../services/gateway/src/main.ts) | Middleware order, and why one proxy routes by table rather than one proxy per prefix |
| [`monolith/application.yml`](../../monolith/src/main/resources/application.yml) | The monolith moving to 8082 so the gateway can have the front door |
| [`routes.test.ts`](../../services/gateway/test/routes.test.ts) | Including a guard against the god-gateway slide |

## How to see it work

```bash
cd infra && docker compose --profile core up -d --wait
cd ../services/identity-service && mvn spring-boot:run                   # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8082, behind the gateway
cd ../services/gateway && npm install && npm run build && npm start      # 8080 — the front door
```

**One port answers everything now:**

```bash
curl localhost:8080/api/videos            # -> the monolith, on 8082
curl localhost:8080/api/channels          # -> identity-service, on 8081
curl localhost:8080/.well-known/jwks.json # -> identity-service
curl -X POST localhost:8080/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
```

Nothing a caller types mentions 8081 or 8082 any more.

**The edge rejects a forged token, and says who rejected it:**

```bash
curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $FORGED" \
  -H "Content-Type: application/json" -d '{"title":"x","durationSeconds":60}'
# 401  "rejectedBy": "gateway",  "reason": "invalid_token"
```

**And now the part that matters — go around it:**

```bash
curl -i -X POST localhost:8082/api/videos -H "Authorization: Bearer $FORGED" \
  -H "Content-Type: application/json" -d '{"title":"x","durationSeconds":60}'
# 401 anyway. The monolith never trusted the gateway.
```

That is the whole argument for defence in depth, in one command. The gateway makes bad traffic
cheap to refuse; it is not the reason the platform is safe.

**A request id, added at the edge:**

```bash
curl -i localhost:8080/api/videos | grep -i x-request-id          # generated
curl -i -H "X-Request-Id: my-trace-123" localhost:8080/api/videos | grep -i x-request-id
# my-trace-123 — an id that arrives from outside is honoured, not replaced
```

## When NOT to use it

- **With one service.** You have a load balancer. Adding a gateway adds a hop and a deployment
  for no benefit until there is a second thing to route to.
- **When routing is all you need.** Nginx or your cloud's load balancer will do it with a
  config file and no code to maintain.
- **As a place to put business logic.** If the answer to "where does this belong?" keeps coming
  back "the gateway", the gateway is turning into the application.
- **As your only authentication.** Layer it; never rely on it.

## Interview soundbite

"A gateway gives callers one address and gives me one place for the concerns that belong to no
single service — auth, request ids, rate limits — instead of implementing them once per
service. Routing stays a table rather than code, because the failure mode is the god gateway
that every team has to change to ship. And I authenticate at the edge *and* in each service:
the edge makes bad traffic cheap to reject, but anything that can reach the network can reach
the services directly, so the gateway is a layer and never the boundary."
