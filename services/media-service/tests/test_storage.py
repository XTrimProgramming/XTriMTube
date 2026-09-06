"""The two properties of a presigned URL that are easy to get wrong."""
from app import storage
from app.config import settings


def test_url_is_signed_for_the_public_endpoint():
    """Signed for the host the CLIENT reaches, not the one this process uses.

    Identical here; different the moment media-service runs in a container or storage sits
    behind a CDN — and then the signature check fails for reasons that look like anything
    but this.
    """
    url = storage.presign_part("uploads/x/y/z.bin", "upload-id", 1)
    assert url.startswith(settings.minio_public_endpoint)


def test_url_carries_the_configured_expiry_and_v4_signature():
    url = storage.presign_part("uploads/x/y/z.bin", "upload-id", 1)
    assert f"X-Amz-Expires={settings.presign_ttl_seconds}" in url
    # s3v4 — without it MinIO ignores the expiry.
    assert "X-Amz-Algorithm=AWS4-HMAC-SHA256" in url
    assert "partNumber=1" in url
