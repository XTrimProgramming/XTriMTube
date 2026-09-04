# Pattern: Refresh Token Rotation (with reuse detection)

**Episode:** 8 · **Video:** https://youtu.be/KecIhUBwmAg · **Services touched:** `services/identity-service/`, `infra/`

## The problem (what breaks without it)

[Episode 7](stateless-auth.md) bought identity that costs nothing per request, and paid for it
with the one thing a signed token cannot do: **stop working early**. A stolen access token is a
valid access token until it expires. Banning a user changes nothing. Changing a password
changes nothing. "Log out" deletes the client's copy and no more.

The obvious fix is a revocation list checked on every request — and it undoes the entire
design. That is a network lookup in front of every call in the system, and a store that must
never go down or nobody is authenticated anywhere. Episode 6 removed exactly that kind of
per-request dependency; episode 7 was built to avoid it.

So the real question is not *how do we revoke?* It is **where can we afford to put the lookup?**

## The pattern (5-line explanation)

**Split the credential in two.** A short-lived access token that every service verifies
locally, and a long-lived refresh token that exists only to obtain new access tokens.

The refresh token is checked against a store — so it *can* be revoked. But it is used once an
hour, not a thousand times an hour, so the lookup you refused to pay on every request is
affordable here. Revocation becomes real; it just is not instant.

## The mechanics that make it work

1. **Two tokens, opposite properties, on purpose.**

   | | Access token | Refresh token |
   | --- | --- | --- |
   | Shape | signed JWT | opaque random bytes |
   | Lifetime | **60 seconds** | days |
   | Checked | locally, no lookup | against the store |
   | Revocable | no | **yes, instantly** |

2. **The refresh token is opaque, not a JWT.** There is nothing in it to read or verify
   offline. The only thing that makes it valid is that a record exists — which is precisely
   what makes deleting that record meaningful.
3. **Store it hashed.** SHA-256, never the raw value. A dump of the store should not hand over
   working credentials. SHA-256 rather than bcrypt because the input is 32 bytes of entropy you
   generated, not a human password: there is no dictionary to attack, so a slow hash buys
   nothing and costs latency on every refresh.
4. **Rotate on every use.** Each refresh consumes the old token and issues a new one. Without
   this you have built a long-lived password with extra steps.
5. **Detect reuse, or rotation is decorative.** If an already-spent token is presented again,
   two parties hold it and nothing in the request says which is which. Assume compromise.
6. **Revoke the whole family.** One login starts a family; every rotation carries its id
   forward. Killing the family ends the chain however many rotations deep the thief reached —
   and logs the real user out too. That false positive is the point, not a flaw.
7. **Shorten the access token to match.** Revocation is now bounded by the access-token
   lifetime, so that number *is* your exposure window. Sixty seconds, not fifteen minutes.

## What it actually costs

**The real user gets logged out when an attacker replays a token.** By design. A client that
retries a refresh after a network blip can trip it too — which is why clients should not retry
refreshes blindly.

**Revocation is bounded, not instant.** Ban someone and they keep working for up to 60 seconds.
Making it instant means a lookup per request, and that is the thing being avoided.

**The store becomes a dependency of signing in.** Measured with Redis stopped: publishing with
an existing access token still returned **201 in 0.04s**, while refresh returned **503 in 2s**.
Authentication survives; renewal does not. Note the 2 seconds — Lettuce's *default* command
timeout is 60, so a dead store will hang the login path for a full minute unless you set it.

**More moving parts.** Two token types, a store, a TTL, and a family concept, against one
15-minute JWT. Worth it when sessions are valuable; not worth it for a weekend project.

## Real systems

- **The OAuth 2.0 Security Best Current Practice** (RFC 9700) recommends exactly this: either
  sender-constrained refresh tokens, or rotation with reuse detection. This is not a trick
  invented for a video.
- **Auth0** ships rotation with automatic reuse detection and calls the descendant chain a
  *token family* — the same word, for the same reason.
- **Okta** and **Google** both pair short access tokens with long refresh tokens, and both
  document revoking a refresh token as the way to end a session.
- **GitHub** is the counterexample worth keeping in mind: its access tokens are **opaque** and
  checked on every request. That costs a lookup per call and buys instant revocation. It is the
  right answer for them and the wrong answer for a request path built on local verification.

