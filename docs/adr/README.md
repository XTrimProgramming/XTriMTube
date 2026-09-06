# Architecture Decision Records

An **ADR** is a short document recording *one* architectural decision: what we chose, why,
and what it costs us.

Six months from now someone will look at this codebase and ask "why on earth is it like
this?" Without a record you get one of two failures: the team re-argues a settled
question, or somebody "fixes" a design whose reasons they never knew and breaks something
invisible. An ADR is a note from our past selves explaining the fence before anyone tears
it down.

## The format

Every file here has the same three sections:

| Section | Answers |
| --- | --- |
| **Context** | What forced a decision? What constraints were in play? |
| **Decision** | What we chose — and what we **rejected**, with the reason |
| **Consequences** | What this now obliges us to do, including the parts we do not like |

## Two rules

1. **Numbered, and never edited after acceptance.** If a decision changes we write a new
   ADR and mark the old one *superseded by NNNN*. The history of how the thinking evolved
   is the valuable part; rewriting it destroys exactly what makes the record useful.
2. **One decision per file.** If the reasoning for a decision also appears in
   `context-map.md` or a pattern doc, that is a bug — it will be updated in one place and
   not the other. Those files link here instead.

## The records

| # | Decision | Episode | Status |
| --- | --- | --- | --- |
| [0001](0001-monolith-first.md) | Monolith first, strangle later | 2 | accepted |
| [0002](0002-identity-extracted-first.md) | Identity is the first context extracted | 3 | accepted |
| [0003](0003-compose-for-local-only.md) | Compose is the dev environment, not a deployment target | 4 | accepted |
| [0004](0004-facade-keeps-the-monolith-address.md) | The facade keeps the monolith's address; the database splits later | 5 | accepted |
| [0005](0005-identity-owns-its-own-database.md) | identity-service owns its own database; the video-to-channel foreign key is deleted | 6 | accepted |
| [0006](0006-rs256-tokens-verified-locally.md) | Identity travels in an RS256 token, verified locally by each service | 7 | accepted |
| [0007](0007-refresh-rotation-with-reuse-detection.md) | Refresh tokens rotate; reuse revokes the whole family | 8 | accepted |
| [0008](0008-gateway-takes-the-front-door.md) | The gateway takes port 8080, and is never the security boundary | 9 | accepted |
| [0009](0009-rate-limiting-fails-open.md) | The gateway rate-limits with shared state, and fails open | 10 | accepted |
| [0010](0010-uploads-bypass-the-api.md) | Video bytes never pass through the API tier, and completion is verified | 11 | accepted |

*New ADRs are added by the episode that makes the decision. If you are reading a single
episode's branch, [`EPISODE.md`](../../EPISODE.md) at the repo root lists what that episode
added.*
