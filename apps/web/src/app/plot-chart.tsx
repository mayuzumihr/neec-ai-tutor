import { type Plot, ticks } from "@/lib/plot";
import MathText from "./math-text";

const COLORS = ["#0369a1", "#dc2626", "#15803d", "#7c3aed", "#c2410c", "#475569"];
const DASHES = ["", "8 4", "2 4", "12 4 2 4", "4 4", "14 6"]; // 色が見分けにくい人のために、線の種類も変える
const W = 760;
const H = 420;
const L = 64;
const R = 16;
const T = 16;
const B = 48;

/** 関数のグラフ */
export default function PlotChart({ plot, label }: { plot: Plot; label: string }) {
  const [x0, x1] = plot.x;
  const [y0, y1] = plot.y;
  const px = (x: number) => L + ((x - x0) / (x1 - x0)) * (W - L - R);
  const py = (y: number) => H - B - ((y - y0) / (y1 - y0)) * (H - T - B);
  const span = y1 - y0;
  const path = (points: Plot["curves"][number]["points"]) => {
    let d = "";
    let last: [number, number] | null = null;
    for (const p of points) {
      // 範囲の外と、1/x や tan x の切れ目では線をつながない
      if (!p || p[1] <= y0 - span || p[1] >= y1 + span) {
        last = null;
        continue;
      }
      const joined = last !== null && Math.abs(p[1] - last[1]) <= span;
      d += `${joined ? "L" : "M"}${px(p[0]).toFixed(1)} ${py(p[1]).toFixed(1)}`;
      last = p;
    }
    return d;
  };
  const axisX = Math.min(Math.max(0, y0), y1);
  const axisY = Math.min(Math.max(0, x0), x1);
  return (
    <figure className="flex h-full flex-col p-3 text-gray-800">
      {plot.title && (
        <p className="shrink-0 text-center font-semibold">
          <MathText text={plot.title} />
        </p>
      )}
      <svg viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`${label}: ${plot.curves.map((c) => c.name).join("、")}`} className="min-h-0 w-full flex-1">
        <clipPath id="plot-area">
          <rect x={L} y={T} width={W - L - R} height={H - T - B} />
        </clipPath>
        <g fontSize="14" fill="#475569">
          {ticks(plot.x, 8).map((t) => (
            <g key={t}>
              <line x1={px(t)} x2={px(t)} y1={T} y2={H - B} stroke="#e2e8f0" />
              <text x={px(t)} y={H - B + 18} textAnchor="middle">
                {t.toLocaleString("en")}
              </text>
            </g>
          ))}
          {ticks(plot.y, 6).map((t) => (
            <g key={t}>
              <line x1={L} x2={W - R} y1={py(t)} y2={py(t)} stroke="#e2e8f0" />
              <text x={L - 8} y={py(t) + 5} textAnchor="end">
                {t.toLocaleString("en")}
              </text>
            </g>
          ))}
          <text x={(L + W - R) / 2} y={H - 8} textAnchor="middle" fontSize="15">
            {plot.xlabel}
          </text>
          <text transform={`translate(16 ${(T + H - B) / 2}) rotate(-90)`} textAnchor="middle" fontSize="15">
            {plot.ylabel}
          </text>
        </g>
        <line x1={L} x2={W - R} y1={py(axisX)} y2={py(axisX)} stroke="#64748b" strokeWidth="1.5" />
        <line x1={px(axisY)} x2={px(axisY)} y1={T} y2={H - B} stroke="#64748b" strokeWidth="1.5" />
        <g clipPath="url(#plot-area)" fill="none" strokeWidth="3" strokeLinejoin="round">
          {plot.curves.map((c, i) => (
            <path key={i} d={path(c.points)} stroke={COLORS[i]} strokeDasharray={DASHES[i]} />
          ))}
        </g>
      </svg>
      <figcaption className="flex shrink-0 flex-wrap justify-center gap-x-5 gap-y-1 pt-1">
        {plot.curves.map((c, i) => (
          <span key={i} className="flex items-center gap-2">
            <svg width="32" height="8" aria-hidden>
              <line x1="0" x2="32" y1="4" y2="4" stroke={COLORS[i]} strokeWidth="3" strokeDasharray={DASHES[i]} />
            </svg>
            <MathText text={c.name} />
          </span>
        ))}
      </figcaption>
    </figure>
  );
}