## Where it lives in this repo

| File | What it shows |
| --- | --- |
| [`RefreshTokenStore.java`](../../services/identity-service/src/main/java/com/xtrimtube/identity/token/RefreshTokenStore.java) | Issue, rotate, detect reuse, revoke a family — the whole pattern in one class |
| [`AuthController.java`](../../services/identity-service/src/main/java/com/xtrimtube/identity/user/AuthController.java) | `/refresh` and a `/logout` that actually logs out |
| [`TokenErrorAdvice.java`](../../services/identity-service/src/main/java/com/xtrimtube/identity/token/TokenErrorAdvice.java) | Why reuse gets an explanation and an unknown token does not |
| [`application.yml`](../../services/identity-service/src/main/resources/application.yml) | 60-second access tokens, 14-day refresh tokens, 2-second Redis timeouts |
| [`RefreshTokenRotationTest.java`](../../services/identity-service/src/test/java/com/xtrimtube/identity/RefreshTokenRotationTest.java) | The stolen-token scenario, including the legitimate user being signed out |
| [`infra/docker-compose.yml`](../../infra/docker-compose.yml) | Redis moved from the `cache` profile into `core`, because login depends on it now |

## How to see it work

```bash
cd infra && docker compose --profile core up -d --wait   # now three containers: two Postgres, one Redis
cd ../services/identity-service && mvn spring-boot:run   # 8081
```

**Log in — you get two tokens now:**

```bash
LOGIN=$(curl -s -X POST http://localhost:8081/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}')

ACCESS=$(echo "$LOGIN"  | grep -o '"accessToken" : "[^"]*"'  | cut -d'"' -f4)
REFRESH=$(echo "$LOGIN" | grep -o '"refreshToken" : "[^"]*"' | cut -d'"' -f4)
```

The access token has two dots and decodes; the refresh token has none and means nothing to
anyone but the store.

**The store holds a hash, not the token:**

```bash
docker exec xtrimtube-redis-1 redis-cli --scan --pattern 'refresh:*' | head -1
docker exec xtrimtube-redis-1 redis-cli --scan --pattern "*$REFRESH*" | wc -l   # 0
```

**Rotate, and watch the old one die:**

```bash
NEXT=$(curl -s -X POST http://localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$REFRESH\"}" \
  | grep -o '"refreshToken" : "[^"]*"' | cut -d'"' -f4)

curl -i -X POST http://localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$REFRESH\"}"   # 401 — single use
```

**Then the demonstration.** `$REFRESH` is now what a thief would be holding — a copy the real
client has already rotated past. Replay it:

```bash
curl -i -X POST http://localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$REFRESH\"}"
# 401  "reason": "refresh_token_reuse_detected"

curl -i -X POST http://localhost:8081/api/auth/refresh \
  -H "Content-Type: application/json" -d "{\"refreshToken\":\"$NEXT\"}"
# 401 — the LEGITIMATE token is dead too. The whole family went.
```

**And the cost, made visible.** Stop Redis and try both paths:

```bash
docker stop xtrimtube-redis-1
curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $ACCESS" ...  # 201 — no lookup
curl -i -X POST localhost:8081/api/auth/refresh ...                            # 503 — needs the store
docker start xtrimtube-redis-1
```

## When NOT to use it

- **When revocation must be instant.** Rotation bounds exposure by the access-token lifetime,
  it does not eliminate it. If seconds matter, pay for the per-request check.
- **For machine-to-machine clients.** A backend service with a client credential does not need
  a refresh token; it can re-authenticate whenever it likes. Rotation adds state for nothing.
- **When you cannot store the refresh token safely.** Rotation protects against replay, not
  against a browser that hands the token to any script on the page.
- **In a single-service application.** A revocable session in one database is simpler,
  instantly revocable, and has none of this machinery. This pattern earns its cost only once
  local verification is what you are protecting.

## Interview soundbite

"I pair a short-lived JWT access token with a long-lived opaque refresh token, so verification
stays local on every request and the only lookup is on refresh — once an hour instead of a
thousand times an hour. Every refresh rotates, and presenting an already-spent token is treated
as theft: the whole token family is revoked, which logs the real user out too. That false
positive is the trade I want, because the alternative is an attacker holding a session I cannot
see."
