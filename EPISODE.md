# You are on Episode 5 — The Strangler Fig

**Branch:** `ep-05-strangler-fig` · **Video:** https://youtu.be/A5l_P0rNwLs ·
**Pattern:** [Strangler fig](docs/patterns/strangler-fig.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, in what order to read them, and how to run it.

## What this episode is about

This is where the monolith stops being one process. The channel endpoints move into a
service of their own — and callers never find out, because the address they use does not
change.

**The proof:** `curl localhost:8080/api/channels/@xtrimprogramming` returns a
byte-for-byte identical body before and after the switch. Only the `X-Served-By` header
changes, and `whoami` on each port shows two different pids.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/strangler-fig.md](docs/patterns/strangler-fig.md) | The pattern: why the big-bang rewrite fails, the five mechanics that make incremental replacement work, and where it shows up in production |
| 2 | [services/identity-service/](services/identity-service) | **The first extracted service.** Its own `Channel` model, its own process, port 8081 |
| 3 | [ChannelController.java](monolith/src/main/java/com/xtrimtube/monolith/channel/ChannelController.java) | The facade — one branch, two implementations, identical output |
| 4 | [ChannelRouting.java](monolith/src/main/java/com/xtrimtube/monolith/channel/ChannelRouting.java) | The switch traffic shifts on, flipped at runtime |
| 5 | [RemoteChannelClient.java](monolith/src/main/java/com/xtrimtube/monolith/channel/RemoteChannelClient.java) | Where a method call became a network call — and the failure modes that came with it |
| 6 | [docs/adr/0004-facade-keeps-the-monolith-address.md](docs/adr/0004-facade-keeps-the-monolith-address.md) | Why callers keep the old address, and why the database is *not* split yet |

Tests: 12 in the monolith (3 new), 4 in identity-service.

## Run it

Three terminals.

```bash
cd infra && docker compose --profile core up -d --wait                 # Postgres
cd ../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run    # 8080
cd ../services/identity-service && mvn spring-boot:run                 # 8081
```

Then watch the traffic shift, without restarting anything:

```bash
curl -i localhost:8080/api/channels/@xtrimprogramming     # X-Served-By: monolith
curl -X POST "localhost:8080/api/admin/routing/identity?remote=true"
curl -i localhost:8080/api/channels/@xtrimprogramming     # X-Served-By: identity-service
```

The bodies are identical. Compare the pids to see that two processes are really involved:

```bash
curl localhost:8080/api/whoami
curl localhost:8081/api/whoami
```

## What this episode deliberately does NOT do

**The two services share one database.** identity-service reads the same `channels` table
the monolith writes, which is why `GET /api/videos/1` still returns `channelDisplayName`
from a single SQL join. Extraction introduces *network* failure modes; splitting the data
introduces *consistency* ones. Bundling them would hide which problem came from which
decision — so the split is [episode 6](docs/context-map.md).

`RemoteChannelClient` also has no timeout, retry or circuit breaker. Those are episodes
47–48, and the gap is named in the pattern doc rather than left for you to discover.

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 4 | Postgres, profiles, healthchecks | [`infra/`](infra) |
| Episode 3 | The context map that chose identity to leave first | [docs/context-map.md](docs/context-map.md) |
| Episode 2 | The monolith itself | [`monolith/`](monolith) |
| Episode 1 | Requirements and the target architecture | [docs/blueprint.md](docs/blueprint.md) |

## Where this goes next

**Episode 6 — Database per Service.** The `Video → Channel` foreign key cannot survive two
databases, and the join that has worked since episode 2 finally breaks.

---

*Full series index: [README.md](README.md)*
