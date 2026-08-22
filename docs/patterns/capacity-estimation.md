# Pattern: Capacity Estimation (back-of-envelope)

**Episode:** 1 · **Video:** https://youtu.be/Ec2Gja8GYXI · **Services touched:** none yet — this sizes the whole system

## The problem (what breaks without it)

Designing without numbers means every argument is a taste argument. "Should feeds be
cached?" is unanswerable until you know reads outnumber writes 100:1; "do we need a CDN?"
is a guess until you see the egress math. Teams that skip this step discover their real
bottleneck in production, where it is expensive, instead of on a whiteboard, where it is
free.

## The pattern (5-line explanation)

Start from **assumptions you state out loud** (users, behavior), derive **rates**
(per-second, because systems live per-second), then **volumes** (storage, bandwidth),
then let ratios pick your patterns. Round aggressively — powers of ten. The goal is not
precision; it is knowing which numbers are big, which are small, and which ratio decides
the architecture.

## The worked numbers (hypothetical 1M-DAU XTriMTube)

| Step | Math | Result |
| --- | --- | --- |
| Views | 1M DAU × 5 videos/day ÷ 86,400s | **~58 views/s** avg, ~175/s peak (×3) |
| Uploads | 1 upload per 100 views → 50K/day | **~0.6 uploads/s** |
| Raw ingest | 50K × ~100MB (5 min @ ~2.7 Mbps) | **~5 TB/day** |
| Stored | raw × 1.5 (renditions) | ~7.5 TB/day → **~2.7 PB/year** |
| Egress | 5M views × ~50MB delivered | ~250 TB/day ≈ **~23 Gbps** average |
| Metadata R:W | 5M reads vs 50K writes | **100:1** |

What the ratios decide: 2.7 PB/year means video bytes never touch a database (object
storage + CDN); 23 Gbps means we don't serve video from our servers at all (CDN); 100:1
means metadata is a caching problem, not a database-tuning problem; 0.6 uploads/s means
transcoding is a queue, not a hot path.

## Where it lives in this repo

[docs/blueprint.md](../blueprint.md) — the non-functional targets table and the
architecture these numbers justify.

## How to see it work

Follow the math in the episode 1 video — every later episode's design cites one of these
rows. When we load-test (episodes 34+, 52), the assumptions here are what k6 simulates at
1/1000 scale.

## When NOT to use it

Don't estimate to more than one significant figure — false precision ("58.3 views/s")
signals you've missed the point. And don't size for a scale you have no evidence of
reaching; estimate for 10× today, design so 100× is a refactor rather than a rewrite.

## Interview soundbite

"I start every design with back-of-envelope numbers: state the user assumptions, derive
per-second rates, then let the ratios choose the architecture. For a video platform the
read:write ratio and the egress math immediately tell you it's a CDN-and-cache problem —
the database is almost a footnote."
