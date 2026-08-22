# You are on Episode 3 — Bounded Contexts

**Branch:** `ep-03-bounded-contexts` · **Video:** https://youtu.be/TogMbi1FVEA ·
**Pattern:** [Bounded contexts](docs/patterns/bounded-contexts.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, and in what order to read them — so you never
> have to guess which parts of the repo the video was about.

## What this episode is about

Where do services actually come from? Not from database tables, and not from a whiteboard.
This episode finds the boundaries already hiding inside the monolith by following the
**language**, and produces the context map that decides every extraction for the rest of
the series.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/bounded-contexts.md](docs/patterns/bounded-contexts.md) | The pattern: the problem it prevents, the four tests for finding a boundary, how Amazon, Uber and Netflix apply it |
| 2 | [docs/context-map.md](docs/context-map.md) | **The artifact this episode exists to produce** — our five contexts, what each owns, and the extraction order |
| 3 | [docs/adr/0002-identity-extracted-first.md](docs/adr/0002-identity-extracted-first.md) | The decision that falls out of the map: identity leaves the monolith first, and why |

No production code changed in this episode. It is analysis — the code it analyses arrived
in episode 2 and is unchanged.

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 2 | The monolith itself — two contexts, one process, 8 tests | [`monolith/`](monolith) |
| Episode 2 | Why we started monolithic | [ADR-0001](docs/adr/0001-monolith-first.md) |
| Episode 1 | Requirements, capacity math, target architecture | [docs/blueprint.md](docs/blueprint.md) |

## Run what is here

```bash
cd monolith && mvn spring-boot:run     # JDK 17+, no Docker, no database server
curl localhost:8080/api/whoami         # both contexts, still one process
```

The boundary this episode describes is real in the package structure and imaginary at
runtime. Open
[`VideoController.java`](monolith/src/main/java/com/xtrimtube/monolith/video/VideoController.java)
and look at the two repositories it holds: that single crossing is what episode 5 turns
into a network call.

## Where this goes next

- **Episode 4** — Docker Compose, so the whole stack starts with one command
- **Episode 5** — the strangler fig: `channel/` becomes `identity-service`
- **Episode 6** — database per service, where the `Video → Channel` foreign key finally breaks

---

*Full series index and every episode branch: [README.md](README.md)*
