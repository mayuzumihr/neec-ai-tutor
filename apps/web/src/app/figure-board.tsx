"use client";
import { type CSSProperties, type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import type { HLJSApi } from "highlight.js";
import type { MermaidConfig } from "mermaid";
import { type Figure, type FigureKind, tableRows } from "@/lib/figures";
import { highlightLines, loadHighlighter } from "@/lib/highlight";
import { parsePlot, type Plot } from "@/lib/plot";
import MathText, { Tex } from "./math-text";
import PlotChart from "./plot-chart";

const ICONS: Record<FigureKind, string> = { code: "⌨", diagram: "🔀", table: "▦", math: "∑", plot: "📈", drawing: "🖼" };

/** 会話に出てきたコード・図・表を中央に大きく出す。右の列は、先生の顔の小窓と一覧 */
export default function FigureBoard({
  figures,
  current,
  textPx,
  face,
  compact,
  onPick,
  onClose,
}: {
  figures: Figure[];
  current: Figure;
  textPx: number;
  face: ReactNode;
  /** メッセージ枠が案内だけで低くなっている（スマホ）。その分、大きく出す */
  compact: boolean;
  onPick: (id: string) => void;
  onClose: () => void;
}) {
  const listRef = useRef<HTMLUListElement>(null);
  useEffect(() => {
    listRef.current?.querySelector('[aria-current="true"]')?.scrollIntoView({ block: "nearest", inline: "nearest" });
  }, [current.id]);

  return (
    // 下はメッセージ枠の高さの分を空ける（スマホの横向きは高さが足りないので、枠に重ねる）。中のスクロールで会話ログを開かない
    <div data-board className={`absolute inset-x-2 top-2 z-10 flex flex-col-reverse gap-2 md:inset-x-4 md:top-4 md:bottom-56 md:flex-row md:gap-3 [@media(max-height:480px)]:top-2 [@media(max-height:480px)]:bottom-2 [@media(max-height:480px)]:z-20 ${compact ? "bottom-36" : "bottom-52"}`} onWheel={(e) => e.stopPropagation()}>
      <section
        aria-label={current.label}
        className="flex min-h-0 min-w-0 flex-1 flex-col overflow-hidden rounded-xl bg-white shadow-lg"
      >
        <div className="flex shrink-0 items-center gap-2 border-b border-gray-200 bg-gray-50 px-3 py-1.5 text-sm md:px-4">
          <h2 className="mr-auto font-semibold text-gray-800">
            {ICONS[current.kind]} {current.label}
          </h2>
          {current.kind === "code" && <CopyButton key={current.id} text={current.body} />}
          <button onClick={onClose} className="rounded border border-gray-300 px-3 py-1.5 text-xs hover:bg-gray-100 lg:px-2 lg:py-0.5">
            閉じる
          </button>
        </div>
        <div className="min-h-0 flex-1 overflow-auto text-gray-900" tabIndex={0}>
          {current.kind === "code" && <Code body={current.body} lang={current.lang} px={textPx} />}
          {current.kind === "table" && <Table body={current.body} px={textPx} />}
          {current.kind !== "code" && current.kind !== "table" && current.open && (
            <p className="p-6 text-gray-500">描いています…</p>
          )}
          {!current.open && current.kind === "math" && (
            <div className="flex min-h-full w-max min-w-full items-center justify-center p-6" style={{ fontSize: textPx * 1.8 }}>
              <Tex key={current.id} tex={current.body} display />
            </div>
          )}
          {!current.open && current.kind === "plot" && <PlotView key={current.id} source={current.body} label={current.label} px={textPx} />}
          {!current.open && current.kind === "drawing" && <Drawing key={current.id} source={current.body} label={current.label} px={textPx} />}
          {current.kind === "diagram" && !current.open && (

            <Diagram key={current.id} source={current.body} label={current.label} px={textPx} />
          )}
        </div>
      </section>
      {/* スマホでは上の段に、一覧を横に並べ、右端に先生の顔を出す */}
      <div className="flex shrink-0 flex-row-reverse items-end gap-2 md:w-32 md:flex-col md:items-stretch md:gap-3 xl:w-44">
        <div className="w-20 shrink-0 md:w-full">{face}</div>
        <ul ref={listRef} className="flex min-h-0 min-w-0 flex-1 gap-1 overflow-x-auto md:block md:space-y-1 md:overflow-x-hidden md:overflow-y-auto" aria-label="図・コードの一覧">
          {figures.map((f) => (
            <li key={f.id} className="max-w-40 shrink-0 md:max-w-none">
              <button
                onClick={() => onPick(f.id)}
                aria-current={f.id === current.id}
                className={`w-full truncate rounded-md px-3 py-2.5 text-left md:px-2 md:py-1.5 text-xs shadow ${
                  f.id === current.id ? "bg-sky-700 font-semibold text-white" : "bg-white/85 text-gray-800 hover:bg-white"
                }`}
              >
                {ICONS[f.kind]} {f.label}
              </button>
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}

function Code({ body, lang = "", px }: { body: string; lang?: string; px: number }) {
  const [hljs, setHljs] = useState<HLJSApi | null>(null);
  useEffect(() => {
    let alive = true;
    loadHighlighter()
      .then((h) => alive && setHljs(() => h))
      .catch(() => {}); // 読み込めなければ、色なしで見せる
    return () => {
      alive = false;
    };
  }, []);
  const colored = useMemo(() => hljs && highlightLines(hljs, body, lang), [hljs, body, lang]);
  return (
    <pre className="w-max min-w-full py-3 font-mono leading-relaxed" style={{ fontSize: px }}>
      {body.split("\n").map((line, i) => (
        <div key={i} className="flex pr-6 hover:bg-sky-50">
          <span className="w-12 shrink-0 pr-4 text-right text-gray-400 select-none" aria-hidden>
            {i + 1}
          </span>
          {colored?.[i] ? <code dangerouslySetInnerHTML={{ __html: colored[i] }} /> : <code>{line || " "}</code>}
        </div>
      ))}
    </pre>
  );
}

function Table({ body, px }: { body: string; px: number }) {
  const [head, ...rows] = tableRows(body);
  const cell = "border border-gray-300 px-4 py-2 text-left align-top whitespace-pre-wrap";
  return (
    <div className="p-4">
      <table className="w-full border-collapse" style={{ fontSize: px }}>
        <thead className="bg-sky-50">
          <tr>
            {head.map((c, i) => (
              <th key={i} className={cell}>
                <MathText text={c} />
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => (
            <tr key={i}>
              {r.map((c, j) => (
                <td key={j} className={cell}>
                  <MathText text={c} />
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

const FONT = '"Hiragino Sans", "Noto Sans JP", "Noto Sans CJK JP", "Yu Gothic UI", Meiryo, sans-serif';

const MERMAID_CONFIG: MermaidConfig = {
  startOnLoad: false,
  securityLevel: "strict",
  theme: "base",
  themeVariables: {
    fontFamily: FONT,
    fontSize: "16px",
    textColor: "#1e293b",
    lineColor: "#64748b",
    primaryColor: "#f0f9ff",
    primaryTextColor: "#0f172a",
    primaryBorderColor: "#7dd3fc",
    secondaryColor: "#f1f5f9",
    tertiaryColor: "#f8fafc",
    clusterBkg: "#f8fafc",
    clusterBorder: "#cbd5e1",
    edgeLabelBackground: "#ffffff",
    noteBkgColor: "#fef9c3",
    noteBorderColor: "#facc15",
    noteTextColor: "#422006",
    actorBkg: "#e0f2fe",
    actorBorder: "#38bdf8",
    actorLineColor: "#94a3b8",
    signalColor: "#475569",
    signalTextColor: "#0f172a",
    sequenceNumberColor: "#ffffff",
    labelBoxBkgColor: "#e0e7ff",
    labelBoxBorderColor: "#818cf8",
  },
  // 幅が狭いと「ディレクト／リ」のように言葉の途中で折り返される
  flowchart: { curve: "basis", nodeSpacing: 40, rankSpacing: 50, padding: 14, wrappingWidth: 300, subGraphTitleMargin: { top: 4, bottom: 12 } },
  sequence: { mirrorActors: false, messageMargin: 40 },
};

/** フローチャートの印（先生への指示 FIGURE_NOTE の :::key など）の色 */
const MARKS = [
  "classDef key fill:#fef3c7,stroke:#f59e0b,stroke-width:3px,color:#451a03",
  "classDef data fill:#ede9fe,stroke:#a78bfa,color:#2e1065",
  "classDef ok fill:#dcfce7,stroke:#4ade80,color:#052e16",
  "classDef ng fill:#fee2e2,stroke:#f87171,color:#450a0a",
];

const DIRECTION = /^(\s*(?:flowchart|graph)\s+)(LR|RL|TB|TD|BT)\b/;

function withMarks(text: string): string {
  return /^\s*(?:flowchart|graph)\b/.test(text) ? `${text}\n${MARKS.join("\n")}` : text;
}

/** Mermaid の図。描けない書き方だったときは、元の文字をそのまま見せる */
function Diagram({ source, label, px }: { source: string; label: string; px: number }) {
  const box = useRef<HTMLDivElement>(null);
  const [state, setState] = useState<{ url: string; width: number; height: number } | "drawing" | "failed">("drawing");
  useEffect(() => {
    let alive = true;
    // 図を使うときだけ読み込む（大きいライブラリのため）
    import("mermaid")
      .then(async ({ default: mermaid }) => {
        mermaid.initialize(MERMAID_CONFIG);
        const draw = async (text: string) => (await mermaid.render(`figure-${crypto.randomUUID()}`, text)).svg;
        // シーケンス図の名前は " で囲むと、そのまま表示されてしまう
        // actor（人の絵）は、2 行の名前が絵に重なるので participant（箱）にする
        const text = withMarks(
          source.replace(/^(\s*(?:participant|actor)\s+\S+\s+as\s+)"(.*)"\s*$/gm, "$1$2").replace(/^(\s*)actor(\s)/gm, "$1participant$2"),
        );
        let svg = await draw(text);
        // フローチャートは縦と横の両方で描き、今の枠に大きく収まる方を使う
        const turned = text.replace(DIRECTION, (_, head: string, dir: string) => head + (/LR|RL/.test(dir) ? "TB" : "LR"));
        if (turned !== text && box.current) {
          const { clientWidth, clientHeight } = box.current;
          const fit = (s: string) => Math.min(clientWidth / sizeOf(s).width, clientHeight / sizeOf(s).height);
          const other = await draw(turned).catch(() => svg);
          if (fit(other) > fit(svg) * 1.1) svg = other;
        }
        // LLM の出力から作った SVG なので、ページに直接埋め込まず画像として出す（中のスクリプトは動かない）
        if (alive) setState({ url: `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`, ...sizeOf(svg) });
      })
      .catch(() => alive && setState("failed"));
    return () => {
      alive = false;
    };
  }, [source]);

  if (state === "drawing") {
    return (
      <div ref={box} className="h-full p-6 text-gray-500">
        図を描いています…
      </div>
    );
  }
  if (state === "failed") {
    return <Failed source={source} px={px} />;
  }
  return <Picture {...state} label={label} />;
}

function Failed({ source, px }: { source: string; px: number }) {
  return (
    <>
      <p className="px-4 pt-3 text-sm text-amber-700">図にできなかったので、元の書き方のまま表示しています。</p>
      <Code body={source} px={px} />
    </>
  );
}

/** 絵を枠いっぱいに出す。「拡大」で元の大きさより大きくする */
function Picture({ url, width, height, label }: { url: string; width: number; height: number; label: string }) {
  const [large, setLarge] = useState(false);
  // スマホでは、字が読めなくなるまでは縮めない（はみ出した分は指で動かして見る）
  const least = { "--w": `${width * 0.8}px`, "--h": `${height * 0.8}px` } as CSSProperties;
  return (
    <>
      {/* 高さ 0 で置き、図をスクロールしても右上に残す */}
      <div className="sticky top-0 left-0 z-10 flex h-0 justify-end">
        <button
          onClick={() => setLarge(!large)}
          aria-pressed={large}
          className="m-2 h-fit rounded border border-gray-300 bg-white/90 px-3 py-1.5 text-xs hover:bg-gray-100 lg:px-2 lg:py-0.5"
        >
          {large ? "全体を見る" : "拡大"}
        </button>
      </div>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img
        src={url}
        alt={label}
        style={large ? { width: width * 1.25, height: height * 1.25 } : least}
        className={
          large
            ? "mx-auto max-w-none p-4"
            : "h-full w-full object-contain p-2 max-md:min-h-(--h) max-md:min-w-(--w) md:p-4 [@media(max-height:480px)]:min-h-(--h)"
        }
      />
    </>
  );
}

/** 先生が書いた SVG。ページに直接埋め込まず画像として出すので、中のスクリプトや外部の読み込みは動かない */
function Drawing({ source, label, px }: { source: string; label: string; px: number }) {
  const [state, setState] = useState<{ url: string; width: number; height: number } | "drawing" | "failed">("drawing");
  useEffect(() => {
    let alive = true;
    fitDrawing(source)
      .then((s) => alive && setState(s))
      .catch(() => alive && setState("failed"));
    return () => {
      alive = false;
    };
  }, [source]);
  if (state === "drawing") return <p className="p-6 text-gray-500">描いています…</p>;
  if (state === "failed") return <Failed source={source} px={px} />;
  return <Picture {...state} label={label} />;
}

/** 絵の範囲（viewBox）を直す。LLM は位置の計算を誤り、端がはみ出して切れることがあるので、実際に描かれた範囲まで広げる */
async function fitDrawing(source: string): Promise<{ url: string; width: number; height: number }> {
  const text = /<svg[^>]*\sxmlns=/.test(source) ? source : source.replace(/<svg/, '<svg xmlns="http://www.w3.org/2000/svg"');
  const doc = new DOMParser().parseFromString(text, "image/svg+xml");
  const svg = doc.documentElement;
  if (doc.querySelector("parsererror") || svg.localName !== "svg") throw new Error("SVG として読めません");
  doc.querySelectorAll("script, style, foreignObject, image, iframe, a").forEach((e) => e.remove());
  const given = svg.getAttribute("viewBox")?.trim().split(/[ ,]+/).map(Number) ?? [];
  let [x, y, width, height] =
    given.length === 4 && given.every(Number.isFinite) && given[2] > 0 && given[3] > 0
      ? given
      : [0, 0, parseFloat(svg.getAttribute("width") ?? "") || 800, parseFloat(svg.getAttribute("height") ?? "") || 450];
  if (!svg.hasAttribute("font-family")) svg.setAttribute("font-family", FONT);
  const apply = () => {
    svg.setAttribute("viewBox", `${x} ${y} ${width} ${height}`);
    svg.setAttribute("width", String(width));
    svg.setAttribute("height", String(height));
  };
  apply();
  const drawn = await measure(new XMLSerializer().serializeToString(svg));
  if (drawn) {
    // 広げすぎると小さくなるので、元の大きさの半分まで
    const left = Math.max(Math.min(x, drawn.x - 8), x - width / 2);
    const top = Math.max(Math.min(y, drawn.y - 8), y - height / 2);
    width = Math.min(Math.max(x + width, drawn.x + drawn.width + 8), x + width * 1.5) - left;
    height = Math.min(Math.max(y + height, drawn.y + drawn.height + 8), y + height * 1.5) - top;
    [x, y] = [left, top];
    apply();
  }
  return { url: `data:image/svg+xml;charset=utf-8,${encodeURIComponent(new XMLSerializer().serializeToString(svg))}`, width, height };
}

/** 描かれる範囲を測る。スクリプトも通信も動かない、見えない枠（sandbox と CSP）の中で行う */
function measure(svg: string): Promise<{ x: number; y: number; width: number; height: number } | null> {
  return new Promise((resolve) => {
    const frame = document.createElement("iframe");
    frame.setAttribute("sandbox", "allow-same-origin"); // allow-scripts は付けない
    frame.setAttribute("aria-hidden", "true");
    frame.tabIndex = -1;
    frame.style.cssText = "position:fixed;left:-9999px;top:0;width:800px;height:600px;border:0;visibility:hidden";
    const finish = (box: DOMRect | null) => {
      clearTimeout(timer);
      frame.remove();
      resolve(box && box.width > 0 && box.height > 0 ? { x: box.x, y: box.y, width: box.width, height: box.height } : null);
    };
    const timer = setTimeout(() => finish(null), 2000);
    frame.onload = () => {
      try {
        finish(frame.contentDocument?.querySelector("svg")?.getBBox() ?? null);
      } catch {
        finish(null);
      }
    };
    frame.srcdoc = `<!doctype html><meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'">${svg}`;
    document.body.append(frame);
  });
}

function PlotView({ source, label, px }: { source: string; label: string; px: number }) {
  let plot: Plot | null = null;
  try {
    plot = parsePlot(source);
  } catch {
    // 書き方が誤っていれば、元の文字を見せる
  }
  return plot ? <PlotChart plot={plot} label={label} /> : <Failed source={source} px={px} />;
}

/** SVG の元の大きさ */
function sizeOf(svg: string): { width: number; height: number } {
  const box = svg.match(/viewBox="[-\d.]+[ ,]+[-\d.]+[ ,]+([\d.]+)[ ,]+([\d.]+)"/);
  return box ? { width: Number(box[1]), height: Number(box[2]) } : { width: 0, height: 0 };
}

function CopyButton({ text }: { text: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <button
      onClick={() => void navigator.clipboard.writeText(text).then(() => setCopied(true))}
      className="rounded border border-gray-300 px-3 py-1.5 text-xs hover:bg-gray-100 lg:px-2 lg:py-0.5"
    >
      {copied ? "コピーしました" : "コピー"}
    </button>
  );
}
