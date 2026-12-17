import asyncio
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest

from lumio_crawler.app import SubprocessSiteCrawler
from lumio_crawler.site_crawl import (
    USER_AGENT, AddressGuard, CrawlSettings, job_posting_blocks, links, on_site, site_of, worth_following,
)


def posting(title, identifier):
    return ('<script type="application/ld+json">{"@context":"https://schema.org","@type":"JobPosting",'
            f'"title":"{title}","identifier":"{identifier}"}}</script>')


def test_the_crawl_stays_on_the_start_site_and_its_subdomains():
    assert site_of("https://www.acme.example/careers") == "acme.example"
    assert on_site("https://jobs.acme.example/1", "acme.example")
    assert on_site("https://acme.example/1", "acme.example")
    assert not on_site("https://notacme.example/1", "acme.example")
    assert not on_site("https://acme.example.evil.test/1", "acme.example")


@pytest.mark.parametrize("url,follow", [
    ("https://acme.example/careers", True),
    ("https://acme.example/jobs/123", True),
    ("https://acme.example/careers/backend-engineer", True),
    ("https://acme.example/join-us", True),
    ("https://acme.example/openings?page=2", True),
    ("https://acme.example/careers?offset=20", True),
    ("https://acme.example/about", False),
    ("https://acme.example/blog/jobs-report.pdf", False),
    ("https://acme.example/jobs/logo.png", False),
    ("https://elsewhere.example/jobs/1", False),
    ("mailto:jobs@acme.example", False),
    ("https://user:pass@acme.example/jobs/1", False),
])
def test_only_job_and_listing_pages_on_the_site_are_followed(url, follow):
    assert worth_following(url, "acme.example") is follow


def test_only_blocks_naming_a_job_posting_are_kept():
    html = (posting("Backend Engineer", "B-1")
            + '<script type="application/ld+json">{"@type":"Organization","name":"Acme"}</script>'
            + "<script type='application/ld+json'>[{\"@type\":\"JobPosting\",\"title\":\"QA\"}]</script>")
    blocks = job_posting_blocks(html)
    assert len(blocks) == 2
    assert all("JobPosting" in block for block in blocks)


def test_links_are_made_absolute_without_fragments():
    html = '<a href="/jobs/1">One</a> <a class="x" href=\'jobs/2#apply\'>Two</a> <a href="#top">Top</a>'
    assert links(html, "https://acme.example/careers/") == [
        "https://acme.example/jobs/1", "https://acme.example/careers/jobs/2"]


def test_the_address_guard_refuses_other_sites_and_internal_addresses():
    public = AddressGuard("acme.example", allow_private=False, resolve=lambda host: ["93.184.216.34"])
    assert public.allowed("https://jobs.acme.example/1")
    assert not public.allowed("https://elsewhere.example/1")
    assert not public.allowed("ftp://acme.example/1")
    internal = AddressGuard("acme.example", allow_private=False, resolve=lambda host: ["10.0.0.5"])
    assert not internal.allowed("https://acme.example/jobs/1")

    def broken(host):
        raise OSError("no such host")
    assert not AddressGuard("acme.example", allow_private=False, resolve=broken).allowed("https://acme.example/")


@pytest.mark.parametrize("raw", [
    {"url": "https://acme.example/", "delayMs": 500},
    {"url": "https://acme.example/", "maxPages": 0},
    {"url": "https://acme.example/", "maxPages": 301},
    {"url": "https://acme.example/", "timeoutMs": 1000},
    {"maxPages": 10},
])
def test_settings_out_of_range_are_refused(raw):
    with pytest.raises((ValueError, KeyError)):
        CrawlSettings.parse(raw)


class Site:
    """A local careers site: path → (status, body). Records every request and its user agent."""

    def __init__(self, pages):
        self.pages = pages
        self.requests = []
        self.agents = set()
        site = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                site.requests.append(self.path)
                site.agents.add(self.headers.get("User-Agent"))
                status, body = site.pages.get(self.path, (404, "missing"))
                data = body.encode()
                self.send_response(status)
                self.send_header("Content-Type", "text/plain" if self.path.endswith(".txt") else "text/html")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def close(self):
        self.server.shutdown()


def crawl(url, max_pages=20):
    return asyncio.run(SubprocessSiteCrawler(allow_private=True).crawl(url, max_pages, 1000, 60_000))


def test_a_real_crawl_follows_job_pages_and_pagination_and_obeys_robots():
    site = Site({
        "/robots.txt": (200, "User-agent: *\nDisallow: /jobs/private\n"),
        "/careers": (200, '<a href="/jobs/1">One</a><a href="/jobs/2">Two</a><a href="/jobs/private">Secret</a>'
                          '<a href="/about">About</a><a href="http://elsewhere.example/jobs/9">Elsewhere</a>'
                          '<a href="/careers?page=2">Next</a>'),
        "/careers?page=2": (200, '<a href="/jobs/3">Three</a><a href="/jobs/1">One again</a>'),
        "/jobs/1": (200, posting("Backend Engineer", "J-1")),
        "/jobs/2": (200, posting("Frontend Engineer", "J-2")),
        "/jobs/3": (200, posting("QA Engineer", "J-3")),
        "/jobs/private": (200, posting("Hidden", "J-X")),
    })
    try:
        started = time.monotonic()
        result = crawl(site.base + "/careers")
        elapsed = time.monotonic() - started
    finally:
        site.close()

    assert sorted(page["url"] for page in result.pages) == [site.base + f"/jobs/{n}" for n in (1, 2, 3)]
    assert all(len(page["jsonLd"]) == 1 for page in result.pages)
    assert "/jobs/private" not in site.requests and "/about" not in site.requests
    assert site.requests.count("/jobs/1") == 1
    assert site.agents == {USER_AGENT}
    # Six pages and robots.txt, one at a time, at least a second apart.
    assert elapsed >= 5
    assert result.finish_reason == "finished"


def test_a_robots_txt_the_site_cannot_serve_allows_nothing():
    site = Site({
        "/robots.txt": (503, "busy"),
        "/careers": (200, '<a href="/jobs/1">One</a>'),
        "/jobs/1": (200, posting("Backend Engineer", "J-1")),
    })
    try:
        result = crawl(site.base + "/careers", max_pages=5)
    finally:
        site.close()

    assert result.pages == []
    assert "/careers" not in site.requests and "/jobs/1" not in site.requests
