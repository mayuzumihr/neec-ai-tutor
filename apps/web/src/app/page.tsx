"use client";
import { useEffect, useState } from "react";
import { logout } from "@/lib/api";
import Link from "next/link";
import Chat from "./chat";

type Me = { id: number; email: string; displayName: string; role: string; teacher: boolean };

export default function Home() {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);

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
