"use client";
import { useEffect, useState } from "react";

/** 先生ごとの見た目。id は core-api の persona/Personas と同じ */
type Look = {
  hairBack: string;
  hairFront: string;
  brow: string;
  outfit: string;
  inner: string;
  accent: string; // ネクタイ・リボン・髪留め
  cheek: number; // 頬の濃さ
  hair: "short" | "twin" | "long";
  eyes: "round" | "big" | "gentle";
  glasses: boolean;
};

const LOOKS: Record<string, Look> = {
  // アオイ先生: 眼鏡・スーツ（これまでの先生）
  aoi: {
    hairBack: "#4a3426",
    hairFront: "#5a3f2e",
    brow: "#4a3426",
    outfit: "#33507a",
    inner: "#ffffff",
    accent: "#d9534f",
    cheek: 0.5,
    hair: "short",
    eyes: "round",
    glasses: true,
  },
  // ヒナ先生: 明るい髪のツインテール・リボン
  hina: {
    hairBack: "#d98a4e",
    hairFront: "#eba064",
    brow: "#b0683a",
    outfit: "#f08fb3",
    inner: "#ffffff",
    accent: "#ff5f8f",
    cheek: 0.75,
    hair: "twin",
    eyes: "big",
    glasses: false,
  },
  // シズク先生: 長い黒髪・カーディガン・髪留め
  shizuku: {
    hairBack: "#2c3048",
    hairFront: "#3a3f5c",
    brow: "#2c3048",
    outfit: "#7fa38a",
    inner: "#f6efe0",
    accent: "#8fd0e6",
    cheek: 0.45,
    hair: "long",
    eyes: "gentle",
    glasses: false,
  },
};

/**
 * 先生役のキャラクター（このサービスのために描いたオリジナルの SVG）。
 * mouth は口の開き具合（0〜1。読み上げの音量など）。まばたきは自前で行う。
 * 目・口を部品に分けてあるので、後で画像のスプライトや Live2D に差し替えやすい。
 */
