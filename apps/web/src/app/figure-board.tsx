"use client";
import { type CSSProperties, type ReactNode, useEffect, useRef, useState } from "react";
import type { MermaidConfig } from "mermaid";
import { type Figure, tableRows } from "@/lib/figures";

const ICONS = { code: "⌨", diagram: "🔀", table: "▦" } as const;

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
          {current.kind === "code" && <Code body={current.body} px={textPx} />}
          {current.kind === "table" && <Table body={current.body} px={textPx} />}
          {current.kind === "diagram" &&
            (current.open ? (
              <p className="p-6 text-gray-500">図を描いています…</p>
            ) : (
              <Diagram key={current.id} source={current.body} label={current.label} px={textPx} />
            ))}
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

function Code({ body, px }: { body: string; px: number }) {
  return (
    <pre className="w-max min-w-full py-3 font-mono leading-relaxed" style={{ fontSize: px }}>
      {body.split("\n").map((line, i) => (
        <div key={i} className="flex pr-6 hover:bg-sky-50">
          <span className="w-12 shrink-0 pr-4 text-right text-gray-400 select-none" aria-hidden>
            {i + 1}
          </span>
          <code>{line || " "}</code>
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
                {c}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => (
            <tr key={i}>
              {r.map((c, j) => (
                <td key={j} className={cell}>
                  {c}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

const MERMAID_CONFIG: MermaidConfig = {
  startOnLoad: false,
  securityLevel: "strict",
  theme: "base",
  themeVariables: {
    fontFamily: '"Hiragino Sans", "Noto Sans JP", "Noto Sans CJK JP", "Yu Gothic UI", Meiryo, sans-serif',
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
  const [large, setLarge] = useState(false);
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
    return (
      <>
        <p className="px-4 pt-3 text-sm text-amber-700">図にできなかったので、元の書き方のまま表示しています。</p>
        <Code body={source} px={px} />
      </>
    );
  }
  // スマホでは、字が読めなくなるまでは縮めない（はみ出した分は指で動かして見る）
  const least = { "--w": `${state.width * 0.8}px`, "--h": `${state.height * 0.8}px` } as CSSProperties;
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
        src={state.url}
        alt={label}
        style={large ? { width: state.width * 1.25, height: state.height * 1.25 } : least}
        className={
          large
            ? "mx-auto max-w-none p-4"
            : "h-full w-full object-contain p-2 max-md:min-h-(--h) max-md:min-w-(--w) md:p-4 [@media(max-height:480px)]:min-h-(--h)"
        }
      />
    </>
  );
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
