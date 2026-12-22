import Image from "next/image";
import { MOODS, type Mood } from "@/lib/mood";

/** 先生ごとの背景色。id は core-api の persona/Personas と同じ */
const BACKDROPS: Record<string, string> = {
  aoi: "from-sky-100 via-blue-50 to-indigo-100",
  hina: "from-amber-100 via-orange-50 to-rose-100",
  shizuku: "from-emerald-50 via-teal-50 to-sky-100",
  ren: "from-slate-200 via-slate-50 to-blue-100",
  sota: "from-lime-100 via-yellow-50 to-sky-100",
  itsuki: "from-violet-100 via-stone-50 to-amber-50",
};

/**
 * 先生役のキャラクター（このサービス用に画像生成で作ったオリジナルのイラスト。背景は透明）。
 * 表情ごとの画像を重ねておき、mood の 1 枚だけを見せる（切り替え時に読み込みを待たない）。
 * まばたき・口パクはしない（絵の美しさを優先）。
 */
export default function Character({
  mood = "neutral",
  persona,
  label = "先生",
  thumbnail = false,
}: {
  mood?: Mood;
  persona?: string | null;
  label?: string;
  /** 一覧用。顔だけを正方形で見せる */
  thumbnail?: boolean;
}) {
  const id = persona && persona in BACKDROPS ? persona : "aoi";
  const shown: readonly Mood[] = thumbnail ? ["neutral"] : MOODS;
  const current = thumbnail ? "neutral" : mood;

  return (
    <div
      role="img"
      aria-label={label}
      className={`relative w-full shrink-0 overflow-hidden bg-gradient-to-b ${BACKDROPS[id]} ${
        thumbnail ? "aspect-square rounded-full" : "aspect-[4/5] rounded-2xl shadow-sm"
      }`}
    >
      {shown.map((m) => (
        <Image
          key={`${id}-${m}`}
          src={`/characters/${id}/${m}.webp`}
          alt=""
          width={696}
          height={864}
          unoptimized
          loading="eager"
          className={`absolute inset-0 h-full w-full transition-opacity duration-300 motion-reduce:transition-none ${
            thumbnail ? "origin-[50%_12%] scale-[1.9] object-cover object-top" : "object-contain object-bottom"
          } ${m === current ? "opacity-100" : "opacity-0"}`}
        />
      ))}
    </div>
  );
}
