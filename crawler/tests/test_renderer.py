"""Real Chromium against a local site. Skipped when the browser is not installed."""

import asyncio
import threading
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

import pytest

from lumio_crawler.renderer import PlaywrightRenderer, RenderError

PAGE = """<!doctype html><html><body><h1>Careers</h1><img src="/logo.png">
<script>
fetch('/api/jobs').then(r => r.json()).then(jobs => {
  const data = document.createElement('script');
  data.type = 'application/ld+json';
  data.textContent = JSON.stringify(jobs.map(j => ({"@type": "JobPosting", "title": j.title})));
  document.body.appendChild(data);
});
</script></body></html>"""


class Site(SimpleHTTPRequestHandler):
    seen: list[str] = []

    def do_GET(self):
        Site.seen.append(self.path)
        body, kind = {"/": (PAGE, "text/html"), "/api/jobs": ('[{"title": "Backend Engineer"}]', "application/json")} \
            .get(self.path, ("missing", "text/plain"))
        status = 404 if body == "missing" else 200
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.end_headers()
        self.wfile.write(body.encode())

    def log_message(self, *args):
        pass


@pytest.fixture
def site():
    server = ThreadingHTTPServer(("127.0.0.1", 0), Site)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    Site.seen = []
    yield f"http://127.0.0.1:{server.server_address[1]}"
    server.shutdown()


async def rendered(url, allow_private):
    renderer = PlaywrightRenderer(allow_private=allow_private)
    try:
        await renderer.start()
    except Exception as exception:  # Browser binaries missing.
        pytest.skip(f"Chromium is not installed: {type(exception).__name__}")
    try:
        return await renderer.render(url, 15000)
    finally:
        await renderer.stop()


def test_javascript_output_and_its_requests_are_returned_without_images(site):
    result = asyncio.run(rendered(site + "/", allow_private=True))
    assert result.status == 200
    assert '"title":"Backend Engineer"' in result.html
    assert site + "/api/jobs" in result.request_urls
    assert "/logo.png" not in Site.seen


def test_private_addresses_are_blocked_unless_allowed(site):
    with pytest.raises(RenderError) as error:
        asyncio.run(rendered(site + "/", allow_private=False))
    assert error.value.code == "NAVIGATION_FAILED"
    assert Site.seen == []
