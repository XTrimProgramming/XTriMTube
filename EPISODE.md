# You are on Episode 8 — Refresh Tokens & OAuth2 Done Right

**Branch:** `ep-08-refresh-tokens` · **Video:** https://youtu.be/KecIhUBwmAg ·
**Pattern:** [Refresh token rotation](docs/patterns/refresh-token-rotation.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, in what order to read them, and how to run it.

## What this episode is about

Episode 7 ended on an admission: a signed token cannot be taken back. Ban a user, change a
password, discover a token was stolen — nothing happens until it expires, and "log out" only
deletes the client's copy.

The obvious fix is to check a revocation list on every request, and it would undo everything
episodes 6 and 7 built: a network lookup in front of every call, and a store that must never
go down.

So this episode does not ask *how do we revoke?* It asks **where can we afford a lookup?** The
answer is to split the credential — a 60-second access token verified locally, and a
long-lived refresh token checked against Redis on the one path taken rarely.

**The proof:** copy a refresh token the way a thief would, let the real client rotate past it,
then replay your copy. It is refused *and* the legitimate user's current token dies with it.
The whole family from that login is gone.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/refresh-token-rotation.md](docs/patterns/refresh-token-rotation.md) | The pattern: two tokens with opposite properties, and the seven mechanics that make it a defence rather than ceremony |
| 2 | [RefreshTokenStore.java](services/identity-service/src/main/java/com/xtrimtube/identity/token/RefreshTokenStore.java) | **The whole pattern in one class** — issue, rotate, detect reuse, revoke a family |
| 3 | [AuthController.java](services/identity-service/src/main/java/com/xtrimtube/identity/user/AuthController.java) | `/refresh`, and a `/logout` that finally does something |
| 4 | [TokenErrorAdvice.java](services/identity-service/src/main/java/com/xtrimtube/identity/token/TokenErrorAdvice.java) | Why reuse gets an explanation and an unknown token gets a bare 401 |
| 5 | [application.yml](services/identity-service/src/main/resources/application.yml) | 60-second access tokens, 14-day refresh tokens, and 2-second Redis timeouts |
| 6 | [infra/docker-compose.yml](infra/docker-compose.yml) | Redis moves from the `cache` profile into `core` — login depends on it now |
| 7 | [TokenKeyValueStore.java](services/identity-service/src/main/java/com/xtrimtube/identity/token/TokenKeyValueStore.java) | The four operations this needs from a store, and why the seam exists |
| 8 | [RefreshTokenRotationTest.java](services/identity-service/src/test/java/com/xtrimtube/identity/RefreshTokenRotationTest.java) | The stolen-token scenario — including the assertion that the *real* user is logged out |
| 9 | [docs/adr/0007-refresh-rotation-with-reuse-detection.md](docs/adr/0007-refresh-rotation-with-reuse-detection.md) | Why the family dies rather than just the token, and what that costs |

Tests: 24 in identity-service, 17 in the monolith.

## Run it

Commands are written for bash — Linux, macOS, or Git Bash / WSL on Windows. The few that
differ on PowerShell are listed in [running on any OS](docs/running-on-any-os.md).

```bash
cd infra && docker compose --profile core up -d --wait   # THREE containers now: 2x Postgres, Redis
cd ../services/identity-service && mvn spring-boot:run   # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8080
```

Logging in now returns **two** tokens:

```bash
LOGIN=$(curl -s -X POST http://localhost:8081/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}')

ACCESS=$(echo "$LOGIN"  | grep -o '"accessToken" : "[^"]*"'  | cut -d'"' -f4)
REFRESH=$(echo "$LOGIN" | grep -o '"refreshToken" : "[^"]*"' | cut -d'"' -f4)
```

The access token has two dots and decodes. The refresh token has none — it is opaque, and it
means nothing to anyone except the store.

**Redis holds a hash, not the token:**

```bash
docker exec xtrimtube-redis-1 redis-cli --scan --pattern 'refresh:*' | head -1
docker exec xtrimtube-redis-1 redis-cli --scan --pattern "*$REFRESH*" | wc -l   # 0
```

**Rotate, and watch single-use bite:**

```bash
NEXT=$(curl -s -X POST http://localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$REFRESH\"}" \
  | grep -o '"refreshToken" : "[^"]*"' | cut -d'"' -f4)

curl -i -X POST http://localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$REFRESH\"}"    # 401
```

**Then the part worth watching.** `$REFRESH` is now exactly what a thief would hold — a copy
the real client has already rotated past:

```bash
curl -i -X POST http://localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$REFRESH\"}"
#  401  "reason": "refresh_token_reuse_detected"

curl -i -X POST http://localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$NEXT\"}"
#  401 — the legitimate token died too. The family is gone.
```

**And the price, made visible.** Stop Redis and try both paths:

```bash
docker stop xtrimtube-redis-1
curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $ACCESS" \
  -H "Content-Type: application/json" -d '{"title":"Still fine","durationSeconds":60}'  # 201
curl -i -X POST localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$NEXT\"}"                  # 503
docker start xtrimtube-redis-1
```

## What this episode deliberately does NOT do

**No denylist for access tokens.** Nothing checks a store per request, so revoking a user does
not stop them for up to 60 seconds. Making it instant would cost a lookup on every call —
precisely the thing episodes 6 and 7 removed.

**No gateway involvement.** Episode 9 puts an edge in front of everything; it must *not* start
checking a denylist per request either, or it reintroduces the cost this episode is shaped to
avoid.

**No rate limiting on `/api/auth/*`.** Login and refresh are now the two most attackable
endpoints in the platform. Episode 10.

**No sender-constrained tokens.** RFC 9700 offers DPoP or mTLS as the alternative to rotation.
Both need infrastructure this series has not built.

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 7 | The access tokens this episode shortens, and the local verification it preserves | [docs/patterns/stateless-auth.md](docs/patterns/stateless-auth.md) |
| Episode 6 | Two databases, and the rule that services do not share one | [docs/patterns/database-per-service.md](docs/patterns/database-per-service.md) |
| Episode 5 | The extraction, and the facade that kept the old address | [`services/identity-service/`](services/identity-service) |
| Episode 4 | Compose, profiles, healthchecks — and Redis, which was optional until now | [`infra/`](infra) |
| Episode 2 | The monolith itself | [`monolith/`](monolith) |
| Episode 1 | Requirements and the target architecture | [docs/blueprint.md](docs/blueprint.md) |

## Where this goes next

**Episode 9 — the API Gateway.** Three services and counting, each on its own port, each
validating tokens for itself. A gateway puts one address in front of them — without becoming
a place where the per-request lookup sneaks back in.

---

*Full series index: [README.md](README.md)*
