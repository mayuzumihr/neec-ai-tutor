// 先生の返答を、画面下のメッセージ枠に出す「ページ」に分け、ページの内容から絵を選ぶ（見た目だけ。評価には関係しない）
import { type Block, splitBlocks } from "./figures";
import { ENCOURAGE, PRAISE } from "./mood";

/** 絵の種類。public/characters/<先生の id>/<名前>.webp と同じ。stand は立ち絵（ポーズ違い）、bust はバストアップ（表情違い） */
export const CUTS = [
  "stand-neutral",
  "stand-explain",
  "stand-point",
  "stand-think",
  "stand-praise",
  "stand-encourage",
  "bust-neutral",
  "bust-explain",
  "bust-question",
  "bust-serious",
  "bust-praise",
  "bust-encourage",
  "bust-surprise",
  // 返答を待つ間だけに使う
  "stand-note",
  "stand-recall",
  "bust-think",
  "bust-ponder",
] as const;
export type Cut = (typeof CUTS)[number];

/** text は start から end までの文字。kind が text 以外なら、コード・図・表 */
export type Page = { text: string; start: number; end: number; kind: Block["kind"] };

const PAGE_CHARS = 60; // 1 ページの目安（文の途中では分けない）。長くすると絵が変わりにくくなる
// 文の中の式（$n!$ など）は途中で切らない
const SENTENCE = /(?:\$[^$\n]+\$|[^。！？!?\n])*(?:[。！？!?]+[」』）)]*|\n|$)/g;

/** 文の区切りでページに分ける。コード・図・表は 1 つで 1 ページ。返答が伸びても、最後のページ以外は変わらない */
export function paginate(content: string): Page[] {
  const pages: Page[] = [];
  for (const b of splitBlocks(content)) {
    if (b.kind !== "text") {
      if (b.body) pages.push({ text: b.body, start: b.start, end: b.end, kind: b.kind });
      continue;
    }
    const part = b.body;
    let from = 0;
    let to = 0;
    const close = () => {
      const text = plain(part.slice(from, to));
      if (text) pages.push({ text, start: b.start + from, end: b.start + to, kind: "text" });
      from = to;
    };
    for (const m of part.matchAll(SENTENCE)) {
      if (!m[0]) continue;
      if (part.slice(from, to).trim() && to - from + m[0].length > PAGE_CHARS) close();
      to = m.index + m[0].length;
    }
    close();
  }
  return pages;
}

/** 読み上げの位置（文字数）にあたるページ */
export function pageAt(pages: Page[], position: number): number {
  return Math.max(
    0,
    pages.findLastIndex((p) => p.start <= position),
  );
}

/** Markdown の記号を、枠で読みやすい形に直す */
function plain(text: string): string {
  return text
    .replace(/\*\*|`/g, "")
    .replace(/^#{1,6}\s+/gm, "")
    .replace(/^(\s*)[*-]\s+/gm, "$1・")
    .replace(/\n{2,}/g, "\n")
    .trim();
}

const GREETING = /^(こんにちは|こんばんは|おはよう|はじめまして|お疲れ(さま|様))/;
const QUESTION = /([？?]|(です|ます|でしょう)か。|かな。)$/;
const REQUEST = /(てください|てみましょう)。$/;
const SURPRISE = /なんと|実は|びっくり|驚|意外/;
const SERIOUS = /注意|気をつけ|重要|大切|大事|必ず|ただし|落とし穴|間違えやすい/;

/** ページの内容から絵を選ぶ。turn と page は、同じ種類の内容が続いたときに絵を変えるため */
export function cutOf(text: string, turn: number, page: number, check: boolean): Cut {
  const n = turn + page;
  // 確認の段階では、正誤を伝えたように見える絵を使わない
  if (!check) {
    if (ENCOURAGE.test(text)) return n % 2 ? "stand-encourage" : "bust-encourage";
    if (PRAISE.test(text)) return n % 2 ? "stand-praise" : "bust-praise";
  }
  if (GREETING.test(text)) return "stand-neutral";
  if (QUESTION.test(text)) return "bust-question";
  if (!check && SURPRISE.test(text)) return "bust-surprise";
  if (SERIOUS.test(text)) return "bust-serious";
  if (REQUEST.test(text)) return "bust-question";
  return (["stand-explain", "stand-point", "bust-explain"] as const)[n % 3];
}

/** 返答を待つ間の絵。確認の段階でも使うので、正誤の反応に見えるものは入れない */
const WAITING = ["stand-think", "bust-think", "stand-note", "bust-ponder", "stand-recall"] as const satisfies readonly Cut[];

/** 待っている間の絵を選ぶ。返答ごとに違う絵から始め、step（待ちが長いと増える）で次へ替える */
export function waitingCut(turn: number, step: number): Cut {
  // 1 往復で turn は 2 増える。種類の数（5）と互いに素なので、続けて同じ絵から始まらない
  return WAITING[(turn + step) % WAITING.length];
}

/** 小窓に出す顔。立ち絵の絵を、近い表情のバストアップに置き換える */
export function faceOf(cut: Cut): Cut {
  if (cut === "stand-point") return "bust-explain";
  if (cut === "stand-think" || cut === "stand-recall") return "bust-think";
  if (cut === "stand-note") return "bust-ponder";
  return cut.replace("stand-", "bust-") as Cut;
}
