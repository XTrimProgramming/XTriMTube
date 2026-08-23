# identity-service

The first service carved out of the monolith. It owns **channels** — the handle, the
display name, the subscriber count — and from episode 6 it owns the database they live in.

- Extracted in episode 5 ([strangler fig](../../docs/patterns/strangler-fig.md),
  [ADR-0004](../../docs/adr/0004-facade-keeps-the-monolith-address.md))
- Given its own database in episode 6 ([database per service](../../docs/patterns/database-per-service.md),
  [ADR-0005](../../docs/adr/0005-identity-owns-its-own-database.md))

## Run it

It needs its own Postgres — that is the point of it, not a configuration accident.

```bash
cd ../../infra && docker compose --profile core up -d --wait   # identity-postgres on 5433
cd ../services/identity-service && mvn spring-boot:run         # 8081
```

```bash
curl localhost:8081/api/whoami                       # owns: channels. its own database.
curl localhost:8081/api/channels                     # all of them
curl localhost:8081/api/channels/@xtrimprogramming   # one
curl "localhost:8081/api/channels?handles=@xtrimprogramming&handles=@latencylab"
```

That last one is the endpoint that keeps the monolith honest. Composing a page of six
videos would otherwise mean six requests — the N+1 problem with a network hop where the
query used to be. Handles that do not exist are **omitted** rather than failing the batch,
because one deleted channel must not blank out a page of videos.

## Counting what it serves

`/api/whoami` reports `channelLookups`, a counter of the **requests** this service has
served — one per call, whether that call asked for one handle or ten. It exists so the N+1
can be measured on camera instead of asserted:

```bash
curl -X POST localhost:8081/api/admin/lookups/reset
curl -s "localhost:8080/api/videos?compose=naive" > /dev/null
curl -s localhost:8081/api/whoami | grep channelLookups     # 6 — one per video

curl -X POST localhost:8081/api/admin/lookups/reset
curl -s "localhost:8080/api/videos" > /dev/null
curl -s localhost:8081/api/whoami | grep channelLookups     # 1 — one per page
```

The reset endpoint is a demo affordance and is not something a real service would expose.

## Tests

```bash
mvn test
```

Six tests, against in-memory H2 rather than the real Postgres, so they need no containers
and no ports. That is a deliberate parity gap and it is named honestly in
[dev-environment-as-code](../../docs/patterns/dev-environment-as-code.md); Testcontainers
closes it in a later episode.

## What it does NOT own

Videos. It has never heard of them, and the `videos` table is in a database it cannot
reach. If a video references a channel that was deleted here, nothing in this service
knows or cares — that unenforceable reference is exactly what episode 6 traded away, and
[ADR-0005](../../docs/adr/0005-identity-owns-its-own-database.md) records why.
