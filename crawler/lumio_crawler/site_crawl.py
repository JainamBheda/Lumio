"""Scrapy crawl of one employer's careers site for schema.org JobPosting data.

Run in its own process for each crawl (Twisted's reactor cannot be restarted inside the web worker):
``python -m lumio_crawler.site_crawl`` reads its settings as JSON on stdin and writes the result as JSON on stdout.

What it will and will not do:

- It obeys robots.txt for the product token ``LumioJobDiscovery`` as RFC 9309 describes (a missing file allows
  everything; a server error or no answer allows nothing) and waits at least the delay it is given (the site's
  ``Crawl-delay`` as the backend read it, one second at the least) between requests, one request at a time.
- It stays on the start page's site (its host and subdomains, ignoring ``www.``) and fetches only ``http``/``https``
  addresses that resolve to public IP addresses, redirects included.
- It follows only links that look like job or listing pages (and their pagination), a few levels deep, up to a page
  limit and a time limit, and keeps only ``application/ld+json`` blocks that name a ``JobPosting``.
- No cookies, logins, CAPTCHA handling, stealth or rotating identities. A site that blocks it stays blocked.
"""

from __future__ import annotations

import json
import re
import socket
import sys
from dataclasses import dataclass, field
from urllib.parse import urljoin, urlsplit

from scrapy.downloadermiddlewares.robotstxt import RobotsTxtMiddleware
from scrapy.exceptions import IgnoreRequest
from scrapy.utils.misc import build_from_crawler

from .safety import is_public_ip

USER_AGENT = "LumioJobDiscovery/1.0 (+crawling)"
ROBOTS_TOKEN = "LumioJobDiscovery"
MAX_DEPTH = 3
MAX_BLOCKS_PER_PAGE = 20
MAX_BLOCK_CHARS = 500_000
MAX_PAGE_BYTES = 5 * 1024 * 1024

# Paths of job pages and job lists: /careers, /jobs/123, /openings/backend-engineer, /join-us and similar.
JOB_PATH = re.compile(
    r"/(?:careers?|jobs?|job-openings?|openings?|positions?|vacanc(?:y|ies)|roles?|opportunit(?:y|ies)|requisitions?"
    r"|join(?:-us)?|work-with-us|hiring)(?:/|$|[-_.])", re.IGNORECASE)
# Further pages of a list: ?page=2, ?offset=20 and similar.
PAGINATION = re.compile(r"(?:^|&)(?:page|p|pg|offset|start|from)=\d+", re.IGNORECASE)
SKIPPED_EXTENSIONS = re.compile(
    r"\.(?:pdf|docx?|xlsx?|pptx?|zip|gz|rar|7z|png|jpe?g|gif|webp|svg|ico|mp4|mp3|webm|css|js|json|xml|rss|ics)$",
    re.IGNORECASE)
JSON_LD = re.compile(r"<script[^>]*type\s*=\s*[\"']application/ld\+json[\"'][^>]*>(.*?)</script>",
                     re.IGNORECASE | re.DOTALL)


def site_of(url: str) -> str:
    """The site a crawl stays on: the start host without a leading ``www.``."""
    host = (urlsplit(url).hostname or "").lower()
    return host[4:] if host.startswith("www.") else host


def on_site(url: str, site: str) -> bool:
    host = (urlsplit(url).hostname or "").lower()
    return bool(site) and (host == site or host.endswith("." + site))


def worth_following(url: str, site: str) -> bool:
    """Same-site http(s) links to job pages, job lists or a list's further pages; never files or other sites."""
    try:
        parts = urlsplit(url)
    except ValueError:
        return False
    if parts.scheme not in ("http", "https") or parts.username or parts.password or not on_site(url, site):
        return False
    if SKIPPED_EXTENSIONS.search(parts.path):
        return False
    return bool(JOB_PATH.search(parts.path)) or bool(PAGINATION.search(parts.query))


