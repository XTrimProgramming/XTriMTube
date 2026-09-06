# You are on Episode 11 — Chunked Uploads & Presigned URLs

**Branch:** `ep-11-chunked-uploads` · **Video:** https://youtu.be/yoaV-y9SkU4 ·
**Pattern:** [Chunked uploads](docs/patterns/chunked-uploads.md)

> Every episode branch has this file at the root, rewritten for that episode. It tells you
> exactly which files that episode added, in what order to read them, and how to run it.

## What this episode is about

Ten episodes in, this platform can describe a video and has never been able to receive
one. `POST /api/videos` takes a title and a duration.

The obvious fix — post the file to a service — breaks four things at once. 500MB has to be
buffered somewhere. A worker is held for the whole upload. Any failure loses all of it,
because one request has no memory of how far it got. And there is no progress to show.

So the bytes do not go through the API at all. media-service opens a multipart upload and
hands back short-lived URLs, one per part, signed with its own credentials; the client
`PUT`s each part **straight to object storage**. Control plane through 8080, data plane to
9000, and they never mix.

That buys the obvious win and creates the interesting problem, which is what this episode
is really about: **once your service is off the data path, it no longer knows what
happened.** It can only ask. A `complete` endpoint that takes the client's word for it
will assemble a partial file that looks perfectly fine in a listing.

**The proof:** upload 500MB, kill it mid-flight, resume. It skips what storage already has
and finishes — and the completed object's ETag is **identical** to an uninterrupted
upload's. Then claim you finished without uploading anything, and watch it refused.

This is also the first Python service in the series, and the first time a client talks to
something other than the gateway.

## Read these — new in this episode, in this order

| # | File | Why |
| --- | --- | --- |
| 1 | [docs/patterns/chunked-uploads.md](docs/patterns/chunked-uploads.md) | The pattern, the seven mechanics, and the two things that are easy to get wrong |
| 2 | [app/uploads.py](services/media-service/app/uploads.py) | **The five endpoints** — the server-chosen key, the per-call authorization, the verified completion |
| 3 | [app/storage.py](services/media-service/app/storage.py) | The S3 calls, and why presigning uses a different client from everything else |
| 4 | [app/config.py](services/media-service/app/config.py) | The 5 MiB floor, refused at startup instead of at the end of a 500MB upload |
| 5 | [app/auth.py](services/media-service/app/auth.py) | Episode 7's RS256 verification, in Python — because the gateway is not the boundary |
| 6 | [scripts/upload.py](services/media-service/scripts/upload.py) | The client half: chunking, progress, and resume in ~150 lines |
| 7 | [tests/test_uploads.py](services/media-service/tests/test_uploads.py) | Privilege escalation four ways, and completion refused without parts |
| 8 | [docs/adr/0010-uploads-bypass-the-api.md](docs/adr/0010-uploads-bypass-the-api.md) | Why there is no uploads database, and why the client's word is not evidence |

Tests: 32 in media-service, 15 in the gateway, 24 in identity-service, 17 in the monolith.

## Run it

Commands are written for bash — Linux, macOS, or Git Bash / WSL on Windows. The few that
differ on PowerShell are in [running on any OS](docs/running-on-any-os.md).

`core` now brings up **four** containers: two Postgres, Redis, and MinIO.

```bash
cd infra && docker compose --profile core up -d --wait
cd ../services/identity-service && mvn spring-boot:run                   # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8082
cd ../services/media-service && pip install -e ".[dev]" && uvicorn app.main:app --port 8083
cd ../gateway && npm run build && npm start                              # 8080
```

**Upload 500MB and kill it mid-flight.** `--throttle-mbps` slows the client on purpose — over
loopback this finishes in about six seconds, which is nothing like the connection the
pattern exists for:

```bash
head -c 500000000 /dev/urandom > /tmp/big.bin        # not in the repo — it is 500MB
cd services/media-service
python scripts/upload.py /tmp/big.bin --throttle-mbps 6
# part   4/30   64.0MB/476.8MB   13.4%  6.0MB/s
# ^C
# interrupted — the parts already uploaded are safe. resume with:
#   python scripts/upload.py /tmp/big.bin --resume
```

