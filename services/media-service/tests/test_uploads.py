"""The upload lifecycle, against real object storage.

The cases that matter here are not "does the happy path work". They are: can a caller
write somewhere they should not, and can a caller talk this service into completing an
upload that never happened.
"""

from __future__ import annotations

import math

import pytest

from app import storage
from app.config import S3_MINIMUM_PART_SIZE, settings

from .conftest import CHANNEL, OTHER_CHANNEL

# Above S3's 5 MiB floor, and small enough that a test suite is not moving 100MB around.
PART = 5 * 1024 * 1024


# --------------------------------------------------------------------------------------
# The key belongs to us, not to the caller
# --------------------------------------------------------------------------------------

def test_key_is_scoped_to_the_channel_in_the_token(client, auth_headers):
    body = client.post(
        "/api/uploads", json={"filename": "clip.mp4", "sizeBytes": 1024}, headers=auth_headers
    ).json()
    assert body["key"].startswith(f"uploads/{CHANNEL}/")
    assert body["key"].endswith("clip.mp4")


def test_a_client_supplied_key_is_ignored(client, auth_headers):
    """The vulnerability in one test: if the body could name the key, a caller could
    write over another channel's video. It cannot, and sending one changes nothing."""
    body = client.post(
        "/api/uploads",
        json={
            "filename": "clip.mp4",
            "sizeBytes": 1024,
            "key": f"uploads/{OTHER_CHANNEL}/pwned/clip.mp4",
        },
        headers=auth_headers,
    ).json()
    assert body["key"].startswith(f"uploads/{CHANNEL}/")
    assert OTHER_CHANNEL not in body["key"]


@pytest.mark.parametrize(
    "filename,expected",
    [
        ("../../etc/passwd", "etc-passwd"),
        ("my video (final).mp4", "my-video-final-.mp4"),
        ("", "upload.bin"),
        ("...", "upload.bin"),
    ],
)
def test_filenames_are_sanitised(filename, expected):
    """The filename is the only part of the key a caller influences, and it lands in a URL
    path. Traversal segments and separators do not survive."""
    from app.uploads import safe_name

    assert safe_name(filename) == expected


def test_part_count_and_size_are_the_servers_decision(client, auth_headers):
    size = 500 * 1000 * 1000
    body = client.post(
        "/api/uploads", json={"filename": "big.bin", "sizeBytes": size}, headers=auth_headers
    ).json()
    assert body["partSizeBytes"] == settings.part_size_bytes
    assert body["partSizeBytes"] >= S3_MINIMUM_PART_SIZE
    assert body["partCount"] == math.ceil(size / settings.part_size_bytes)


# --------------------------------------------------------------------------------------
# Every call re-authorizes, not just the first
# --------------------------------------------------------------------------------------

@pytest.mark.parametrize(
    "call",
    [
        lambda c, h, k, u: c.post(f"/api/uploads/{u}/urls", json={"key": k, "parts": [1]}, headers=h),
        lambda c, h, k, u: c.get(f"/api/uploads/{u}", params={"key": k, "partCount": 1}, headers=h),
        lambda c, h, k, u: c.post(f"/api/uploads/{u}/complete", json={"key": k, "partCount": 1}, headers=h),
        lambda c, h, k, u: c.request("DELETE", f"/api/uploads/{u}", params={"key": k}, headers=h),
    ],
    ids=["presign", "status", "complete", "abort"],
)
def test_another_channels_key_is_refused_on_every_endpoint(client, auth_headers, call):
    """Horizontal privilege escalation, four ways.

    The client holds `key` and `uploadId` and sends them back on every call — that is how
    the S3 API works. Which means checking once, at creation, protects nothing.
    """
    response = call(client, auth_headers, f"uploads/{OTHER_CHANNEL}/abc/clip.mp4", "some-upload-id")
    assert response.status_code == 403
    assert response.json()["detail"]["reason"] == "key_not_yours"


def test_unknown_upload_id_is_404_not_a_traceback(client, auth_headers, opened_upload):
    body = opened_upload()
    response = client.get(
        f"/api/uploads/does-not-exist", params={"key": body["key"], "partCount": 1}, headers=auth_headers
    )
    assert response.status_code == 404
    assert response.json()["detail"]["reason"] == "no_such_upload"


# --------------------------------------------------------------------------------------
# Presigning
# --------------------------------------------------------------------------------------

def test_all_urls_come_back_in_one_call(client, auth_headers, opened_upload):
    """One round trip for every part.

    A call per part is 30 requests for a 500MB file and 120 for a 2GB one; against episode
    10's bucket a parallel client starts being refused at about 1GB. Batching keeps the
    control plane at four calls whatever the file weighs.
    """
    body = opened_upload(size_bytes=4 * PART)
    wanted = [1, 2, 3, 4]
    response = client.post(
        f"/api/uploads/{body['uploadId']}/urls",
        json={"key": body["key"], "parts": wanted},
        headers=auth_headers,
    )
    assert response.status_code == 200
    urls = response.json()["urls"]
    assert sorted(int(n) for n in urls) == wanted
    assert len(set(urls.values())) == 4  # each URL is for its own part number


def test_presigned_urls_expire(client, auth_headers, opened_upload):
    """A presigned URL is a bearer credential: anyone holding it can write until it dies.
    Short TTL is the only thing limiting that."""
    body = opened_upload()
    response = client.post(
        f"/api/uploads/{body['uploadId']}/urls",
        json={"key": body["key"], "parts": [1]},
        headers=auth_headers,
    )
    assert response.json()["expiresInSeconds"] == settings.presign_ttl_seconds
    assert f"X-Amz-Expires={settings.presign_ttl_seconds}" in response.json()["urls"]["1"]


