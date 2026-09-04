# ADR-0007: Refresh tokens rotate, and reuse revokes the whole family

**Status:** accepted · **Date:** 2026-09-04 (episode 8)

## Context

[ADR-0006](0006-rs256-tokens-verified-locally.md) accepted, explicitly, that a signed token
cannot be withdrawn: banning a user or learning a token was stolen changes nothing until it
expires, and "log out" only deletes the client's copy. It named episode 8 as the place that
would buy some of that back.

The naive purchase is a denylist checked on every request. That is the per-request lookup
ADR-0005 removed and ADR-0006 was built to avoid — it would put a network call in front of
every request in the platform and make the store something that must never fail.

So the decision is not whether to have a lookup. It is **where to put one so it is affordable**.

## Decision

**1. Split the credential.** A short-lived access token, verified locally as in episode 7, and
a long-lived refresh token whose only job is to obtain new access tokens. The refresh path is
taken once an hour rather than a thousand times an hour, which is what makes a lookup there
acceptable and a lookup per request not.

**2. Refresh tokens are opaque, not JWTs.** 32 bytes from `SecureRandom`. Nothing to read,
nothing to verify offline — the record in the store is the only thing that makes it valid, and
that is exactly the property that makes deletion meaningful.

**3. Stored as SHA-256, never raw.** A dump of the store must not hand over usable credentials.
SHA-256 rather than bcrypt: the input is 32 bytes of our own entropy, not a human password, so
there is no dictionary to slow down and bcrypt would only add latency to every refresh.

**4. Every refresh rotates.** Single use. Without rotation a stolen refresh token is a
long-lived password with extra ceremony.

**5. Reuse of a spent token revokes the entire family.** A family is one login; each rotation
carries its id forward. When an already-consumed token is presented, two parties hold it and
the request cannot say which is asking — so we assume compromise and end the chain.

Rejected: revoking only the presented token. It leaves the thief's *newer* token working if
they refreshed first, which is the case that matters.

**Accepted consequence:** the legitimate user is signed out too, and a client that blindly
retries a refresh after a network blip will trip it. That false positive is the trade — an
unnecessary sign-in against an attacker holding a session nobody can see.

**6. Access tokens drop from 15 minutes to 60 seconds.** Nothing checks a denylist for them, so
revocation is not instant — it is *bounded by this number*. Sixty seconds is the exposure
window, stated numerically rather than hand-waved.

**7. Reuse gets an explanation; an unknown token does not.** Spring omits error messages by
default, and `server.error.include-message: always` would have exposed the internals of every
failure in the service. Instead exactly one case is explained, through its own exception and
advice.

Telling the caller is safe here: whoever replayed the token already knows they hold it, and the
legitimate user — about to be signed out — deserves to know it was a security response rather
than a glitch. An unknown or expired token keeps a bare 401, where distinguishing "never
existed" from "expired" really would be reconnaissance.

**8. Redis moves from the `cache` profile into `core`, and fails fast.** It was optional
scaffolding in episode 4; it holds sessions now. Lettuce's default command timeout is 60
seconds — measured, and it left `/api/auth/refresh` hanging for a full minute before a generic
500. Timeouts are 2s and store failures map to **503** with a reason, mirroring
`UnreachableDependencyAdvice` from episode 6.

Rejected: keeping refresh tokens in Postgres. Defensible, and durable, but expiry would need a
cleanup job somebody has to write and monitor; Redis makes it a property of the record. The
cost is that a flush logs everyone out — survivable for refresh state, and unacceptable for the
users table, which is why the two live in different stores.

## Consequences

**What we gained.** Logout is real. A stolen refresh token is detectable rather than silently
valid for two weeks, and detection ends the whole chain. All of it costs one lookup on a path
taken rarely.

Measured with Redis stopped, which is the trade in two numbers:

| Path | Result |
| --- | --- |
| `POST /api/videos` with an access token | **201 in 0.04s** — no lookup, exactly as episode 7 |
| `POST /api/auth/refresh` | **503 in 2.0s**, with a reason |

**What we gave up, precisely:**

- **Instant revocation.** Bounded by the access-token lifetime: up to 60 seconds.
- **A dependency on the store for signing in.** No Redis, no login and no refresh. Existing
  access tokens keep working for their remaining seconds.
- **Durability of sessions.** A Redis flush signs everybody out.
- **False positives.** A client that retries a refresh trips reuse detection and gets logged
  out. Clients must not retry refreshes blindly.
- **Complexity.** Two token types, a store, two TTLs and a family concept, where episode 7 had
  one JWT.

**What this obliges us to do later.** The gateway (episode 9) must not start checking a
denylist per request, or it reintroduces exactly the cost this ADR is structured to avoid.
Rate limiting (episode 10) should cover `/api/auth/refresh` and `/api/auth/login`, which are
now the two most attackable endpoints in the platform.

**What has not changed.** Access tokens are still verified locally against a cached public key,
with no call to identity-service and no call to Redis. Episode 7's property is intact, and the
201-while-Redis-is-down above is the proof.
