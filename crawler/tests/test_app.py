import pytest
from fastapi.testclient import TestClient

from lumio_crawler.app import create_app
from lumio_crawler.renderer import RenderError, RenderResult

TOKEN = "test-token-0123456789"


async def public(_host):
    return ["93.184.216.34"]


class FakeRenderer:
    def __init__(self, result=None, error=None):
        self.result, self.error, self.calls = result, error, []

    async def start(self):
        pass

    async def stop(self):
        pass

    async def render(self, url, timeout_ms):
        self.calls.append((url, timeout_ms))
        if self.error:
            raise self.error
        return self.result


def client(renderer, resolver=public):
    return TestClient(create_app(renderer, TOKEN, resolver=resolver))


def render(test_client, url="https://careers.example.com/", token=TOKEN):
    return test_client.post("/render", json={"url": url, "timeoutMs": 5000}, headers={"X-Crawler-Token": token})


def test_returns_the_rendered_page_and_its_requests():
    renderer = FakeRenderer(RenderResult("https://careers.example.com/jobs", 200, "<html>ok</html>",
                                         ["https://api.ashbyhq.com/posting-api/job-board/acme"]))
    with client(renderer) as test_client:
        response = render(test_client)
    assert response.status_code == 200
    assert response.json() == {"finalUrl": "https://careers.example.com/jobs", "status": 200,
                               "html": "<html>ok</html>",
                               "requestUrls": ["https://api.ashbyhq.com/posting-api/job-board/acme"]}
    assert renderer.calls == [("https://careers.example.com/", 5000)]


def test_a_wrong_or_missing_token_is_refused_before_any_render():
    renderer = FakeRenderer(RenderResult("https://x.example/", 200, "", []))
    with client(renderer) as test_client:
        assert render(test_client, token="wrong-token-0123456789").status_code == 401
        assert test_client.post("/render", json={"url": "https://x.example/"}).status_code == 401
    assert renderer.calls == []


def test_internal_addresses_are_refused_before_and_after_rendering():
    async def private(_host):
        return ["10.0.0.7"]
    with client(FakeRenderer(), resolver=private) as test_client:
        assert render(test_client).json()["detail"] == "UNSAFE_ADDRESS"

    async def by_host(host):
        return ["127.0.0.1"] if host == "localhost" else ["93.184.216.34"]
    redirected = FakeRenderer(RenderResult("http://localhost/admin", 200, "secret", []))
    with client(redirected, resolver=by_host) as test_client:
        response = render(test_client)
    assert response.status_code == 502
    assert "secret" not in response.text


def test_render_failures_return_a_fixed_code():
    with client(FakeRenderer(error=RenderError("NAVIGATION_FAILED"))) as test_client:
        response = render(test_client)
    assert response.status_code == 502
    assert response.json() == {"detail": "NAVIGATION_FAILED"}


def test_a_short_token_stops_the_worker_from_starting():
    with pytest.raises(ValueError):
        create_app(FakeRenderer(), "short")
