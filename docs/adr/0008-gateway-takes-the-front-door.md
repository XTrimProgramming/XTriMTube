# ADR-0008: The gateway takes port 8080, and is never the security boundary

**Status:** accepted · **Date:** 2026-09-04 (episode 9)

## Context

Three services, three ports, and callers expected to know which is which. Every cross-cutting
concern — CORS, TLS, rate limiting, request ids — has nowhere to live except inside each
service, three times over.

The episode also inherits an explicit constraint.
[ADR-0007](0007-refresh-rotation-with-reuse-detection.md) said the gateway "must not start
checking a denylist per request, or it reintroduces exactly the cost this ADR is structured to
avoid". Episodes 6, 7 and 8 were each shaped around removing per-request lookups; a gateway is
the easiest place in any architecture to put one back, because doing so always sounds sensible.

## Decision

**1. The gateway listens on 8080; the monolith moves to 8082.** The thing in front keeps the
address callers already use.

This is [ADR-0004](0004-facade-keeps-the-monolith-address.md)'s rule applied at the edge, and
for the same reason: every curl in episodes 2 through 8 still reads `localhost:8080` and still
works. The migration is invisible to callers, which is the property that makes it safe.

Rejected: giving the gateway a new port and leaving the services where they are. Less
disruptive, and it teaches the wrong thing — a front door nobody is obliged to use is not a
front door, and every client keeps the topology knowledge the gateway exists to remove.

**2. Routing is a declarative table.** Path prefix in, upstream out, longest prefix wins. The
table is the gateway's whole contract, and `routes.ts` carries an explicit list of what may
never appear in it: response composition, business rules, database access.

Rejected: per-client response composition. That is a real pattern — Backend for Frontend — and
it is episode 23. Putting it here would blur two patterns and start the slide toward a gateway
every team must change in order to ship.

**3. The gateway authenticates, and every service keeps authenticating.** Not redundancy —
layers. The edge refuses obvious rubbish before it costs a service a thread; the services do
not trust the edge, because anything that can reach the network can reach them directly.

This is demonstrated rather than asserted: a forged token is refused by the gateway, and the
same token sent straight to the monolith on 8082 is refused again. **A gateway that is also the
only check is one misrouted path away from an open platform**, and that failure is silent —
everything works right up until it doesn't.

**4. No lookup, of any kind, per request.** Verification is a signature check against the
cached JWKS identity-service has published since episode 7. No database, no Redis, no denylist.
ADR-0007's constraint is honoured, and it is written into `auth.middleware.ts` where the
temptation will next arise.

**5. A request id is generated at the edge and forwarded.** An id arriving from outside is
honoured rather than replaced, because something in front of us — a load balancer, a CDN — may
already have started the trace. Correlating across *asynchronous* hops is a harder problem and
is episode 22.

**6. NestJS, with `http-proxy-middleware` and `jose`.** The first non-Java service in the
platform, which the roadmap always intended for the edge and realtime work. It also
demonstrates something the series has claimed since episode 5 but never shown: the boundary
between services is HTTP, not a framework.

Rejected: Nginx or Envoy config. Genuinely the right answer when routing is all that is needed,
and named as such in the pattern doc — but the lesson would then be a config file rather than
the pattern.

## Consequences

**What we gained.** One address for the whole platform. Cross-cutting concerns have a home.
The topology behind the gateway is ours to change without touching a client. And the services
became individually unaddressable from outside, which is a security property as much as an
organisational one.

**What we gave up, precisely:**

- **A hop.** Every request crosses one more process — sub-millisecond here, not free across a
  network, and paid by every call.
- **A component on the path of everything.** The gateway now needs the availability of the
  thing in front of it. Deploying it is a whole-platform event.
- **A place complexity will try to accumulate.** Every cross-cutting concern is a candidate.
  The discipline is in what gets refused, which is why `routes.ts` names the refusals.
- **A second language and toolchain.** Node and npm join Java and Maven; `mvn test` no longer
  runs everything.

**What this obliges us to do later.** Episode 10 puts rate limiting here — the first real test
of whether the "no per-request lookup" rule survives contact with a feature that genuinely
wants shared state. The honest answer will be that a rate limiter *does* need Redis, and that
this is a different trade from a revocation denylist: it fails open by choice, and it protects
the platform rather than authenticating it.

**What has not changed.** Every service still verifies every token itself, exactly as episodes
7 and 8 left it. The 401 from a bypassed gateway is the proof, and it is worth re-running
whenever somebody proposes trusting the edge.
