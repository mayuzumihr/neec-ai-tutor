"use client";
import { BACKGROUNDS, type StageSettings } from "@/lib/stage-settings";

/** 中央の画面の設定（メッセージ枠・会話ログ・背景） */
export default function StageSettingsPanel({
  settings,
  onChange,
  onClose,
}: {
  settings: StageSettings;
  onChange: (s: StageSettings) => void;
  onClose: () => void;
}) {
  const set = (patch: Partial<StageSettings>) => onChange({ ...settings, ...patch });
  const row = "flex items-center justify-between gap-4";
  const field = "w-40 rounded border border-white/30 bg-slate-800 px-2 py-1 text-base lg:text-sm";

  return (
    <div className="absolute inset-0 z-20 flex items-center justify-center bg-slate-950/50 p-4" onClick={onClose}>
      <div
        role="dialog"
        aria-label="設定"
        className="max-h-full w-full max-w-md space-y-3 overflow-y-auto rounded-xl bg-slate-900/95 p-5 text-sm text-white shadow-xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className={row}>
          <h2 className="font-semibold">設定</h2>
          <button onClick={onClose} className="rounded border border-white/40 px-3 py-2 text-xs lg:py-1 hover:bg-white/15">
            閉じる
          </button>
        </div>
        <label className={row}>
          背景
          <select className={field} value={settings.background} onChange={(e) => set({ background: e.target.value })}>
            {BACKGROUNDS.map((b) => (
              <option key={b.id} value={b.id}>
                {b.label}
              </option>
            ))}
          </select>
        </label>

        <h3 className="border-t border-white/20 pt-3 text-xs font-semibold text-sky-200">メッセージ</h3>
        <label className={row}>
          文字を出す速さ
          <select className={field} value={settings.typeMs} onChange={(e) => set({ typeMs: Number(e.target.value) })}>
            <option value={60}>ゆっくり</option>
            <option value={30}>ふつう</option>
            <option value={12}>はやい</option>
            <option value={0}>一度に出す</option>
          </select>
        </label>
        <label className={row}>
          文字の大きさ
          <select className={field} value={settings.textPx} onChange={(e) => set({ textPx: Number(e.target.value) })}>
            <option value={16}>小</option>
            <option value={18}>中</option>
            <option value={22}>大</option>
          </select>
        </label>
        <label className={row}>
          枠の濃さ
          <input
            type="range"
            min={40}
            max={100}
            step={5}
            className="w-40"
            value={settings.boxOpacity}
            onChange={(e) => set({ boxOpacity: Number(e.target.value) })}
          />
        </label>
        <label className={row}>
          自動で次へ進む
          <input type="checkbox" checked={settings.auto} onChange={(e) => set({ auto: e.target.checked })} />
        </label>
        <label className={row}>
          図やコードを自動で大きく表示
          <input
            type="checkbox"
            checked={settings.autoBoard}
            onChange={(e) => set({ autoBoard: e.target.checked })}
          />
        </label>

        <h3 className="border-t border-white/20 pt-3 text-xs font-semibold text-sky-200">会話ログ</h3>
        <label className={row}>
          文字の大きさ
          <select
            className={field}
            value={settings.logTextPx}
            onChange={(e) => set({ logTextPx: Number(e.target.value) })}
          >
            <option value={13}>小</option>
            <option value={15}>中</option>
            <option value={18}>大</option>
          </select>
        </label>
        <label className={row}>
          資料の出典を表示
          <input type="checkbox" checked={settings.logSources} onChange={(e) => set({ logSources: e.target.checked })} />
        </label>
      </div>
    </div>
  );
}
