# The XTriMTube Context Map

*Episode 3 artifact. The contexts we found, what each one owns, and the order they leave
the monolith in. Services come from this map — not the other way round.*

## The contexts

| Context | Owns (writes) | Reads from others | Lives in | Becomes |
| --- | --- | --- | --- | --- |
| **Identity & Channels** | handle, display name, subscriber count | — | `monolith/channel/` | `identity-service` (Spring Boot), ep 5 |
| **Catalogue** | title, duration, publish state | channel display name | `monolith/video/` | stays in the monolith until ep 6 |
| **Media pipeline** | source file, renditions, thumbnails | video id | *not built yet* | `media-service` (FastAPI), ep 11–13 |
| **Engagement** | comments, view counts | video id, channel id | *not built yet* | `comment-service` (NestJS), ep 24+ |
| **Ticketing** | events, seats, holds, bookings | channel id, user id | *not built yet* | `booking-service` (Spring Boot), ep 34+ |

Only the first two exist today. The rest are named here because a context map is a plan
for where behaviour goes, and naming them now stops that behaviour landing in the wrong
place by accident.

## The map

```mermaid
flowchart LR
    subgraph now["In the monolith today"]
        ID["Identity & Channels<br/><i>handle, display name</i>"]
        CAT["Catalogue<br/><i>title, duration</i>"]
    end
    subgraph later["Coming later"]
        MED["Media pipeline<br/><i>renditions</i>"]
        ENG["Engagement<br/><i>comments, views</i>"]
        TIC["Ticketing<br/><i>seats, holds</i>"]
    end

    CAT -- "channel display name<br/>(the one crossing today)" --> ID
    MED -- "video id" --> CAT
    ENG -- "video id, channel id" --> CAT
    TIC -- "channel id" --> ID
```

Every arrow is a **read across a boundary**. Today the single arrow that exists is a JPA
join inside one transaction. After episode 6 that same arrow is a network call that can
time out — the arrows are where all the difficulty of this series lives.

## Where "video" means different things

The clearest evidence that the catalogue and media contexts are genuinely separate:

| Context | "Video" means |
| --- | --- |
| Catalogue | a row with a title, a channel and a publish date |
| Media pipeline | a source file plus three renditions and a thumbnail set |
| Engagement | an id that comments and view events hang off |
| Playback | a manifest, a CDN edge and a resume position |

One class cannot hold all four without becoming the forty-field object nobody wants to
touch. That is the argument for the boundary, and it is a language argument before it is a
technical one.

## Extraction order

| # | Move | Episode | Forcing function |
| --- | --- | --- | --- |
| 1 | Identity & Channels out | 5 | it is a leaf — see **[ADR-0002](adr/0002-identity-extracted-first.md)** for the reasoning and what it costs us |
| 2 | Split its database | 6 | only once the service boundary is proven |
| 3 | Media pipeline out | 11+ | a genuinely different scaling profile: CPU-bound and bursty |
| 4 | Ticketing out | 34+ | different failure and consistency requirements from the rest of the platform |

Nothing is extracted because it "feels like a service". Each move has a forcing function,
which is the test ADR-0001 committed us to.

> This table is the **order**. The *why* for each move belongs in its ADR, not here — a
> decision restated in two files is a decision that will be changed in one of them.
