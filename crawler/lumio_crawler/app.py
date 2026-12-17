"""HTTP interface used by the Java backend, with a shared token: POST /render renders one page in Chromium, and
POST /crawl runs a Scrapy crawl of one careers site (see site_crawl.py) in its own process."""

from __future__ import annotations

import asyncio
import hmac
import json
import os
import sys
from contextlib import asynccontextmanager
from dataclasses import dataclass
from typing import Protocol

from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field

from .renderer import PlaywrightRenderer, RenderError, RenderResult
from .safety import Resolver, is_allowed_url, system_resolver


class Renderer(Protocol):
    async def start(self) -> None: ...
    async def stop(self) -> None: ...
    async def render(self, url: str, timeout_ms: int) -> RenderResult: ...


class CrawlError(Exception):
    """A fixed, client-safe reason a crawl did not finish."""

    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


@dataclass
class CrawlResult:
    pages: list[dict]
    pages_crawled: int
    finish_reason: str


class SiteCrawler(Protocol):
    async def crawl(self, url: str, max_pages: int, delay_ms: int, timeout_ms: int) -> CrawlResult: ...


MAX_CRAWL_OUTPUT = 16 * 1024 * 1024


class SubprocessSiteCrawler:
    """Runs ``python -m lumio_crawler.site_crawl`` per crawl and stops it if it runs past its time."""

    def __init__(self, allow_private: bool = False):
        self._allow_private = allow_private

    async def crawl(self, url: str, max_pages: int, delay_ms: int, timeout_ms: int) -> CrawlResult:
        settings = json.dumps({"url": url, "maxPages": max_pages, "delayMs": delay_ms, "timeoutMs": timeout_ms,
                               "allowPrivate": self._allow_private}).encode()
        process = await asyncio.create_subprocess_exec(
            sys.executable, "-m", "lumio_crawler.site_crawl",
            stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE)
        try:
            # Scrapy closes the crawl at its own time limit; this is the backstop if it doesn't.
            output, _ = await asyncio.wait_for(process.communicate(settings), timeout=timeout_ms / 1000 + 30)
        except asyncio.TimeoutError as error:
            process.kill()
            await process.wait()
            raise CrawlError("TIMEOUT") from error
        if process.returncode != 0:
            raise CrawlError("CRAWL_FAILED")
        if len(output) > MAX_CRAWL_OUTPUT:
            raise CrawlError("TOO_LARGE")
        try:
            data = json.loads(output)
            return CrawlResult(pages=[{"url": str(page["url"]), "jsonLd": [str(block) for block in page["jsonLd"]]}
                                      for page in data["pages"]],
                               pages_crawled=int(data.get("pagesCrawled", 0)),
                               finish_reason=str(data.get("finishReason", "")))
        except (ValueError, KeyError, TypeError) as error:
            raise CrawlError("CRAWL_FAILED") from error


class RenderRequest(BaseModel):
    url: str = Field(max_length=2048)
    timeoutMs: int = Field(default=30000, ge=1000, le=60000)


class RenderResponse(BaseModel):
    finalUrl: str
    status: int
    html: str
    requestUrls: list[str]


class CrawlRequest(BaseModel):
    url: str = Field(max_length=2048)
    maxPages: int = Field(default=100, ge=1, le=300)
    # The site's Crawl-delay as the backend read it from robots.txt; never under a second.
    delayMs: int = Field(default=1000, ge=1000, le=60000)
    timeoutMs: int = Field(default=300000, ge=10000, le=600000)


class CrawledPage(BaseModel):
    url: str
    jsonLd: list[str]


class CrawlResponse(BaseModel):
    pages: list[CrawledPage]
    pagesCrawled: int
    finishReason: str


def create_app(renderer: Renderer, token: str, max_concurrency: int = 2,
               resolver: Resolver = system_resolver, allow_private: bool = False,
               site_crawler: SiteCrawler | None = None, max_crawls: int = 1) -> FastAPI:
    if len(token) < 16:
        # Without a token the worker would be an open browser proxy.
        raise ValueError("LUMIO_CRAWLER_TOKEN must be at least 16 characters.")
    slots = asyncio.Semaphore(max_concurrency)
    crawl_slots = asyncio.Semaphore(max(1, max_crawls))
    crawler = site_crawler or SubprocessSiteCrawler(allow_private=allow_private)

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        await renderer.start()
        try:
            yield
        finally:
            await renderer.stop()

    app = FastAPI(title="Lumio page renderer", docs_url=None, redoc_url=None, openapi_url=None, lifespan=lifespan)

    @app.get("/health")
    async def health() -> dict[str, str]:
        return {"status": "ok"}

    @app.post("/render", response_model=RenderResponse)
    async def render(request: RenderRequest, x_crawler_token: str = Header(default="")) -> RenderResponse:
        if not hmac.compare_digest(x_crawler_token.encode(), token.encode()):
            raise HTTPException(status_code=401, detail="UNAUTHORIZED")
        if not await is_allowed_url(request.url, resolver, allow_private):
            raise HTTPException(status_code=400, detail="UNSAFE_ADDRESS")
        async with slots:
            try:
                # Caps the whole render, including waits Playwright does not time itself.
                result = await asyncio.wait_for(renderer.render(request.url, request.timeoutMs),
                                                timeout=request.timeoutMs / 1000 + 10)
            except RenderError as error:
                raise HTTPException(status_code=502, detail=error.code) from error
            except asyncio.TimeoutError as error:
                raise HTTPException(status_code=504, detail="TIMEOUT") from error
        # A redirect inside the browser could have ended somewhere unsafe; never return that page.
        if not await is_allowed_url(result.final_url, resolver, allow_private):
            raise HTTPException(status_code=502, detail="UNSAFE_ADDRESS")
        return RenderResponse(finalUrl=result.final_url, status=result.status, html=result.html,
                              requestUrls=result.request_urls)

    @app.post("/crawl", response_model=CrawlResponse)
    async def crawl(request: CrawlRequest, x_crawler_token: str = Header(default="")) -> CrawlResponse:
        if not hmac.compare_digest(x_crawler_token.encode(), token.encode()):
            raise HTTPException(status_code=401, detail="UNAUTHORIZED")
        if not await is_allowed_url(request.url, resolver, allow_private):
            raise HTTPException(status_code=400, detail="UNSAFE_ADDRESS")
        async with crawl_slots:
            try:
                result = await crawler.crawl(request.url, request.maxPages, request.delayMs, request.timeoutMs)
            except CrawlError as error:
                raise HTTPException(status_code=504 if error.code == "TIMEOUT" else 502, detail=error.code) from error
        return CrawlResponse(pages=[CrawledPage(url=page["url"], jsonLd=page["jsonLd"]) for page in result.pages],
                             pagesCrawled=result.pages_crawled, finishReason=result.finish_reason)

    return app


def main_app() -> FastAPI:
    """Entry point for uvicorn: settings come from the environment."""
    allow_private = os.environ.get("LUMIO_CRAWLER_ALLOW_PRIVATE", "false").lower() == "true"
    return create_app(
        PlaywrightRenderer(allow_private=allow_private),
        token=os.environ.get("LUMIO_CRAWLER_TOKEN", ""),
        max_concurrency=int(os.environ.get("LUMIO_CRAWLER_CONCURRENCY", "2")),
        allow_private=allow_private,
        max_crawls=int(os.environ.get("LUMIO_CRAWLER_CRAWL_CONCURRENCY", "1")))
