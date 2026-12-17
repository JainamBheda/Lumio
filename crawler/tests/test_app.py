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


class FakeSiteCrawler:
    def __init__(self, result=None, error=None):
        self.result, self.error, self.calls = result, error, []

    async def crawl(self, url, max_pages, delay_ms, timeout_ms):
        self.calls.append((url, max_pages, delay_ms, timeout_ms))
        if self.error:
            raise self.error
        return self.result


def crawl_client(site_crawler, resolver=public):
    return TestClient(create_app(FakeRenderer(), TOKEN, resolver=resolver, site_crawler=site_crawler))


def crawl(test_client, body=None, token=TOKEN):
    payload = {"url": "https://careers.example.com/", "maxPages": 40, "delayMs": 2000, "timeoutMs": 60000}
    return test_client.post("/crawl", json=payload | (body or {}), headers={"X-Crawler-Token": token})


def test_a_crawl_returns_the_pages_with_job_postings():
    from lumio_crawler.app import CrawlResult
    crawler = FakeSiteCrawler(CrawlResult([{"url": "https://careers.example.com/jobs/1", "jsonLd": ["{}"]}], 7, "finished"))
    with crawl_client(crawler) as test_client:
        response = crawl(test_client)
    assert response.status_code == 200
    assert response.json() == {"pages": [{"url": "https://careers.example.com/jobs/1", "jsonLd": ["{}"]}],
                               "pagesCrawled": 7, "finishReason": "finished"}
    assert crawler.calls == [("https://careers.example.com/", 40, 2000, 60000)]


def test_a_crawl_needs_the_token_a_public_address_and_a_delay_of_a_second():
    crawler = FakeSiteCrawler()

    async def private(_host):
        return ["10.0.0.8"]

    with crawl_client(crawler) as test_client:
        assert crawl(test_client, token="wrong-token-0123456789").status_code == 401
        assert crawl(test_client, {"delayMs": 200}).status_code == 422
        assert crawl(test_client, {"maxPages": 1000}).status_code == 422
    with crawl_client(crawler, resolver=private) as test_client:
        response = crawl(test_client)
        assert response.status_code == 400
        assert response.json()["detail"] == "UNSAFE_ADDRESS"
    assert crawler.calls == []


def test_a_failed_crawl_answers_with_a_fixed_code():
    from lumio_crawler.app import CrawlError
    with crawl_client(FakeSiteCrawler(error=CrawlError("CRAWL_FAILED"))) as test_client:
        failed = crawl(test_client)
    with crawl_client(FakeSiteCrawler(error=CrawlError("TIMEOUT"))) as test_client:
        slow = crawl(test_client)
    assert (failed.status_code, failed.json()["detail"]) == (502, "CRAWL_FAILED")
    assert (slow.status_code, slow.json()["detail"]) == (504, "TIMEOUT")
