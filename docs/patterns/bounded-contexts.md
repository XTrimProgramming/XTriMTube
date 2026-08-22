# Pattern: Bounded Context

**Episode:** 3 · **Video:** https://youtu.be/TogMbi1FVEA · **Services touched:** `monolith/` (analysis)

## The problem (what breaks without it)

Ask five teams what a "video" is and you get five answers. To the catalogue it is a title,
a channel and a thumbnail. To transcoding it is a source file, a codec and a set of
renditions. To playback it is a manifest, a CDN edge and a resume position. To billing it
is a row that generated ad revenue.

Try to serve all of them with one shared `Video` class and you get the model every large
codebase eventually grows: forty fields, half of them null for any given caller, a
`type` column with eleven values, and a change for one team that breaks three others.
Nobody designed that class — it accreted, because every team was right and the model had
no boundary to keep them apart.

Splitting *that* into services makes it worse, not better. You end up with a distributed
version of the same tangle: services that cannot deploy independently because they share a
model, which is the definition of a distributed monolith.

## The pattern (5-line explanation)

A **bounded context** is the boundary within which one model, and one meaning for each
word, is valid. Inside it, "video" means exactly one thing. Across the boundary, the same
word may mean something else, and that is allowed — the contexts translate at the edge
rather than sharing a class. Boundaries follow **language and behaviour**, not database
tables. Get the contexts right and services become obvious; get them wrong and no amount
of infrastructure saves you.

## How to find them (the part most explanations skip)

1. **Follow the language.** Where the same word changes meaning, you have crossed a
   boundary. "Video" meaning renditions vs meaning a catalogue row is the seam itself.
2. **Follow the behaviour.** Group by what *changes together*. Upload, transcode and
   publish change together; subscriptions and channel handles do not.
3. **Follow the data ownership.** Exactly one context may write a given fact. If two
   contexts both claim to own "the view count", one of them is really a reader.
4. **Sanity-check with the team test.** A boundary that would force two teams into the
   same release train every sprint is drawn in the wrong place.

## Real systems

| System | The contexts |
| --- | --- |
| **Amazon** | Ordering vs fulfilment — an "order" you can still cancel is a different thing from a shipment already on a truck |
| **Uber** | Rider and driver are separate contexts; "trip" means requested-and-priced on one side, assigned-and-navigated on the other |
| **Netflix** | Catalogue metadata vs playback vs encoding — the same title carries a different model in each |
| **XTriMTube** | Identity/channels vs catalogue vs media pipeline vs booking |

## Where it lives in this repo

- [`docs/context-map.md`](../context-map.md) — our map, and which context leaves first
- [`channel/`](../../monolith/src/main/java/com/xtrimtube/monolith/channel) — the identity context
- [`video/`](../../monolith/src/main/java/com/xtrimtube/monolith/video) — the catalogue context
- [ADR-0002](../adr/0002-identity-extracted-first.md) — why identity is extracted first

## How to see it work

```bash
git checkout ep-03-bounded-contexts
cd monolith && mvn spring-boot:run
curl localhost:8080/api/whoami      # both contexts, still one process
```

The boundary is real in the package structure and imaginary at runtime — which is exactly
the state episode 5 changes. Read `VideoController`: the one place the video context
reaches into the channel context is the boundary crossing that becomes a network call.

## When NOT to use it

Do not draw contexts on a system you do not understand yet — that is what episode 2's
monolith is for. Boundaries invented from a whiteboard before any code exists are guesses
with an architecture diagram attached. Equally, do not split a context that one small team
owns end to end and that always changes together: you would pay coordination costs for a
boundary nobody needed.

## Interview soundbite

"I look for bounded contexts by following the language: where the same word means
different things, that is a boundary. Services then fall out of the contexts, rather than
being drawn around database tables — which is what produces a distributed monolith."