**Resume it:**

```bash
python scripts/upload.py /tmp/big.bin --resume            # reads the sidecar handle
# resuming: 5 parts already in storage, 25 to go
# stored    500000000 bytes  (etag 957a0904e70f56e56cd94d7c90be760f-30)
```

**Your hash will be different** — `/dev/urandom` gave you a different file. Two things in
that line are not: the byte count, and the `-30` suffix, which is the part count and is how
an S3 ETag tells you an object was assembled from a multipart upload.

The claim worth checking yourself is that the hash is the same one an **uninterrupted**
upload of *that same file* produces. Upload `big.bin` again without killing it and compare:
resuming does not approximate the file, it reproduces it byte for byte.

**Then the part worth watching — say you are finished without uploading anything:**

```bash
TOKEN=$(curl -s -X POST localhost:8081/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}' \
  | grep -o '"accessToken" : "[^"]*"' | cut -d'"' -f4)

NEW=$(curl -s -X POST localhost:8080/api/uploads -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"filename":"fake.mp4","sizeBytes":100000000}')

# FastAPI returns compact JSON, so no jq needed — the same trick as the token above.
UPLOAD=$(echo "$NEW" | grep -o '"uploadId":"[^"]*"' | cut -d'"' -f4)
KEY=$(echo "$NEW" | grep -o '"key":"[^"]*"' | cut -d'"' -f4)

curl -s -X POST "localhost:8080/api/uploads/$UPLOAD/complete" \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"key\":\"$KEY\",\"partCount\":7}"
# {"status":409,"reason":"parts_missing","message":"Storage has 0 of 7 parts.",
#  "missing":[1,2,3,4,5,6,7],"rejectedBy":"media-service"}
```

And the bypass, one more time: a forged token sent straight to media-service on 8083,
never touching the gateway, is still `401`. The gateway is a layer, not the boundary
([ADR-0008](docs/adr/0008-gateway-takes-the-front-door.md)).

The MinIO console is at `http://localhost:9001` — user and password `xtrimtube` — if you
want to see the object and its size for yourself.

## What this episode deliberately does NOT do

**It does not attach the uploaded object to a video.** Nothing in the catalogue mentions
the key, so what this episode produces is, honestly, litter in a bucket. Closing that gap
by having the client tell the monolith its key would mean the monolith trusting an
identifier it cannot verify — the exact mistake this episode is about. It needs an
**event** from the completion instead, which is episode 12.

**No transcoding, no thumbnails, no playback.** The object is whatever bytes were sent.
Turning it into something a browser can play is episodes 12 and 13.

**No virus scanning or content inspection.** That is a consequence of the pattern rather
than an omission: if the bytes never touch you, anything you want to do to them happens
afterwards, triggered by an event.

**No lifecycle rule for abandoned uploads.** `DELETE /api/uploads/{id}` exists, but nothing
sweeps up an upload whose client simply vanished — and those parts are stored, are billed,
and do not appear in a bucket listing. On real S3 that lifecycle policy is not optional.

## Already here, from earlier episodes

| From | What | Where |
| --- | --- | --- |
| Episode 10 | The limiter whose budget this episode's traffic shape had to respect | [docs/patterns/rate-limiting.md](docs/patterns/rate-limiting.md) |
| Episode 9 | The gateway the control plane goes through — and only the control plane | [docs/patterns/api-gateway.md](docs/patterns/api-gateway.md) |
| Episode 7 | The token whose `channel` claim decides where an upload may land | [docs/patterns/stateless-auth.md](docs/patterns/stateless-auth.md) |
| Episode 6 | The rule that a service owns its own storage | [docs/patterns/database-per-service.md](docs/patterns/database-per-service.md) |
| Episode 4 | Compose, profiles, healthchecks — MinIO joins `core` here | [`infra/`](infra) |
| Episode 2 | The monolith itself | [`monolith/`](monolith) |

## Where this goes next

**Episode 12 — Competing Consumers.** The uploaded object needs somebody to notice it:
transcoding workers pulling from a queue, three of them splitting the jobs live — and the
event that finally connects a key in a bucket to a row in the catalogue.

---

*Full series index: [README.md](README.md)*
