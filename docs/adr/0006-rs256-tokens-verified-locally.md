# ADR-0006: Identity travels in an RS256 token, verified locally by each service

**Status:** accepted · **Date:** 2026-08-23 (episode 7)

## Context

[ADR-0005](0005-identity-owns-its-own-database.md) established that services do not share a
database. Episode 7 needs the monolith to know who is calling it, and identity-service is
the only thing that knows.

That rules out the default answer. A session means a store, and a store that every service
must read is the shared database we just removed — or a Redis lookup added to every request
in the system, which makes an availability dependency out of something needed on every call.
ADR-0005 already showed what a per-request dependency costs: `GET /api/videos` returns 503
when identity-service is down.

So the question is not "where do we keep sessions" but whether identity needs to be looked
up at all.

## Decision

**1. Identity travels with the request, as a signed token.** The claims — subject, channel,
issuer, expiry — are inside a JWT the caller holds. Services read them and trust them
because of the signature, not because of a lookup. There is no session table and no session
store anywhere in the platform.

**2. RS256, not HS256.** identity-service holds a private key; everyone else gets the public
half over JWKS.

Rejected: a shared HMAC secret. It is simpler and it destroys the property that makes this
safe — every service holding the secret can *mint* tokens, not merely check them, so a leak
in any service is a total compromise and the question "who issued this token?" has no
answer. Asymmetric keys make minting a capability exactly one service has.

**3. The public key is published at `/.well-known/jwks.json` and consumers cache it.** The
monolith is configured with a `jwk-set-uri` and nothing else — no XTriMTube-specific code,
because JWKS is what Auth0, Okta, Google and AWS all serve.

The cache is the point, not an optimisation: it is why verification keeps working when
identity-service does not.

**4. The signing key is generated at boot rather than committed.** A private key in a public
teaching repository would be malpractice, and a fake one is worse because it reads as a
pattern to copy. Real deployments load from a secret manager or an HSM; this is called out
in `TokenSigner` rather than papered over.

**5. Publishing takes its channel from the token, not the request body.** Until now the
caller named the channel, so anyone could publish to anyone. The handle is a claim, and
`AuthController` refuses to issue a token for a channel that already has an owner — the
claim has to be earned at the point of issue, because after that every service will
correctly believe it.

**6. Nothing on the write path calls identity-service.** Episode 6's `publish` asked whether
the channel existed before inserting. That question is already answered by a token signed by
the service that owns channels, so the call was redundant; the token also carries the
channel's display name so the response can be built without one.

Rejected: keeping the existence check for safety. It would have cost the property this
episode exists to demonstrate, and it was not buying much — the channel can be deleted
immediately after any check, which ADR-0005 already accepted.

**7. Reads stay public; everything else requires a token.** The rule is written as "every
GET under `/api` is public, `anyRequest()` is authenticated", so an endpoint added later is
closed until someone opens it deliberately.

**8. Clock skew and issuer are configured explicitly.** Spring's default skew is 60 seconds
and its default validation with a bare `jwk-set-uri` does not check `iss`. Both are now
stated in `JwtDecoderConfig` — the skew tightened to 2s because a single machine has one
clock, and because it makes expiry observable in a demo.

## Consequences

**What we gained.** Authentication costs no network call and no shared state. Any instance
of any service can serve any request. Measured, in one shutdown of identity-service:

| Path | Result |
| --- | --- |
| `POST /api/videos` — claims travel in the token | **201** |
| `GET /api/videos` — composition fetches live data | **503** |

The write path became *more* available than it was in episode 6, which is the opposite of
what adding a security layer usually does.

**What we gave up, precisely:**

- **Revocation.** A token is valid until it expires. Banning a user, changing a password, or
  learning a token was stolen changes nothing for up to 15 minutes. "Log out" deletes the
  client's copy and nothing else.
- **Key revocation, for the same reason.** Verified: restarting identity-service mints under
  a new `kid` and new tokens work immediately, but old tokens keep verifying because the
  monolith cached the old public key and cannot be told to forget it.
- **Freshness.** `channelName` in a token is a snapshot. Rename a channel and outstanding
  tokens carry the old name until they expire.
- **Referential safety on writes.** A token naming a since-deleted channel still publishes.
  The orphan window from ADR-0005 is now bounded by the token's lifetime instead of by a
  check that was never reliable anyway.
- **Request size.** A few hundred bytes of token on every call, versus twenty for a session
  id.

**What this obliges us to do later.** Refresh tokens and a revocation list (episode 8) buy
back some revocation deliberately, accepting a lookup on the rare refresh rather than on
every request. The API gateway (episode 9) will validate tokens at the edge — without
removing validation from the services, because a gateway is not a trust boundary for
anything behind it.

**What stays true regardless.** Signing is not encryption. Every claim in these tokens is
readable by whoever holds one, which the episode demonstrates on camera rather than
asserting, and no secret may ever be put in one.
