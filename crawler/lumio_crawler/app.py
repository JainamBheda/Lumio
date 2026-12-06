"""HTTP interface used by the Java backend: POST /render with a shared token."""

from __future__ import annotations

import asyncio
import hmac
import os
from contextlib import asynccontextmanager
from typing import Protocol

from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field

from .renderer import PlaywrightRenderer, RenderError, RenderResult
from .safety import Resolver, is_allowed_url, system_resolver


class Renderer(Protocol):
    async def start(self) -> None: ...
    async def stop(self) -> None: ...
    async def render(self, url: str, timeout_ms: int) -> RenderResult: ...


class RenderRequest(BaseModel):
    url: str = Field(max_length=2048)
    timeoutMs: int = Field(default=30000, ge=1000, le=60000)


class RenderResponse(BaseModel):
    finalUrl: str
    status: int
    html: str
    requestUrls: list[str]


def create_app(renderer: Renderer, token: str, max_concurrency: int = 2,
               resolver: Resolver = system_resolver, allow_private: bool = False) -> FastAPI:
    if len(token) < 16:
        # Without a token the worker would be an open browser proxy.
        raise ValueError("LUMIO_CRAWLER_TOKEN must be at least 16 characters.")
    slots = asyncio.Semaphore(max_concurrency)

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

    return app


def main_app() -> FastAPI:
    """Entry point for uvicorn: settings come from the environment."""
    allow_private = os.environ.get("LUMIO_CRAWLER_ALLOW_PRIVATE", "false").lower() == "true"
    return create_app(
        PlaywrightRenderer(allow_private=allow_private),
        token=os.environ.get("LUMIO_CRAWLER_TOKEN", ""),
        max_concurrency=int(os.environ.get("LUMIO_CRAWLER_CONCURRENCY", "2")),
        allow_private=allow_private)
