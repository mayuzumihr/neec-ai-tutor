"use client";
import { useState } from "react";
import Image from "next/image";
import Link from "next/link";
import { useMe } from "@/lib/use-me";

type MenuItem = { href: string; title: string; description: string; image?: string };

/** 学生向けのメニュー。クラスを増やすときは、ここに足す */
const CLASSES: MenuItem[] = [
  {
    href: "/free-talk",
    title: "フリートーク",
    description: "先生と自由に対話したり、自分の資料を使って学んだりします。",
    image: "/backgrounds/classroom.webp",
  },
];

/** 教員向けのメニュー（教員にだけ出す。使えるかどうかは core-api が確かめる） */
const TEACHER_MENU: MenuItem[] = [
  {
    href: "/teacher",
    title: "成績管理",
    description: "学生の評価の経過・根拠の回答・フィードバックを確認します。",
  },
];

/** トップページ: ログインと、クラス・教員向け機能のメニュー */
export default function Home() {
  const { me, signOut } = useMe();
  // ログインに失敗すると core-api が /?loginError へ戻す（利用ドメイン外のアカウントなど）
  const [loginError] = useState(
    () => typeof window !== "undefined" && new URLSearchParams(window.location.search).has("loginError"),
  );

  if (me === undefined) return <main className="p-8">読み込み中…</main>;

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
    <div className="flex flex-1 flex-col">
      <header className="flex h-14 shrink-0 items-center justify-between gap-3 border-b border-gray-200 px-3 lg:px-4">
        <h1 className="shrink-0 font-semibold">AI Tutor</h1>
        <span className="flex min-w-0 items-center gap-3 text-sm">
          <span className="truncate">{me.displayName} さん</span>
          <button
            onClick={() => void signOut()}
            className="shrink-0 rounded-md border border-gray-300 px-3 py-2 hover:bg-gray-50 lg:py-1"
          >
            ログアウト
          </button>
        </span>
      </header>
      <main className="mx-auto w-full max-w-5xl flex-1 space-y-10 px-4 py-8">
        <Menu id="classes" heading="クラス" items={CLASSES} />
        {me.teacher && <Menu id="teacher-menu" heading="教員向け" items={TEACHER_MENU} />}
      </main>
    </div>
  );
}

function Menu({ id, heading, items }: { id: string; heading: string; items: MenuItem[] }) {
  return (
    <section aria-labelledby={id}>
      <h2 id={id} className="mb-4 text-lg font-semibold">
        {heading}
      </h2>
      <ul className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {items.map((item) => (
          <li key={item.href}>
            <Link
              href={item.href}
              className="block h-full overflow-hidden rounded-xl border border-gray-200 hover:border-blue-400 hover:bg-gray-50"
            >
              {item.image && (
                <Image
                  src={item.image}
                  alt=""
                  width={640}
                  height={360}
                  unoptimized
                  loading="eager"
                  className="aspect-video w-full object-cover"
                />
              )}
              <span className="block p-4">
                <span className="block font-semibold">{item.title}</span>
                <span className="mt-1 block text-sm text-gray-600">{item.description}</span>
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
