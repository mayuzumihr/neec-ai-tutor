"use client";
import { useEffect, useRef } from "react";
import type { StageSettings } from "@/lib/stage-settings";
import type { Turn } from "./chat";
import MathText from "./math-text";
import { stageLabel } from "./study-panel";

/** 会話ログ。中央の画面に重ねて出す。一番下でさらに下へスクロールすると閉じる */
export default function ConversationLog({
  turns,
  tutorName,
  settings,
  target,
  onClose,
}: {
  turns: Turn[];
  tutorName: string;
  settings: StageSettings;
  /** 移動して強調する発話（評価の根拠を確かめるため） */
  target: { id: number } | null;
  onClose: () => void;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const settledAt = useRef(0); // 開いた直後の、行き過ぎたスクロールでは閉じない

  useEffect(() => {
    settledAt.current = performance.now() + 400;
    ref.current?.focus();
  }, []);

  useEffect(() => {
    const el = ref.current;
    if (el && !target) el.scrollTop = el.scrollHeight;
  }, [turns.length, target]);

  useEffect(() => {
    const el = target && document.getElementById(`turn-${target.id}`);
    if (!el) return;
    el.scrollIntoView({ block: "center" });
    el.classList.add("ring-2", "ring-amber-400");
    const timer = setTimeout(() => el.classList.remove("ring-2", "ring-amber-400"), 2500);
    return () => clearTimeout(timer);
  }, [target]);

  return (
    <div className="absolute inset-0 z-20 flex flex-col bg-slate-950/95 text-white" role="dialog" aria-label="会話ログ">
      <div className="flex shrink-0 items-center justify-between border-b border-white/20 px-3 py-2 lg:px-6">
        <h2 className="text-sm font-semibold">会話ログ</h2>
        <button onClick={onClose} className="rounded border border-white/40 px-3 py-2 text-xs lg:py-1 hover:bg-white/15">
          閉じる
        </button>
      </div>
      <div
        ref={ref}
        tabIndex={-1}
        className="min-h-0 flex-1 space-y-4 overflow-y-auto overscroll-contain px-3 py-4 lg:px-6 outline-none"
        style={{ fontSize: settings.logTextPx }}
        onWheel={(e) => {
          const el = e.currentTarget;
          const atBottom = el.scrollTop + el.clientHeight >= el.scrollHeight - 2;
          if (e.deltaY > 0 && atBottom && performance.now() > settledAt.current) onClose();
        }}
      >
        {turns.length === 0 && <p className="text-white/70">まだ会話がありません。</p>}
        {turns.map((t, i) => (
          <div
            key={t.id ?? `pending-${i}`}
            id={t.id ? `turn-${t.id}` : undefined}
            className={`rounded-lg border-l-4 px-4 py-2 ${
              t.role === "USER" ? "border-amber-300 bg-white/10" : "border-sky-300 bg-white/5"
            }`}
          >
            <p className={`mb-1 text-xs font-semibold ${t.role === "USER" ? "text-amber-200" : "text-sky-200"}`}>
              {t.role === "USER" ? "あなた" : tutorName}
              {t.id && t.role === "USER" && (
                <span className="ml-2 font-normal text-white/60">
                  回答 #{t.id}
                  {t.stage ? `（${stageLabel(t.stage)}）` : ""}
                </span>
              )}
            </p>
            <p className="whitespace-pre-wrap break-words leading-relaxed">
              {t.content ? <MathText text={t.content} /> : (t.status === "STREAMING" ? "…" : "")}
            </p>
            {settings.logSources && t.sources && t.sources.length > 0 && (
              <p className="mt-2 border-t border-white/15 pt-1 text-xs text-white/60">
                出典:{" "}
                {t.sources.map((s) => (
                  <span key={s.rank} className="mr-2">
                    [{s.rank}] {s.filename}
                    {s.pageNumber ? ` p.${s.pageNumber}` : ""}
                    {s.materialId === null ? "（削除済み）" : ""}
                  </span>
                ))}
              </p>
            )}
            {t.status === "INTERRUPTED" && <p className="mt-1 text-xs text-red-300">（返答が途中で止まりました）</p>}
          </div>
        ))}
      </div>
    </div>
  );
}
