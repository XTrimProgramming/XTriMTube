# Pattern: Stateless Authentication (JWT)

**Episode:** 7 · **Video:** https://youtu.be/Gkh33i9lcoQ · **Services touched:** `services/identity-service/`, `monolith/`

## The problem (what breaks without it)

Someone logs in. Now every other service has to know who they are.

The classic answer is a **session**: the server stores who you are, hands back an opaque id,
and looks that id up on every request. It is simple, it revokes instantly, and it stops
working the moment you have more than one service.

Because that store has to be reachable by everything. Put it in one service's database and
every other service must query it — which is the shared database
[episode 6](database-per-service.md) spent its whole runtime removing. Put it in Redis and
you have added a network round trip to **every single request in the system**, plus a new
thing that must never go down: when the session store is unavailable, nobody is logged in
anywhere.

The other classic answer is worse. Keep sessions in each instance's memory, and you need
sticky sessions to pin users to instances — so scaling out stops balancing, deploys log
people out, and one instance dying takes its users with it.

The awkward truth underneath: identity is needed on every request, by every service, and
anything you have to *look up* becomes a dependency of everything.

## The pattern (5-line explanation)

**Give the caller a signed statement of who they are, and let every service check the
signature itself.** The token carries the claims — subject, permissions, expiry — and a
cryptographic signature over them. A service verifies the signature with a public key it
already has and trusts the contents. No lookup, no shared store, no network call.

The session did not move. It stopped existing.

## The mechanics that make it work

1. **The claims are the session.** Everything a verifier needs travels with the request.
   Nothing in any database corresponds to a token, which is precisely why nothing has to be
   consulted — and why nothing can be changed once it is issued.
2. **Signed is not encrypted.** A JWT payload is base64, not ciphertext: anyone holding the
   token can read every claim in it, and this repo decodes one on camera to prove it. The
   signature stops **modification**, not reading. Never put a secret in a token.
3. **Split minting from verifying.** With a shared HMAC secret (HS256), every service that
   can check a token can also forge one, so a leak anywhere is a total compromise and "who
   issued this?" has no answer. With RS256 the issuer holds a private key and everyone else
   gets the public half — structurally unable to forge, however compromised.
4. **Publish the public key at a standard address.** `/.well-known/jwks.json` is a format
   every library already speaks, so integrating a new service is configuration rather than
   code. Each key has a `kid`, and a verifier that meets an unknown one refetches — which
   is what makes rotation possible without coordinating a restart.
5. **Verify more than the signature.** Check `exp` (still valid), `iss` (the issuer you
   meant), and `aud` where you have one. A valid signature only proves *somebody whose key
   you fetched* minted it.
6. **Expect clock skew.** Two machines never agree on the time, so every validator allows
   leeway around `exp` — Spring's default is a full **60 seconds**. Sensible, and a surprise
   if nobody told you: a token expired half a minute ago is still accepted.
7. **Keep tokens short-lived, because you cannot take one back.** The expiry is the entire
   revocation story. Fifteen minutes is a common answer; the pain of that is what refresh
   tokens exist to fix.

## What it actually costs

**You cannot revoke.** A signed token is valid until it expires, full stop. Ban a user,
change their password, discover the token was stolen — every service keeps accepting it
until `exp` passes. "Log out" only deletes the client's copy; the token itself stays valid.

**Keys have the same problem.** Verified in this repo: restart the issuer with a fresh
keypair and *new* tokens work instantly (a new `kid` triggers a refetch), but *old* tokens
keep working too, because verifiers cached the old public key and cannot learn it was
discarded. Rotation is free; revocation is not — the same limitation twice.

**Claims go stale.** Anything you put in a token was true when it was signed. Rename a
channel and the tokens already out there carry the old name until they expire.

**Tokens are big.** A signed JWT is several hundred bytes on every request, where a session
id is twenty. That is bandwidth on every call in the system, forever.

## Real systems

- **Google** signs OpenID Connect `id_token`s as JWTs and publishes its keys at a JWKS URL.
  Any service can validate a Google login without ever calling Google.
- **Auth0 and Okta** are built around exactly this shape — RS256, a JWKS endpoint per
  tenant, and short access tokens paired with longer refresh tokens.
- **Kubernetes** service account tokens are JWTs with an audience and an expiry, projected
  into pods and verified by the API server. Every pod in a cluster does this constantly.
- **GitHub** is the honest counterexample: personal access tokens are **opaque**, checked
  against GitHub's own store. That costs a lookup per request and buys the thing JWTs
  cannot do — revoke a leaked token the instant it is reported.

## Where it lives in this repo

