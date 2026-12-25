"use client";
import Image from "next/image";
import { useEffect, useRef, useState } from "react";
import { figureId, figuresOf, KIND_NAMES } from "@/lib/figures";
import { CUTS, type Cut, cutOf, faceOf, pageAt, paginate, waitingCut } from "@/lib/scene";
import { backgroundImage, loadStageSettings, saveStageSettings, type StageSettings } from "@/lib/stage-settings";
import type { Turn } from "./chat";
import ConversationLog from "./conversation-log";
import FigureBoard from "./figure-board";
import MathText from "./math-text";
import StageSettingsPanel from "./stage-settings-panel";

const WAITING_CUT_MS = 3500; // 返答を待つ間、この時間ごとに絵を替える
const GREETING = "学びたいことや、分からないことを話しかけてください。";

/**
 * 中央の画面。背景の前に先生が立ち、返答を下のメッセージ枠に 1 ページずつ出す。
 * コード・図・表は中央に大きく出し、その間、先生は右上の小窓に顔だけを出す。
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

  // コード・図・表。返答の中で出てきたら自動で開き、次の返答で閉じる。「図・コード」で開いたら閉じるまで開いておく
  const figures = figuresOf(turns);
  // 直前のセリフと同時に見せる（読み上げは図などを飛ばして進むので、図のページで止まらない）
  const isFigure = (i: number) => i >= 0 && i < pages.length && pages[i].kind !== "text";
  const shownFigure = pages.slice(0, pageIndex + (isFigure(pageIndex + 1) ? 2 : 1)).findLast((p) => p.kind !== "text");
  const autoFigure = shownFigure ? figureId(turns.length - 1, shownFigure.start) : null;
  const [boardPinned, setBoardPinned] = useState(false);
  const [boardClosed, setBoardClosed] = useState("");
  const [picked, setPicked] = useState<{ auto: string | null; id: string } | null>(null);
  const boardOpen =
    figures.length > 0 && (boardPinned || (settings.autoBoard && autoFigure !== null && boardClosed !== replyKey));
  // 選んだものを見せる。返答が次のコード・図・表へ進んだら、そちらを見せる
  const figureKey = `${conversationId}/${autoFigure}`;
  const wanted = picked?.auto === figureKey ? picked.id : autoFigure;
  const figure = figures.find((f) => f.id === wanted) ?? figures.at(-1);
  // 大きく出していれば、セリフと同時に見せた図などのページは飛ばす
  const nextPage = pageIndex + (boardOpen && page?.kind === "text" && isFigure(pageIndex + 1) ? 2 : 1);
  const prevPage = pageIndex - (boardOpen && isFigure(pageIndex - 1) && pages[pageIndex - 2]?.kind === "text" ? 2 : 1);
  const hasNext = nextPage < pages.length;
  function closeBoard() {
    setBoardPinned(false);
    setBoardClosed(replyKey);
  }

  const swipe = useRef<{ x: number; y: number } | null>(null);

  const special = busyNote ?? (waiting ? (asked ?? "…") : !reply ? GREETING : null);
  const figureName = !page || page.kind === "text" ? "" : KIND_NAMES[page.kind];
  // 大きく出しているとき（図と表は、枠では読めないのでいつも）は、枠には案内だけを出す
  const guide =
    !figureName || (page?.kind === "code" && !boardOpen)
      ? null
      : boardOpen
        ? `（${figureName}を見てください）`
        : `（${figureName}があります。下の「🖼」で見られます）`;
  const text = special ?? guide ?? page?.text ?? "";
  const speakerName = !busyNote && asked ? "あなた" : tutorName;

  // 1 文字ずつ出す
  const textKey = special ? `special-${special}` : `${replyKey}-${pageIndex}`;
  const [typed, setTyped] = useState({ key: "", count: 0 });
  const instant = special !== null || (page && page.kind !== "text") || settings.typeMs === 0;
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
    else if (hasNext) setPosition({ key: replyKey, page: nextPage });
  }
  function back() {
    if (pageIndex > 0) setPosition({ key: replyKey, page: prevPage });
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
    const timer = setTimeout(() => setPosition({ key: replyKey, page: nextPage }), 1000 + text.length * 60);
    return () => clearTimeout(timer);
  }, [autoNext, replyKey, nextPage, text.length]);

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

  // 返答・評価を待つ間は、考える・メモを取るなどの絵を順に見せる
  const thinking = !hearing && (busyNote !== null || waiting);
  const [waitStep, setWaitStep] = useState(0);
  useEffect(() => {
    if (!thinking) return;
    const timer = setInterval(() => setWaitStep((n) => n + 1), WAITING_CUT_MS);
    return () => {
      clearInterval(timer);
      setWaitStep(0);
    };
  }, [thinking]);

  const cut: Cut = hearing
    ? "bust-neutral"
    : thinking
      ? waitingCut(turns.length, waitStep)
      : (evalCut ?? (page ? cutOf(page.kind === "text" ? page.text : "", turns.length, pageIndex, check) : "stand-neutral"));

  // スマホでは絵文字・記号だけにして、指で押せる大きさにする
  const menu =
    "min-w-9 shrink-0 rounded px-2.5 py-2.5 text-xs text-white/90 hover:bg-white/20 disabled:opacity-30 md:min-w-0 md:px-2 md:pointer-fine:py-1";
  const wide = "hidden md:inline";

  return (
    <div
      className="relative min-h-[260px] flex-1 overflow-hidden bg-slate-800 lg:min-h-[300px]"
      // スマホでは、指で下へなぞると会話ログを開く（マウスの上スクロールと同じ）
      onTouchStart={(e) => {
        const box = (e.target as HTMLElement).closest("[data-message], [data-board]");
        const t = e.touches[0];
        swipe.current = logOpen || settingsOpen || box ? null : { x: t.clientX, y: t.clientY };
      }}
      onTouchEnd={(e) => {
        const from = swipe.current;
        swipe.current = null;
        const t = e.changedTouches[0];
        if (from && t.clientY - from.y > 60 && t.clientY - from.y > 2 * Math.abs(t.clientX - from.x)) {
          onLogOpenChange(true);
        }
      }}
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
            } ${c === cut && !boardOpen ? "opacity-100" : "opacity-0"}`}
          />
        ))}
      </div>

      {boardOpen && figure && (
        <FigureBoard
          figures={figures}
          current={figure}
          textPx={settings.textPx}
          compact={guide !== null && !special}
          onPick={(id) => setPicked({ auto: figureKey, id })}
          onClose={closeBoard}
          face={
            <div className="relative aspect-square w-full shrink-0 overflow-hidden rounded-xl border-2 border-white/70 bg-gradient-to-b from-sky-100 to-indigo-200 shadow-lg">
              {CUTS.filter((c) => c.startsWith("bust")).map((c) => (
                <Image
                  key={`${personaId}-${c}`}
                  src={`/characters/${personaId}/${c}.webp`}
                  alt=""
                  width={1024}
                  height={1024}
                  unoptimized
                  loading="eager"
                  className={`absolute inset-0 h-full w-full origin-top scale-[1.45] transition-opacity duration-300 motion-reduce:transition-none ${
                    c === faceOf(cut) ? "opacity-100" : "opacity-0"
                  }`}
                />
              ))}
            </div>
          }
        />
      )}

      <div className="absolute inset-x-0 bottom-0 z-10 mx-auto max-w-4xl px-2 pb-2 md:px-4 md:pb-4">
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
            className={`${boardOpen && guide && !special ? "h-16 md:h-32" : "h-32"} overflow-y-auto overscroll-contain px-4 pt-5 [@media(max-height:480px)]:h-20 md:px-6 ${typing || hasNext ? "cursor-pointer" : ""}`}
            style={{ fontSize: settings.textPx }}
          >
            {!special && !guide && page?.kind === "code" ? (
              <pre className="overflow-x-auto font-mono text-[0.85em] leading-snug">{text}</pre>
            ) : (
              <p className="whitespace-pre-wrap break-words leading-relaxed" aria-hidden={typing}>
                <MathText text={text} count={count} />
              </p>
            )}
            {!special && !hasNext && !typing && reply?.status === "INTERRUPTED" && (
              <p className="text-xs text-red-300">（返答が途中で止まりました）</p>
            )}
          </div>
          <p className="sr-only" aria-live="polite">
            {special ?? (streaming ? "" : reply?.content)}
          </p>
          <div className="flex flex-wrap items-center border-t border-white/15 px-1 md:flex-nowrap md:gap-1 md:px-3 md:py-1">
            {/* スマホでは、出典などを 1 段上に出す（なければ段ごと出さない） */}
            <p className="w-full min-w-0 truncate px-3 pt-1 text-xs text-white/60 empty:hidden md:w-auto md:flex-1 md:px-2 md:pt-0 md:empty:block">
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
            <button className={menu} aria-label="前のページへ戻る" onClick={back} disabled={special !== null || pageIndex === 0}>
              ◀<span className={wide}> 戻る</span>
            </button>
            <button className={menu} aria-label="次へ" onClick={advance} disabled={special !== null || (!typing && !hasNext)}>
              <span className={wide}>次へ </span>▶
            </button>
            <button
              className={`${menu} ${settings.auto ? "bg-white/25" : ""}`}
              aria-pressed={settings.auto}
              onClick={() => changeSettings({ ...settings, auto: !settings.auto })}
            >
              自動
            </button>
            <button className={`${menu} ml-auto md:ml-0`} aria-label="会話ログ" onClick={() => onLogOpenChange(true)}>
              📜<span className={wide}> ログ</span>
            </button>
            <button
              className={`${menu} ${boardOpen ? "bg-white/25" : ""}`}
              aria-pressed={boardOpen}
              disabled={figures.length === 0}
              aria-label={`図・コード（${figures.length}）`}
              title="会話に出てきた図・コード・表を大きく表示する"
              onClick={() => (boardOpen ? closeBoard() : setBoardPinned(true))}
            >
              🖼<span className={wide}> 図・コード</span>
              {figures.length > 0 ? `（${figures.length}）` : ""}
            </button>
            <button className={menu} aria-label="設定" onClick={() => setSettingsOpen(true)}>
              ⚙<span className={wide}> 設定</span>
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
