// core-api 呼び出しの共通処理。更新系（POST/PUT/PATCH/DELETE）には CSRF トークンを付ける。
// core-api は Spring Security の csrf.spa() で XSRF-TOKEN Cookie を発行し、X-XSRF-TOKEN ヘッダーで検証する。

const SAFE_METHODS = new Set(["GET", "HEAD", "OPTIONS"]);

function readCookie(name: string): string | null {
  const hit = document.cookie.split("; ").find((c) => c.startsWith(`${name}=`));
  return hit ? decodeURIComponent(hit.slice(name.length + 1)) : null;
}

async function csrfToken(refresh = false): Promise<string | null> {
  if (!refresh) {
    const token = readCookie("XSRF-TOKEN");
    if (token) return token;
  }
  await fetch("/api/csrf");
  return readCookie("XSRF-TOKEN");
}

async function send(input: string, init: RequestInit, refresh: boolean): Promise<Response> {
  const method = (init.method ?? "GET").toUpperCase();
  if (SAFE_METHODS.has(method)) return fetch(input, init);
  const headers = new Headers(init.headers);
  const token = await csrfToken(refresh);
  if (token) headers.set("X-XSRF-TOKEN", token);
  return fetch(input, { ...init, headers });
}

export async function apiFetch(input: string, init: RequestInit = {}): Promise<Response> {
  const res = await send(input, init, false);
  // Cookie のトークンが古い（ログイン直後など）と 403 になるので、取り直して 1 回だけ再試行する
  if (res.status === 403 && !SAFE_METHODS.has((init.method ?? "GET").toUpperCase())) {
    return send(input, init, true);
  }
  return res;
}

export async function logout(): Promise<void> {
  const res = await apiFetch("/logout", { method: "POST" });
  if (!res.ok) throw new Error(`logout failed: ${res.status}`);
}
