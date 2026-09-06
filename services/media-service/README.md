# media-service

**Port 8083** · FastAPI · added in [episode 11](../../docs/patterns/chunked-uploads.md)

The first Python service in the platform, and the first whose job is to stay **out** of the
request it authorizes.

It never carries a byte of video. It opens a multipart upload against object storage, hands
the client short-lived presigned URLs, and later asks storage whether the parts actually
arrived. The 500MB goes from the client straight to MinIO on 9000, never through this
process and never through the gateway.

## Run it

```bash
cd infra && docker compose --profile core up -d --wait   # MinIO is in `core` since ep 11
cd ../services/media-service
pip install -e ".[dev]"
uvicorn app.main:app --port 8083 --reload
```

Defaults in [`app/config.py`](app/config.py) already match that Compose stack, so there is
nothing to configure for a local run. [`.env.example`](.env.example) documents every knob.

## The endpoints

All of them are control plane. All of them need a token, verified here rather than trusted
from the edge — [ADR-0008](../../docs/adr/0008-gateway-takes-the-front-door.md).

| | | |
| --- | --- | --- |
| `POST` | `/api/uploads` | Open one. Returns the **server-chosen** key, the upload id, the part size and the part count |
| `POST` | `/api/uploads/{id}/urls` | Presigned `PUT` URLs for the parts you name — all of them, in one call |
| `GET` | `/api/uploads/{id}?key=&partCount=` | What storage actually has. This is the whole resume feature |
| `POST` | `/api/uploads/{id}/complete` | Verified against `ListParts`, then assembled. `409` if parts are missing |
| `DELETE` | `/api/uploads/{id}?key=` | Abort, so the parts stop costing money |
| `GET` | `/api/whoami` | What every service in this platform answers with |

Interactive docs while it is running: `http://localhost:8083/docs`.

## The client

[`scripts/upload.py`](scripts/upload.py) is the other half of the pattern — chunking,
progress, and resume in about 150 lines:

```bash
python scripts/upload.py big.bin --throttle-mbps 6
# ^C, then:
python scripts/upload.py big.bin --resume
```

`--throttle-mbps` deliberately slows it down. Over loopback a 500MB upload finishes in
about six seconds, which is too fast to interrupt and nothing like the connection this
pattern exists for.

## Tests

```bash
pytest
```

32 tests, and they run against **real MinIO** — the suite refuses to start without it
rather than skipping. Multipart behaviour (the 5 MiB floor, what `ListParts` returns, what
`CompleteMultipartUpload` rejects) is exactly the thing worth testing, and a mock would
only be us writing down what we believe S3 does.

## Things worth knowing before you change anything

**The object key is built from the token's `channel` claim, never from the request body.**
A client that could name its own key could write over another channel's video.

**Every endpoint re-authorizes that key.** The client holds the key and upload id and
sends them back on each call, so checking once at creation would protect nothing.

**There is no database.** `ListParts` is the source of truth for what arrived, so this
service is stateless. Do not add a parts table — it would be a second copy of a fact
storage already owns.

**Presigning uses a different S3 client from everything else** ([`app/storage.py`](app/storage.py)).
A presigned URL is signed for a specific host, so it has to be signed against the address
the *client* can reach, not the one this process uses.
