# ADR-0003: Docker Compose is the development environment, not a deployment target

**Status:** accepted · **Date:** 2026-08-22 (episode 4)

## Context

Episode 4 introduces `infra/docker-compose.yml`. A compose file that brings up the whole
platform is close enough to a deployment that teams routinely ship one — and then discover
it has no rolling updates, no autoscaling, no health-based routing and no secret
management, usually while trying to fix something at 2am.

This project also has a stated constraint: everything runs on one 32GB machine, with
Kubernetes appearing only in the final season via k3d.

## Decision

**Compose is for local development only.** It may grow to hold every backing service the
series needs — Postgres, Redis, Kafka, MinIO, Elasticsearch, Temporal — and it may never
be treated as the production deployment. The production story is Kubernetes manifests
under `infra/k8s/`, introduced in season 8.

Two consequences we accept deliberately:

- Credentials in `infra/.env.example` are plain, boring local values. That is safe
  *because* this file never runs anywhere real. The moment it did, they would be a
  liability.
- The images are the same ones season 8 deploys. The **environment** differs, not the
  artifacts — which is what keeps the k3d migration a translation rather than a rewrite.

## Alternatives considered

**Skip Compose and go straight to k3d**, so local and production match exactly. Rejected:
it front-loads Kubernetes onto episode 4, when the series has not yet earned the
complexity, and it makes every subsequent episode slower to demo for no teaching gain. The
parity argument is real but it is not worth paying eight seasons early.

## Consequences

- `docs/patterns/dev-environment-as-code.md` must keep saying this out loud, because a
  compose file that looks production-shaped invites the mistake.
- Anything genuinely production-only — TLS, secrets, replicas, resource requests — belongs
  in the season 8 manifests and must not be smuggled into the compose file to make it look
  complete.
- The default Spring profile stays H2, so episodes 1–3 keep running with no Docker at all.
  Compose is additive; it is not a prerequisite for the repository.
