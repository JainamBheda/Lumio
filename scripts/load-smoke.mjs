// A small load check for staging, not a benchmark.
// Usage: LUMIO_API=https://api.example.com LUMIO_EMAIL=... LUMIO_PASSWORD=... node scripts/load-smoke.mjs
const api = process.env.LUMIO_API ?? "http://localhost:8080";
const requests = Number(process.env.LUMIO_REQUESTS ?? 200);
const concurrency = Number(process.env.LUMIO_CONCURRENCY ?? 10);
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

if (!process.env.LUMIO_EMAIL || !process.env.LUMIO_PASSWORD) throw new Error("Set LUMIO_EMAIL and LUMIO_PASSWORD.");
const { token } = await (await call("/api/v1/auth/csrf")).json();
const login = await call("/api/v1/auth/login", {
  method: "POST",
  headers: { "Content-Type": "application/json", "X-CSRF-TOKEN": token },
  body: JSON.stringify({ email: process.env.LUMIO_EMAIL, password: process.env.LUMIO_PASSWORD }),
});
if (!login.ok) throw new Error(`Sign-in failed with ${login.status}`);

const paths = ["/api/v1/health", "/api/v1/jobs?sort=NEWEST", "/api/v1/jobs?sort=BEST_MATCH&size=5", "/api/v1/applications"];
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
let failed = 0;
for (const [path, { times, errors }] of results) {
  times.sort((a, b) => a - b);
  const at = (q) => Math.round(times[Math.min(times.length - 1, Math.floor(q * times.length))]);
  failed += errors;
  console.log(`${path.padEnd(40)} n=${times.length} p50=${at(0.5)}ms p95=${at(0.95)}ms errors=${errors}`);
}
process.exit(failed ? 1 : 0);
