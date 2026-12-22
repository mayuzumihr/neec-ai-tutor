// create-next-app 後に next.config.ts をこの内容に置き換える
import type { NextConfig } from "next";

// ローカル: core-api は同じコンテナの 8080 / Cloud Run: core-api の URL を環境変数で渡す
const coreApi = process.env.CORE_API_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  // 開発時の左下の印は、スマホの幅だと会話モードのボタンに重なって押せない（エラーの表示は残る）
  devIndicators: false,
  output: "standalone",
  // Tailwind CSS の変換。これと globals.css の @import "tailwindcss" の両方がないと、クラスが一切効かない
  turbopack: {
    rules: {
      "*.css": { loaders: ["@tailwindcss/turbopack"] },
    },
  },
  experimental: {
    // 中継（rewrites）の本文サイズ上限。既定 10MB だと資料のアップロード（20MB まで）が途中で切れる
    proxyClientMaxBodySize: "21mb",
    // 中継先が無応答のまま待てる時間。既定 30 秒だと、大きな資料の取り込み（完了まで応答しない）が切れる
    // Cloud Run のリクエストタイムアウト（300 秒）に合わせる
    proxyTimeout: 300_000,
  },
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
