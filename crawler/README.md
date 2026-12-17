# Page renderer and site crawler

An optional worker with two jobs:

- **Rendering** (`POST /render`): opens a careers page in headless Chromium (Playwright) and returns the HTML after its JavaScript has run, plus the addresses the page requested. The Java backend uses it only when a page's plain HTML has no job data or job links, and for board discovery, where the requests a page makes often name its Greenhouse, Lever or Ashby board. Rendering only renders: robots.txt, crawl delays, request spacing and the decision to fetch at all stay in the backend (`WebPageFetcher`), which checks the requested address before the render and the final address after it.
- **Site crawl** (`POST /crawl`, Scrapy): follows one employer's careers site from a page and returns the schema.org `JobPosting` JSON-LD it found. The backend asks for it only for an approved **Company careers page** source whose page links more than 25 openings (the backend reads at most 25 itself) or yields none directly. See "Site crawl" below.

## What it will and will not do

- One fresh browser context per page: no cookies, storage, cache, service workers or downloads carry over.
- An honest user agent, `LumioJobDiscovery/1.0 (+rendering)`. No stealth plugins, fingerprint changes, CAPTCHA solving, logins or proxy rotation. A page that blocks automated browsers stays blocked.
- Every request the page makes, including redirects and scripts, is checked: only `http`/`https` to public IP addresses. Images, video and fonts are not loaded.
- At most two pages at once (`LUMIO_CRAWLER_CONCURRENCY`), a 60 second ceiling per page and 5 MB of HTML.
- It refuses to start without a token of at least 16 characters, and every request must carry it in `X-Crawler-Token`.

Crawl4AI was considered and not used: its dependencies include `playwright-stealth`, `patchright` and `fake-useragent`, which exist to get past bot detection, and an LLM client. Scrapy was first left out because the backend already schedules, spaces and retries requests; it was added on 2026-12-17 for whole careers sites, which need link following, pagination and per-site politeness that Scrapy does well.

## Site crawl

Each crawl runs `python -m lumio_crawler.site_crawl` in its own process (Twisted's reactor can't restart inside the web worker), with a hard stop 30 seconds after its time limit. At most `LUMIO_CRAWLER_CRAWL_CONCURRENCY` crawls (1) run at once.

- **robots.txt**: obeyed for the product token `LumioJobDiscovery`, as RFC 9309 describes. `StrictRobotsTxt` changes one thing in Scrapy's middleware: a robots.txt the site can't serve (5xx, timeout, refused address) allows nothing, where Scrapy would allow everything.
- **Spacing**: one request at a time, at least `delayMs` apart (the site's `Crawl-delay` as the backend read it, one second at the least, no random shortening). AutoThrottle only slows down from there. Two retries on 429 and 5xx.
- **Where it goes**: only the start page's site (its host and subdomains, ignoring `www.`), only `http`/`https` on public IP addresses, redirects and robots.txt included (`AddressGuard`). It follows only links that look like job or listing pages (`/careers`, `/jobs/123`, `/openings/…`, `?page=2` and similar), three levels deep, up to `maxPages` pages (the backend asks for `LUMIO_CRAWLER_CRAWL_MAX_PAGES`, 100) and `timeoutMs`.
- **What it keeps**: `application/ld+json` blocks that name a `JobPosting` (20 per page at most), with the page address. Nothing else from the page.
- An honest user agent, `LumioJobDiscovery/1.0 (+crawling)`; no cookies, logins, CAPTCHA solving, stealth or proxy rotation.

The backend checks the start page (address, robots.txt) before asking, and of the pages returned keeps only those on the same site that its own robots.txt check allows; it then parses the blocks like any careers page. Turn the crawl off with `LUMIO_CRAWLER_SITE_CRAWL=false`.

The same DNS caveat as rendering applies: the guard resolves a host before Scrapy resolves it again.

DNS is checked by the worker and resolved again by Chromium, so a host that changes its answer between the two (DNS rebinding) could still reach an internal address. Run the worker on a network that cannot reach internal services; the compose service below has no access to the database.

## Run

```bash
# from the repository root, with LUMIO_CRAWLER_TOKEN set in .env
docker compose --profile crawler up -d crawler
```

Then set `LUMIO_CRAWLER_URL=http://localhost:8090` and the same `LUMIO_CRAWLER_TOKEN` for the backend and restart it.

## Develop and test

```bash
cd crawler
python -m venv .venv && . .venv/bin/activate      # .venv\Scripts\activate on Windows
pip install -r requirements-dev.txt
python -m playwright install chromium
pytest
```

`tests/test_renderer.py` drives real Chromium against a local page and is skipped if Chromium is not installed. `LUMIO_CRAWLER_ALLOW_PRIVATE=true` lets the worker open private addresses; use it only for local testing.
