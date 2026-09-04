# Pattern: Monolith First

**Episode:** 2 · **Video:** https://youtu.be/7Jnc6laXdAc · **Services touched:** `monolith/`

## The problem (what breaks without it)

Starting a system as microservices means committing to service boundaries on the day you
understand the domain least. Those boundaries are the most expensive thing in the
architecture to move later: a wrong function boundary is a refactor, a wrong *service*
boundary is a migration with data, deploys, and downtime attached.

The failure mode has a shape. Teams split early, discover the split was wrong, and then
pay for it forever — every feature touches three services, every local change needs three
deploys, and the "independent" services turn out to share a release train. That is a
distributed monolith: all the cost of microservices, none of the independence.

## The pattern (5-line explanation)

Build one deployable with clear internal boundaries — packages, modules, whatever the
language gives you. Let the boundaries be **cheap to move** while you are still learning
where they belong. Extract a service only when something forces it: a scaling profile
that differs, a team that needs its own release cadence, a failure domain you want
isolated. The monolith is not a stage you are ashamed of; it is the thing that earns you
the right to split correctly.

## Where it lives in this repo

- [`monolith/`](../../monolith) — the whole platform: Spring Boot, one JVM, H2 in-process
- [`channel/`](../../monolith/src/main/java/com/xtrimtube/monolith/channel) — the identity
  context, extracted into `identity-service` in episode 5
- [`video/`](../../monolith/src/main/java/com/xtrimtube/monolith/video) — the catalogue context
- [`SystemController`](../../monolith/src/main/java/com/xtrimtube/monolith/SystemController.java)
  — `GET /api/whoami`, which reports both contexts and one PID

**The seam to watch:** `Video` holds a JPA `@ManyToOne` to `Channel`, and
`GET /api/videos` returns channel fields joined in a single transaction. That foreign key
is free today. In episode 6 it becomes two databases that cannot join, and in episodes 20
and 38 the "create only if the channel exists" guarantee becomes a saga. Everything hard
about microservices is already visible in that one relationship — it just does not hurt
yet.

## How to see it work

```bash
git checkout ep-02-monolith-first
cd monolith
mvn spring-boot:run
```

No container, no database server, nothing to start first. Then:

```bash
# NOTE: on this branch 8080 is the gateway (episode 9) and the monolith is on 8082.
# These commands still work — the gateway forwards them — which is the point of a front door.
curl localhost:8080/api/whoami    # one pid, two contexts, in-process database
curl localhost:8080/api/videos    # video metadata joined to channel metadata
curl localhost:8080/api/channels
```

`mvn test` runs the whole suite against a real (in-memory) database in seconds — another
thing that gets harder the moment the system is distributed.

## When NOT to use it

When the forcing function is already real on day one: a component with a genuinely
different scaling profile (video transcoding, which is CPU-bound and bursty), a
compliance boundary that must be isolated, or independent teams that cannot share a
release train. Also skip it when the monolith would be a *distributed* monolith anyway —
if one deployable would have to call three third-party systems synchronously, you already
have a distributed system and should design like it.

## Interview soundbite

"I start with a modular monolith and split when something forces it — a different scaling
profile, an isolation requirement, or team autonomy — because service boundaries are the
most expensive thing to get wrong and you know the least about them on day one. The
internal module boundaries make the eventual extraction a refactor rather than a rewrite."
