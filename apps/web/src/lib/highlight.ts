import type { HLJSApi } from "highlight.js";

/** 色分けの部品。コードを見せるときだけ読み込む */
export async function loadHighlighter(): Promise<HLJSApi> {
  const [{ default: hljs }, { default: dockerfile }, { default: powershell }] = await Promise.all([
    import("highlight.js/lib/common"),
    import("highlight.js/lib/languages/dockerfile"),
    import("highlight.js/lib/languages/powershell"),
  ]);
  hljs.registerLanguage("dockerfile", dockerfile);
  hljs.registerLanguage("powershell", powershell);
  return hljs;
}

/**
 * 1 行ずつの HTML にする（行番号を付けて並べるため）。言語が分からなければ null（推測は外れやすいのでしない）。
 * コードの中の < などは highlight.js が文字に直すので、LLM の出力でもタグとしては働かない
 */
export function highlightLines(hljs: HLJSApi, code: string, lang: string): string[] | null {
  if (!lang || !hljs.getLanguage(lang)) return null;
  const html = hljs.highlight(code, { language: lang, ignoreIllegals: true }).value;
  // 複数行のコメントや文字列は、行の終わりで閉じて次の行で開き直す
  const open: string[] = [];
  return html.split("\n").map((line) => {
    const before = open.join("");
    for (const tag of line.match(/<span[^>]*>|<\/span>/g) ?? []) {
      if (tag === "</span>") open.pop();
      else open.push(tag);
    }
    return before + line + "</span>".repeat(open.length);
  });
}
