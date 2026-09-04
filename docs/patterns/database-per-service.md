# Pattern: Database per Service

**Episode:** 6 · **Video:** https://youtu.be/3OnGkdH-GPA · **Services touched:** `monolith/`, `services/identity-service/`, `infra/`

## The problem (what breaks without it)

Episode 5 split the *code* and left the *data* alone. Two processes, one Postgres, one
`channels` table. It ran fine, and that is exactly what makes it dangerous — a shared
database is the most comfortable way to build a distributed system that has all the costs
of microservices and none of the benefits. It has a name: the **distributed monolith**.

Three things break, and they break quietly.

**Deployment stops being independent.** identity-service wants to rename `display_name` to
`title`. It cannot. The monolith reads that column, so the change needs both teams, both
release calendars, and a migration that lands in the same window. You now have two
deployables that must ship together — which is one deployable with extra network calls.

**Ownership becomes a fiction.** Every service that can `SELECT` a table will eventually
`UPDATE` it, usually at 3am during an incident. The schema ends up shaped by whoever needed
something most recently, and nobody can answer "what are the rules for this table?" because
the rules live scattered across every service that touches it.

**Blast radius grows to match.** One long-running query, one lock, one runaway connection
pool takes down everything sharing that server. The isolation you paid for by splitting the
services is not there, because the thing most likely to fail was never split.

The trap is that none of this hurts on day one. It hurts on the day you try to change
something — which is the day the architecture was supposed to help.

## The pattern (5-line explanation)

**Each service gets its own database, and no other service may touch it.** The only way in
is that service's API. A service's schema becomes a private implementation detail it can
change on its own schedule, and the API becomes the contract it actually has to keep.

The cost is paid immediately and in full: joins across the boundary become network calls,
foreign keys across it become impossible, and transactions across it stop existing.

## The mechanics that make it work

1. **Private means private.** Not "please don't query it" — a separate database, separate
   credentials, separate server. If another service *can* connect, one day it will, and the
   boundary is decoration. Ours are two Postgres containers on two ports.
2. **The service owns its schema.** Whoever owns the data runs its migrations. In this repo
   that shows up as one line: identity-service moved from reading someone else's table in
   episode 5 to `ddl-auto: update` in episode 6, because it owns the table now.
3. **Foreign keys become plain values.** `Video.channel` was a `@ManyToOne` the database
   enforced. It is now `String channelHandle` — an identifier the database cannot check. The
   referenced channel might not exist, and nothing will stop you from writing that row.
4. **Reads compose, they do not join.** Fetch from your own database, then ask the other
   service for the rest and assemble the result in memory. This is **API composition**.
5. **Compose in batches or it will not scale.** One call per row is the N+1 problem with a
   network hop in place of a query — microseconds become milliseconds. Collect the distinct
   ids first, ask once.
6. **Writes lose atomicity, and you must decide what that means.** "Check the channel
   exists, then insert the video" is two steps with a gap. Sagas close it (episodes 20 and
   38); this episode names the gap instead of hiding it.

## What it actually costs

Three bills arrive with this pattern, and they are worth stating in numbers.

**Latency.** A join inside Postgres is measured in microseconds. The same data over HTTP is
a round trip plus serialisation on both ends — a thousand times more expensive, best case,
on localhost. Over a real network with TLS it is worse.

**Availability multiplies down, not across.** A request that needs two services is only as
available as both of them: 99.9% × 99.9% = **99.8%**. Ten services in a request path at
99.9% each gives 99%, which is three and a half days of downtime a year. This is why
composition-heavy designs eventually need caching, replication, or event-carried state.

**Consistency becomes your problem.** The database used to guarantee that a video's channel
existed. Now nothing does. You choose per case: reject, retry, degrade, or repair later.

## Real systems

- **Amazon** made this structural in the early 2000s: teams own their data, and the *only*
  way to reach another team's data is its service interface. Werner Vogels has described
  the rule plainly — no direct database access across services — and it is what let
  two-pizza teams deploy without coordinating.
- **Netflix** runs storage per service rather than one shared cluster, for the blast-radius
  reason above: a failure in one service's datastore cannot take another's with it.
- **Segment** is the cautionary tale, and they published it: they split into per-service
  repositories and datastores, found the operational cost unbearable at their team size,
  and consolidated back into a monolith ("Goodbye Microservices", 2018). The pattern is not
  free, and it is not always right.
- **Shopify** went the other direction on purpose: a modular monolith with enforced
  boundaries *inside* one database. That is the honest counterexample. The boundary is the
  point; a separate database is one way to enforce it, not the only one.

## Where it lives in this repo

