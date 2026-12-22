// 会話モードで返答を待つ間の、先生の間（ま）の取り方。画面には出さず、保存もしない。
// 言葉が多いとテンポが悪くなるので、ふだんは小さな息か短い「んー」だけにし、長くかかるときだけ一言だけ言う。

/** 声の種類ごとの、音の大きさ（返答の声を 1 とする）と長さの上限（秒） */
export type Filler = { text: string; volume: number; maxSec: number };

// [breath] は読み上げモデルへの指示で、息の音になる（読み上げられない）。声と同じ大きさで届くので小さくする
const BREATHS: Filler[] = ["[breath]", "[short breath]"].map((text) => ({ text, volume: 0.3, maxSec: 0.6 }));
const HUMS: Filler[] = ["んー。", "んー…"].map((text) => ({ text, volume: 0.55, maxSec: 0.8 }));
const word = (text: string): Filler => ({ text, volume: 0.9, maxSec: 2 });

const WORDS: Record<string, string[]> = {
  aoi: ["そうですね…", "えーっと…"],
  hina: ["そうねー…", "えーっとね…"],
  shizuku: ["そうですね…", "えーっと…"],
  ren: ["そうですね…", "えーっと…"],
  sota: ["そうだな…", "えーっと…"],
  itsuki: ["そうだね…", "えーっとね…"],
};
const NEUTRAL_WORD = "えーっと…";

export type FillerSet = { soft: Filler[]; words: Filler[] };

/**
 * 先生ごとの間の取り方。確認の段階では、正誤に聞こえないようにする
 * （「んー」は誤りに、「そうですね」は正解に聞こえるので、息と「えーっと」だけ）
 */
export function fillersFor(persona: string | null, check = false): FillerSet {
  if (check) return { soft: BREATHS, words: [word(NEUTRAL_WORD)] };
  return { soft: [...BREATHS, ...HUMS], words: (WORDS[persona ?? "aoi"] ?? WORDS.aoi).map(word) };
}

/** 作っておく声の一覧 */
export function allFillers(persona: string | null): Filler[] {
  const { soft, words } = fillersFor(persona);
  return [...soft, ...words, ...(words.some((w) => w.text === NEUTRAL_WORD) ? [] : [word(NEUTRAL_WORD)])];
}
