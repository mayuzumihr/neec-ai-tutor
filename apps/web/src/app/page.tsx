"use client";
import { useEffect, useState } from "react";
import { logout } from "@/lib/api";
import Link from "next/link";
import Chat, { type DrawerName } from "./chat";

type Me = { id: number; email: string; displayName: string; role: string; teacher: boolean };

export default function Home() {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);
  // スマホで引き出している列
  const [drawer, setDrawer] = useState<DrawerName | null>(null);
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

  // PC では上の帯に、スマホでは左のメニューの一番下に出す
  const account = (
    <>
      {me.teacher && (
        <Link href="/teacher" className="text-blue-600 underline">
          成績管理（教員）
        </Link>
      )}
      <span className="truncate">{me.displayName} さん</span>
      <button
        onClick={() => logout().then(() => setMe(null))}
        className="shrink-0 rounded-md border border-gray-300 px-3 py-2 hover:bg-gray-50 lg:py-1"
      >
        ログアウト
      </button>
    </>
  );
  const opener = "rounded-md border border-gray-300 px-3 py-2 text-sm lg:hidden";

  return (
    <main className="flex flex-1 flex-col">
      <header className="flex h-14 shrink-0 items-center justify-between border-b border-gray-200 px-2 lg:px-4">
        <button className={opener} onClick={() => setDrawer("menu")} aria-expanded={drawer === "menu"}>
          ☰ メニュー
        </button>
        <span className="font-semibold">AI Tutor</span>
        <button className={opener} onClick={() => setDrawer("tutor")} aria-expanded={drawer === "tutor"}>
          👤 先生
        </button>
        <span className="hidden items-center gap-3 text-sm lg:flex">{account}</span>
      </header>
      <Chat drawer={drawer} onDrawerChange={setDrawer} account={account} />
    </main>
  );
}
