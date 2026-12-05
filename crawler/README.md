# Page renderer

An optional worker that opens a careers page in headless Chromium (Playwright) and returns the HTML after its JavaScript has run, plus the addresses the page requested. The Java backend uses it only when a page's plain HTML has no job data or job links, and for board discovery, where the requests a page makes often name its Greenhouse, Lever or Ashby board.

The worker renders only. robots.txt, crawl delays, request spacing and the decision to fetch at all stay in the backend (`WebPageFetcher`), which checks the requested address before the render and the final address after it.

## What it will and will not do

- One fresh browser context per page: no cookies, storage, cache, service workers or downloads carry over.
- An honest user agent, `LumioJobDiscovery/1.0 (+rendering)`. No stealth plugins, fingerprint changes, CAPTCHA solving, logins or proxy rotation. A page that blocks automated browsers stays blocked.
- Every request the page makes, including redirects and scripts, is checked: only `http`/`https` to public IP addresses. Images, video and fonts are not loaded.
- At most two pages at once (`LUMIO_CRAWLER_CONCURRENCY`), a 60 second ceiling per page and 5 MB of HTML.
- It refuses to start without a token of at least 16 characters, and every request must carry it in `X-Crawler-Token`.

Crawl4AI was considered and not used: its dependencies include `playwright-stealth`, `patchright` and `fake-useragent`, which exist to get past bot detection, and an LLM client. Scrapy was not added because the backend already schedules, spaces and retries requests.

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
