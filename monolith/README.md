# The XTriMTube Monolith

Started life in episode 2 as channels and videos in **one process, one database** — see
[ADR-0001](../docs/adr/0001-monolith-first.md) and the
[monolith-first pattern doc](../docs/patterns/monolith-first.md).

**Episode 9 moved this service to port 8082**, and the gateway took 8080 — the address callers
have used since episode 2. Every `localhost:8080` command in this file still works; it reaches
the gateway first now. Talking to 8082 directly is what the episode does to prove this service
does not trust the edge.

**Episode 6 took the channels away.** This service now owns exactly one thing, videos, and
gets channel details from identity-service over HTTP. `/api/channels/**` still answers here
because the facade kept the old address ([ADR-0004](../docs/adr/0004-facade-keeps-the-monolith-address.md)),
but it only forwards — the data lives in another database this process cannot read
([ADR-0005](../docs/adr/0005-identity-owns-its-own-database.md)).

## Run it

**Docker is required from episode 6 on.** identity-service has no in-process fallback — it
owns a Postgres database, which is the whole point — and half of every video response comes
from it. Three terminals:

```bash
cd ../infra && docker compose --profile core up -d --wait   # two databases: 5432, 5433
cd ../services/identity-service && mvn spring-boot:run      # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8082
```

`mvn spring-boot:run` on its own still starts this service against in-process H2, and
`/api/whoami`, `/api/videos/{id}` for its own columns and the tests all work that way. But
anything needing a channel name will answer 503, because the service that owns channels is
not running. Episodes 1-4 are the branches to check out for a genuinely dependency-free run.

**Publishing needs a token since episode 7**, and the channel comes from that token rather
than the request body — so you cannot publish to a channel you do not own by editing a
field. Verification is local: the monolith checks the signature against a cached public key
and never calls identity-service to do it.

```bash
TOKEN=$(curl -s -X POST localhost:8081/api/auth/login -H "Content-Type: application/json"   -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'   | grep -o '"accessToken" : "[^"]*"' | cut -d'"' -f4)

curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $TOKEN"   -H "Content-Type: application/json" -d '{"title":"Stateless auth","durationSeconds":720}'
```

```bash
curl localhost:8080/api/whoami     # owns: videos. proxies: channels
curl localhost:8080/api/videos     # composed from two services, one batch lookup
curl localhost:8080/api/channels   # forwarded to 8081, not read from here
curl localhost:8080/api/channels/@xtrimprogramming
```

Now stop identity-service and try both paths. They disagree, and the disagreement is the
lesson of episodes 6 and 7 standing side by side:

| Request | Result | Why |
| --- | --- | --- |
| `POST /api/videos` with a token | **201** | everything it needed arrived in the token |
| `GET /api/videos` | **503** | it has to fetch channel data that did not |

The 503 is not a bug — it is the availability cost of composing across a boundary, stated
honestly by [`UnreachableDependencyAdvice`](src/main/java/com/xtrimtube/monolith/UnreachableDependencyAdvice.java).
The 201 beside it is what carrying identity in the request buys.

On the default profile the H2 console is at <http://localhost:8080/h2-console>
(JDBC URL `jdbc:h2:mem:xtrimtube`, user `sa`, no password). It is disabled under `docker`,
where there is nothing for it to show.

## Tests

```bash
mvn test
```

Seventeen tests in ~15 seconds, with identity-service mocked and tokens minted in-process —
no ports, no containers, no JWKS fetch. Two of them are guards rather than checks: `listComposesEveryVideoWithExactlyOneLookup` fails the
build if composing a page of videos ever costs more than a single call, and
`refusesATokenSignedByTheWrongKey` mints a perfectly valid token with a key the monolith
does not trust, proving a forgery fails on arithmetic rather than on good manners.

## Layout

```
src/main/java/com/xtrimtube/monolith/
├── MonolithApplication.java            # the single entry point
├── SystemController.java               # /api/whoami — what this process owns vs proxies
├── SecurityConfig.java                 # stateless; reads public, everything else closed
├── JwtDecoderConfig.java               # issuer check + an explicit clock skew
├── UnreachableDependencyAdvice.java    # 503 when identity-service is gone
├── DemoData.java                       # seeds 6 videos — channels are not ours to seed
├── channel/                            # a proxy and an HTTP client. No entity, no table.
└── video/                              # the catalogue context: the only data we own
```

The `channel/` package is worth opening for what is *missing* from it. It had an entity, a
repository and a table until episode 6; what is left is a client for somebody else's
service. That is what finishing a strangler fig looks like from the inside.

## This code is temporary by design

Episode 5 strangled the channels out of it. Episode 6 split its database. The composition
in `VideoController` is the next thing to go — a cache (episode 25) and event-carried state
(episodes 30 and 32) both replace it. Nothing here is meant to survive the series
unchanged; that is the curriculum, not an accident.
