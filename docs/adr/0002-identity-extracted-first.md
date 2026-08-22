# ADR-0002: Identity is the first context to leave the monolith

**Status:** accepted · **Date:** 2026-08-22 (episode 3)

## Context

[ADR-0001](0001-monolith-first.md) committed us to extracting services only when something
forces it, and episode 3 produced a [context map](../context-map.md) with five contexts.
The map makes the dependency direction visible: the catalogue reads channel data, and
nothing reads catalogue data yet.

## Decision

**Identity & Channels is extracted first** (episode 5, via the strangler fig).

It is a **leaf** in the dependency graph: every other context reads from it, and it reads
from none of them. Extracting a leaf means exactly one direction of calls to design, one
failure mode to handle, and no risk of two half-extracted services calling each other
mid-migration.

The alternative — extracting the catalogue first — would leave the new service calling
back into the monolith for channel data, which is the shape that produces circular
dependencies between a service and the thing it was carved out of.

## Consequences

- Episode 5 has a clean target: move `channel/` out, leave a client behind.
- Episode 6 inherits the harder half — the `Video → Channel` foreign key cannot survive
  two databases, so the join becomes a call or a denormalised copy.
- Any new behaviour that belongs to identity must go in `channel/` from now on, not into
  `video/`, or the extraction gets harder every episode.
