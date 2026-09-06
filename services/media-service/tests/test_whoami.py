def test_whoami_identifies_the_service(client):
    body = client.get("/api/whoami").json()
    assert body["service"] == "media-service"
    assert body["owns"] == ["uploads"]


def test_whoami_needs_no_token(client):
    """Same as every other service's whoami — it is how you check what is running."""
    assert client.get("/api/whoami").status_code == 200
