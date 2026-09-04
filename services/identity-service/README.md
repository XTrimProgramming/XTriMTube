# identity-service

The first service carved out of the monolith. It owns **channels** — the handle, the
display name, the subscriber count — the database they live in, and from episode 7 the
**users** who own them and the **tokens** that prove it.

It is the only thing in the platform that can mint a token. Everything else can merely
check one, which is the point of [ADR-0006](../../docs/adr/0006-rs256-tokens-verified-locally.md).

- Extracted in episode 5 ([strangler fig](../../docs/patterns/strangler-fig.md),
  [ADR-0004](../../docs/adr/0004-facade-keeps-the-monolith-address.md))
- Given its own database in episode 6 ([database per service](../../docs/patterns/database-per-service.md),
  [ADR-0005](../../docs/adr/0005-identity-owns-its-own-database.md))
- Made the platform's token issuer in episode 7 ([stateless auth](../../docs/patterns/stateless-auth.md),
  [ADR-0006](../../docs/adr/0006-rs256-tokens-verified-locally.md))
- Given refresh tokens, rotation and real logout in episode 8
  ([refresh token rotation](../../docs/patterns/refresh-token-rotation.md),
  [ADR-0007](../../docs/adr/0007-refresh-rotation-with-reuse-detection.md)) — which is also
  why it now needs Redis as well as its own Postgres

## Run it

It needs its own Postgres — that is the point of it, not a configuration accident — and
since episode 8 it needs Redis too, because the refresh tokens live there.

```bash
cd ../../infra && docker compose --profile core up -d --wait   # identity-postgres 5433 + redis 6379
cd ../services/identity-service && mvn spring-boot:run         # 8081
```

**Log in and get a token** (three creators are seeded, one per demo channel):

```bash
curl -s -X POST localhost:8081/api/auth/login -H "Content-Type: application/json"   -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
```

**The public key anyone can verify with** — and the only key that ever leaves this process:

```bash
curl localhost:8081/.well-known/jwks.json
```

Registering is open, with one rule: a channel that already has an owner cannot be claimed
again. Without that check this service would happily sign a token asserting you own
somebody else's channel, and every other service would believe it.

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

## Tokens, since episode 8

Logging in returns **two** tokens with deliberately opposite properties — a 60-second JWT
verified locally by every service, and a long-lived opaque refresh token this service checks
against Redis. `POST /api/auth/refresh` rotates the pair; `POST /api/auth/logout` revokes the
whole family; and presenting an already-spent refresh token is treated as theft and revokes
that family too. The reasoning is in
[ADR-0007](../../docs/adr/0007-refresh-rotation-with-reuse-detection.md); the commands are in
[EPISODE.md](../../EPISODE.md) on the `ep-08-refresh-tokens` branch.

## Tests

```bash
mvn test
```

Twenty-four tests, against in-memory H2 and an in-memory token store rather than the real
Postgres and Redis, so they need no containers and no ports. The one worth reading is
`theTokenVerifiesAgainstThePublishedPublicKey`: it fetches the JWKS document exactly as a
stranger would and verifies a real token with it, which is the actual contract with every
other service rather than this service checking itself. That is a deliberate parity gap and it is named honestly in
[dev-environment-as-code](../../docs/patterns/dev-environment-as-code.md); Testcontainers
closes it in a later episode.

## What it does NOT own

Videos. It has never heard of them, and the `videos` table is in a database it cannot
reach. If a video references a channel that was deleted here, nothing in this service
knows or cares — that unenforceable reference is exactly what episode 6 traded away, and
[ADR-0005](../../docs/adr/0005-identity-owns-its-own-database.md) records why.