| File | What it shows |
| --- | --- |
| [`TokenSigner.java`](../../services/identity-service/src/main/java/com/xtrimtube/identity/token/TokenSigner.java) | RS256 signing, the claim set, and why the key is generated at boot |
| [`JwksController.java`](../../services/identity-service/src/main/java/com/xtrimtube/identity/token/JwksController.java) | `/.well-known/jwks.json` — the public half, and only the public half |
| [`AuthController.java`](../../services/identity-service/src/main/java/com/xtrimtube/identity/user/AuthController.java) | Register and login — and the check that stops anyone claiming a channel they do not own |
| [`User.java`](../../services/identity-service/src/main/java/com/xtrimtube/identity/user/User.java) | A users table with **no session column**, and bcrypt hashes |
| [`SecurityConfig.java`](../../monolith/src/main/java/com/xtrimtube/monolith/SecurityConfig.java) | Stateless sessions, public reads, and a fallback that is closed |
| [`JwtDecoderConfig.java`](../../monolith/src/main/java/com/xtrimtube/monolith/JwtDecoderConfig.java) | Issuer validation and an explicit clock skew |
| [`VideoController.java`](../../monolith/src/main/java/com/xtrimtube/monolith/video/VideoController.java) | The channel comes from a claim, not the body — and no call to identity-service |
| [`PublishingRequiresATokenTest.java`](../../monolith/src/test/java/com/xtrimtube/monolith/PublishingRequiresATokenTest.java) | Forged, tampered, expired, and claim-less tokens, all rejected locally |

## How to see it work

Written for bash; the PowerShell equivalents are in
[running on any OS](../running-on-any-os.md).

```bash
cd infra && docker compose --profile core up -d --wait
cd ../services/identity-service && mvn spring-boot:run                 # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run # 8082 — 8080 is the gateway from episode 9
```

**Log in**, and keep the token:

```bash
curl -s -X POST localhost:8081/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
```

**Read the payload.** It is base64, not ciphertext — the middle section of the token:

```bash
echo "$TOKEN" | cut -d. -f2 | tr '_-' '/+' | base64 -d
```

<details><summary>PowerShell</summary>

```powershell
$p = $t.Split('.')[1]; $p += '=' * ((4 - $p.Length % 4) % 4)
[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($p.Replace('-','+').Replace('_','/')))
```
</details>

**Publish, with and without it:**

```bash
curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"title":"Stateless auth","durationSeconds":720}'   # 201

curl -i -X POST localhost:8080/api/videos \
  -H "Content-Type: application/json" -d '{"title":"Nope","durationSeconds":60}'              # 401
```

Note what is **not** in that body: the channel. It comes from the token, so you cannot
publish to someone else's channel by editing a field.

**Then the demonstration that matters — stop identity-service and try both paths:**

```bash
# with identity-service stopped:
curl -X POST localhost:8080/api/videos -H "Authorization: Bearer $TOKEN" ...   # 201 — still works
curl -i localhost:8080/api/videos                                              # 503 — still broken
```

Same outage, same instant. The write succeeds because everything it needed arrived in the
token; the read fails because it has to fetch channel data that did not. That contrast is
the whole pattern in two commands.

**Watch a token die.** `ttlSeconds` is a demo affordance:

```bash
curl -s -X POST "localhost:8081/api/auth/login?ttlSeconds=5" ...
# wait 7 seconds, then publish → 401, "Jwt expired at ..."
```

## When NOT to use it

- **When you must revoke immediately.** Banning users, stolen-credential response,
  compliance-driven session termination. If "log out everywhere, now" is a requirement, an
  opaque token checked against a store is the honest answer, and you pay the lookup.
- **When the claims change often.** Permissions that shift minute to minute do not belong
  in something you cannot update for fifteen minutes.
- **In a browser, stored carelessly.** A JWT in `localStorage` is readable by any XSS on the
  page, and unlike a session cookie you cannot mark it `HttpOnly`. Cookies with `HttpOnly`
  and `SameSite` are usually the better carrier for browser clients.
- **For a single service.** If there is nothing to share identity *with*, a session is
  simpler, revocable, and smaller. This pattern earns its cost at the boundary between
  services, which is exactly why it arrives in this series only after there are two.

## Interview soundbite

"Stateless auth means the caller carries a signed token and every service verifies it
locally, so identity costs no lookup and no shared session store — which is what makes it
work once services stop sharing a database. I sign with RS256 so only the issuer can mint
and everyone else can merely verify, publish the public key over JWKS so rotation needs no
coordination, and keep the TTL short — because the one thing this design cannot do is take
a token back before it expires."
