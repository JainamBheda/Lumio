import type { NextConfig } from "next";

import { apiProxyOrigin, apiProxyRewrites } from "./lib/api-proxy";

const apiOrigin = apiProxyOrigin(process.env.LUMIO_API_PROXY_ORIGIN);

const nextConfig: NextConfig = {
  output: "standalone",
  // With the API behind the site's own address, the browser calls that address: an empty base makes every call relative.
  env: apiOrigin ? { NEXT_PUBLIC_API_BASE_URL: "" } : undefined,
  async rewrites() {
    return apiProxyRewrites(apiOrigin);
  },
  cacheComponents: true,
  partialPrefetching: true,
  // Baseline browser protections. A script policy would need per-request nonces and is not set yet.
  async headers() {
    return [
      {
        source: "/:path*",
        headers: [
          { key: "X-Content-Type-Options", value: "nosniff" },
          { key: "X-Frame-Options", value: "DENY" },
          { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
          { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=()" },
          { key: "Content-Security-Policy", value: "frame-ancestors 'none'; object-src 'none'; base-uri 'self'" },
          { key: "Strict-Transport-Security", value: "max-age=31536000" },
        ],
      },
      // The page that carries a one-time token in its address never sends it onwards.
      {
        source: "/reset-password",
        headers: [{ key: "Referrer-Policy", value: "no-referrer" }],
      },
    ];
  },
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