export default function Character({
  mouth,
  thinking,
  persona,
  label = "先生",
}: {
  mouth: number;
  thinking: boolean;
  persona?: string | null;
  label?: string;
}) {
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

  const look = LOOKS[persona ?? ""] ?? LOOKS.aoi;
  const open = Math.max(0, Math.min(1, mouth));
  const eyeRy = look.eyes === "big" ? 10 : look.eyes === "gentle" ? 7 : 8;
  const eyeRx = look.eyes === "big" ? 8 : 7;
  const eyeY = look.eyes === "big" ? 97 : 96;

  return (
    <svg viewBox="0 0 200 230" className="h-auto w-full" role="img" aria-label={label}>
      {/* 後ろ髪（長い髪は肩の後ろまで） */}
      {look.hair === "long" ? (
        <path
          d="M48 92 C46 46 78 26 102 26 C130 26 156 46 152 96 L166 204 C140 196 60 196 34 204 Z"
          fill={look.hairBack}
        />
      ) : (
        <path
          d="M48 92 C46 46 78 26 102 26 C130 26 156 46 152 96 L150 140 C140 128 60 128 50 140 Z"
          fill={look.hairBack}
        />
      )}
      {/* ツインテール */}
      {look.hair === "twin" && (
        <g fill={look.hairBack}>
          <path d="M58 66 C26 74 16 124 30 170 C40 144 50 114 64 92 Z" />
          <path d="M142 66 C174 74 184 124 170 170 C160 144 150 114 136 92 Z" />
        </g>
      )}
      {/* 体 */}
      <path d="M40 230 C42 188 66 172 100 172 C134 172 158 188 160 230 Z" fill={look.outfit} />
      {look.hair === "twin" ? (
        // セーラー風の襟とリボン
        <>
          <path d="M72 176 L100 204 L128 176 L120 174 L100 192 L80 174 Z" fill={look.inner} />
          <path d="M100 196 L88 190 L88 204 Z M100 196 L112 190 L112 204 Z" fill={look.accent} />
          <circle cx="100" cy="197" r="3" fill={look.accent} />
        </>
      ) : look.hair === "long" ? (
        // カーディガンの前あき
        <>
          <path d="M86 172 L100 230 L114 172 Z" fill={look.inner} />
          <circle cx="104" cy="204" r="2" fill="#ffffff" />
          <circle cx="105" cy="218" r="2" fill="#ffffff" />
        </>
      ) : (
        // シャツとネクタイ
        <>
          <path d="M84 172 L100 196 L116 172 Z" fill={look.inner} />
          <path d="M96 182 L100 198 L104 182 L100 178 Z" fill={look.accent} />
        </>
      )}
      {/* 首 */}
      <rect x="90" y="150" width="20" height="26" rx="8" fill="#f2d3bd" />
      {/* 顔 */}
      <ellipse cx="100" cy="98" rx="46" ry="54" fill="#f7dcc8" />
      {/* 前髪 */}
      <path
        d="M54 84 C58 50 80 38 104 40 C128 42 148 58 148 86 C134 70 118 62 100 64 C86 66 70 72 54 84 Z"
        fill={look.hairFront}
      />
      {look.hair === "long" && (
        // 顔の横に下りる髪
        <g fill={look.hairFront}>
          <path d="M54 84 C50 104 50 130 56 150 C60 128 60 104 62 88 Z" />
          <path d="M146 84 C150 104 150 130 144 150 C140 128 140 104 138 88 Z" />
        </g>
      )}
      {/* リボン（ツインテールの結び目）・髪留め */}
      {look.hair === "twin" && (
        <g fill={look.accent}>
          <path d="M58 64 L46 56 L46 72 Z M58 64 L70 56 L70 72 Z" />
          <path d="M142 64 L130 56 L130 72 Z M142 64 L154 56 L154 72 Z" />
          <circle cx="58" cy="64" r="3.5" />
          <circle cx="142" cy="64" r="3.5" />
        </g>
      )}
      {look.hair === "long" && (
        <g fill={look.accent}>
          <rect x="122" y="56" width="18" height="5" rx="2.5" transform="rotate(-20 131 58)" />
          <circle cx="139" cy="54" r="3.5" />
        </g>
      )}
      {/* 眉 */}
      <path
        d={look.eyes === "gentle" ? "M70 80 Q80 78 90 81" : "M70 80 Q80 75 90 79"}
        stroke={look.brow}
        strokeWidth="3"
        fill="none"
        strokeLinecap="round"
      />
      <path
        d={look.eyes === "gentle" ? "M110 81 Q120 78 130 80" : "M110 79 Q120 75 130 80"}
        stroke={look.brow}
        strokeWidth="3"
        fill="none"
        strokeLinecap="round"
      />
      {/* 目 */}
      {blink ? (
        <>
          <path d="M70 96 Q80 101 90 96" stroke="#2b2b2b" strokeWidth="3" fill="none" strokeLinecap="round" />
          <path d="M110 96 Q120 101 130 96" stroke="#2b2b2b" strokeWidth="3" fill="none" strokeLinecap="round" />
        </>
      ) : (
        <>
          <ellipse cx="80" cy={eyeY} rx={eyeRx} ry={thinking ? eyeRy - 2 : eyeRy} fill="#2b2b2b" />
          <ellipse cx="120" cy={eyeY} rx={eyeRx} ry={thinking ? eyeRy - 2 : eyeRy} fill="#2b2b2b" />
          <circle cx="82.5" cy={eyeY - 3} r={look.eyes === "big" ? 2.8 : 2.2} fill="#fff" />
          <circle cx="122.5" cy={eyeY - 3} r={look.eyes === "big" ? 2.8 : 2.2} fill="#fff" />
          {look.eyes === "big" && (
            <>
              <circle cx="77.5" cy={eyeY + 4} r="1.4" fill="#fff" />
              <circle cx="117.5" cy={eyeY + 4} r="1.4" fill="#fff" />
            </>
          )}
          {look.eyes === "gentle" && (
            // 少し下がったまぶた
            <>
              <path d="M71 91 Q80 87 89 91" stroke="#2b2b2b" strokeWidth="2.5" fill="none" strokeLinecap="round" />
              <path d="M111 91 Q120 87 129 91" stroke="#2b2b2b" strokeWidth="2.5" fill="none" strokeLinecap="round" />
            </>
          )}
        </>
      )}
      {/* 眼鏡 */}
      {look.glasses && (
        <g stroke="#6b6b6b" strokeWidth="2" fill="none">
          <rect x="65" y="84" width="30" height="24" rx="9" />
          <rect x="105" y="84" width="30" height="24" rx="9" />
          <path d="M95 94 L105 94" />
        </g>
      )}
      {/* 頬 */}
      <ellipse cx="68" cy="118" rx="7" ry="4" fill="#f4a9a0" opacity={look.cheek} />
      <ellipse cx="132" cy="118" rx="7" ry="4" fill="#f4a9a0" opacity={look.cheek} />
      {/* 口 */}
      {open < 0.08 ? (
        <path d="M90 128 Q100 134 110 128" stroke="#a0453f" strokeWidth="3" fill="none" strokeLinecap="round" />
      ) : (
        <ellipse cx="100" cy="130" rx={7 + open * 3} ry={2.5 + open * 8} fill="#a0453f" />
      )}
    </svg>
  );
}
