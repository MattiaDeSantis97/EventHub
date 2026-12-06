import type { NextConfig } from "next";

// Where the Spring Boot backend runs. Read when the server starts / the app is built.
const backend = process.env.BACKEND_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  agentRules: false,
  experimental: { agentUpgrade: false },
  turbopack: {
    root: __dirname, // this folder is the project root (avoids picking up lockfiles from parent folders)
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
  // Proxy: the browser only talks to this Next.js server (same origin), and Next.js forwards
  // /api/* and /graphql to the backend. No cross-origin request, so the backend needs no CORS setup.
  async rewrites() {
    return [
      { source: "/api/:path*", destination: `${backend}/api/:path*` },
      { source: "/graphql", destination: `${backend}/graphql` },
    ];
  },
};

export default nextConfig;
