"use client";
import { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useMe } from "@/lib/use-me";
import Chat, { type DrawerName } from "../chat";

/** クラス「フリートーク」: 先生との自由な対話と、自分の資料での学習 */
export default function FreeTalkPage() {
  const router = useRouter();
  const { me, signOut } = useMe();
  // スマホで引き出している列
  const [drawer, setDrawer] = useState<DrawerName | null>(null);

  // ログインの入口はトップページだけ（ログアウトしたときもここを通る）
  useEffect(() => {
    if (me === null) router.replace("/");
  }, [me, router]);

  if (!me) return <main className="p-8">読み込み中…</main>;

  // PC では上の帯に、スマホでは左のメニューの一番下に出す
  const account = (
    <>
      <Link href="/" className="shrink-0 text-blue-600 underline">
        トップへ
      </Link>
      <span className="truncate">{me.displayName} さん</span>
      <button
        onClick={() => void signOut()}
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
        <h1 className="font-semibold">
          <span className="hidden lg:inline">AI Tutor — </span>フリートーク
        </h1>
        <button className={opener} onClick={() => setDrawer("tutor")} aria-expanded={drawer === "tutor"}>
          👤 先生
        </button>
        <span className="hidden items-center gap-3 text-sm lg:flex">{account}</span>
      </header>
      <Chat drawer={drawer} onDrawerChange={setDrawer} account={account} />
    </main>
  );
}
