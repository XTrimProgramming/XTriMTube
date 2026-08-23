# ADR-0004: The facade keeps the monolith's address, and the database is not split yet

**Status:** accepted · **Date:** 2026-08-22 (episode 5)

## Context

[ADR-0002](0002-identity-extracted-first.md) decided that identity leaves the monolith
first. Episode 5 does it. Two questions had to be answered before writing any code: where
callers point, and whether the data moves at the same time.

## Decision

**1. Callers keep hitting the monolith.** `GET /api/channels/**` stays on port 8080. The
monolith's `ChannelController` became a facade that either answers locally or forwards to
identity-service on 8081, chosen by a runtime switch. Clients are not told the service
exists.

The alternative — publish the new service on 8081 and update every caller — was rejected
because it is a rewrite with extra steps. It gives up the one property that makes the
strangler fig worth the complexity: the migration is invisible, so it can be reversed
without coordinating anyone else.

**2. The two services share one database, for exactly one episode.** identity-service
reads the same `channels` table the monolith writes. Episode 6 splits it.

Doing both at once would have made the episode dishonest about difficulty. Extraction
introduces *network* failure modes; splitting the data introduces *consistency* ones. Bundled
together, a viewer cannot tell which problem came from which decision — and neither can a
team doing this for real.

## Consequences

- `VideoController` still joins `videos` to `channels` in one query, because the table is
  still there. That join is episode 6's problem and is called out on camera rather than
  quietly left.
- identity-service runs with `ddl-auto: validate`. The monolith owns the schema this
  episode; two services migrating one database is precisely the trap episode 6 is about.
- The switch defaults to **off**. A half-finished extraction leaves the monolith serving
  exactly as it did in episode 4, so nothing breaks by being incomplete.
- `RemoteChannelClient` has no timeout, retry or circuit breaker. Those are episodes
  47–48; adding them here would bury the pattern, and pretending they are unnecessary
  would be worse. The gap is documented in the pattern doc.
- Both implementations of the channel endpoints now exist. This is a **migration state**,
  not the destination — when episode 6 finishes the split, the monolith's local channel
  path and its `Channel` entity should go.
