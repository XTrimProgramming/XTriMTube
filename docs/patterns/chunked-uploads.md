# Pattern: Chunked Uploads with Presigned URLs

**Episode:** 11 · **Video:** https://youtu.be/yoaV-y9SkU4 · **Services touched:** `services/media-service/` (new), `services/gateway/`

## The problem (what breaks without it)

`POST /api/videos` takes a title and a duration. The video itself has never existed,
because putting it in that request breaks four things at once.

**A 500MB request body has to go somewhere.** Through the gateway, into the service, held
while it arrives. One upload is a memory spike; ten concurrent uploads is an outage, and
the traffic causing it is your product working as intended.

**It holds a worker for the whole upload.** On a hotel wifi that is four minutes of a
thread doing nothing but waiting. Your capacity is now measured in simultaneous uploads.

**Any failure loses everything.** A timeout, a dropped connection, a laptop lid closed at
94% — the whole half-gigabyte goes again, from zero. There is no way to resume a single
`POST` because there is no record of how far it got.

**There is no progress.** The client can show a spinner. It cannot show a bar, because
nothing reports back until the request either finishes or dies.

And underneath all four: **the bytes have no business being there at all.** Object storage
exists to hold large files and is far better at it than your API tier. The upload only
went through your service so the service could decide it was allowed — and permission is a
small question that does not need to be in the same conversation as 500MB.

## The pattern (5-line explanation)

**Split the file into parts, and let the client upload them straight to storage.**

Your service opens a multipart upload and hands back short-lived, narrowly-scoped URLs —
one per part — signed with its own credentials. The client `PUT`s each part directly to
object storage; your API never sees a byte. When the client thinks it is finished, your
service asks storage what actually arrived and assembles the object only if it agrees.

Control plane through your API. Data plane straight to storage. They never mix.

## The mechanics that make it work

1. **The server chooses the object key.** `uploads/{channel}/{uuid}/{filename}`, where
   the channel comes from the **token claim**, not the request body. A client that names
   its own key can write over another channel's video — the same rule episode 7 applied to
   publishing, now guarding storage.
2. **Every call re-authorizes.** The client holds the key and upload id and sends them
   back on each request, because that is how the S3 API works. So each endpoint re-checks
   the key against the caller. Checking once at creation protects nothing.
3. **Parts are independent, so a retry is cheap.** One failed part costs one part, not the
   file. This is the property that makes resume possible at all.
4. **Every part except the last must be at least 5 MiB** — and S3 does not tell you at
   upload time. See below; this one is a trap.
5. **Storage is the source of truth for what arrived.** `ListParts` already knows, so
   there is no parts table here. A second copy of a fact storage owns is the copy that
   goes stale, and resume stops being a feature you build and becomes a question you ask.
6. **Batch the presigning.** One call returning every URL, not a call per part. Measured
   against episode 10's limiter (bucket 60, refilling 5/s), with the client parallelising
   as a real one does: 500MB is 33 calls and passes, 1GB is 63 calls and loses 3, 2GB is
   123 calls and loses 59. Sequentially it passes at every size. A failure that depends on
   file size *and* concurrency is the kind that works on every file you test with.
7. **Verify completion; do not believe it.** The endpoint that finishes an upload asks
   storage first. See below; this is the decision the episode turns on.

## Two things that are easy to get wrong

**The 5 MiB floor arrives late.** Chunk at 1 MiB because it feels safer on a bad
connection, and every single `PUT` returns `200`. The failure comes at
`CompleteMultipartUpload` — `EntityTooSmall` — *after* the entire file has crossed the
wire. The error is correct and it is useless, because the cost was already paid. Choose
the part size on the server, and refuse to start with a bad one.

**"The client said it finished" is not evidence.** Once your service is off the data path
it no longer *knows* what happened; it can only *ask*. A `complete` endpoint that trusts
its caller will either fail with a confusing storage error or — worse — assemble a partial
file that looks perfectly fine in a listing. Ask `ListParts`, compare against what you
expect, and refuse with the missing part numbers, which is exactly what a resuming client
needs to hear anyway.

That is the same shape as episode 10's fail-open bug: a comment and a log line asserting
behaviour the code did not have.

## What it actually costs

**More round trips and more moving parts.** A single `POST` becomes create, presign,
N × `PUT`, complete. The client is now a real client with retry logic, not three lines of
`fetch`.

**A presigned URL is a bearer credential.** Anyone holding it can write to that exact key
until it expires. Narrow scope and a short TTL are the only things limiting the damage;
there is no revoking one.

**Abandoned uploads cost money silently.** Parts of an incomplete multipart upload are
stored, are billed, and do **not** appear in a bucket listing. Someone has to abort them —
on S3 that is an `AbortIncompleteMultipartUpload` lifecycle rule, and forgetting it is a
line item nobody can explain.

**Your service no longer observes the thing it is responsible for.** It knows an upload
was authorized. Whether bytes arrived is a question it has to go and ask, and "the object
is in storage but no row in our database mentions it" is a state that now exists.

**Storage has to be reachable by the client.** The presigned URL points at a host the
uploader must resolve, which means CORS, network policy, and signing against the *public*
endpoint rather than the internal one.

