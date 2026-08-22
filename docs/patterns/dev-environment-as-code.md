# Pattern: Development Environment as Code

**Episode:** 4 · **Video:** https://youtu.be/vPvyeR_mWOg · **Services touched:** `infra/`, `monolith/`

## The problem (what breaks without it)

The README says: install Postgres 16, install Redis 7, create a database, create a user,
set six environment variables, run the migrations. A new developer loses a day. Half the
team ends up on Postgres 14 because that is what their package manager had, and one bug a
quarter turns out to be a version difference nobody knew existed.

Then it gets worse in the direction nobody plans for: the setup drifts. Someone adds a
required table by hand, mentions it in Slack, and the README quietly stops being true.
Six months later nobody can build the project from scratch, and the only working
environments are the ones that were never rebuilt. "Works on my machine" is not a joke
about carelessness — it is the predictable outcome of an environment that lives in prose
instead of in a file.

## The pattern (5-line explanation)

Declare the environment in a file that runs. Every service, its exact version, its
configuration and its startup order live in version control beside the code, so `git
clone` plus one command reproduces the environment on any machine. When the environment
changes, that change arrives as a diff in a pull request — reviewable, revertible, and
impossible to forget to tell people about.

## The mechanics that make it actually work

Three details separate a compose file that works from one people fight:

1. **Healthchecks, not sleeps.** A database's port opens several seconds before it will
   accept a connection. `depends_on: condition: service_healthy` — and `up -d --wait`,
   which blocks until the healthcheck passes — are the difference between "one command"
   and "one command, then wait and retry". Without them the very next command runs while
   Postgres still reports `health: starting`.
2. **Profiles.** By season 5 this project's file also holds Kafka, MinIO and
   Elasticsearch. Nobody should boot a search cluster to demo a foreign key, so services
   are grouped: `--profile core` brings up the database and nothing else.
3. **Named volumes.** They are why the data outlives the container. Without one you have
   reproduced episode 2's in-memory database with more steps.

## Real systems

| Where | How it shows up |
| --- | --- |
| **Docker Compose** | The de facto local orchestrator — the file in this repo |
| **devcontainers / GitHub Codespaces** | The same idea extended to the editor: the toolchain itself is declared in `devcontainer.json` |
| **Testcontainers** | Throwaway infrastructure per *test run*, so integration tests bring their own database instead of assuming one |
| **Kubernetes dev tooling** (Tilt, Skaffold) | The same declaration pointed at a cluster, once compose stops being enough |

The common thread: the environment is an artifact, not an oral tradition.

## Where it lives in this repo

- [`infra/docker-compose.yml`](../../infra/docker-compose.yml) — services, profiles,
  healthchecks, memory caps
- [`infra/.env.example`](../../infra/.env.example) — the knobs, with working defaults
- [`application-docker.yml`](../../monolith/src/main/resources/application-docker.yml) —
  the Spring profile that points at Postgres. **The default profile is still H2**, so
  every earlier episode's branch runs with no Docker at all

## How to see it work

```bash
git checkout ep-04-compose
cd infra && docker compose --profile core up -d --wait
cd ../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run
```

```bash
curl localhost:8080/api/whoami     # reports PostgreSQL 16 and the JDBC URL
```

Then the part episode 2 could not do:

```bash
curl -X POST localhost:8080/api/videos -H "Content-Type: application/json" \
  -d '{"title":"Data that survives a restart","channelHandle":"@xtrimprogramming","durationSeconds":611}'
cd ../infra && docker compose restart postgres
curl localhost:8080/api/videos/7   # still there
```

On PowerShell use `Invoke-RestMethod` for the POST. A single-quoted argument is handed to
`curl.exe` verbatim, so escaped quotes inside a JSON body arrive as literal backslashes and
the request is rejected:

```powershell
Invoke-RestMethod -Uri http://localhost:8080/api/videos -Method Post `
  -ContentType 'application/json' `
  -Body '{"title":"Data that survives a restart","channelHandle":"@xtrimprogramming","durationSeconds":611}'
```

## When NOT to use it

Compose is a **development** environment. It is not a deployment target: no rolling
updates, no autoscaling, no real health-based routing, no secret management. Shipping a
compose file to production is how teams end up hand-editing YAML on a server at 2am —
which is why this repo records that boundary in
[ADR-0003](../adr/0003-compose-for-local-only.md) rather than leaving it to taste.

There is also an honest cost we are paying right now: our **tests still run on H2** while
the app runs on Postgres. That is a parity gap — the two engines disagree about enough
(sequences, locking, upserts) that a test can pass on one and fail on the other. The fix
is Testcontainers, and it gets its own episode rather than a footnote here.

## Interview soundbite

"I put the development environment in version control as a compose file with healthchecks
and profiles, so cloning the repo and running one command reproduces it exactly. It kills
'works on my machine', and it makes environment changes reviewable — but I keep it out of
production, because Compose has no answer for rolling updates or secrets."
