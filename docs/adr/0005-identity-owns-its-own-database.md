# ADR-0005: identity-service owns its own database, and the video-to-channel foreign key is deleted

**Status:** accepted · **Date:** 2026-08-23 (episode 6)

## Context

[ADR-0004](0004-facade-keeps-the-monolith-address.md) deliberately left the two services
sharing one Postgres, and said episode 6 would split it. This is episode 6.

The shared table was the last thing coupling the two services. While it existed,
identity-service could not change the `channels` schema without the monolith's agreement,
and the monolith could still read channel rows directly — so the extraction in episode 5
bought a second process and none of the independence that was supposed to justify it. That
arrangement has a name in the literature, the distributed monolith, and it is worse than
the monolith it replaced because it pays the network costs without collecting the benefit.

Splitting the data is not a refactor. It deletes guarantees the application has relied on
since episode 2, and there is no version of this decision where nothing is given up.

## Decision

**1. identity-service gets its own database server.** A second Postgres container,
`identity-postgres`, on host port 5433, with its own volume and its own credentials. Not a
second schema or a second user inside the shared server: a separate server, so "the monolith
must not read channels" is enforced by the absence of a route rather than by discipline.

Rejected: one server, two logical databases. It is cheaper on RAM and would have looked
identical in the demo — which is the problem. It leaves a shared failure domain and a
connection string one config change away from re-coupling the two services.

**2. identity-service owns the channels schema outright.** Its Hibernate mapping moved to
`ddl-auto: update`, and it seeds its own demo channels. The monolith's `Channel` entity,
`ChannelRepository` and channels table are deleted.

**3. The `Video → Channel` foreign key is deleted.** `@ManyToOne Channel channel` becomes
`String channelHandle`. The database can no longer verify that a video's channel exists,
because the channel lives in a database it cannot see.

Rejected: keeping a denormalised copy of `display_name` on the video row. That is a real and
often correct answer, but it needs an event stream to stay correct — that machinery arrives
in episode 18, and the denormalised read model it feeds is episodes 30 and 32. Doing it here
would teach two patterns badly instead of one well.

**4. Reads use API composition, batched.** The monolith queries its own videos, collects the
distinct handles, and asks identity-service **once** for all of them. The naive one-call-per-
video path is kept behind `?compose=naive` — not as a fallback, but so the N+1 can be counted
on camera and in a test rather than asserted.

**5. Cross-service writes keep their gap, and it is documented.** Publishing a video asks
whether the channel exists and then inserts. Between those two steps the channel can vanish.
We are not closing that window in this episode; sagas are episodes 20 and 38.

**6. An unreachable dependency answers 503, not 500.** `UnreachableDependencyAdvice` maps a
connection failure to Service Unavailable. This does not improve availability — the request
still fails — it only stops the monolith from reporting someone else's outage as its own bug.

Rejected: degrading to a partial response with channel details omitted. Tempting, and wrong
by default: it turns an outage into silently incomplete data, which is harder to detect than
an error. Deciding *which* endpoints may degrade is a resilience decision, and it needs the
timeout and circuit-breaker machinery from episodes 47-48 to be made properly.

## Consequences

**What we gained.** identity-service can now change its schema, its storage engine, or its
migration tooling without asking anyone. Its database can be tuned, backed up, sized and
failed over on its own terms. A lock or a runaway query on one side cannot touch the other.
The extraction from episode 5 is finally real, and ADR-0004's promise is discharged.

**What we gave up, precisely:**

- **Referential integrity across the boundary.** A video can reference a channel that does
  not exist. Verified by deleting `@latencylab` from identity's database while videos still
  point at it — Postgres allows it, and the API renders `(unknown channel)`.
- **Atomicity across the boundary.** The publish path is now check-then-write with a gap.
- **Availability.** `GET /api/videos` needs both services. Two components at 99.9% compose
  to 99.8%, and the failure is now observable: stopping identity-service turns the video
  list into a 503.
- **Latency.** A microsecond join became a millisecond round trip, and it stays one per
  request no matter how many videos are on the page — which is only true because the lookup
  is batched. It would be one per video otherwise.
- **Ad-hoc queries.** No single SQL statement can answer "videos per channel" any more. That
  question now belongs to an analytics pipeline, which the series has not built yet.

**What this obliges us to do later.** Caching the composed reads (episode 25), event-carried
state transfer so the display name is local (episodes 30 and 32), sagas for the write gap
(episodes 20 and 38), and timeouts plus circuit breakers so one slow dependency cannot exhaust
the monolith's threads (episodes 47-48). Each is a consequence of this ADR, not an unrelated
improvement.

**What stays in one database on purpose.** Ticket booking — seat contention, holds, payment
timeouts — is kept in a single transactional database when it arrives. "Both or neither" is a
business rule there, and this ADR does not apply to it. A saga is a weaker guarantee than a
transaction, and choosing it where a transaction would work is a mistake this series will
name rather than make.