## Real systems

- **YouTube** — the Data API uses a resumable upload protocol: an initiation request
  returns a session URI, chunks go to that URI, and an interrupted upload asks the server
  how many bytes it has before continuing. Exactly this shape.
- **Google Cloud Storage** and **AWS S3** — resumable uploads and multipart upload are the
  first-party versions; S3's is the API this repo actually calls.
- **Dropbox** — `upload_session/start`, `/append`, `/finish`. The same three verbs.
- **Slack** — `files.getUploadURLExternal` hands back a URL you upload to directly, then
  you tell Slack you are done. Small files, same separation.
- **Cloudflare R2** and **Backblaze B2** — S3-compatible multipart, which is why writing
  against the S3 API rather than a vendor SDK is worth doing.

## Where it lives in this repo

| File | What it shows |
| --- | --- |
| [`app/uploads.py`](../../services/media-service/app/uploads.py) | **The five endpoints** — the server-chosen key, the per-call authorization, and the verified completion |
| [`app/storage.py`](../../services/media-service/app/storage.py) | The S3 calls, and why presigning uses a *different* client than everything else |
| [`app/config.py`](../../services/media-service/app/config.py) | The 5 MiB floor, refused at startup instead of at completion |
| [`app/auth.py`](../../services/media-service/app/auth.py) | RS256 against identity's JWKS — episode 7's mechanism, in Python |
| [`scripts/upload.py`](../../services/media-service/scripts/upload.py) | The client half: chunking, progress, and resume in ~150 lines |
| [`tests/test_uploads.py`](../../services/media-service/tests/test_uploads.py) | Horizontal privilege escalation four ways, and completion refused without parts |
| [`routes.ts`](../../services/gateway/src/routes.ts) | One row — the control plane routes here, the bytes do not |

## How to see it work

```bash
cd infra && docker compose --profile core up -d --wait          # 4 containers, incl. MinIO
cd ../services/identity-service && mvn spring-boot:run          # 8081
cd ../../monolith && SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run   # 8082
cd ../services/media-service && pip install -e ".[dev]" && uvicorn app.main:app --port 8083
cd ../gateway && npm run build && npm start                     # 8080
```

**Upload 500MB, and kill it mid-flight.** `--throttle-mbps` deliberately slows the client;
over loopback this finishes in about six seconds, which is nothing like the connection the
pattern exists for.

```bash
head -c 500000000 /dev/urandom > /tmp/big.bin        # not in the repo — it is 500MB
cd services/media-service
python scripts/upload.py /tmp/big.bin --throttle-mbps 6
# part   4/30   64.0MB/476.8MB   13.4%  6.0MB/s
# ^C
# interrupted — the parts already uploaded are safe. resume with:
#   python scripts/upload.py /tmp/big.bin --resume
```

**Now resume it:**

```bash
python scripts/upload.py /tmp/big.bin --resume            # reads the sidecar handle
# resuming: 5 parts already in storage, 25 to go
# complete  uploads/@xtrimprogramming/.../big.bin
# stored    500000000 bytes  (etag 957a0904e70f56e56cd94d7c90be760f-30)
```

**Your hash will differ** — `/dev/urandom` gave you a different file. What is reproducible
is the byte count and the `-30` suffix: that is the part count, and it is how an S3 ETag
tells you an object was assembled from a multipart upload rather than a single `PUT`.

The claim worth testing is that the hash is **identical** to the one an uninterrupted
upload of *that same file* produces. Upload it again without killing it and compare —
resuming does not approximate the file, it reproduces it byte for byte.

**Then the part worth watching — claim you finished without uploading anything:**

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

**And the bypass, one more time** — a forged token sent straight to media-service on 8083,
never touching the gateway, is still `401`. The gateway is a layer, not the boundary
([ADR-0008](../adr/0008-gateway-takes-the-front-door.md)).

Browse `http://localhost:9001` (user/password `xtrimtube`) to see the object and its size.

## When NOT to use it

- **Small files.** Under a few megabytes the extra round trips cost more than they save.
  A plain `POST` to your API, or a single presigned `PUT` with no multipart at all, is the
  right answer — Slack does exactly that.
- **When you need to inspect or transform the bytes as they arrive.** Virus scanning,
  re-encoding on the fly, rejecting a file by its content. If the upload never touches
  you, that has to happen afterwards, triggered by an event — which is episodes 12 and 13.
- **When the client cannot reach storage directly.** A locked-down network, or a
  compliance rule that all traffic passes one audited hop. Then you are proxying, and you
  should at least stream rather than buffer.
- **As a substitute for a record.** An object in a bucket that no database row mentions is
  not an uploaded video, it is litter. Something still has to connect the two — and it
  should not be the client telling you.

## Interview soundbite

"I keep large uploads off the API tier entirely: the service mints a short-lived presigned
URL per part and the client uploads straight to object storage, so the control plane and
the data plane never mix — no buffering, no worker held for four minutes, and a failed
part costs one part instead of the file. The two things I'd call out are that the server
must choose the object key, because a client-supplied key is a write to someone else's
prefix, and that completion has to be verified against `ListParts` rather than trusted —
once you're off the data path you don't know what happened, you can only ask."
