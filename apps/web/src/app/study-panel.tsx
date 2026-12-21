"use client";
import { useState } from "react";

export type Stage = "PRESENT" | "LECTURE" | "EXERCISE" | "CHECK" | "DONE";

export const STAGES: { stage: Stage; label: string }[] = [
  { stage: "PRESENT", label: "提示" },
  { stage: "LECTURE", label: "座学" },
  { stage: "EXERCISE", label: "演習" },
  { stage: "CHECK", label: "確認" },
  { stage: "DONE", label: "振り返り" },
];

export const stageLabel = (s: Stage) => STAGES.find((x) => x.stage === s)?.label ?? s;

/** ボタンで進める次の段階（確認の次は評価で進む） */
export function nextStage(s: Stage): Stage | null {
  return ({ PRESENT: "LECTURE", LECTURE: "EXERCISE", EXERCISE: "CHECK" } as Record<Stage, Stage>)[s] ?? null;
}

export type Rubric = {
  version: number;
  model: string;
  criteria: { id: string; objective: string; levels: { level: number; description: string }[] }[];
  maxLevel: number;
};

export type Evaluation = {
  id: number;
  rubricVersion: number;
  model: string;
  feedback: string;
  feedbackTurnIds: number[];
  createdAt: string;
  items: {
    criterionId: string;
    objective: string;
    level: number | null;
    maxLevel: number;
    reason: string;
    evidenceTurnIds: number[];
  }[];
};

/** 発話へ移動して一時的に強調する（評価の根拠を確かめるため） */
function jumpToTurn(id: number) {
  const el = document.getElementById(`turn-${id}`);
  if (!el) return;
  el.scrollIntoView({ behavior: "smooth", block: "center" });
  el.classList.add("ring-2", "ring-amber-400");
  setTimeout(() => el.classList.remove("ring-2", "ring-amber-400"), 2000);
}

/** 単元の学習の段階表示・次へ進むボタン・評価基準・評価結果 */
export default function StudyPanel({
  unitTitle,
  stage,
  busy,
  rubric,
  evaluation,
  onNext,
  onEvaluate,
}: {
  unitTitle: string;
  stage: Stage;
  busy: boolean;
  rubric: Rubric | null;
  evaluation: Evaluation | null;
  onNext: (s: Stage) => void;
  onEvaluate: () => void;
}) {
  const [showRubric, setShowRubric] = useState(false);
  const [showEval, setShowEval] = useState(true);
  const next = nextStage(stage);
  const currentIndex = STAGES.findIndex((s) => s.stage === stage);

  return (
    <div className="border-b border-gray-200 bg-gray-50 px-6 py-3 text-sm">
      <div className="flex flex-wrap items-center gap-3">
        <span className="font-semibold">{unitTitle}</span>
        <ol className="flex items-center gap-1 text-xs">
          {STAGES.map((s, i) => (
            <li
              key={s.stage}
              className={`rounded-full px-2 py-0.5 ${
                i === currentIndex
                  ? "bg-blue-600 text-white"
                  : i < currentIndex
                    ? "bg-blue-100 text-blue-800"
                    : "bg-gray-200 text-gray-500"
              }`}
            >
              {s.label}
            </li>
          ))}
        </ol>
        <div className="ml-auto flex gap-2">
          <button
            onClick={() => setShowRubric((v) => !v)}
            className="rounded border border-gray-300 bg-white px-2 py-1 text-xs hover:bg-gray-50"
          >
            評価基準{rubric ? `（版 ${rubric.version}）` : ""}
          </button>
          {next && (
            <button
              onClick={() => onNext(next)}
              disabled={busy}
              className="rounded bg-blue-600 px-3 py-1 text-xs text-white disabled:opacity-40"
            >
              {stageLabel(next)}へ進む →
            </button>
          )}
          {(stage === "CHECK" || stage === "DONE") && (
            <button
              onClick={() => {
                if (stage === "CHECK" || confirm("もう一度評価しますか？（前の評価も残ります）")) onEvaluate();
              }}
              disabled={busy}
              className="rounded bg-amber-600 px-3 py-1 text-xs text-white disabled:opacity-40"
            >
              {stage === "DONE" ? "再評価" : "評価する"}
            </button>
          )}
        </div>
      </div>

      {showRubric && rubric && (
        <div className="mt-3 max-h-64 overflow-y-auto rounded border border-gray-200 bg-white p-3 text-xs">
          <p className="mb-2 text-gray-500">
            この基準で、主に「確認」の段階の回答を評価します（到達度 0〜{rubric.maxLevel}）。
          </p>
          {rubric.criteria.map((c) => (
            <div key={c.id} className="mb-2">
              <p className="font-medium">{c.objective}</p>
              <ul className="ml-4 text-gray-600">
                {[...c.levels].reverse().map((l) => (
                  <li key={l.level}>
                    {l.level}: {l.description}
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>
      )}

      {evaluation && (
        <div className="mt-3 rounded border border-amber-200 bg-white p-3 text-xs">
          <button onClick={() => setShowEval((v) => !v)} className="font-semibold">
            {showEval ? "▾" : "▸"} 評価結果（評価基準 版 {evaluation.rubricVersion}・{evaluation.model}）
          </button>
          {showEval && (
            <div className="mt-2 max-h-72 space-y-2 overflow-y-auto">
              {evaluation.items.map((i) => (
                <div key={i.criterionId}>
                  <p>
                    <span className="font-medium">{i.objective}</span>{" "}
                    <span
                      className={`ml-1 rounded px-1.5 ${
                        i.level === null
                          ? "bg-gray-200 text-gray-600"
                          : i.level >= i.maxLevel - 1
                            ? "bg-green-100 text-green-800"
                            : "bg-amber-100 text-amber-800"
                      }`}
                    >
                      {i.level === null ? "評価なし" : `${i.level} / ${i.maxLevel}`}
                    </span>
                  </p>
                  <p className="text-gray-600">{i.reason}</p>
                  {i.evidenceTurnIds.length > 0 && (
                    <p className="text-gray-500">
                      根拠:{" "}
                      {i.evidenceTurnIds.map((id) => (
                        <button key={id} onClick={() => jumpToTurn(id)} className="mr-2 text-blue-600 underline">
                          回答 #{id}
                        </button>
                      ))}
                    </p>
                  )}
                </div>
              ))}
              <p className="mt-1 text-gray-400">
            この評価は正式な成績として教員に共有されます（フィードバックを含みます。相談の発言そのものは共有されません）。
          </p>
          {evaluation.feedback && (
                <div className="border-t border-gray-200 pt-2">
                  <p className="font-medium">フィードバック</p>
                  <p className="whitespace-pre-wrap text-gray-700">{evaluation.feedback}</p>
                  {evaluation.feedbackTurnIds.length > 0 && (
                    <p className="mt-1 text-gray-400">（これまでの相談の内容も踏まえています）</p>
                  )}
                </div>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
