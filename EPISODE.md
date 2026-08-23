# You are on `main` — the latest state of the system

`main` holds everything built so far, all episodes combined. **It is not an episode.** If
you arrived from a video and want the code exactly as that episode left it, check out its
branch — every episode branch has this file rewritten to describe that episode: what it
added, in what reading order, and how to run it.

| # | Episode | Branch | Video |
| --- | --- | --- | --- |
| 1 | System Design From Zero | `ep-01-series-blueprint` | [Watch](https://youtu.be/Ec2Gja8GYXI) |
| 2 | Monolith First | `ep-02-monolith-first` | [Watch](https://youtu.be/7Jnc6laXdAc) |
| 3 | Bounded Contexts | `ep-03-bounded-contexts` | [Watch](https://youtu.be/TogMbi1FVEA) |
| 4 | Docker Compose | `ep-04-compose` | [Watch](https://youtu.be/vPvyeR_mWOg) |
| 5 | The Strangler Fig | `ep-05-strangler-fig` | [Watch](https://youtu.be/A5l_P0rNwLs) |

```bash
git checkout ep-02-monolith-first    # then open EPISODE.md
```

## What is here right now

| Area | What it is | From |
| --- | --- | --- |
| [`monolith/`](monolith) | The whole platform today: channels and videos, one Spring Boot process, 9 tests | Episode 2 |
| [`infra/`](infra) | The development environment — Postgres and Redis, profiles, healthchecks | Episode 4 |
| [`services/identity-service/`](services/identity-service) | The first service strangled out of the monolith, port 8081 | Episode 5 |
| [`docs/blueprint.md`](docs/blueprint.md) | Requirements, capacity math, and the architecture we build toward | Episode 1 |
| [`docs/context-map.md`](docs/context-map.md) | The bounded contexts, and the order they leave the monolith in | Episode 3 |
| [`docs/patterns/`](docs/patterns/README.md) | One file per pattern the series teaches, each with an interview soundbite | Every episode |
| [`docs/adr/`](docs/adr/README.md) | Why this system is the way it is — one decision per file | Every episode |

## Run it

```bash
cd monolith && mvn spring-boot:run          # JDK 17+, no Docker at all
```

With a real database:

```bash
cd infra && docker compose --profile core up -d --wait
cd ../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run
curl localhost:8080/api/whoami
```

## What is coming

Episode 6 splits the database. identity-service still reads the monolith's Postgres, so
the `Video → Channel` join has kept working since episode 2 — that is the last thing
holding the two services together, and it is the next thing to break.

---

*Full series index: [README.md](README.md) · 60 episodes, one pattern each.*
