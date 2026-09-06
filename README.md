# XTriMTube — Build YouTube: System Design in Action

A YouTube-scale video platform, built **in public, one architectural pattern per
episode** — by [XTrimProgramming](https://www.youtube.com/@XTrimProgramming) on YouTube.

Over 60 episodes this repo grows from an empty folder into a polyglot microservices
system: video upload and transcoding, adaptive streaming, feeds, search, comments,
notifications — and a Ticketmaster-grade **seat booking system** for the hard parts:
contention, locking, sagas, idempotency, flash sales. Every episode teaches ONE named
pattern, demonstrates it working (or failing) under real load, and leaves the code here
for you to run.

## The stack

| Layer | Tech |
| --- | --- |
| Transactions core (identity, booking, payment) | **Java Spring Boot** |
| Edge & real-time (gateway, comments, notifications, live chat) | **Node NestJS** |
| Media pipeline, search, analytics | **Python FastAPI** |
| Web app | **Next.js + Tailwind** |
| Data & messaging | PostgreSQL · Redis · Kafka · MinIO · Elasticsearch |
| Runtime | Docker Compose (profiles) — the whole system runs on **one 32GB machine**; Kubernetes (k3d) in the final season |

We are honest about scale: a laptop cannot reproduce planet-scale *throughput*, but it
reproduces planet-scale *failure modes* perfectly — race conditions, cache stampedes,
retry storms, deadlocks. That is what the episodes demonstrate: watch it break, then
watch the pattern save it.

## How to follow along

Every episode is frozen on its own branch and tag, so you can check out exactly what any
video shows:

```bash
git checkout ep-01-series-blueprint    # the branch an episode names
git checkout v-ep-01                   # or its tag
```

`main` always holds the latest state of the system.

**Every episode branch has an [`EPISODE.md`](EPISODE.md) at the root.** It is the first
thing to open after checking out a branch: it lists exactly which files that episode
added, in reading order, and which parts of the repo arrived earlier. You never have to
guess which code the video was about.

The two documentation folders each explain themselves too:

- [`docs/patterns/`](docs/patterns/README.md) — one file per pattern the series teaches,
  each with a two-sentence **Interview soundbite** you can use verbatim
- [`docs/adr/`](docs/adr/README.md) — Architecture Decision Records: why this system is
  the way it is, one decision per file
- [`docs/running-on-any-os.md`](docs/running-on-any-os.md) — **on Windows, or seeing a
  PowerShell command in a video?** Every command that differs between bash and PowerShell,
  in one page. Everything not listed there is identical.

## Episodes

| # | Episode | Pattern | Branch | Video |
| --- | --- | --- | --- | --- |
| 1 | System Design From Zero: We're Building YouTube | [Capacity estimation](docs/patterns/capacity-estimation.md) | `ep-01-series-blueprint` | [Watch](https://youtu.be/Ec2Gja8GYXI) |
| 2 | Monolith First: Why Microservices Come Later | [Monolith first](docs/patterns/monolith-first.md) | `ep-02-monolith-first` | [Watch](https://youtu.be/7Jnc6laXdAc) |
| 3 | Bounded Contexts: How to Split a System | [Bounded contexts](docs/patterns/bounded-contexts.md) | `ep-03-bounded-contexts` | [Watch](https://youtu.be/TogMbi1FVEA) |
| 4 | Monorepo + Docker Compose Like a Pro | [Dev environment as code](docs/patterns/dev-environment-as-code.md) | `ep-04-compose` | [Watch](https://youtu.be/vPvyeR_mWOg) |
| 5 | Strangler Fig Pattern | [Strangler fig](docs/patterns/strangler-fig.md) | `ep-05-strangler-fig` | [Watch](https://youtu.be/A5l_P0rNwLs) |
| 6 | Database per Service: The Join Finally Breaks | [Database per service](docs/patterns/database-per-service.md) | `ep-06-database-per-service` | [Watch](https://youtu.be/3OnGkdH-GPA) |
| 7 | Stateless Auth: Login That Survives an Outage | [Stateless authentication](docs/patterns/stateless-auth.md) | `ep-07-stateless-auth-jwt` | [Watch](https://youtu.be/Gkh33i9lcoQ) |
| 8 | Refresh Tokens: Catching a Stolen Session | [Refresh token rotation](docs/patterns/refresh-token-rotation.md) | `ep-08-refresh-tokens` | [Watch](https://youtu.be/KecIhUBwmAg) |
| 9 | API Gateway: One Door, and Why It Isn't Your Lock | [API gateway](docs/patterns/api-gateway.md) | `ep-09-api-gateway` | [Watch](https://youtu.be/OmlmqMXASRI) |
| 10 | Rate Limiting: Fail Open, and Actually Mean It | [Rate limiting](docs/patterns/rate-limiting.md) | `ep-10-rate-limiting` | [Watch](https://youtu.be/XPE2GFkYEWg) |
| 11 | Chunked Uploads: 500MB That Survives a Kill | [Chunked uploads](docs/patterns/chunked-uploads.md) | `ep-11-chunked-uploads` | [Watch](https://youtu.be/yoaV-y9SkU4) |

*(The table grows one row per published episode.)*

## Run the code

```bash
cd monolith && mvn spring-boot:run    # JDK 17+, no Docker, no database server
```

…or with a real database, from episode 4 onward:

```bash
cd infra && docker compose --profile core up -d --wait
cd ../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run
```

From episode 5 there is a second service — the first one strangled out of the monolith:

```bash
cd services/identity-service && mvn spring-boot:run     # port 8081
```

**From episode 6 that service is no longer optional.** It owns the channels table in a
database of its own, so `compose --profile core` starts *two* Postgres containers (5432 and
5433) and `GET /api/videos` composes its response from both. Start identity-service first;
without it the monolith answers 503, which is the honest consequence of the split rather
than a bug — see [database per service](docs/patterns/database-per-service.md).

See [monolith/README.md](monolith/README.md) for the endpoints.

## Start here

- [The blueprint](docs/blueprint.md) — requirements and the target architecture we build toward
- [ADR-0001](docs/adr/0001-monolith-first.md) — why we start with a monolith on purpose
- [Pattern docs](docs/patterns/) — the growing pattern library

## License

[MIT](LICENSE) — use anything here in your own projects and interviews.
