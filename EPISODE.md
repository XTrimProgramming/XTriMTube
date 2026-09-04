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
| 6 | Database per Service | `ep-06-database-per-service` | [Watch](https://youtu.be/3OnGkdH-GPA) |
| 7 | Stateless Auth with JWT | `ep-07-stateless-auth-jwt` | [Watch](https://youtu.be/Gkh33i9lcoQ) |
| 8 | Refresh Tokens & OAuth2 Done Right | `ep-08-refresh-tokens` | [Watch](https://youtu.be/KecIhUBwmAg) |

```bash
git checkout ep-02-monolith-first    # then open EPISODE.md
```

## What is here right now

| Area | What it is | From |
| --- | --- | --- |
| [`monolith/`](monolith) | The catalogue: videos, and only videos. One Spring Boot process, 17 tests | Episode 2 |
| [`services/identity-service/`](services/identity-service) | Channels, users, and the platform's token issuer — its own process, its own Postgres, and Redis for refresh tokens, port 8081 | Episodes 5-8 |
| [`infra/`](infra) | The development environment — two Postgres servers **and Redis**, all in the `core` profile now | Episodes 4, 6, 8 |
| [`docs/blueprint.md`](docs/blueprint.md) | Requirements, capacity math, and the architecture we build toward | Episode 1 |
| [`docs/context-map.md`](docs/context-map.md) | The bounded contexts, and the order they leave the monolith in | Episode 3 |
| [`docs/patterns/`](docs/patterns/README.md) | One file per pattern the series teaches, each with an interview soundbite | Every episode |
| [`docs/adr/`](docs/adr/README.md) | Why this system is the way it is — one decision per file | Every episode |

## Run it

Commands are written for bash — Linux, macOS, or Git Bash / WSL on Windows. The five that
differ on PowerShell are listed in [running on any OS](docs/running-on-any-os.md).

**Since episode 6 this needs Docker.** The two services own separate databases, and half of
every video response comes from the other service — so no single process can answer
`/api/videos` on its own any more. Three terminals:

```bash
cd infra && docker compose --profile core up -d --wait   # 3 containers: 2x Postgres + Redis
cd ../services/identity-service && mvn spring-boot:run   # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8080
```

Reading is public:

```bash
curl localhost:8080/api/whoami     # owns: videos. proxies: channels.
curl localhost:8081/api/whoami     # owns: channels. its own database.
curl localhost:8080/api/videos/1   # one response, assembled from two databases
```

**Writing needs a token since episode 7**, and the channel comes from that token rather than
the request body — so you cannot publish to a channel you do not own. Since episode 8 logging
in returns a **refresh token** alongside it, and the access token lasts 60 seconds:

```bash
TOKEN=$(curl -s -X POST http://localhost:8081/api/auth/login   -H "Content-Type: application/json"   -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'   | grep -o '"accessToken" : "[^"]*"' | cut -d'"' -f4)

curl -X POST http://localhost:8080/api/videos   -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json"   -d '{"title":"Hello","durationSeconds":720}'
```

<details><summary>PowerShell — <code>curl.exe</code> cannot carry a JSON body here</summary>

```powershell
$body = '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
$t = (Invoke-RestMethod -Method Post -Uri http://localhost:8081/api/auth/login `
      -ContentType application/json -Body $body).accessToken

Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/videos -ContentType application/json `
  -Headers @{Authorization="Bearer $t"} -Body '{"title":"Hello","durationSeconds":720}'
```
</details>

The monolith alone still starts with `mvn spring-boot:run` against in-process H2, and its
tests need nothing at all — but anything needing a channel name will answer 503, because
the service that owns channels is not running. Episodes 1-4 are the branches to check out
for a genuinely dependency-free run.

## What is coming

Episode 9 puts an API gateway in front of all of it. Three services, three ports, and every
caller currently needing to know which one answers what — while each service goes on
validating tokens for itself, because a gateway is not a trust boundary for what sits behind
it and must not become the place a per-request lookup sneaks back in.

---

*Full series index: [README.md](README.md) · 60 episodes, one pattern each.*
