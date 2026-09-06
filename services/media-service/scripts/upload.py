#!/usr/bin/env python3
"""A resumable uploader, in about 150 lines — the client half of the pattern.

    python scripts/upload.py big.bin              # start
    python scripts/upload.py big.bin --resume     # carry on where it stopped

Kill it mid-flight. Run the resume command. It asks the service which parts storage
already has, skips those, and uploads the rest. Nothing about that is clever — the whole
reason it works is that the parts were uploaded independently and object storage remembers
which ones arrived.

Note what this talks to and when. Control plane: :8080, the gateway, tiny JSON messages.
Data plane: :9000, object storage, every byte of the file. Those never mix — which is the
point of the whole episode.
"""

from __future__ import annotations

import argparse
import json
import math
import os
import signal
import sys
import time

import requests

GATEWAY = os.environ.get("GATEWAY_URL", "http://localhost:8080")
IDENTITY = os.environ.get("IDENTITY_URL", "http://localhost:8081")
EMAIL = os.environ.get("XTM_EMAIL", "creator@xtrimtube.dev")
PASSWORD = os.environ.get("XTM_PASSWORD", "supersecret1")


def sidecar_path(path: str) -> str:
    """Where this client remembers its own upload.

    Note who keeps what. The SERVICE is stateless — it asks storage. The CLIENT keeps a
    handle to its own upload, which is ordinary: rsync leaves .partial files and aria2
    leaves .aria2 ones for exactly this reason. Losing this file costs you nothing that
    --resume with the printed id and key cannot recover.
    """
    return path + ".upload"


def login() -> str:
    response = requests.post(
        f"{IDENTITY}/api/auth/login",
        json={"email": EMAIL, "password": PASSWORD},
        timeout=15,
    )
    response.raise_for_status()
    return response.json()["accessToken"]


def human(n: float) -> str:
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.0f}{unit}" if unit == "B" else f"{n:.1f}{unit}"
        n /= 1024
    return f"{n:.1f}GB"


def _interrupt(_signum, _frame):
    """Make a kill behave like Ctrl+C.

    Ctrl+C in a terminal already raises KeyboardInterrupt, but SIGTERM does not — and the
    resume instructions are the single most important thing this script prints. They must
    survive whichever way the process is stopped.
    """
    raise KeyboardInterrupt


