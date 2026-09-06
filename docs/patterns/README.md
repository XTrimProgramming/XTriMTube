# Pattern Library

One file per architectural pattern the series teaches — the written half of each episode.
Where an [ADR](../adr/README.md) records a decision *we* made, a pattern doc explains a
technique that applies far beyond this repo.

## What is in every file

The same sections, in the same order, so you can skim any of them the same way:

| Section | What you get |
| --- | --- |
| **The problem** | What breaks without the pattern — the failure it exists to prevent |
| **The pattern** | A five-line explanation, no ceremony |
| **Real systems** | Where this is used in production, named — Amazon, Uber, Netflix |
| **Where it lives in this repo** | The actual files, so the idea lands on real code |
| **How to see it work** | Commands you can run to reproduce the episode's demo |
| **When NOT to use it** | The honest limits. A pattern with no downside is a sales pitch |
| **Interview soundbite** | Two sentences you can say out loud in an interview |

That last section is deliberate. Most of these patterns are standard system-design
interview material, and being able to state one crisply is worth more than having read
about it.

## The library

| Pattern | Episode | Branch |
| --- | --- | --- |
| [Capacity estimation](capacity-estimation.md) | 1 | `ep-01-series-blueprint` |
| [Monolith first](monolith-first.md) | 2 | `ep-02-monolith-first` |
| [Bounded contexts](bounded-contexts.md) | 3 | `ep-03-bounded-contexts` |
| [Development environment as code](dev-environment-as-code.md) | 4 | `ep-04-compose` |
| [Strangler fig](strangler-fig.md) | 5 | `ep-05-strangler-fig` |
| [Database per service](database-per-service.md) | 6 | `ep-06-database-per-service` |
| [Stateless authentication](stateless-auth.md) | 7 | `ep-07-stateless-auth-jwt` |
| [Refresh token rotation](refresh-token-rotation.md) | 8 | `ep-08-refresh-tokens` |
| [API gateway](api-gateway.md) | 9 | `ep-09-api-gateway` |
| [Rate limiting](rate-limiting.md) | 10 | `ep-10-rate-limiting` |
| [Chunked uploads](chunked-uploads.md) | 11 | `ep-11-chunked-uploads` |

*Each episode adds one. If you are on a single episode's branch,
[`EPISODE.md`](../../EPISODE.md) at the repo root lists everything that episode added.*