def job_posting_blocks(html: str) -> list[str]:
    """The ``application/ld+json`` blocks on a page that name a JobPosting, as written."""
    blocks = []
    for match in JSON_LD.finditer(html):
        block = match.group(1).strip()
        if "JobPosting" in block and len(block) <= MAX_BLOCK_CHARS:
            blocks.append(block)
        if len(blocks) >= MAX_BLOCKS_PER_PAGE:
            break
    return blocks


def links(html: str, page_url: str) -> list[str]:
    """Absolute addresses of the page's ``<a href>`` links, without fragments, in page order."""
    found = []
    for match in re.finditer(r"<a\s[^>]*href\s*=\s*[\"']([^\"'#]+)", html, re.IGNORECASE):
        try:
            found.append(urljoin(page_url, match.group(1).strip()))
        except ValueError:
            continue
    return found


def system_addresses(host: str) -> list[str]:
    return [info[4][0] for info in socket.getaddrinfo(host, None, type=socket.SOCK_STREAM)]


class AddressGuard:
    """Downloader middleware: every request, robots.txt and redirects included, must stay on the site and on
    public addresses. A refused request is dropped, never sent."""

    def __init__(self, site: str, allow_private: bool, resolve=system_addresses):
        self.site = site
        self.allow_private = allow_private
        self.resolve = resolve
        self.checked: dict[str, bool] = {}

    @classmethod
    def from_crawler(cls, crawler):
        return cls(crawler.settings.get("LUMIO_SITE"), crawler.settings.getbool("LUMIO_ALLOW_PRIVATE"))

    def allowed(self, url: str) -> bool:
        parts = urlsplit(url)
        if parts.scheme not in ("http", "https") or not parts.hostname or parts.username or parts.password:
            return False
        if not on_site(url, self.site):
            return False
        if self.allow_private:
            return True
        host = parts.hostname
        if host not in self.checked:
            try:
                addresses = self.resolve(host)
                self.checked[host] = bool(addresses) and all(is_public_ip(address) for address in addresses)
            except (OSError, UnicodeError, ValueError):
                self.checked[host] = False
        return self.checked[host]

    def process_request(self, request, spider=None):
        if not self.allowed(request.url):
            raise IgnoreRequest("UNSAFE_ADDRESS")
        return None


DENY_ALL = b"User-agent: *\nDisallow: /\n"


class StrictRobotsTxt(RobotsTxtMiddleware):
    """Scrapy's robots.txt handling, except that a robots.txt the site can't serve (a server error, a timeout, a
    refused address) allows nothing, as RFC 9309 asks. Scrapy itself would allow everything then."""

    async def _parse_robots(self, response, netloc, request):
        if response.status >= 500:
            response = response.replace(body=DENY_ALL)
        await super()._parse_robots(response, netloc, request)

    def _robots_error(self, exc, netloc, request):
        waiting = self._parsers[netloc]
        deny = build_from_crawler(self._parserimpl, self.crawler, DENY_ALL)
        self._parsers[netloc] = deny
        waiting.callback(deny)


@dataclass
class CrawlSettings:
    url: str
    max_pages: int = 100
    delay_ms: int = 1000
    timeout_ms: int = 300_000
    allow_private: bool = False

    @staticmethod
    def parse(raw: dict) -> "CrawlSettings":
        settings = CrawlSettings(
            url=str(raw["url"]),
            max_pages=int(raw.get("maxPages", 100)),
            delay_ms=int(raw.get("delayMs", 1000)),
            timeout_ms=int(raw.get("timeoutMs", 300_000)),
            allow_private=bool(raw.get("allowPrivate", False)))
        if not 1 <= settings.max_pages <= 300 or not 1000 <= settings.delay_ms <= 60_000 \
                or not 10_000 <= settings.timeout_ms <= 600_000:
            raise ValueError("Settings out of range")
        return settings


@dataclass
class CrawlOutcome:
    pages: list[dict] = field(default_factory=list)
    pages_crawled: int = 0
    finish_reason: str = ""

    def as_json(self) -> dict:
        return {"pages": self.pages, "pagesCrawled": self.pages_crawled, "finishReason": self.finish_reason}


