"use client";
import MathText from "../math-text";
import { useEffect, useState } from "react";
import Link from "next/link";

type Student = {
  id: number;
  displayName: string | null;
  email: string | null;
  lastLoginAt: string | null;
  studies: number;
  evaluations: number;
  lastEvaluatedAt: string | null;
};
type Summary = {
  id: number;
  attempt: number;
  latest: boolean;
  createdAt: string;
  rubricVersion: number;
  model: string;
  score: number;
  maxScore: number;
  unrated: number;
};
type Study = {
  conversationId: number;
  unitTitle: string | null;
  filename: string | null;
  stage: string;
  startedAt: string;
  evaluations: Summary[];
};
type Evidence = {
  id: number;
  stage: string | null;
  intent: string | null;
  content: string | null; // 相談は null
  question: string | null;
  createdAt: string;
};
type Detail = {
  id: number;
  student: Student;
  study: Study;
  summary: Summary;
  rubric: {
    version: number;
    criteria: { id: string; objective: string; levels: { level: number; description: string }[] }[];
  };
  items: { criterionId: string; objective: string; level: number | null; maxLevel: number; reason: string; evidence: Evidence[] }[];
  feedback: string;
  feedbackUsesConsultation: boolean;
};

const STAGE: Record<string, string> = {
  PRESENT: "提示",
  LECTURE: "座学",
  EXERCISE: "演習",
  CHECK: "確認",
  DONE: "振り返り",
};
const fmt = (s: string | null) =>
  s ? new Date(s).toLocaleString("ja-JP", { dateStyle: "short", timeStyle: "short" }) : "—";

