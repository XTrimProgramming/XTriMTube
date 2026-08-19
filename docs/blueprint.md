# The Blueprint — what we are building, and in what order

*Episode 1 artifact. This document is the series' north star: later episodes implement
it, and when reality forces a change, we change this file on camera and say why.*

## Functional requirements

A viewer can: watch videos (adaptive quality), search, comment, subscribe to channels,
and get notifications. A creator can: upload videos, see them transcoded to multiple
resolutions, and host **ticketed live premieres with limited seats** — the feature that
forces real transactional patterns (holds, timeouts, contention, payment sagas).

## Non-functional targets (and the honest scale note)

| Concern | The pattern target | Our demo scale |
| --- | --- | --- |
| Availability | no single point of failure between gateway and data | one machine, simulated failures |
| Read latency | p99 < 100ms on feeds/metadata via caching | measured live with k6 |
| Upload durability | never lose an accepted upload | object storage + queues |
| Booking correctness | **never sell a seat twice** — at any concurrency | 200+ concurrent buyers |
| Elasticity | any stateless service scales horizontally | compose `--scale`, later k3d |

The numbers behind these targets are worked out in
[docs/patterns/capacity-estimation.md](patterns/capacity-estimation.md).

## The target architecture

```mermaid
flowchart LR
    subgraph Client
        WEB[Next.js web app]
    end

    subgraph Edge["Edge & real-time — NestJS"]
        GW[API Gateway / BFF]
        RT[Realtime: notifications,\nlive chat, waiting room]
        CM[Comments]
    end

    subgraph Core["Transactions core — Spring Boot"]
        ID[Identity & Channels]
        BK[Booking & Inventory]
        PAY[Payments]
    end

    subgraph Media["Media & intelligence — FastAPI"]
        MED[Upload & Transcoding]
        SRCH[Search]
        AN[Analytics / Fraud]
    end

    subgraph Data["Data & messaging"]
        PG[(PostgreSQL\nper service)]
        RD[(Redis)]
        KF[[Kafka]]
        MN[(MinIO / S3)]
        ES[(Elasticsearch)]
    end

    WEB --> GW
    WEB -. WebSocket .-> RT
    GW --> ID & BK & CM & MED & SRCH
    BK --> PAY
    ID & BK & PAY & CM --> PG
    GW & BK --> RD
    MED --> MN
    MED & BK & AN & RT -. events .-> KF
    KF -. CDC .-> SRCH
    SRCH --> ES
```

One rule the diagram encodes: **services never share a database** — every arrow into
Postgres is one service's private schema, and everything cross-service travels through
the gateway (synchronous) or Kafka (asynchronous). When we break this rule in the early
monolith, that is deliberate — see [ADR-0001](adr/0001-monolith-first.md).

## Build order (the seasons)

1. **Foundations** — this blueprint, then a deliberate monolith (ep 2), split along
   bounded contexts via the strangler fig (ep 5–6)
2. **Core services** — auth, gateway, upload → transcode → **play** (the ep-14 milestone)
3. **Communication** — REST/gRPC, Kafka, outbox, sagas
4. **Data at scale** — caching, replicas, sharding, CQRS, search, the view-counter epic
5. **Transactions at scale** — the booking system: locking, holds, sagas, flash sales
6. **Workflow orchestration** — hand-rolled saga → Temporal
7. **Reliability** — timeouts, breakers, chaos, load tests
8. **Operations** — observability, k3d, canary, the 10k-user finale
