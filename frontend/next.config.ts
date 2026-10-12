import type { NextConfig } from "next";
const apiProxyTarget = (process.env.API_PROXY_TARGET ?? "http://localhost:8080").replace(/\/$/, "");
const nextConfig: NextConfig = {
  /* config options here */
  cacheComponents: true,
  partialPrefetching: true,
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