def scrapy_settings(settings: CrawlSettings) -> dict:
    delay = settings.delay_ms / 1000
    return {
        "USER_AGENT": USER_AGENT,
        "ROBOTSTXT_OBEY": True,
        "ROBOTSTXT_USER_AGENT": ROBOTS_TOKEN,
        # One request at a time, never sooner than the delay; AutoThrottle only ever slows down from there.
        "CONCURRENT_REQUESTS": 1,
        "CONCURRENT_REQUESTS_PER_DOMAIN": 1,
        "DOWNLOAD_DELAY": delay,
        "RANDOMIZE_DOWNLOAD_DELAY": False,
        "AUTOTHROTTLE_ENABLED": True,
        "AUTOTHROTTLE_START_DELAY": delay,
        "AUTOTHROTTLE_MAX_DELAY": 60.0,
        "AUTOTHROTTLE_TARGET_CONCURRENCY": 1.0,
        "COOKIES_ENABLED": False,
        "DOWNLOAD_TIMEOUT": 30,
        "DOWNLOAD_MAXSIZE": MAX_PAGE_BYTES,
        "DOWNLOAD_WARNSIZE": 0,
        "REDIRECT_MAX_TIMES": 5,
        "RETRY_TIMES": 2,
        "RETRY_HTTP_CODES": [429, 500, 502, 503, 504],
        "DEPTH_LIMIT": MAX_DEPTH,
        "CLOSESPIDER_PAGECOUNT": settings.max_pages,
        "CLOSESPIDER_TIMEOUT": settings.timeout_ms / 1000,
        "TELNETCONSOLE_ENABLED": False,
        "LOG_LEVEL": "ERROR",
        "DOWNLOADER_MIDDLEWARES": {
            "lumio_crawler.site_crawl.AddressGuard": 50,
            "scrapy.downloadermiddlewares.robotstxt.RobotsTxtMiddleware": None,
            "lumio_crawler.site_crawl.StrictRobotsTxt": 100,
        },
        "LUMIO_SITE": site_of(settings.url),
        "LUMIO_ALLOW_PRIVATE": settings.allow_private,
    }


def run(settings: CrawlSettings) -> CrawlOutcome:
    """Crawls in this process and returns what it found. Call once per process."""
    import scrapy
    from scrapy import signals
    from scrapy.crawler import CrawlerProcess
    from scrapy.http import TextResponse

    site = site_of(settings.url)

    class CareersSpider(scrapy.Spider):
        name = "lumio_careers"
        allowed_domains = [site]

        async def start(self):
            yield scrapy.Request(settings.url, callback=self.parse)

        def parse(self, response):
            if not isinstance(response, TextResponse):
                return
            html = response.text
            blocks = job_posting_blocks(html)
            if blocks:
                yield {"url": response.url, "jsonLd": blocks}
            for link in links(html, response.url):
                if worth_following(link, site):
                    yield scrapy.Request(link, callback=self.parse)

    outcome = CrawlOutcome()
    process = CrawlerProcess(settings=scrapy_settings(settings), install_root_handler=False)
    crawler = process.create_crawler(CareersSpider)

    def scraped(item, response=None, spider=None):
        outcome.pages.append({"url": item["url"], "jsonLd": list(item["jsonLd"])})

    crawler.signals.connect(scraped, signal=signals.item_scraped)
    process.crawl(crawler)
    process.start()
    stats = crawler.stats.get_stats() if crawler.stats else {}
    outcome.pages_crawled = int(stats.get("response_received_count", 0))
    outcome.finish_reason = str(stats.get("finish_reason", ""))
    return outcome


def main() -> int:
    try:
        settings = CrawlSettings.parse(json.loads(sys.stdin.read()))
    except (ValueError, KeyError, TypeError, json.JSONDecodeError):
        print(json.dumps({"error": "BAD_REQUEST"}))
        return 2
    outcome = run(settings)
    sys.stdout.write(json.dumps(outcome.as_json()))
    sys.stdout.flush()
    return 0


if __name__ == "__main__":
    sys.exit(main())
