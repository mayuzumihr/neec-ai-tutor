// 先生の返答（Markdown）から、画面に大きく出すもの（コード・図・表）を取り出す

export type FigureKind = "code" | "diagram" | "table";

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
      blocks.push({ kind: lang === "mermaid" ? "diagram" : "code", lang, body, start, end, open: i === parts.length - 1 });
      return;
    }
    let from = 0;
    const text = (to: number) => {
      if (to > from) {
        blocks.push({ kind: "text", lang: "", body: part.slice(from, to), start: start + from, end: start + to, open: false });
      }
    };
    for (const m of part.matchAll(TABLE)) {
      text(m.index);
      from = m.index + m[0].length;
      blocks.push({ kind: "table", lang: "", body: m[0].trim(), start: start + m.index, end: start + from, open: false });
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

/** 会話に出てきたコード・図・表の一覧（古い順）。turn は会話の中で何番目の発話か */
export function figuresOf(turns: { role: string; content: string }[]): Figure[] {
  const counts = { code: 0, diagram: 0, table: 0 };
  return turns.flatMap((t, turn) =>
    t.role !== "ASSISTANT"
      ? []
      : splitBlocks(t.content).flatMap((b) => {
          if (b.kind === "text" || !b.body) return [];
          const n = ++counts[b.kind];
          const label =
            b.kind === "diagram" ? `図 ${n}` : b.kind === "table" ? `表 ${n}` : `${LANG_NAMES[b.lang] ?? (b.lang || "コード")} ${n}`;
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