def main() -> int:
    parser = argparse.ArgumentParser(description="Chunked, resumable upload to XTriMTube.")
    parser.add_argument("file")
    parser.add_argument(
        "--resume",
        nargs="?",
        const="",
        metavar="UPLOAD_ID",
        help="continue an interrupted upload. With no value, reads the sidecar file next "
        "to the source file; pass an id (and --key) to resume without one.",
    )
    parser.add_argument("--key", help="the object key printed when the upload started")
    parser.add_argument(
        "--throttle-mbps",
        type=float,
        default=0.0,
        metavar="MBPS",
        help=(
            "deliberately slow the upload to roughly this many MB/s. Over loopback a "
            "500MB upload finishes in about six seconds, which is too fast to interrupt "
            "and nothing like the flaky connection this pattern exists for. This makes "
            "the network the bottleneck it is in real life."
        ),
    )
    args = parser.parse_args()
    # Ctrl+C in a terminal already raises KeyboardInterrupt. These cover the other ways a
    # process gets stopped, because the resume instructions must survive all of them.
    signal.signal(signal.SIGTERM, _interrupt)
    if hasattr(signal, "SIGBREAK"):  # Windows: Ctrl+Break
        signal.signal(signal.SIGBREAK, _interrupt)

    path = args.file
    size = os.path.getsize(path)
    token = login()
    headers = {"Authorization": f"Bearer {token}"}

    # ---- 1. Open the upload, or pick up the one we left ------------------------------
    if args.resume is not None:
        if args.resume and args.key:
            upload_id, key = args.resume, args.key
        else:
            try:
                saved = json.load(open(sidecar_path(path)))
            except OSError:
                parser.error(
                    f"no upload in progress for {path} ({sidecar_path(path)} is not there). "
                    "Pass --resume <uploadId> --key <key> instead."
                )
            upload_id, key = saved["uploadId"], saved["key"]
        part_size = None
    else:
        created = requests.post(
            f"{GATEWAY}/api/uploads",
            json={"filename": os.path.basename(path), "sizeBytes": size},
            headers=headers,
            timeout=15,
        )
        created.raise_for_status()
        body = created.json()
        upload_id, key, part_size = body["uploadId"], body["key"], body["partSizeBytes"]
        with open(sidecar_path(path), "w") as handle:
            json.dump({"uploadId": upload_id, "key": key}, handle)

    # ---- 2. Ask storage what it already has ------------------------------------------
    # This one call is the entire resume feature. It also hands back the part size, so a
    # resuming client needs to remember nothing but the key and the upload id.
    status = requests.get(
        f"{GATEWAY}/api/uploads/{upload_id}",
        params={"key": key, "partCount": 0},
        headers=headers,
        timeout=15,
    )
    status.raise_for_status()
    part_size = part_size or status.json()["partSizeBytes"]

    part_count = math.ceil(size / part_size)
    print(f"file      {path}  ({human(size)})")
    print(f"key       {key}")
    print(f"uploadId  {upload_id}")
    print(f"parts     {part_count} x {human(part_size)}\n")

    already = status.json()["uploaded"]
    todo = [n for n in range(1, part_count + 1) if n not in set(already)]
    if already:
        print(f"resuming: {len(already)} parts already in storage, {len(todo)} to go\n")

    if not todo:
        print("nothing left to upload")
    else:
        # ---- 3. Every URL we need, in ONE request ------------------------------------
        # A request per part would be `part_count` round trips instead of one. Measured
        # against episode 10's limiter, a parallel presign loop starts drawing 429s at
        # about 1GB and is mostly refused by 2GB — see app/uploads.py.
        urls = requests.post(
            f"{GATEWAY}/api/uploads/{upload_id}/urls",
            json={"key": key, "parts": todo},
            headers=headers,
            timeout=30,
        )
        urls.raise_for_status()
        signed = urls.json()["urls"]

        # ---- 4. The bytes. Straight to storage, never through our API ----------------
        started = time.time()
        done_bytes = len(already) * part_size
        try:
            with open(path, "rb") as handle:
                for number in todo:
                    part_started = time.time()
                    handle.seek((number - 1) * part_size)
                    chunk = handle.read(part_size)
                    response = requests.put(signed[str(number)], data=chunk, timeout=120)
                    response.raise_for_status()

                    # Pace the loop if asked. Sleeping AFTER the PUT, by how long the part
                    # "should" have taken, is the crude version of a bandwidth limit — good
                    # enough to make a local upload behave like a real one.
                    if args.throttle_mbps > 0:
                        should_take = len(chunk) / (args.throttle_mbps * 1024 * 1024)
                        time.sleep(max(0.0, should_take - (time.time() - part_started)))

                    done_bytes += len(chunk)
                    rate = done_bytes / max(time.time() - started, 0.001)
                    print(
                        f"\rpart {number:>3}/{part_count}  "
                        f"{human(done_bytes)}/{human(size)}  "
                        f"{100 * done_bytes / size:5.1f}%  {human(rate)}/s   ",
                        end="",
                        flush=True,
                    )
            print()
        except KeyboardInterrupt:
            # One line, one command. The key and upload id are already on screen above and
            # in the sidecar file; repeating a 200-character upload id here just buries the
            # instruction the reader actually needs under something they cannot type anyway.
            print("\n\ninterrupted — the parts already uploaded are safe. resume with:\n")
            print(f"  python scripts/upload.py {path} --resume\n")
            return 130

    # ---- 5. Ask to finish. The service checks storage before agreeing ----------------
    completed = requests.post(
        f"{GATEWAY}/api/uploads/{upload_id}/complete",
        json={"key": key, "partCount": part_count},
        headers=headers,
        timeout=120,
    )
    if completed.status_code == 409:
        detail = completed.json()["detail"]
        print(f"\nrefused: {detail['message']}  missing {detail['missing']}")
        return 1
    completed.raise_for_status()
    result = completed.json()
    # The upload is finished, so the handle is litter. Leaving it behind would make the
    # next run of this file try to resume an upload that no longer exists.
    try:
        os.remove(sidecar_path(path))
    except OSError:
        pass

    print(f"\ncomplete  {result['key']}")
    print(f"stored    {result['sizeBytes']} bytes  (etag {result['etag']})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
