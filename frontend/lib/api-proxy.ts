/**
 * Serves the API from the site's own address, for hosting where the two would otherwise be different sites (Vercel and
 * Render, for example): browsers don't send the session cookie between different sites. `LUMIO_API_PROXY_ORIGIN` is the
 * API's address; unset, the browser calls `NEXT_PUBLIC_API_BASE_URL` directly and nothing here applies.
 */
export type ApiRewrite = { source: string; destination: string };

/** The API calls, the start of Google and LinkedIn sign-in, and the address both send people back to. */
const PROXIED = ["/api", "/oauth2", "/login/oauth2"] as const;

/** The API's origin, or null when the site doesn't pass calls on. Stops the build on an address that can't work. */
export function apiProxyOrigin(value: string | undefined): string | null {
  const text = value?.trim() ?? "";
  if (!text) return null;
  const problem = "LUMIO_API_PROXY_ORIGIN must be the API's address alone, for example https://pentalamp-api.onrender.com";
  let url: URL;
  try {
    url = new URL(text);
  } catch {
    throw new Error(problem);
  }
  const local = url.hostname === "localhost" || url.hostname === "127.0.0.1";
  if ((url.protocol !== "https:" && !(local && url.protocol === "http:")) || url.pathname !== "/" || url.search || url.hash) {
    throw new Error(problem);
  }
  return url.origin;
}

export function apiProxyRewrites(origin: string | null): ApiRewrite[] {
  if (!origin) return [];
  return PROXIED.map((path) => ({ source: `${path}/:path*`, destination: `${origin}${path}/:path*` }));
}
