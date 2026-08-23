# You are on Episode 6 — Database per Service

**Branch:** `ep-06-database-per-service` · **Video:** https://youtu.be/3OnGkdH-GPA ·
**Pattern:** [Database per service](docs/patterns/database-per-service.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, in what order to read them, and how to run it.

## What this episode is about

Episode 5 split the code and left the data alone: two processes, one database, one
`channels` table. That is a **distributed monolith** — all the costs of microservices, none
of the independence. This episode splits the data, which is the part that actually hurts.

The `Video → Channel` foreign key is deleted. The join that has worked since episode 2 is
now an HTTP call. And three guarantees the database used to provide for free — referential
integrity, atomicity, and availability — become things we have to decide about by hand.

**The proof:** `\dt` on each database shows `videos` in one and `channels` in the other,
`\d videos` shows `channel_handle` as an unchecked `varchar`, and `GET /api/videos/1`
returns a single JSON object assembled from both.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/database-per-service.md](docs/patterns/database-per-service.md) | The pattern: what a shared database really costs, the six mechanics, and the three bills — latency, availability, consistency |
| 2 | [infra/docker-compose.yml](infra/docker-compose.yml) | **The split itself.** A second Postgres, `identity-postgres` on 5433, with its own volume and credentials |
| 3 | [identity-service/application.yml](services/identity-service/src/main/resources/application.yml) | Its own connection string, and `ddl-auto: update` — it owns the schema now |
| 4 | [Video.java](monolith/src/main/java/com/xtrimtube/monolith/video/Video.java) | The foreign key, deleted. `@ManyToOne Channel` → `String channelHandle` |
| 5 | [VideoController.java](monolith/src/main/java/com/xtrimtube/monolith/video/VideoController.java) | API composition — and the batch lookup that keeps it from becoming an N+1 over the network |
| 6 | [RemoteChannelClient.java](monolith/src/main/java/com/xtrimtube/monolith/channel/RemoteChannelClient.java) | `byHandles()`: one request for every handle on the page |
| 7 | [VideoResponse.java](monolith/src/main/java/com/xtrimtube/monolith/video/VideoResponse.java) | One response assembled from two sources, degrading to `(unknown channel)` |
| 8 | [UnreachableDependencyAdvice.java](monolith/src/main/java/com/xtrimtube/monolith/UnreachableDependencyAdvice.java) | The availability bill, made legible: 503 instead of a generic 500 |
| 9 | [VideoControllerTest.java](monolith/src/test/java/com/xtrimtube/monolith/VideoControllerTest.java) | The N+1 guard — the build fails if composition ever regresses to one call per video |
| 10 | [docs/adr/0005-identity-owns-its-own-database.md](docs/adr/0005-identity-owns-its-own-database.md) | Why a separate *server* and not a second schema, and exactly what was given up |

**Deleted this episode**, and worth noticing: the monolith's `Channel.java`,
`ChannelRepository.java`, `ChannelRouting.java` and `RoutingAdminController.java`. Episode
5's routing switch is gone because there is nothing left to switch — the local path it
chose between no longer exists. That is what finishing a strangler fig looks like.

Tests: 10 in the monolith, 6 in identity-service.

## Run it

Three terminals.

```bash
cd infra && docker compose --profile core up -d --wait                 # TWO databases now
cd ../services/identity-service && mvn spring-boot:run                 # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run # 8080
```

The channels table exists in exactly one database:

```bash
docker exec xtrimtube-postgres-1 psql -U xtrimtube -d xtrimtube -c "\dt"
#  videos     <- and nothing else

docker exec xtrimtube-identity-postgres-1 psql -U identity -d identity -c "\dt"
#  channels
```

**The foreign key is gone**, and Postgres will confirm it — one primary key, no `f` row:

```bash
docker exec xtrimtube-postgres-1 psql -U xtrimtube -d xtrimtube   -c "select conname, contype from pg_constraint where conrelid='videos'::regclass;"
```

One response, two databases — and no join anywhere:

```bash
curl localhost:8080/api/videos/1
```

**Count the N+1 rather than believing it.** identity-service counts every lookup it serves:

The counter increments per **request**, not per channel — a batch call for three handles is
one, not three. That is the honest way to measure it: both runs resolve the same three
distinct channels for the same six videos. Only the number of round trips changes, and round
trips are what an N+1 actually costs you.

```bash
curl -X POST localhost:8081/api/admin/lookups/reset
curl -s "localhost:8080/api/videos?compose=naive" > /dev/null
curl -s localhost:8081/api/whoami | grep channelLookups     # 6  — one call per video

curl -X POST localhost:8081/api/admin/lookups/reset
curl -s "localhost:8080/api/videos" > /dev/null
curl -s localhost:8081/api/whoami | grep channelLookups     # 1  — one call per page
```

**Then break something the foreign key used to make impossible:**

```bash
docker exec xtrimtube-identity-postgres-1 psql -U identity -d identity \
  -c "delete from channels where handle='@latencylab';"

curl localhost:8080/api/videos/5     # channelDisplayName: "(unknown channel)"
```

**And pay the availability bill.** Stop identity-service, then ask for the video list — it
returns 503, because half of every row lives in a database this process cannot read.

## What this episode deliberately does NOT do

**No cache, and no local copy of the display name.** Every page of videos calls
identity-service. Caching is episode 25; keeping a denormalised copy up to date with events
is episodes 30 and 32. Either would hide the cost this episode exists to show.

**No saga.** Publishing a video checks that the channel exists and then inserts it — two
steps with a gap where the channel could be deleted. The window is real, it is named in
`VideoController.publish`, and episodes 20 and 38 close it.

**No timeout, retry or circuit breaker.** `RemoteChannelClient` still has none, so a slow
identity-service is a slow monolith. Episodes 47-48.

**No Flyway.** Both services still use `ddl-auto: update`. Real migrations arrive with the
first schema change that has to survive a deploy.

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 5 | The extraction, and the facade that kept the old address | [`services/identity-service/`](services/identity-service) |
| Episode 4 | Postgres, profiles, healthchecks | [`infra/`](infra) |
| Episode 3 | The context map that chose identity to leave first | [docs/context-map.md](docs/context-map.md) |
| Episode 2 | The monolith itself | [`monolith/`](monolith) |
| Episode 1 | Requirements and the target architecture | [docs/blueprint.md](docs/blueprint.md) |

## Where this goes next

**Episode 7 — Stateless Auth with JWT.** identity-service owns who a user *is*; next it
has to prove it to the other services, without a shared session store to look them up in.

---

*Full series index: [README.md](README.md)*
