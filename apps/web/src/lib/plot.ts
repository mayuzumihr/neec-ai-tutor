// ```plot の書き方を読み、関数のグラフの点を計算する。式は自前で読む（LLM の出力をプログラムとして実行しない）
//   x: 0..10          x の範囲
//   y: 0..100         y の範囲（省略すると自動）
//   xlabel: n         軸の名前
//   O(n) = x          曲線（名前 = x の式）

export type Curve = { name: string; points: ([number, number] | null)[] };
export type Plot = { x: [number, number]; y: [number, number]; xlabel: string; ylabel: string; title: string; curves: Curve[] };

const SAMPLES = 400;
const MAX_CURVES = 6;
const FUNCTIONS: Record<string, (v: number) => number> = {
  sin: Math.sin, cos: Math.cos, tan: Math.tan, asin: Math.asin, acos: Math.acos, atan: Math.atan, sinh: Math.sinh, cosh: Math.cosh,
  tanh: Math.tanh, exp: Math.exp, ln: Math.log, log: Math.log, log2: Math.log2, log10: Math.log10, sqrt: Math.sqrt, abs: Math.abs,
  floor: Math.floor, ceil: Math.ceil,
};
const CONSTANTS: Record<string, number> = { pi: Math.PI, e: Math.E };
type Fn = (x: number) => number;

/** x の式を関数にする。書き方の誤りは例外 */
export function compile(source: string): Fn {
  const tokens = source.replace(/\*\*/g, "^").replace(/π/g, "pi").match(/\d+(?:\.\d+)?|[A-Za-z]+\d*|[-+*/^()]|\S/g) ?? [];
  let i = 0;
  const eat = (t: string) => tokens[i] === t && ++i > 0;
  const sum = (): Fn => {
    let a = product();
    for (;;) {
      const l = a;
      if (eat("+")) { const r = product(); a = (x) => l(x) + r(x); }
      else if (eat("-")) { const r = product(); a = (x) => l(x) - r(x); }
      else return a;
    }
  };
  const product = (): Fn => {
    let a = unary();
    for (;;) {
      const l = a;
      if (eat("*")) { const r = unary(); a = (x) => l(x) * r(x); }
      else if (eat("/")) { const r = unary(); a = (x) => l(x) / r(x); }
      else if (i < tokens.length && /^[\w(]/.test(tokens[i])) { const r = power(); a = (x) => l(x) * r(x); } // 2x、3(x+1)
      else return a;
    }
  };
  const unary = (): Fn => {
    if (eat("-")) { const v = unary(); return (x) => -v(x); }
    if (eat("+")) return unary();
    return power();
  };
  const power = (): Fn => {
    const b = atom();
    if (!eat("^")) return b;
    const n = unary();
    return (x) => b(x) ** n(x);
  };
  const atom = (): Fn => {
    const t = tokens[i++];
    if (t === "(") {
      const v = sum();
      if (!eat(")")) throw new Error("かっこが閉じていません");
      return v;
    }
    if (t === undefined) throw new Error("式が途中で終わっています");
    if (/^\d/.test(t)) return () => Number(t);
    if (t === "x") return (x) => x;
    if (Object.hasOwn(CONSTANTS, t)) return () => CONSTANTS[t];
    if (Object.hasOwn(FUNCTIONS, t)) {
      if (!eat("(")) throw new Error(`${t} の後にかっこがありません`);
      const v = sum();
      if (!eat(")")) throw new Error("かっこが閉じていません");
      return (x) => FUNCTIONS[t](v(x));
    }
    throw new Error(`読めない文字: ${t}`);
  };
  const f = sum();
  if (i < tokens.length) throw new Error(`読めない文字: ${tokens[i]}`);
  return f;
}

export function parsePlot(body: string): Plot {
  const set: Record<string, string> = {};
  const lines: { name: string; f: Fn }[] = [];
  for (const line of body.split("\n").map((l) => l.trim()).filter((l) => l && !l.startsWith("#"))) {
    const option = line.match(/^(x|y|xlabel|ylabel|title)\s*:\s*(.+)$/);
    const eq = line.lastIndexOf("=");
    if (option) set[option[1]] = option[2].replace(/^"(.*)"$/, "$1");
    else if (eq > 0 && lines.length < MAX_CURVES) lines.push({ name: line.slice(0, eq).trim(), f: compile(line.slice(eq + 1)) });
    else throw new Error(`読めない行: ${line}`);
  }
  if (lines.length === 0) throw new Error("式がありません");
  const range = (s: string | undefined): [number, number] | null => {
    if (!s) return null;
    const [a, b] = s.split("..").map((v) => compile(v)(0));
    if (!(Number.isFinite(a) && Number.isFinite(b) && a < b)) throw new Error(`範囲が読めません: ${s}`);
    return [a, b];
  };
  const x = range(set.x) ?? [-5, 5];
  const curves = lines.map(({ name, f }) => ({
    name,
    points: Array.from({ length: SAMPLES + 1 }, (_, k): [number, number] | null => {
      const at = x[0] + ((x[1] - x[0]) * k) / SAMPLES;
      const v = f(at);
      return Number.isFinite(v) ? [at, v] : null;
    }),
  }));
  return { x, y: range(set.y) ?? autoRange(curves), xlabel: set.xlabel ?? "x", ylabel: set.ylabel ?? "y", title: set.title ?? "", curves };
}

/** y の範囲。1/x や 2^x のように一部だけ極端に大きいときも、ほかの曲線がつぶれないようにする */
function autoRange(curves: Curve[]): [number, number] {
  const highs = curves.map((c) => c.points.flatMap((p) => (p ? [p[1]] : [])).sort((a, b) => a - b)).filter((v) => v.length > 0);
  if (highs.length === 0) throw new Error("計算できる点がありません");
  const at = (v: number[], q: number) => v[Math.round((v.length - 1) * q)];
  let low = Math.min(...highs.map((v) => (at(v, 0.02) - v[0] > 3 * (at(v, 0.98) - at(v, 0.02)) ? at(v, 0.02) : v[0])));
  const tops = highs.map((v) => (v.at(-1)! - at(v, 0.98) > 3 * (at(v, 0.98) - at(v, 0.02)) ? at(v, 0.98) : v.at(-1)!)).sort((a, b) => a - b);
  // いちばん大きい曲線が、次の曲線の 3 倍を超えたら途中で切る
  let high = tops.length > 1 ? Math.min(tops.at(-1)!, Math.max(tops.at(-2)! * 3, 1e-9)) : tops[0];
  if (low > 0 && low < high * 0.3) low = 0;
  if (high - low < 1e-9) [low, high] = [low - 1, high + 1];
  const pad = (high - low) * 0.06;
  return [low === 0 ? 0 : low - pad, high + pad];
}

/** 目盛り（1・2・5 の倍数） */
export function ticks([a, b]: [number, number], count: number): number[] {
  const raw = (b - a) / count;
  const base = 10 ** Math.floor(Math.log10(raw));
  const step = [1, 2, 5, 10].map((m) => m * base).find((s) => s >= raw)!;
  const out: number[] = [];
  for (let k = Math.ceil(a / step - 1e-9); k * step <= b + step * 1e-9; k++) out.push(Number((k * step).toPrecision(12)));
  return out;
}
