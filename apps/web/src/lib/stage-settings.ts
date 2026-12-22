// 中央の画面の設定（この端末だけに保存する）
export const BACKGROUNDS = [
  { id: "auto", label: "時刻に合わせる" },
  { id: "classroom", label: "教室（昼）" },
  { id: "sunset", label: "教室（夕方）" },
  { id: "library", label: "図書室" },
  { id: "night", label: "書斎（夜）" },
] as const;

export type StageSettings = {
  background: string;
  /** 1 文字を出す間隔（ミリ秒）。0 なら一度に出す */
  typeMs: number;
  /** 読み終わる頃に次のページへ進む（読み上げ中は、声に合わせていつも進む） */
  auto: boolean;
  /** 返答にコード・図・表が出たら、自動で大きく表示する */
  autoBoard: boolean;
  /** メッセージ枠の濃さ（%） */
  boxOpacity: number;
  /** 文字の大きさ（px） */
  textPx: number;
  logTextPx: number;
  logSources: boolean;
};

const KEY = "tutor.stage";
const DEFAULTS: StageSettings = {
  background: "auto",
  typeMs: 30,
  auto: false,
  autoBoard: true,
  boxOpacity: 75,
  textPx: 18,
  logTextPx: 15,
  logSources: true,
};

export function loadStageSettings(): StageSettings {
  try {
    return { ...DEFAULTS, ...JSON.parse(localStorage.getItem(KEY) ?? "{}") };
  } catch {
    return DEFAULTS;
  }
}

export function saveStageSettings(s: StageSettings) {
  localStorage.setItem(KEY, JSON.stringify(s));
}

/** 背景の画像名。auto なら今の時刻から選ぶ */
export function backgroundImage(id: string, hour: number): string {
  if (id !== "auto" && BACKGROUNDS.some((b) => b.id === id)) return id;
  return hour >= 5 && hour < 16 ? "classroom" : hour >= 16 && hour < 19 ? "sunset" : "night";
}
