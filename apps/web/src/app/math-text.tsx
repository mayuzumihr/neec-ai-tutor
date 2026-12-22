"use client";
import "katex/dist/katex.min.css";
import { useEffect, useState } from "react";
import { splitMath } from "@/lib/math";

type Katex = typeof import("katex").default;
let loaded: Katex | null = null;

/** 数式を使うときだけ読み込む */
function useKatex(needed: boolean): Katex | null {
  const [katex, setKatex] = useState<Katex | null>(() => loaded);
  useEffect(() => {
    if (!needed || katex) return;
    let alive = true;
    import("katex")
      .then((m) => {
        loaded = m.default;
        if (alive) setKatex(() => m.default);
      })
      .catch(() => {}); // 読み込めなければ、元の書き方のまま見せる
    return () => {
      alive = false;
    };
  }, [needed, katex]);
  return katex;
}

/** LaTeX の式 1 つ。書き方が誤っていれば、元の文字を見せる */
export function Tex({ tex, display = false }: { tex: string; display?: boolean }) {
  const katex = useKatex(true);
  let html: string | null = null;
  try {
    // trust: false（既定）なので、LLM の出力にリンクや HTML の指定があっても無視される
    html = katex?.renderToString(tex, { displayMode: display, throwOnError: true, strict: "ignore", maxExpand: 200, maxSize: 20 }) ?? null;
  } catch {
    // 下で元の文字を出す
  }
  return html === null ? <code>{tex}</code> : <span dangerouslySetInnerHTML={{ __html: html }} />;
}

/** 数式の混じった文。count は、1 文字ずつ出すときに見せる文字数（式は書き終わったところで一度に出す） */
export default function MathText({ text, count = text.length }: { text: string; count?: number }) {
  return splitMath(text).map((p) =>
    p.start >= count ? null : p.tex === null ? (
      p.text.slice(0, count - p.start)
    ) : p.end <= count ? (
      <Tex key={p.start} tex={p.tex} display={p.display} />
    ) : null,
  );
}
