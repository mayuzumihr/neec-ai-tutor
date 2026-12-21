"use client";
import { useEffect, useState } from "react";

/**
 * 先生役のキャラクター（このサービスのために描いたオリジナルの SVG）。
 * mouth は口の開き具合（0〜1。読み上げの音量など）。まばたきは自前で行う。
 * 目・口を部品に分けてあるので、後で画像のスプライトや Live2D に差し替えやすい。
 */
export default function Character({ mouth, thinking }: { mouth: number; thinking: boolean }) {
  const [blink, setBlink] = useState(false);

  useEffect(() => {
    let timer: ReturnType<typeof setTimeout>;
    const schedule = () => {
      timer = setTimeout(
        () => {
          setBlink(true);
          timer = setTimeout(() => {
            setBlink(false);
            schedule();
          }, 130);
        },
        2500 + Math.random() * 3500,
      );
    };
    schedule();
    return () => clearTimeout(timer);
  }, []);

  const open = Math.max(0, Math.min(1, mouth));

  return (
    <svg viewBox="0 0 200 230" className="h-auto w-full" role="img" aria-label="先生">
      {/* 体 */}
      <path d="M40 230 C42 188 66 172 100 172 C134 172 158 188 160 230 Z" fill="#33507a" />
      <path d="M84 172 L100 196 L116 172 Z" fill="#ffffff" />
      <path d="M96 182 L100 198 L104 182 L100 178 Z" fill="#d9534f" />
      {/* 首 */}
      <rect x="90" y="150" width="20" height="26" rx="8" fill="#f2d3bd" />
      {/* 後ろ髪 */}
      <path d="M48 92 C46 46 78 26 102 26 C130 26 156 46 152 96 L150 140 C140 128 60 128 50 140 Z" fill="#4a3426" />
      {/* 顔 */}
      <ellipse cx="100" cy="98" rx="46" ry="54" fill="#f7dcc8" />
      {/* 前髪 */}
      <path d="M54 84 C58 50 80 38 104 40 C128 42 148 58 148 86 C134 70 118 62 100 64 C86 66 70 72 54 84 Z" fill="#5a3f2e" />
      {/* 眉 */}
      <path d="M70 80 Q80 75 90 79" stroke="#4a3426" strokeWidth="3" fill="none" strokeLinecap="round" />
      <path d="M110 79 Q120 75 130 80" stroke="#4a3426" strokeWidth="3" fill="none" strokeLinecap="round" />
      {/* 目 */}
      {blink ? (
        <>
          <path d="M70 96 Q80 101 90 96" stroke="#2b2b2b" strokeWidth="3" fill="none" strokeLinecap="round" />
          <path d="M110 96 Q120 101 130 96" stroke="#2b2b2b" strokeWidth="3" fill="none" strokeLinecap="round" />
        </>
      ) : (
        <>
          <ellipse cx="80" cy="96" rx="7" ry={thinking ? 6 : 8} fill="#2b2b2b" />
          <ellipse cx="120" cy="96" rx="7" ry={thinking ? 6 : 8} fill="#2b2b2b" />
          <circle cx="82.5" cy="93" r="2.2" fill="#fff" />
          <circle cx="122.5" cy="93" r="2.2" fill="#fff" />
        </>
      )}
      {/* 眼鏡 */}
      <g stroke="#6b6b6b" strokeWidth="2" fill="none">
        <rect x="65" y="84" width="30" height="24" rx="9" />
        <rect x="105" y="84" width="30" height="24" rx="9" />
        <path d="M95 94 L105 94" />
      </g>
      {/* 頬 */}
      <ellipse cx="68" cy="118" rx="7" ry="4" fill="#f4a9a0" opacity="0.5" />
      <ellipse cx="132" cy="118" rx="7" ry="4" fill="#f4a9a0" opacity="0.5" />
      {/* 口 */}
      {open < 0.08 ? (
        <path d="M90 128 Q100 134 110 128" stroke="#a0453f" strokeWidth="3" fill="none" strokeLinecap="round" />
      ) : (
        <ellipse cx="100" cy="130" rx={7 + open * 3} ry={2.5 + open * 8} fill="#a0453f" />
      )}
    </svg>
  );
}
