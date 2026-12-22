// 先生の返答（Markdown）から、画面に大きく出すもの（コード・図・表）を取り出す

import { DISPLAY_MATH } from "./math";

/** math: LaTeX の式 / plot: 関数のグラフ / drawing: SVG の絵 */
export type FigureKind = "code" | "diagram" | "table" | "math" | "plot" | "drawing";

const FENCES: Record<string, FigureKind> = { mermaid: "diagram", math: "math", latex: "math", tex: "math", katex: "math", plot: "plot", svg: "drawing" };

/** 返答の一部分。text は地の文、それ以外は大きく出すもの。start から end が元の文字の範囲 */
export type Block = {
  kind: "text" | FigureKind;
  /** コードの言語名（```python の python） */
  lang: string;
  body: string;
  start: number;
  end: number;
  /** まだ書いている途中（閉じていないコードブロック） */
  open: boolean;
};

const TABLE = /(?:^|(?<=\n))[ \t]*\|.*\|[ \t]*\n[ \t]*\|[ \t]*:?-{3,}[^\n]*(?:\n[ \t]*\|.*\|[ \t]*(?=\n|$))*/g;

export function splitBlocks(content: string): Block[] {
  const blocks: Block[] = [];
  const parts = content.split("```");
  let offset = 0;
  parts.forEach((part, i) => {
    const start = offset;
    const end = start + part.length;
    offset = end + 3;
    if (i % 2 === 1) {
      const newline = part.indexOf("\n");
      const lang = (newline < 0 ? part : part.slice(0, newline)).trim().toLowerCase();
      const body = newline < 0 ? "" : part.slice(newline + 1).trimEnd();
      blocks.push({ kind: Object.hasOwn(FENCES, lang) ? FENCES[lang] : "code", lang, body, start, end, open: i === parts.length - 1 });
      return;
    }
    let from = 0;
    const text = (to: number) => {
      if (to > from) {
        blocks.push({ kind: "text", lang: "", body: part.slice(from, to), start: start + from, end: start + to, open: false });
      }
    };
    const found = [
      ...Array.from(part.matchAll(TABLE), (m) => ({ kind: "table" as const, body: m[0].trim(), at: m.index, to: m.index + m[0].length })),
      ...Array.from(part.matchAll(DISPLAY_MATH), (m) => ({ kind: "math" as const, body: (m[1] ?? m[2]).trim(), at: m.index, to: m.index + m[0].length })),
    ].sort((a, b) => a.at - b.at);
    for (const f of found) {
      if (f.at < from) continue; // 表の中の式など、重なったものは先に始まる方だけ
      text(f.at);
      from = f.to;
      blocks.push({ kind: f.kind, lang: "", body: f.body, start: start + f.at, end: start + f.to, open: false });
    }
    // 書いている途中の式（閉じていない $$）は、記号のまま見せない
    const opening = i === parts.length - 1 ? part.slice(from).search(/\$\$|\\\[/) : -1;
    if (opening >= 0) {
      const at = from + opening;
      text(at);
      blocks.push({ kind: "math", lang: "", body: part.slice(at + 2).trim(), start: start + at, end, open: true });
      return;
    }
    text(part.length);
  });
  return blocks;
}

export type Figure = { id: string; kind: FigureKind; lang: string; body: string; label: string; open: boolean };

const LANG_NAMES: Record<string, string> = {
  js: "JavaScript",
  javascript: "JavaScript",
  ts: "TypeScript",
  typescript: "TypeScript",
  py: "Python",
  python: "Python",
  java: "Java",
  sql: "SQL",
  html: "HTML",
  css: "CSS",
  json: "JSON",
  yaml: "YAML",
  bash: "コマンド",
  sh: "コマンド",
  shell: "コマンド",
  text: "テキスト",
};

export const KIND_NAMES: Record<FigureKind, string> = {
  code: "コード",
  diagram: "図",
  table: "表",
  math: "数式",
  plot: "グラフ",
  drawing: "絵",
};

/** 会話に出てきたコード・図・表の一覧（古い順）。turn は会話の中で何番目の発話か */
export function figuresOf(turns: { role: string; content: string }[]): Figure[] {
  const counts: Record<FigureKind, number> = { code: 0, diagram: 0, table: 0, math: 0, plot: 0, drawing: 0 };
  return turns.flatMap((t, turn) =>
    t.role !== "ASSISTANT"
      ? []
      : splitBlocks(t.content).flatMap((b) => {
          if (b.kind === "text" || !b.body) return [];
          const n = ++counts[b.kind];
          const name = b.kind === "code" ? (LANG_NAMES[b.lang] ?? (b.lang || KIND_NAMES.code)) : KIND_NAMES[b.kind];
          const label = `${name} ${n}`;
          return [{ id: figureId(turn, b.start), kind: b.kind, lang: b.lang, body: b.body, label, open: b.open }];
        }),
  );
}

export function figureId(turn: number, start: number): string {
  return `${turn}-${start}`;
}

/** 表を行と列に分ける。区切り線（|---|）の行は除く */
export function tableRows(body: string): string[][] {
  return body
    .split("\n")
    .filter((_, i) => i !== 1)
    .map((line) =>
      line
        .trim()
        .replace(/^\||\|$/g, "")
        .split(/(?<!\\)\|/)
        .map((c) => c.replace(/\\\|/g, "|").replace(/\*\*|`/g, "").replace(/<br\s*\/?>/gi, "\n").trim()),
    );
}
