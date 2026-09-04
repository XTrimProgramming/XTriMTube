# Pattern: Strangler Fig

**Episode:** 5 · **Video:** https://youtu.be/A5l_P0rNwLs · **Services touched:** `monolith/`, `services/identity-service/`

## The problem (what breaks without it)

You have a working system and you want a different architecture. The obvious plan is to
build the new one beside the old one and switch over when it is ready.

That plan fails in a specific, repeatable way. The new system has to reach feature parity
with a codebase that has years of accumulated behaviour in it — including the parts nobody
documented and the edge cases that only exist because a customer complained in 2019.
Meanwhile the old system cannot stand still, because the business keeps needing things. So
the target moves while you chase it, the cutover date slips, and the two-track effort
costs more than either system alone. Joel Spolsky called rewriting from scratch "the single
worst strategic mistake" after watching Netscape do it, and the failure mode has not
changed since.

Even when the rewrite finishes, the cutover is a single terrifying event: everything
moves at once, and if it goes wrong, the rollback is another everything-at-once.

## The pattern (5-line explanation)

Put a **facade** in front of the old system at the address callers already use. Move one
capability at a time behind that facade: build it in the new system, route a slice of
traffic to it, and keep the old path intact until the new one has proven itself. The
caller never changes. When the last capability has moved, the old system has been
strangled — and at no point was there a big-bang cutover to be afraid of.

Named by Martin Fowler in 2004, after strangler figs, which grow around a host tree and
eventually stand on their own when the host is gone.

## The mechanics that make it work

1. **The facade keeps the old address.** Callers still hit `localhost:8080/api/channels`.
   If you tell them to change their URL, you have done a rewrite with extra steps and lost
   the one property that makes this pattern worth using.
2. **Both paths exist at once.** The old code is not deleted when the new service ships.
   Going back has to be cheaper than going forward, or nobody will risk the shift.
3. **Something outside the code chooses.** A flag, a gateway route weight, a mesh rule.
   Here it is one boolean flipped over HTTP; in production it is a feature-flag service
   moving 1% of traffic before 100%. The mechanism differs, the shape does not.
4. **The response must be identical.** Byte for byte. The moment a caller can tell which
   side answered, the migration stopped being invisible.
5. **Move one capability, not one layer.** Extracting "all the controllers" is not a
   strangle; extracting *channels, end to end* is.

## Real systems

| Where | How it shows up |
| --- | --- |
| **Martin Fowler**, 2004 | Named the pattern; the canonical description of incremental replacement |
| **AWS Prescriptive Guidance** | Publishes it as the standard monolith-to-microservices migration pattern |
| **API gateways** (Kong, NGINX, Envoy) | Per-route forwarding is the facade — the most common production implementation |
| **Feature-flag platforms** | The switch, with percentage rollouts and instant rollback |
| **Branch by abstraction** | The same idea *inside* one process, when the seam is a class rather than a service |

## Where it lives in this repo

- [`services/identity-service/`](../../services/identity-service) — the extracted service,
  port 8081, with its own `Channel` model
- [`ChannelController`](../../monolith/src/main/java/com/xtrimtube/monolith/channel/ChannelController.java)
  — the facade; one branch, two implementations, identical output
- [`ChannelRouting`](../../monolith/src/main/java/com/xtrimtube/monolith/channel/ChannelRouting.java)
  — the switch traffic shifts on
- [`RemoteChannelClient`](../../monolith/src/main/java/com/xtrimtube/monolith/channel/RemoteChannelClient.java)
  — where a method call became a network call
- [ADR-0004](../adr/0004-facade-keeps-the-monolith-address.md) — why the facade stays at
  the monolith's address, and why the database is not split yet

## How to see it work

> **On this branch, the switch below no longer exists.** Episode 6 deleted the monolith's
> local channel path along with its `channels` table, so there is nothing left to route
> *between* — `ChannelRouting` and the admin endpoint went with it. That is not rot in this
> document; it is the pattern finishing. A strangler fig ends with the host tree gone, and
> the branch where you can still watch traffic shift is
> [`ep-05-strangler-fig`](https://github.com/XTrimProgramming/XTriMTube/tree/ep-05-strangler-fig).
> What survives here is the facade: `/api/channels/**` still answers on port 8080, which was
> the promise ([ADR-0004](../adr/0004-facade-keeps-the-monolith-address.md)).

Three terminals: Postgres, the monolith, the service.

```bash
cd infra && docker compose --profile core up -d --wait
cd ../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run # 8082 — 8080 is the gateway from episode 9
cd ../services/identity-service && mvn spring-boot:run                        # 8081
```

```bash
curl -i localhost:8080/api/channels/@xtrimprogramming    # X-Served-By: monolith
curl -X POST "localhost:8080/api/admin/routing/identity?remote=true"
curl -i localhost:8080/api/channels/@xtrimprogramming    # X-Served-By: identity-service
```

Same URL, same JSON, different process. `curl localhost:8081/api/whoami` shows a different
pid from `curl localhost:8080/api/whoami` — the extraction is real, not a package rename.

## When NOT to use it

When the old system is genuinely small, a rewrite may honestly be cheaper than building
and maintaining a facade — the pattern costs real complexity while both paths exist.

Do not use it to extract something that is not a leaf: if the new service has to call back
into the monolith for data, you have built a circular dependency and made both sides
harder to change ([ADR-0002](../adr/0002-identity-extracted-first.md) is why identity went
first here).

And do not leave it half-finished. Two paths behind one facade is a *migration state*, not
an architecture. Teams that stop when "it works" own both implementations forever, and
every future change costs double.

## Interview soundbite

"I migrate with a strangler fig: a facade at the address callers already use, the new
service behind it, and a flag that shifts traffic one capability at a time with an instant
way back. It replaces a big-bang cutover with a series of reversible steps — and the
response has to be byte-identical, or the migration is not invisible and the pattern has
not done its job."
