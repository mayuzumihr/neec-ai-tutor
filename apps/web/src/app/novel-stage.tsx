"use client";
import Image from "next/image";
import { useEffect, useRef, useState } from "react";
import { CUTS, type Cut, cutOf, pageAt, paginate } from "@/lib/scene";
import { backgroundImage, loadStageSettings, saveStageSettings, type StageSettings } from "@/lib/stage-settings";
import type { Turn } from "./chat";
import ConversationLog from "./conversation-log";
import StageSettingsPanel from "./stage-settings-panel";

const GREETING = "学びたいことや、分からないことを話しかけてください。";

/**
 * 中央の画面。背景の前に先生が立ち、返答を下のメッセージ枠に 1 ページずつ出す。
 * クリックで次へ進み、読み上げ中は声に合わせて進む。上へスクロールすると会話ログを開く。
 */
export default function NovelStage({
  conversationId,
  turns,
  personaId,
  tutorName,
  busyNote,
  hearing,
  speaking,
  check,
  evalCut,
  voicePosition,
  logOpen,
  logTarget,
  onLogOpenChange,
}: {
  conversationId: number | null;
  turns: Turn[];
  personaId: string;
  tutorName: string;
  /** 準備中・評価中などのお知らせ。あればメッセージ枠に出す */
  busyNote: string | null;
  /** 学習者が話している（会話モード） */
  hearing: boolean;
  speaking: boolean;
  /** 確認の段階か */
  check: boolean;
  /** 評価の直後の絵 */
  evalCut: Cut | null;
  /** 読み上げている位置（返答の何文字目か）。読み上げていなければ null */
  voicePosition: () => number | null;
  logOpen: boolean;
  logTarget: { id: number } | null;
  onLogOpenChange: (open: boolean) => void;
}) {
  const [settings, setSettings] = useState<StageSettings>(loadStageSettings);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [hour] = useState(() => new Date().getHours());
  function changeSettings(s: StageSettings) {
    setSettings(s);
    saveStageSettings(s);
  }

  const last = turns.at(-1);
  const reply = last?.role === "ASSISTANT" ? last : null;
  const streaming = reply?.status === "STREAMING";
  const waiting = streaming && !reply.content.trim();
  const asked = waiting && turns.at(-2)?.role === "USER" ? turns.at(-2)!.content : null;

  // 今のページ。返答が変わったら（replyKey が変わったら）最初のページに戻る
  const pages = reply ? paginate(reply.content) : [];
  const replyKey = `${conversationId}-${turns.length}`;
  const [position, setPosition] = useState({ key: "", page: 0 });
  const pageIndex = position.key === replyKey ? Math.min(position.page, Math.max(0, pages.length - 1)) : 0;
  const page = pages[pageIndex];
  const hasNext = pageIndex < pages.length - 1;

  const special = busyNote ?? (waiting ? (asked ?? "…") : !reply ? GREETING : null);
  const text = special ?? page?.text ?? "";
  const speakerName = !busyNote && asked ? "あなた" : tutorName;

  // 1 文字ずつ出す
  const textKey = special ? `special-${special}` : `${replyKey}-${pageIndex}`;
  const [typed, setTyped] = useState({ key: "", count: 0 });
  const instant = special !== null || page?.code || settings.typeMs === 0;
  const count = instant ? text.length : typed.key === textKey ? typed.count : 0;
  const typing = count < text.length;
  useEffect(() => {
    if (!typing) return;
    const timer = setInterval(
      () => setTyped((t) => ({ key: textKey, count: t.key === textKey ? t.count + 1 : 1 })),
      settings.typeMs,
    );
    return () => clearInterval(timer);
  }, [typing, textKey, settings.typeMs]);

  function advance() {
    if (typing) setTyped({ key: textKey, count: text.length });
    else if (hasNext) setPosition({ key: replyKey, page: pageIndex + 1 });
  }
  function back() {
    if (pageIndex > 0) setPosition({ key: replyKey, page: pageIndex - 1 });
  }

  // 読み上げ中は、声がページをまたいだときに進む（学習者がクリックで先を読んでいても、戻すのは次にまたいだとき）
  const follow = useRef<() => void>(() => {});
  const voicePage = useRef("");
  useEffect(() => {
    follow.current = () => {
      const at = voicePosition();
      if (at === null || pages.length === 0) return;
      const p = pageAt(pages, at);
      if (voicePage.current === `${replyKey}-${p}`) return;
      voicePage.current = `${replyKey}-${p}`;
      setPosition({ key: replyKey, page: p });
    };
  });
  useEffect(() => {
    if (!speaking) return;
    const timer = setInterval(() => follow.current(), 150);
    return () => clearInterval(timer);
  }, [speaking]);

  // 自動送り（読み上げていないとき）
  const autoNext = settings.auto && hasNext && !typing && !speaking && !logOpen && !settingsOpen;
  useEffect(() => {
    if (!autoNext) return;
    const timer = setTimeout(() => setPosition({ key: replyKey, page: pageIndex + 1 }), 1000 + text.length * 60);
    return () => clearTimeout(timer);
  }, [autoNext, replyKey, pageIndex, text.length]);

  useEffect(() => {
    if (!logOpen && !settingsOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== "Escape") return;
      setSettingsOpen(false);
      onLogOpenChange(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [logOpen, settingsOpen, onLogOpenChange]);

  const cut: Cut = hearing
    ? "bust-neutral"
    : busyNote || waiting
      ? "stand-think"
      : (evalCut ?? (page ? cutOf(page.text, turns.length, pageIndex, check) : "stand-neutral"));

  const menu = "rounded px-2 py-1 text-xs text-white/90 hover:bg-white/20 disabled:opacity-30";

  return (
    <div
      className="relative min-h-[300px] flex-1 overflow-hidden bg-slate-800"
      onWheel={(e) => {
        if (logOpen || settingsOpen || e.deltaY >= 0) return;
        // メッセージ枠の中をまだ上へ動かせるときは、枠のスクロールを優先する
        const box = (e.target as HTMLElement).closest("[data-message]");
        if (box && box.scrollTop > 0) return;
        onLogOpenChange(true);
      }}
    >
      <Image
        src={`/backgrounds/${backgroundImage(settings.background, hour)}.webp`}
        alt=""
        fill
        unoptimized
        loading="eager"
        className="object-cover"
      />
      {/* 絵はすべて重ねておき、1 枚だけを見せる（切り替え時に読み込みを待たない） */}
      <div role="img" aria-label={tutorName} data-cut={cut}>
        {CUTS.map((c) => (
          <Image
            key={`${personaId}-${c}`}
            src={`/characters/${personaId}/${c}.webp`}
            alt=""
            width={c.startsWith("stand") ? 848 : 1024}
            height={c.startsWith("stand") ? 1264 : 1024}
            unoptimized
            loading="eager"
            className={`absolute left-1/2 w-auto max-w-none -translate-x-1/2 transition-opacity duration-300 motion-reduce:transition-none ${
              c.startsWith("stand")
                ? "bottom-0 h-[98%]"
                : // 少し上げた分、絵の下端が見えないようにメッセージ枠の裏でぼかす
                  "bottom-[3%] h-[88%] [mask-image:linear-gradient(to_bottom,black_88%,transparent)]"
            } ${c === cut ? "opacity-100" : "opacity-0"}`}
          />
        ))}
      </div>

      <div className="absolute inset-x-0 bottom-0 z-10 mx-auto max-w-4xl px-4 pb-4">
        <div
          className="relative rounded-xl border border-white/30 text-white shadow-lg"
          style={{ backgroundColor: `rgb(15 23 42 / ${settings.boxOpacity}%)` }}
        >
          <p className="absolute -top-4 left-5 rounded-full bg-sky-700 px-4 py-1 text-sm font-semibold shadow">
            {speakerName}
          </p>
          <div
            data-message
            onClick={advance}
            className={`h-32 overflow-y-auto px-6 pt-5 ${typing || hasNext ? "cursor-pointer" : ""}`}
            style={{ fontSize: settings.textPx }}
          >
            {!special && page?.code ? (
              <pre className="overflow-x-auto font-mono text-[0.85em] leading-snug">{text}</pre>
            ) : (
              <p className="whitespace-pre-wrap break-words leading-relaxed" aria-hidden={typing}>
                {text.slice(0, count)}
              </p>
            )}
            {!special && !hasNext && !typing && reply?.status === "INTERRUPTED" && (
              <p className="text-xs text-red-300">（返答が途中で止まりました）</p>
            )}
          </div>
          <p className="sr-only" aria-live="polite">
            {special ?? (streaming ? "" : reply?.content)}
          </p>
          <div className="flex items-center gap-1 border-t border-white/15 px-3 py-1">
            <p className="min-w-0 flex-1 truncate px-2 text-xs text-white/60">
              {waiting && !busyNote
                ? `${tutorName}が考えています…`
                : reply?.sources?.length
                  ? `出典: ${reply.sources.map((s) => `[${s.rank}] ${s.filename}${s.pageNumber ? ` p.${s.pageNumber}` : ""}`).join("　")}`
                  : ""}
            </p>
            {!special && pages.length > 1 && (
              <span className="px-1 text-xs text-white/60">
                {pageIndex + 1} / {pages.length}
              </span>
            )}
            <button className={menu} onClick={back} disabled={special !== null || pageIndex === 0}>
              ◀ 戻る
            </button>
            <button className={menu} onClick={advance} disabled={special !== null || (!typing && !hasNext)}>
              次へ ▶
            </button>
            <button
              className={`${menu} ${settings.auto ? "bg-white/25" : ""}`}
              aria-pressed={settings.auto}
              onClick={() => changeSettings({ ...settings, auto: !settings.auto })}
            >
              自動
            </button>
            <button className={menu} onClick={() => onLogOpenChange(true)}>
              📜 ログ
            </button>
            <button className={menu} onClick={() => setSettingsOpen(true)}>
              ⚙ 設定
            </button>
          </div>
        </div>
      </div>

      {logOpen && (
        <ConversationLog
          turns={turns}
          tutorName={tutorName}
          settings={settings}
          target={logTarget}
          onClose={() => onLogOpenChange(false)}
        />
      )}
      {settingsOpen && (
        <StageSettingsPanel settings={settings} onChange={changeSettings} onClose={() => setSettingsOpen(false)} />
      )}
    </div>
  );
}
