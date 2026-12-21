"use client";
import { useEffect, useState } from "react";
import { logout } from "@/lib/api";
import Link from "next/link";
import Chat from "./chat";

type Me = { id: number; email: string; displayName: string; role: string; teacher: boolean };

export default function Home() {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);
  // ログインに失敗すると core-api が /?loginError へ戻す（利用ドメイン外のアカウントなど）
  const [loginError] = useState(
    () => typeof window !== "undefined" && new URLSearchParams(window.location.search).has("loginError"),
  );

  useEffect(() => {
    fetch("/api/me")
      .then((r) => (r.ok ? r.json() : null))
      .then(setMe)
      .finally(() => setLoading(false));
  }, []);

  if (loading) return <main className="p-8">読み込み中…</main>;

  if (!me) {
    return (
      <main className="p-8">
        {loginError && (
          <p className="mb-4 text-sm text-red-600">
            ログインできませんでした。利用できるのは kmt-neec.jp の Google アカウントだけです。
            別のアカウントでログインし直してください。
          </p>
        )}
        <a href="/oauth2/authorization/google" className="text-blue-600 underline">
          Google でログイン
        </a>
      </main>
    );
  }

  return (
    <main className="flex flex-1 flex-col">
      <header className="flex h-14 shrink-0 items-center justify-between border-b border-gray-200 px-4">
        <span className="font-semibold">AI Tutor</span>
        <span className="flex items-center gap-3 text-sm">
          {me.teacher && (
            <Link href="/teacher" className="text-blue-600 underline">
              成績管理（教員）
            </Link>
          )}
          {me.displayName} さん
          <button
            onClick={() => logout().then(() => setMe(null))}
            className="rounded-md border border-gray-300 px-3 py-1 hover:bg-gray-50"
          >
            ログアウト
          </button>
        </span>
      </header>
      <Chat />
    </main>
  );
}
