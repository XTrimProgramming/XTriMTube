"""The only file that talks to object storage.

Two clients, on purpose, and the difference matters more than it looks:

  `s3`         — signed for MINIO_ENDPOINT, used for calls THIS process makes.
  `s3_public`  — signed for MINIO_PUBLIC_ENDPOINT, used ONLY to mint presigned URLs.

A presigned URL is a signature over a specific host, method, path and expiry. Sign it
against the address the server uses and hand it to a client that reaches storage by a
different address, and the client gets either a connection error or SignatureDoesNotMatch.
On this machine the two happen to be the same; in Docker or in front of a CDN they are not,
and that is the bug everyone hits once.
"""

from __future__ import annotations

from typing import Any

import boto3
from botocore.client import Config
from botocore.exceptions import ClientError

from .config import settings


def _client(endpoint: str) -> Any:
    return boto3.client(
        "s3",
        endpoint_url=endpoint,
        aws_access_key_id=settings.minio_access_key,
        aws_secret_access_key=settings.minio_secret_key,
        # s3v4 is required for presigned URLs to carry an expiry MinIO honours.
        # Path-style addressing because `http://bucket.localhost:9000` does not resolve.
        config=Config(signature_version="s3v4", s3={"addressing_style": "path"}),
        region_name="us-east-1",
    )


s3 = _client(settings.minio_endpoint)
s3_public = _client(settings.minio_public_endpoint)


def ensure_bucket() -> None:
    """Create the bucket if it is not there. Called once at startup."""
    try:
        s3.head_bucket(Bucket=settings.bucket)
    except ClientError:
        s3.create_bucket(Bucket=settings.bucket)


def create_upload(key: str, content_type: str) -> str:
    """Open a multipart upload and return its id.

    This is the moment storage starts keeping state for us — which is why this service
    keeps none of its own. See ADR-0010.
    """
    response = s3.create_multipart_upload(
        Bucket=settings.bucket, Key=key, ContentType=content_type
    )
    return response["UploadId"]


def presign_part(key: str, upload_id: str, part_number: int) -> str:
    """A short-lived URL that permits exactly one PUT of exactly one part.

    Scoped as narrowly as the API allows: this bucket, this key, this upload, this part
    number, this method, for this many seconds. It is still a bearer credential — anybody
    holding it can use it until it expires — which is why the TTL is minutes, not days.
    """
    return s3_public.generate_presigned_url(
        "upload_part",
        Params={
            "Bucket": settings.bucket,
            "Key": key,
            "UploadId": upload_id,
            "PartNumber": part_number,
        },
        ExpiresIn=settings.presign_ttl_seconds,
    )


def list_parts(key: str, upload_id: str) -> list[dict[str, Any]]:
    """What storage says actually arrived. The source of truth for resume AND completion.

    Paginated, because 10,000 parts is the S3 limit and the default page is 1,000 — a
    forgotten paginator is a bug that only appears on genuinely large files, which is the
    worst kind.
    """
    parts: list[dict[str, Any]] = []
    marker = 0
    while True:
        response = s3.list_parts(
            Bucket=settings.bucket, Key=key, UploadId=upload_id, PartNumberMarker=marker
        )
        parts.extend(response.get("Parts", []))
        if not response.get("IsTruncated"):
            return parts
        marker = response["NextPartNumberMarker"]


def complete_upload(key: str, upload_id: str, parts: list[dict[str, Any]]) -> dict[str, Any]:
    """Assemble the parts into one object.

    The ETags come from list_parts — from storage — not from anything the client sent us.
    """
    ordered = sorted(parts, key=lambda p: p["PartNumber"])
    return s3.complete_multipart_upload(
        Bucket=settings.bucket,
        Key=key,
        UploadId=upload_id,
        MultipartUpload={
            "Parts": [{"PartNumber": p["PartNumber"], "ETag": p["ETag"]} for p in ordered]
        },
    )


def abort_upload(key: str, upload_id: str) -> None:
    """Throw away an abandoned upload.

    Parts that are never completed and never aborted are still stored and still billed,
    invisibly — they do not appear in a bucket listing. On real S3 this is what the
    lifecycle rule AbortIncompleteMultipartUpload exists for.
    """
    s3.abort_multipart_upload(Bucket=settings.bucket, Key=key, UploadId=upload_id)


def head_object(key: str) -> dict[str, Any]:
    return s3.head_object(Bucket=settings.bucket, Key=key)
