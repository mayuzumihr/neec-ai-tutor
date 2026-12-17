// create-next-app 後に next.config.ts をこの内容に置き換える
import type { NextConfig } from "next";

// ローカル: core-api は同じコンテナの 8080 / Cloud Run: core-api の URL を環境変数で渡す
const coreApi = process.env.CORE_API_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  output: "standalone",
  // ブラウザからは web と同一オリジンに見せ、セッション Cookie を共有する
  async rewrites() {
    return [
      { source: "/api/:path*", destination: `${coreApi}/api/:path*` },
      { source: "/oauth2/:path*", destination: `${coreApi}/oauth2/:path*` },
      { source: "/login/:path*", destination: `${coreApi}/login/:path*` },
      { source: "/logout", destination: `${coreApi}/logout` },
    ];
  },
};

export default nextConfig;