# --------------------------------------------------------------------------------------
# Resume: storage is the source of truth
# --------------------------------------------------------------------------------------

def test_status_reports_what_storage_actually_has(client, auth_headers, opened_upload, put_part):
    """The entire resume feature. We built no parts table to answer this question."""
    body = opened_upload(size_bytes=4 * PART)
    urls = client.post(
        f"/api/uploads/{body['uploadId']}/urls",
        json={"key": body["key"], "parts": [1, 2, 3, 4]},
        headers=auth_headers,
    ).json()["urls"]

    # Upload 1 and 3 only — a client that died halfway, out of order.
    put_part(urls["1"], b"a" * PART)
    put_part(urls["3"], b"c" * PART)

    status = client.get(
        f"/api/uploads/{body['uploadId']}",
        params={"key": body["key"], "partCount": 4},
        headers=auth_headers,
    ).json()
    assert status["uploaded"] == [1, 3]
    assert status["missing"] == [2, 4]
    assert status["uploadedBytes"] == 2 * PART
    # A resuming client remembers only the key and the upload id; the part size comes back
    # here. Guessing it wrong would put every remaining byte at the wrong offset.
    assert status["partSizeBytes"] == settings.part_size_bytes


# --------------------------------------------------------------------------------------
# Completion is verified, never believed
# --------------------------------------------------------------------------------------

def test_completing_without_uploading_is_refused(client, auth_headers, opened_upload):
    """The episode's thesis, as a test.

    The client says it is finished. Storage says it has nothing. Storage wins.
    """
    body = opened_upload(size_bytes=2 * PART)
    response = client.post(
        f"/api/uploads/{body['uploadId']}/complete",
        json={"key": body["key"], "partCount": 2},
        headers=auth_headers,
    )
    assert response.status_code == 409
    detail = response.json()["detail"]
    assert detail["reason"] == "parts_missing"
    assert detail["missing"] == [1, 2]


def test_a_refused_completion_leaves_the_upload_open(client, auth_headers, opened_upload, put_part):
    """Refusing must not half-finish it. The client has to be able to upload the rest and
    try again — otherwise 'resume' is a story we tell rather than a thing that works."""
    body = opened_upload(size_bytes=2 * PART)
    urls = client.post(
        f"/api/uploads/{body['uploadId']}/urls",
        json={"key": body["key"], "parts": [1, 2]},
        headers=auth_headers,
    ).json()["urls"]
    put_part(urls["1"], b"a" * PART)

    refused = client.post(
        f"/api/uploads/{body['uploadId']}/complete",
        json={"key": body["key"], "partCount": 2},
        headers=auth_headers,
    )
    assert refused.status_code == 409

    # Still open, still holding part 1 — so finishing the job works.
    put_part(urls["2"], b"b" * 1024)
    done = client.post(
        f"/api/uploads/{body['uploadId']}/complete",
        json={"key": body["key"], "partCount": 2},
        headers=auth_headers,
    )
    assert done.status_code == 200, done.text
    assert done.json()["sizeBytes"] == PART + 1024


def test_completed_object_has_exactly_the_bytes_that_went_in(
    client, auth_headers, opened_upload, put_part, unique_name
):
    body = opened_upload(filename=unique_name, size_bytes=2 * PART)
    urls = client.post(
        f"/api/uploads/{body['uploadId']}/urls",
        json={"key": body["key"], "parts": [1, 2]},
        headers=auth_headers,
    ).json()["urls"]
    put_part(urls["1"], b"x" * PART)
    put_part(urls["2"], b"y" * 4096)

    done = client.post(
        f"/api/uploads/{body['uploadId']}/complete",
        json={"key": body["key"], "partCount": 2},
        headers=auth_headers,
    ).json()

    assert done["sizeBytes"] == PART + 4096
    assert storage.head_object(body["key"])["ContentLength"] == PART + 4096


def test_a_part_below_the_floor_fails_only_at_completion(
    client, auth_headers, opened_upload, put_part
):
    """The trap, pinned down.

    S3 requires every part but the last to be at least 5 MiB — and it does NOT tell you at
    PUT time. Both parts below return 200. The failure arrives at CompleteMultipartUpload,
    which on a real 500MB upload is after all 500MB have crossed the wire.

    This is why config.py refuses to start with a part size under the floor: S3's own
    error is correct and arrives far too late to act on.
    """
    body = opened_upload(size_bytes=2 * PART)
    urls = client.post(
        f"/api/uploads/{body['uploadId']}/urls",
        json={"key": body["key"], "parts": [1, 2]},
        headers=auth_headers,
    ).json()["urls"]

    put_part(urls["1"], b"a" * 1024)  # 1 KiB — happily accepted
    put_part(urls["2"], b"b" * 1024)

    response = client.post(
        f"/api/uploads/{body['uploadId']}/complete",
        json={"key": body["key"], "partCount": 2},
        headers=auth_headers,
    )
    # All parts PRESENT, so the missing-parts check passes and S3 is the one that objects.
    # Translated into a 409 the caller can read, rather than the 500 an unhandled boto3
    # error would produce.
    assert response.status_code == 409
    assert response.json()["detail"]["reason"] == "part_too_small"


def test_abort_removes_the_upload(client, auth_headers, opened_upload):
    """Parts of an abandoned upload keep costing money and never appear in a listing."""
    body = opened_upload()
    assert client.request(
        "DELETE", f"/api/uploads/{body['uploadId']}", params={"key": body["key"]}, headers=auth_headers
    ).status_code == 204

    gone = client.get(
        f"/api/uploads/{body['uploadId']}",
        params={"key": body["key"], "partCount": 1},
        headers=auth_headers,
    )
    assert gone.status_code == 404