/** 教員の画面: 全学生の正式な評価を一元的に見る（評価の経過・根拠の回答・フィードバック） */
export default function TeacherPage() {
  const [allowed, setAllowed] = useState<boolean | null>(null);
  const [students, setStudents] = useState<Student[]>([]);
  const [selected, setSelected] = useState<Student | null>(null);
  const [studies, setStudies] = useState<Study[] | null>(null);
  const [detail, setDetail] = useState<Detail | null>(null);
  const [query, setQuery] = useState("");

  useEffect(() => {
    fetch("/api/teacher/students").then(async (r) => {
      setAllowed(r.ok);
      if (r.ok) setStudents(await r.json());
    });
  }, []);

  async function selectStudent(s: Student) {
    setSelected(s);
    setStudies(null);
    setDetail(null);
    const r = await fetch(`/api/teacher/students/${s.id}/studies`);
    setStudies(r.ok ? await r.json() : []);
  }

  async function openEvaluation(id: number) {
    const r = await fetch(`/api/teacher/evaluations/${id}`);
    if (r.ok) setDetail(await r.json());
  }

  if (allowed === null) return <main className="p-8">読み込み中…</main>;
  if (!allowed)
    return (
      <main className="p-8">
        この画面は教員だけが使えます。<Link href="/" className="text-blue-600 underline">トップへ</Link>
      </main>
    );

  const q = query.trim().toLowerCase();
  const shown = students.filter(
    (s) => !q || (s.displayName ?? "").toLowerCase().includes(q) || (s.email ?? "").toLowerCase().includes(q),
  );

  return (
    <main className="flex h-dvh flex-col">
      <header className="flex h-14 shrink-0 items-center justify-between border-b border-gray-200 px-3 lg:px-4">
        <span className="font-semibold">
          <span className="hidden sm:inline">AI Tutor — </span>成績管理<span className="hidden sm:inline">（教員）</span>
        </span>
        <span className="flex shrink-0 items-center gap-3 text-sm">
          <a href="/api/teacher/grades.csv" className="rounded-md border border-gray-300 px-3 py-2 hover:bg-gray-50 lg:py-1">
            <span className="hidden sm:inline">全評価を </span>CSV<span className="hidden sm:inline"> で出力</span>
          </a>
          <Link href="/" className="text-blue-600 underline">トップへ</Link>
        </span>
      </header>
      <div className="flex min-h-0 flex-1">
        {/* スマホでは、一覧と詳細のどちらか一方だけを出す */}
        <aside
          className={`w-full shrink-0 overflow-y-auto border-gray-200 p-3 lg:block lg:w-72 lg:border-r ${selected ? "hidden" : ""}`}
        >
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="名前・メールで絞り込み"
            className="mb-2 w-full rounded border border-gray-300 px-2 py-2 text-base lg:py-1 lg:text-sm"
          />
          <p className="mb-2 text-xs text-gray-500">学生 {shown.length} 人</p>
          <ul className="space-y-1">
            {shown.map((s) => (
              <li key={s.id}>
                <button
                  onClick={() => selectStudent(s)}
                  className={`w-full rounded px-2 py-1.5 text-left text-sm hover:bg-gray-100 ${
                    selected?.id === s.id ? "bg-gray-100 font-medium" : ""
                  }`}
                >
                  <span className="block truncate">{s.displayName ?? "（名前なし）"}</span>
                  <span className="block truncate text-xs text-gray-500">{s.email}</span>
                  <span className="block text-xs text-gray-400">
                    学習 {s.studies}・評価 {s.evaluations}・最終評価 {fmt(s.lastEvaluatedAt)}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </aside>

        <section
          className={`min-w-0 flex-1 overflow-y-auto p-4 text-sm lg:block lg:p-6 ${selected ? "" : "hidden"}`}
        >
          {!selected && <p className="text-gray-500">左の一覧から学生を選んでください。</p>}
          {selected && (
            <>
              <button
                onClick={() => setSelected(null)}
                className="mb-3 rounded-md border border-gray-300 px-3 py-2 lg:hidden"
              >
                ← 学生の一覧
              </button>
              <h2 className="mb-1 text-lg font-semibold">{selected.displayName}</h2>
              <p className="mb-4 text-xs break-words text-gray-500">
                {selected.email}・最終ログイン {fmt(selected.lastLoginAt)}
              </p>
              {studies === null && <p className="text-gray-500">読み込み中…</p>}
              {studies?.length === 0 && <p className="text-gray-500">単元の学習はまだありません。</p>}
              {/* スマホでは、1 行を 1 枚のカードのように縦に並べる */}
              <table className="mb-6 w-full border-collapse text-left max-md:block">
                <thead className="text-xs text-gray-500 max-md:hidden">
                  <tr className="border-b border-gray-200">
                    <th className="py-1 pr-2">単元（資料）</th>
                    <th className="py-1 pr-2">開始</th>
                    <th className="py-1 pr-2">段階</th>
                    <th className="py-1">評価の経過（左が最初、右端が最新＝代表）</th>
                  </tr>
                </thead>
                <tbody className="max-md:block">
                  {studies?.map((st) => (
                    <tr key={st.conversationId} className="border-b border-gray-100 align-top max-md:block max-md:py-2">
                      <td className="py-2 pr-2 max-md:block max-md:py-0.5 max-md:font-medium">
                        {st.unitTitle}
                        <span className="block text-xs text-gray-400">{st.filename}</span>
                      </td>
                      <td className="py-2 pr-2 text-xs max-md:inline-block max-md:py-0.5">{fmt(st.startedAt)}</td>
                      <td className="py-2 pr-2 text-xs max-md:inline-block max-md:py-0.5">{STAGE[st.stage] ?? st.stage}</td>
                      <td className="py-2 max-md:block max-md:py-1">
                        {st.evaluations.length === 0 && <span className="text-xs text-gray-400">未評価</span>}
                        <span className="flex flex-wrap items-center gap-1">
                          {st.evaluations.map((e, i) => (
                            <span key={e.id} className="flex items-center gap-1">
                              {i > 0 && <span className="text-gray-300">→</span>}
                              <button
                                onClick={() => openEvaluation(e.id)}
                                title={`${e.attempt} 回目・${fmt(e.createdAt)}・評価基準 版 ${e.rubricVersion}`}
                                className={`rounded border px-2 py-2 text-xs lg:py-0.5 ${
                                  detail?.id === e.id ? "ring-2 ring-blue-400" : ""
                                } ${e.latest ? "border-blue-400 bg-blue-50 font-semibold" : "border-gray-300"}`}
                              >
                                {e.score}/{e.maxScore}
                                {e.unrated > 0 && <span className="text-gray-400">（評価なし {e.unrated}）</span>}
                                {e.latest && " 代表"}
                              </button>
                            </span>
                          ))}
                        </span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>

              {detail && (
                <div className="rounded border border-gray-200 p-3 lg:p-4">
                  <h3 className="mb-1 font-semibold">
                    {detail.study.unitTitle}・{detail.summary.attempt} 回目の評価
                    {detail.summary.latest ? "（代表）" : ""}
                  </h3>
                  <p className="mb-3 text-xs text-gray-500">
                    {fmt(detail.summary.createdAt)}・得点 {detail.summary.score}/{detail.summary.maxScore}・評価基準 版{" "}
                    {detail.rubric.version}・採点モデル {detail.summary.model}
                  </p>
                  {detail.items.map((it) => {
                    const criterion = detail.rubric.criteria.find((c) => c.id === it.criterionId);
                    return (
                      <div key={it.criterionId} className="mb-4 border-b border-gray-100 pb-3">
                        <p>
                          <span className="font-medium">{it.objective}</span>{" "}
                          <span className="ml-1 rounded bg-gray-100 px-1.5">
                            {it.level === null ? "評価なし" : `${it.level} / ${it.maxLevel}`}
                          </span>
                        </p>
                        {criterion && it.level !== null && (
                          <p className="text-xs text-gray-500">
                            基準 {it.level}: {criterion.levels.find((l) => l.level === it.level)?.description}
                          </p>
                        )}
                        <p className="mt-1 text-gray-700">理由: <MathText text={it.reason} /></p>
                        {it.evidence.map((ev) => (
                          <div key={ev.id} className="mt-2 rounded bg-gray-50 p-2 text-xs">
                            {ev.question && (
                              <p className="mb-1 line-clamp-4 whitespace-pre-wrap text-gray-500">
                                先生: <MathText text={ev.question} />
                              </p>
                            )}
                            <p className="whitespace-pre-wrap">
                              学生（回答 #{ev.id}・{ev.stage ? STAGE[ev.stage] : "—"}・{fmt(ev.createdAt)}）:{" "}
                              {ev.content !== null ? <MathText text={ev.content} /> : <span className="text-gray-400">（相談の発言のため表示しません）</span>}
                            </p>
                          </div>
                        ))}
                      </div>
                    );
                  })}
                  {detail.feedback && (
                    <div>
                      <p className="font-medium">学生へのフィードバック</p>
                      <p className="whitespace-pre-wrap text-gray-700"><MathText text={detail.feedback} /></p>
                      {detail.feedbackUsesConsultation && (
                        <p className="mt-1 text-xs text-gray-400">
                          このフィードバックは学生の相談の内容も踏まえています（相談の発言そのものは表示しません）。
                        </p>
                      )}
                    </div>
                  )}
                </div>
              )}
            </>
          )}
        </section>
      </div>
    </main>
  );
}
