# The XTriMTube Monolith

Episode 2. Channels and videos, **one process, one database**, on purpose —
see [ADR-0001](../docs/adr/0001-monolith-first.md) and the
[monolith-first pattern doc](../docs/patterns/monolith-first.md).

## Run it

Needs a JDK 17+ and Maven. Nothing else — no Docker, no database server.

```bash
mvn spring-boot:run
```

```bash
curl localhost:8080/api/whoami     # one pid, both contexts, in-process database
curl localhost:8080/api/videos     # videos joined to their channels
curl localhost:8080/api/channels
curl localhost:8080/api/channels/@xtrimprogramming
```

Publish a video:

```bash
curl -X POST localhost:8080/api/videos -H "Content-Type: application/json" \
  -d '{"title":"Bounded contexts","channelHandle":"@xtrimprogramming","durationSeconds":900}'
```

The H2 console is at <http://localhost:8080/h2-console>
(JDBC URL `jdbc:h2:mem:xtrimtube`, user `sa`, no password).

## Tests

```bash
mvn test
```

Eight tests against a real in-memory database in ~10 seconds. Speed like that is one of
the things a monolith buys you, and one of the things distribution takes away.

## Layout

```
src/main/java/com/xtrimtube/monolith/
├── MonolithApplication.java     # the single entry point
├── SystemController.java        # /api/whoami — the "one process" proof
├── DemoData.java                # seeds 3 channels + 6 videos on startup
├── channel/                     # identity context → identity-service (episode 5)
└── video/                       # catalogue context
```

Those two packages are the **bounded contexts** episode 3 names and episode 5 starts
extracting. The `Video → Channel` foreign key is deliberate: it is the cheapest thing in
the world today and the hardest thing to give up later.

## This code is temporary by design

Episode 5 strangles it. Episode 6 splits its database. Nothing here is meant to survive
the series unchanged — that is the curriculum, not an accident.
