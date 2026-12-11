// A small load check for staging, not a benchmark.
// Usage: LUMIO_API=https://api.example.com LUMIO_EMAIL=... LUMIO_PASSWORD=... node scripts/load-smoke.mjs
//        node scripts/load-smoke.mjs --self-test     (checks this script against a local mock; needs no backend)
// Optional: LUMIO_REQUESTS (200), LUMIO_CONCURRENCY (10), LUMIO_P95_TARGET_MS (300), LUMIO_MAX_ERROR_RATE (0.01).
// Sends GET requests only after signing in. Exits 1 when a path's p95 is over the target or too many requests fail.
import { createServer } from "node:http";

const PATHS = [
  "/api/v1/health",
  "/api/v1/jobs?sort=NEWEST",
  "/api/v1/jobs?sort=BEST_MATCH&size=5",
  "/api/v1/applications",
  "/api/v1/matches?tab=MATCHES&sort=BEST&limit=20",
  "/api/v1/matches?tab=SAVED&limit=20",
  "/api/v1/credits/me",
  "/api/v1/outreach/drafts",
];

function settings(env) {
  const number = (name, fallback, min, max) => {
    const value = Number(env[name] ?? fallback);
    if (!Number.isFinite(value) || value < min || value > max) throw new Error(`${name} must be between ${min} and ${max}.`);
    return value;
  };
  return {
    api: env.LUMIO_API ?? "http://localhost:8080",
    requests: number("LUMIO_REQUESTS", 200, 1, 100_000),
    concurrency: number("LUMIO_CONCURRENCY", 10, 1, 64),
    targetMs: number("LUMIO_P95_TARGET_MS", 300, 1, 60_000),
    maxErrorRate: number("LUMIO_MAX_ERROR_RATE", 0.01, 0, 1),
  };
}

async function smoke({ api, requests, concurrency }, email, password, paths = PATHS) {
  const jar = new Map();
  async function call(path, init = {}) {
    const headers = new Headers(init.headers);
    headers.set("Cookie", [...jar].map(([k, v]) => `${k}=${v}`).join("; "));
    const response = await fetch(`${api}${path}`, { ...init, headers });
    for (const cookie of response.headers.getSetCookie()) {
      const [pair] = cookie.split(";");
      const at = pair.indexOf("=");
      jar.set(pair.slice(0, at), pair.slice(at + 1));
    }
    return response;
  }

  const { token } = await (await call("/api/v1/auth/csrf")).json();
  const login = await call("/api/v1/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-CSRF-TOKEN": token },
    body: JSON.stringify({ email, password }),
  });
  if (!login.ok) throw new Error(`Sign-in failed with ${login.status}`);

  let next = 0;
  const results = new Map(paths.map((path) => [path, { times: [], errors: 0 }]));
  await Promise.all(Array.from({ length: concurrency }, async () => {
    while (next < requests) {
      const path = paths[next++ % paths.length];
      const start = performance.now();
      const response = await call(path).catch(() => null);
      await response?.arrayBuffer();
      const result = results.get(path);
      result.times.push(performance.now() - start);
      if (!response?.ok) result.errors++;
    }
  }));
  return [...results].map(([path, { times, errors }]) => {
    times.sort((a, b) => a - b);
    const at = (q) => Math.round(times[Math.min(times.length - 1, Math.floor(q * times.length))]);
    return { path, n: times.length, errors, p50: at(0.5), p95: at(0.95) };
  });
}

/** Problems worth failing on: a p95 over the target, or more failed requests than allowed. */
function problems(results, { targetMs, maxErrorRate }) {
  const found = [];
  for (const { path, n, errors, p95 } of results) {
    if (n === 0) continue;
    if (p95 > targetMs) found.push(`${path}: p95 ${p95}ms is over ${targetMs}ms`);
    if (errors / n > maxErrorRate) found.push(`${path}: ${errors} of ${n} requests failed`);
  }
  return found;
}

function print(results) {
  for (const { path, n, p50, p95, errors } of results) {
    console.log(`${path.padEnd(48)} n=${n} p50=${p50}ms p95=${p95}ms errors=${errors}`);
  }
}

/** A mock API: a fast path passes, a slow one and a failing one are flagged, and requests carry the session. */
async function selfTest() {
  const server = createServer((request, response) => {
    const signedIn = (request.headers.cookie ?? "").includes("JSESSIONID=mock");
    if (request.url === "/api/v1/auth/csrf") return response.writeHead(200, { "Content-Type": "application/json" }).end("{\"token\":\"t\"}");
    if (request.url === "/api/v1/auth/login") {
      const ok = request.headers["x-csrf-token"] === "t";
      return response.writeHead(ok ? 200 : 403, ok ? { "Set-Cookie": "JSESSIONID=mock; Path=/; HttpOnly" } : {}).end();
    }
    setTimeout(() => {
      if (!signedIn) response.writeHead(401).end();
      else if (request.url.startsWith("/api/v1/broken")) response.writeHead(500).end();
      else response.writeHead(200, { "Content-Type": "application/json" }).end("{}");
    }, request.url.startsWith("/api/v1/slow") ? 350 : 2);
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  try {
    const options = { ...settings({}), api: `http://127.0.0.1:${server.address().port}`, requests: 60, concurrency: 6 };
    const results = await smoke(options, "test@example.com", "not-a-real-password", ["/api/v1/fast", "/api/v1/slow", "/api/v1/broken"]);
    print(results);
    const found = problems(results, options);
    const fast = results.find((result) => result.path === "/api/v1/fast");
    if (found.length !== 2 || !found[0].startsWith("/api/v1/slow: p95") || !found[1].startsWith("/api/v1/broken:") || fast.errors !== 0) {
      console.error("Self-test failed:", found);
      process.exit(1);
    }
    console.log("Self-test passed: the session was kept, the slow and failing paths were flagged, the fast path was not.");
  } finally {
    server.close();
  }
}

if (process.argv.includes("--self-test")) {
  await selfTest();
} else {
  const options = settings(process.env);
  if (!process.env.LUMIO_EMAIL || !process.env.LUMIO_PASSWORD) throw new Error("Set LUMIO_EMAIL and LUMIO_PASSWORD.");
  const results = await smoke(options, process.env.LUMIO_EMAIL, process.env.LUMIO_PASSWORD);
  print(results);
  const found = problems(results, options);
  if (found.length) console.error(`\nOver budget:\n- ${found.join("\n- ")}`);
  process.exit(found.length ? 1 : 0);
}
