// 返答の文字から、LaTeX の数式（$…$、$$…$$、\(…\)、\[…\]）を見つける

/** 独立した式。中央に大きく出す */
export const DISPLAY_MATH = /\$\$([\s\S]+?)\$\$|\\\[([\s\S]+?)\\\]/g;

// 文の中の式。「$5 と $10」や「$HOME/$USER」を式と間違えないよう、日本語を含むもの（\text{} の中は除く）、
// 端に空白があるもの、式らしい記号のない長い英単語は式とみなさない
const INLINE = /\\\((.+?)\\\)|(?<![\\$\w])\$(?![\s$])((?:\\.|[^$\n\\])+?)(?<!\s)\$(?![\w$])/g;
const JAPANESE = /[\p{sc=Hiragana}\p{sc=Katakana}\p{sc=Han}]/u;

export type MathPart = { text: string; tex: string | null; display: boolean; start: number; end: number };

function looksLikeMath(tex: string): boolean {
  const bare = tex.replace(/\\(?:text|mathrm|textbf)\{[^{}]*\}/g, "");
  return !JAPANESE.test(bare) && (/[\\^_=+*/<>(){}!-]/.test(bare) ? !/^[A-Z_]{2,}[/=]/.test(bare) : /^(?:\d+(?:\.\d+)?|\d*[A-Za-z]{1,2}'?)$/.test(bare));
}

/** 文字を、地の文と数式に分ける。つなげると元の文字に戻る */
export function splitMath(text: string): MathPart[] {
  const found: MathPart[] = [];
  for (const m of text.matchAll(DISPLAY_MATH)) {
    found.push({ text: m[0], tex: (m[1] ?? m[2]).trim(), display: true, start: m.index, end: m.index + m[0].length });
  }
  for (const m of text.matchAll(INLINE)) {
    const start = m.index;
    const tex = m[1] ?? m[2];
    if (found.some((f) => f.display && start < f.end && start + m[0].length > f.start)) continue;
    if (m[1] || looksLikeMath(tex)) found.push({ text: m[0], tex, display: false, start, end: start + m[0].length });
  }
  found.sort((a, b) => a.start - b.start);
  const out: MathPart[] = [];
  let at = 0;
  const plain = (end: number) => {
    if (end > at) out.push({ text: text.slice(at, end), tex: null, display: false, start: at, end });
  };
  for (const f of found) {
    plain(f.start);
    out.push(f);
    at = f.end;
  }
  plain(text.length);
  return out;
}

/** 位置 i が数式の中か（まだ閉じていない $$ や \[ の中も含む）。文の区切りで式を切らないため */
export function insideMath(text: string, i: number): boolean {
  const before = text.slice(0, i);
  if ((before.match(/\$\$/g)?.length ?? 0) % 2 === 1) return true;
  if (before.lastIndexOf("\\[") > before.lastIndexOf("\\]")) return true;
  return splitMath(text).some((p) => p.tex !== null && p.start < i && i < p.end);
}