| File | What it shows |
| --- | --- |
| [`infra/docker-compose.yml`](../../infra/docker-compose.yml) | Two Postgres services, `postgres` (5432) and `identity-postgres` (5433) — separate volumes, separate credentials |
| [`identity-service/application.yml`](../../services/identity-service/src/main/resources/application.yml) | Its own connection string, and `ddl-auto: update` because it owns the schema now |
| [`Video.java`](../../monolith/src/main/java/com/xtrimtube/monolith/video/Video.java) | The foreign key, deleted. `@ManyToOne Channel` became `String channelHandle` |
| [`VideoController.java`](../../monolith/src/main/java/com/xtrimtube/monolith/video/VideoController.java) | API composition with a batch lookup — and `?compose=naive` kept so the N+1 can be *counted* |
| [`RemoteChannelClient.java`](../../monolith/src/main/java/com/xtrimtube/monolith/channel/RemoteChannelClient.java) | `byHandles()` — one request for many handles |
| [`VideoResponse.java`](../../monolith/src/main/java/com/xtrimtube/monolith/video/VideoResponse.java) | One response object assembled from two sources, degrading to `(unknown channel)` |
| [`UnreachableDependencyAdvice.java`](../../monolith/src/main/java/com/xtrimtube/monolith/UnreachableDependencyAdvice.java) | The availability bill made legible: 503, not a generic 500 |
| [`VideoControllerTest.java`](../../monolith/src/test/java/com/xtrimtube/monolith/VideoControllerTest.java) | The N+1 guard — `ExpectedCount.once()` fails the build if composition ever regresses |

## How to see it work

```bash
cd infra && docker compose --profile core up -d --wait                 # two databases now
cd ../services/identity-service && mvn spring-boot:run                 # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run # 8082 — 8080 is the gateway from episode 9
```

**The channels table is in exactly one database:**

```bash
docker exec xtrimtube-postgres-1 psql -U xtrimtube -d xtrimtube -c "\dt"
#  videos     <- and nothing else

docker exec xtrimtube-identity-postgres-1 psql -U identity -d identity -c "\dt"
#  channels
```

**The foreign key is gone** — and not merely unused. Ask Postgres what constraints the
`videos` table has left:

```bash
docker exec xtrimtube-postgres-1 psql -U xtrimtube -d xtrimtube   -c "select conname, contype from pg_constraint where conrelid='videos'::regclass;"
#  videos_pkey | p      <- a primary key, and nothing else. No 'f' row.
```

`channel_handle` is a plain, unchecked `varchar`:

```bash
docker exec xtrimtube-postgres-1 psql -U xtrimtube -d xtrimtube -c "\d videos"
```

**One response, two databases:**

```bash
curl localhost:8080/api/videos/1   # channelHandle from 5432, channelDisplayName from 5433
```

**Count the N+1 instead of taking it on faith.** identity-service counts every lookup it
serves:

The counter increments per **request**, not per channel — a batch call for three handles is
one, not three. That is the honest way to measure it: both runs resolve the same three
distinct channels for the same six videos. Only the number of round trips changes, and round
trips are what an N+1 actually costs you.

```bash
curl -X POST localhost:8081/api/admin/lookups/reset
curl -s "localhost:8080/api/videos?compose=naive" > /dev/null
curl -s localhost:8081/api/whoami | grep channelLookups     # 6  — one per video

curl -X POST localhost:8081/api/admin/lookups/reset
curl -s "localhost:8080/api/videos" > /dev/null
curl -s localhost:8081/api/whoami | grep channelLookups     # 1  — the whole page
```

**Break a rule the foreign key used to enforce.** Delete a channel that videos point at —
the database will happily let you, and the video still renders:

```bash
docker exec xtrimtube-identity-postgres-1 psql -U identity -d identity \
  -c "delete from channels where handle='@latencylab';"

curl localhost:8080/api/videos/5     # channelDisplayName: "(unknown channel)"
```

**Then pay the availability bill.** Stop identity-service and ask for the video list:

```bash
curl -i localhost:8080/api/videos    # 503 — half of every row lives in a database
                                     # this process cannot read
```

## When NOT to use it

- **Before the boundaries are stable.** Splitting the data makes a boundary expensive to
  move. Get it wrong and you need a distributed migration to fix what would otherwise have
  been a rename. This is why episodes 1-3 came first, and why episode 2 was a monolith.
- **When the domain is genuinely one transaction.** Ledgers, seat reservations, inventory
  under contention — anything where "both or neither" is a business rule rather than a
  convenience. XTriMTube's ticket booking stays in one database for exactly this reason. A
  saga is not a free replacement for `BEGIN`/`COMMIT`; it is a different, weaker thing.
- **Small teams.** The pattern exists so teams can deploy without coordinating. With one
  team there is nothing to decouple, and you have bought latency, failure modes and
  consistency work with no benefit to show for it.
- **When you need ad-hoc joins across everything.** Analytics does. The answer is a
  warehouse fed from the services, not a shared operational database — but that is real
  work, and it should be counted before you split.

## Interview soundbite

"Database per service means each service owns its schema privately and the only way in is
its API — that is what makes independent deployment real, because otherwise a column rename
needs two teams. The cost is immediate: joins become API composition, foreign keys become
unchecked values, and availability multiplies down — so I batch the lookups to avoid an N+1
over the network, and decide explicitly whether each cross-service write needs a saga or
can tolerate the gap."
