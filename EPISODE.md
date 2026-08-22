# You are on Episode 4 — Docker Compose

**Branch:** `ep-04-compose` · **Video:** https://youtu.be/vPvyeR_mWOg ·
**Pattern:** [Development environment as code](docs/patterns/dev-environment-as-code.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, in what order to read them, and how to run it.

## What this episode is about

Episode 2 ran on an in-process database so the lesson could be "one process" instead of
"here is how to install Postgres". That debt comes due now. This episode gives the project
a real development environment — one command, a real database, and profiles so later
episodes can boot only the slice they need.

**The proof:** publish a video, restart the database container, and the video is still
there. Episode 2's database died with the process; this one does not.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/dev-environment-as-code.md](docs/patterns/dev-environment-as-code.md) | The pattern: why "works on my machine" is predictable, and the three details (healthchecks, profiles, volumes) that separate a compose file that works from one people fight |
| 2 | [infra/docker-compose.yml](infra/docker-compose.yml) | **The artifact.** Postgres and Redis, each with a healthcheck, a memory cap and a profile |
| 3 | [monolith/src/main/resources/application-docker.yml](monolith/src/main/resources/application-docker.yml) | The Spring profile that points the same code at Postgres — opt-in, so the default stays H2 |
| 4 | [docs/adr/0003-compose-for-local-only.md](docs/adr/0003-compose-for-local-only.md) | Compose is the dev environment and never the deployment target |

Also changed: [`SystemController`](monolith/src/main/java/com/xtrimtube/monolith/SystemController.java)
now **derives** the database line from the live connection instead of hardcoding
`"H2, in-process"`. That string was true in episode 2 and became a lie the moment this
episode added a Postgres profile — an endpoint whose job is to prove a claim has to derive
it. A ninth test covers exactly that.

## Run it

Nothing has to change if you liked episode 2 — the default profile is still H2, with no
Docker at all:

```bash
cd monolith && mvn spring-boot:run
```

With the real database:

```bash
cd infra && docker compose --profile core up -d --wait   # blocks until postgres is HEALTHY
cd ../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run
curl localhost:8080/api/whoami                       # reports PostgreSQL 16 and the JDBC URL
```

Then the thing episode 2 could not do:

```bash
curl -X POST localhost:8080/api/videos -H "Content-Type: application/json" \
  -d '{"title":"Data that survives a restart","channelHandle":"@xtrimprogramming","durationSeconds":611}'
cd ../infra && docker compose restart postgres
curl localhost:8080/api/videos/7                     # still there
```

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 3 | The context map and the boundaries services will follow | [docs/context-map.md](docs/context-map.md) |
| Episode 2 | The monolith — two contexts, one process, now 9 tests | [`monolith/`](monolith) |
| Episode 1 | Requirements, capacity math, target architecture | [docs/blueprint.md](docs/blueprint.md) |

## Where this goes next

- **Episode 5** — the strangler fig: `channel/` becomes `identity-service`
- **Episode 6** — database per service, where the `Video → Channel` foreign key breaks

---

*Full series index and every episode branch: [README.md](README.md)*
