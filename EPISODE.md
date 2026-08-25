# You are on Episode 7 — Stateless Auth with JWT

**Branch:** `ep-07-stateless-auth-jwt` · **Video:** https://youtu.be/Gkh33i9lcoQ ·
**Pattern:** [Stateless authentication](docs/patterns/stateless-auth.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, in what order to read them, and how to run it.

## What this episode is about

Someone logs in against identity-service on 8081. How does the monolith on 8080 know who
they are?

The normal answer is a session — a row somewhere that every service looks up. Episode 6
made that impossible: services do not share a database, and putting the lookup behind a
network call would add a dependency to *every request in the system*.

So identity travels **with** the request instead, as a signed token. Every service checks
the signature itself, using a public key it already has. Nothing is looked up. Nothing is
shared. There is no session anywhere in this platform.

**The proof:** stop identity-service, then publish a video. It works — 201, with the
channel name filled in. Ask for the video list in the same breath and it returns 503. Same
outage, same second; the write had everything it needed in the token, and the read did not.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/stateless-auth.md](docs/patterns/stateless-auth.md) | The pattern: why sessions stop working at two services, the seven mechanics, and the four things this costs |
| 2 | [User.java](services/identity-service/src/main/java/com/xtrimtube/identity/user/User.java) | A users table with **no session column** — and bcrypt, which is slow on purpose |
| 3 | [TokenSigner.java](services/identity-service/src/main/java/com/xtrimtube/identity/token/TokenSigner.java) | **The heart of it.** RS256, the claim set, and why only this service can mint |
| 4 | [JwksController.java](services/identity-service/src/main/java/com/xtrimtube/identity/token/JwksController.java) | `/.well-known/jwks.json` — the public half, published deliberately |
| 5 | [AuthController.java](services/identity-service/src/main/java/com/xtrimtube/identity/user/AuthController.java) | Login, and the check that stops anyone being handed a token for your channel |
| 6 | [application.yml](monolith/src/main/resources/application.yml) | The whole integration on the other side: one `jwk-set-uri` |
| 7 | [SecurityConfig.java](monolith/src/main/java/com/xtrimtube/monolith/SecurityConfig.java) | Stateless sessions, public reads, and a fallback that is closed rather than open |
| 8 | [JwtDecoderConfig.java](monolith/src/main/java/com/xtrimtube/monolith/JwtDecoderConfig.java) | The two defaults worth overriding: issuer validation, and 60 seconds of clock skew |
| 9 | [VideoController.java](monolith/src/main/java/com/xtrimtube/monolith/video/VideoController.java) | The channel comes from a claim — and publishing calls identity-service **not at all** |
| 10 | [PublishingRequiresATokenTest.java](monolith/src/test/java/com/xtrimtube/monolith/PublishingRequiresATokenTest.java) | Forged, tampered, expired and claim-less tokens, every one rejected without a network call |
| 11 | [docs/adr/0006-rs256-tokens-verified-locally.md](docs/adr/0006-rs256-tokens-verified-locally.md) | Why RS256 over a shared secret, and exactly what stateless costs |

Tests: 17 in the monolith, 16 in identity-service.

## Run it

Commands are written for bash (Linux, macOS, Git Bash or WSL on Windows). The few that
differ on PowerShell are listed in [running on any OS](docs/running-on-any-os.md).

Three terminals.

```bash
cd infra && docker compose --profile core up -d --wait
cd ../services/identity-service && mvn spring-boot:run                 # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run # 8080
```

Log in as a seeded creator:

```bash
curl -s -X POST localhost:8081/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
```

**Read the token.** The middle section is base64, not ciphertext — signing prevents
modification, not reading:

```bash
echo "$TOKEN" | cut -d. -f2 | tr '_-' '/+' | base64 -d
```

<details><summary>PowerShell</summary>

```powershell
$p = $t.Split('.')[1]; $p += '=' * ((4 - $p.Length % 4) % 4)
[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($p.Replace('-','+').Replace('_','/')))
```
</details>

**Publish with it, and without it:**

```bash
curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"title":"Stateless auth","durationSeconds":720}'   # 201

curl -i -X POST localhost:8080/api/videos \
  -H "Content-Type: application/json" -d '{"title":"Nope","durationSeconds":60}'              # 401
```

The body never names a channel. That comes from the token, so editing a field cannot make
you publish to somebody else's channel.

**Then the part worth watching — stop identity-service and try both paths:**

```bash
curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $TOKEN" ...   # 201
curl -i localhost:8080/api/videos                                              # 503
```

**Watch a token expire**, using the demo affordance:

```bash
curl -s -X POST "localhost:8081/api/auth/login?ttlSeconds=5" -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
# wait 7 seconds, publish → 401 "Jwt expired at ..."
```

## What this episode deliberately does NOT do

**No revocation.** A token is good until it expires — banning a user or changing a password
changes nothing for 15 minutes, and "log out" only deletes the client's copy. Refresh
tokens and a revocation list are episode 8, and they buy that back at a deliberate cost.

**No gateway.** Every service validates for itself. Episode 9 adds an edge that also
validates, which does not replace this — a gateway is not a trust boundary for what sits
behind it.

**No key management.** The keypair is generated at boot, so restarting identity-service
rotates it. New tokens work immediately; old ones keep working too, because the monolith
cached the previous public key and cannot be told to forget it. Real key custody is a KMS.

**No roles or scopes.** One claim, `channel`, and one rule that uses it. Fine-grained
authorization is a later episode; this one is about proving identity, not modelling it.

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 6 | Two databases, and the composition that pays for them | [docs/patterns/database-per-service.md](docs/patterns/database-per-service.md) |
| Episode 5 | The extraction, and the facade that kept the old address | [`services/identity-service/`](services/identity-service) |
| Episode 4 | Postgres, profiles, healthchecks | [`infra/`](infra) |
| Episode 3 | The context map | [docs/context-map.md](docs/context-map.md) |
| Episode 2 | The monolith itself | [`monolith/`](monolith) |
| Episode 1 | Requirements and the target architecture | [docs/blueprint.md](docs/blueprint.md) |

## Where this goes next

**Episode 8 — Refresh Tokens & OAuth2 Done Right.** This episode's one real weakness is
that a stolen token cannot be taken back. Episode 8 pairs a short access token with a
longer refresh token and a revocation list — buying revocation back where it is cheap,
rather than paying for it on every request.

---

*Full series index: [README.md](README.md)*
