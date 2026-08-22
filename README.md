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

`main` always holds the latest state of the system. Each episode branch carries a
`docs/patterns/<pattern>.md` for the pattern it teaches — including a two-sentence
**Interview soundbite** you can use verbatim.

## Episodes

| # | Episode | Pattern | Branch | Video |
| --- | --- | --- | --- | --- |
| 1 | System Design From Zero: We're Building YouTube | [Capacity estimation](docs/patterns/capacity-estimation.md) | `ep-01-series-blueprint` | [Watch](https://youtu.be/Ec2Gja8GYXI) |
| 2 | Monolith First: Why Microservices Come Later | [Monolith first](docs/patterns/monolith-first.md) | `ep-02-monolith-first` | [Watch](https://youtu.be/7Jnc6laXdAc) |
| 3 | Bounded Contexts: How to Split a System | Bounded contexts | *next* | |

*(The table grows one row per published episode.)*

## Run the code

```bash
cd monolith && mvn spring-boot:run    # JDK 17+, no Docker, no database server
```

See [monolith/README.md](monolith/README.md) for the endpoints.

## Start here

- [The blueprint](docs/blueprint.md) — requirements and the target architecture we build toward
- [ADR-0001](docs/adr/0001-monolith-first.md) — why we start with a monolith on purpose
- [Pattern docs](docs/patterns/) — the growing pattern library

## License

[MIT](LICENSE) — use anything here in your own projects and interviews.
