# ADR-0001: Monolith first, strangle later

**Status:** accepted · **Date:** 2026-08-20 (episode 1)

## Context

This is a microservices teaching series, yet almost every real system that ended up as
successful microservices started as a monolith — and most microservices horror stories
come from teams that skipped that step. Starting with nine services means starting with
nine deployment problems before a single feature exists, and it would hide the most
valuable lesson: *where the service boundaries actually come from*.

## Decision

Episode 2 builds a deliberate, small monolith (users + video metadata, one process, one
database). Episode 3 identifies bounded contexts inside it. Episodes 5–6 split it using
the **strangler fig pattern**, extracting one service at a time while the monolith keeps
serving traffic — exactly how real migrations work.

## Consequences

- The early monolith will violate the blueprint's "database per service" rule —
  deliberately and temporarily. The blueprint stays the target, not the starting point.
- Viewers see boundaries *discovered from a working system*, not asserted up front.
- The strangler fig episode gets a real victim to strangle, instead of a strawman.
- Some episode-2 code is throwaway by design; the cost is small and the lesson is the
  point.
