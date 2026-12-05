"""Headless Chromium rendering with Playwright: no stealth, no logins, no stored state."""

from __future__ import annotations

from dataclasses import dataclass, field

from playwright.async_api import Browser, Playwright, Route, async_playwright

from .safety import Resolver, is_allowed_url, system_resolver

USER_AGENT = "LumioJobDiscovery/1.0 (+rendering)"
MAX_HTML_CHARS = 5 * 1024 * 1024
MAX_REQUEST_URLS = 300
# Pictures, video and fonts never hold job data; skipping them keeps renders light.
SKIPPED_RESOURCES = {"image", "media", "font"}


class RenderError(Exception):
    """A fixed, client-safe reason the page could not be rendered."""

    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


@dataclass
class RenderResult:
    final_url: str
    status: int
    html: str
    request_urls: list[str] = field(default_factory=list)


class PlaywrightRenderer:
    def __init__(self, resolver: Resolver = system_resolver, allow_private: bool = False):
        self._resolver = resolver
        self._allow_private = allow_private
        self._playwright: Playwright | None = None
        self._browser: Browser | None = None

    async def start(self) -> None:
        self._playwright = await async_playwright().start()
        self._browser = await self._playwright.chromium.launch(headless=True)

    async def stop(self) -> None:
        if self._browser:
            await self._browser.close()
        if self._playwright:
            await self._playwright.stop()

    async def render(self, url: str, timeout_ms: int) -> RenderResult:
        if self._browser is None:
            raise RenderError("NOT_STARTED")
        # A fresh context per page: no cookies, storage or cache carry over between sites.
        context = await self._browser.new_context(
            user_agent=USER_AGENT, java_script_enabled=True, accept_downloads=False,
            service_workers="block", bypass_csp=False, ignore_https_errors=False)
        requests: list[str] = []
        try:
            async def guard(route: Route) -> None:
                request = route.request
                if request.resource_type in SKIPPED_RESOURCES:
                    await route.abort()
                    return
                if not await is_allowed_url(request.url, self._resolver, self._allow_private):
                    await route.abort("blockedbyclient")
                    return
                if len(requests) < MAX_REQUEST_URLS:
                    requests.append(request.url)
                await route.continue_()

            await context.route("**/*", guard)
            page = await context.new_page()
            page.set_default_timeout(timeout_ms)
            try:
                response = await page.goto(url, wait_until="load", timeout=timeout_ms)
            except Exception as exception:  # Playwright raises its own error types for every failure.
                raise RenderError("NAVIGATION_FAILED") from exception
            if response is None:
                raise RenderError("NAVIGATION_FAILED")
            # Job lists often arrive by XHR after "load"; give them a short, bounded chance.
            try:
                await page.wait_for_load_state("networkidle", timeout=min(5000, timeout_ms))
            except Exception:
                pass
            html = await page.content()
            if len(html) > MAX_HTML_CHARS:
                raise RenderError("TOO_LARGE")
            return RenderResult(final_url=page.url, status=response.status, html=html, request_urls=requests)
        finally:
            await context.close()

