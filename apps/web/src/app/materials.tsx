"use client";
import { useEffect, useRef, useState } from "react";
import { apiFetch } from "@/lib/api";

type Material = {
  id: number;
  filename: string;
  status: "PROCESSING" | "READY" | "FAILED";
  error: string | null;
  pageCount: number | null;
  chunkCount: number | null;
};

type Unit = {
  id: number;
  position: number;
  title: string;
  summary: string;
  objectives: string[];
  pageFrom: number | null;
  pageTo: number | null;
};

const ACCEPT = ".pdf,.md,.markdown,.txt,.html,.htm,.docx,.pptx,.xlsx,.csv";
const MAX_BYTES = 20 * 1024 * 1024;

/** 資料のアップロード・一覧・削除。先生は会話のたびにここの資料から関係する箇所を探して答える */
export default function Materials({ onStartUnit }: { onStartUnit: (unitId: number) => void }) {
  const [materials, setMaterials] = useState<Material[]>([]);
  const [uploading, setUploading] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const [openId, setOpenId] = useState<number | null>(null);
  const [units, setUnits] = useState<Unit[] | null>(null);
  const [planning, setPlanning] = useState(false);

  async function toggle(m: Material) {
    if (openId === m.id) {
      setOpenId(null);
      return;
    }
    setOpenId(m.id);
    setUnits(null);
    const res = await fetch(`/api/materials/${m.id}/units`);
    setUnits(res.ok ? await res.json() : []);
  }

  async function plan(m: Material) {
    setError(null);
    setPlanning(true);
    try {
      const res = await apiFetch(`/api/materials/${m.id}/units`, { method: "POST" });
      if (!res.ok) throw new Error(`${m.filename}: 単元構成を作れませんでした（${res.status}）`);
      setUnits(await res.json());
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setPlanning(false);
    }
  }

  useEffect(() => {
    fetch("/api/materials")
      .then((r) => (r.ok ? r.json() : []))
      .then(setMaterials);
  }, []);

  async function reload() {
    const res = await fetch("/api/materials");
    if (res.ok) setMaterials(await res.json());
  }

  async function upload(file: File) {
    setError(null);
    if (file.size > MAX_BYTES) {
      setError(`${file.name}: ファイルは 20MB までです`);
      return;
    }
    setUploading(file.name);
    try {
      const body = new FormData();
      body.append("file", file);
      const res = await apiFetch("/api/materials", { method: "POST", body });
      if (!res.ok) throw new Error(`${file.name}: アップロードに失敗しました（${res.status}）`);
      const m: Material = await res.json();
      if (m.status === "FAILED") setError(`${m.filename}: ${m.error ?? "取り込みに失敗しました"}`);
      await reload();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setUploading(null);
      if (inputRef.current) inputRef.current.value = "";
    }
  }

  async function remove(m: Material) {
    if (!confirm(`「${m.filename}」を削除しますか？`)) return;
    const res = await apiFetch(`/api/materials/${m.id}`, { method: "DELETE" });
    if (!res.ok) setError(`${m.filename}: 削除に失敗しました（${res.status}）`);
    await reload();
  }

  return (
    <div>
      <div className="mb-2 flex items-center justify-between">
        <h2 className="text-xs font-semibold text-gray-500">資料</h2>
        <button
          onClick={() => inputRef.current?.click()}
          disabled={uploading !== null}
          className="rounded border border-gray-300 px-3 py-2 text-xs hover:bg-gray-50 disabled:opacity-40 lg:px-2 lg:py-0.5"
        >
          ＋ 追加
        </button>
        <input
          ref={inputRef}
          type="file"
          accept={ACCEPT}
          className="hidden"
          onChange={(e) => e.target.files?.[0] && upload(e.target.files[0])}
        />
      </div>
      {uploading && <p className="mb-1 text-xs text-gray-500">「{uploading}」を取り込み中…（大きな資料は 1 分ほどかかります）</p>}
      {error && <p className="mb-1 text-xs text-red-600">{error}</p>}
      {materials.length === 0 && !uploading && (
        <p className="text-xs text-gray-400">PDF やテキストを追加すると、先生がその内容を元に答えます。</p>
      )}
      <ul className="space-y-1">
        {materials.map((m) => (
          <li key={m.id} className="text-xs">
            <div className="group flex items-center gap-1">
            <button
              onClick={() => m.status === "READY" && toggle(m)}
              className="min-w-0 flex-1 truncate py-2 text-left hover:underline lg:py-0"
              title={m.error ?? m.filename}
            >
              {m.status === "READY" ? (openId === m.id ? "▾ " : "▸ ") : ""}
              {m.status === "FAILED" ? "⚠ " : ""}
              {m.filename}
            </button>
            <span className="shrink-0 text-gray-400">
              {m.status === "READY" ? (m.pageCount ? `${m.pageCount}p` : "") : m.status === "FAILED" ? "失敗" : "処理中"}
            </span>
            <button
              onClick={() => remove(m)}
              className="shrink-0 px-2 py-2 text-gray-400 hover:text-red-600 pointer-fine:opacity-0 pointer-fine:group-hover:opacity-100 pointer-fine:focus-visible:opacity-100 lg:px-0 lg:py-0"
              aria-label={`${m.filename} を削除`}
            >
              ×
            </button>
            </div>
            {openId === m.id && (
              <div className="mt-1 mb-2 ml-3 border-l border-gray-200 pl-2">
                {units === null ? (
                  <p className="text-gray-400">読み込み中…</p>
                ) : (
                  <>
                    {units.length === 0 && !planning && <p className="mb-1 text-gray-400">単元構成はまだありません。</p>}
                    <ol className="space-y-1">
                      {units.map((u) => (
                        <li key={u.id}>
                          <details>
                            <summary className="cursor-pointer py-1.5 lg:py-0">
                              {u.position}. {u.title}
                              {u.pageFrom ? (
                                <span className="text-gray-400">
                                  {" "}
                                  p.{u.pageFrom}
                                  {u.pageTo !== u.pageFrom ? `–${u.pageTo}` : ""}
                                </span>
                              ) : null}
                            </summary>
                            <p className="mt-1 text-gray-600">{u.summary}</p>
                            <ul className="mt-1 list-disc pl-4 text-gray-600">
                              {u.objectives.map((o, i) => (
                                <li key={i}>{o}</li>
                              ))}
                            </ul>
                            <button
                              onClick={() => onStartUnit(u.id)}
                              className="mt-1 rounded bg-blue-600 px-3 py-2 lg:px-2 lg:py-0.5 text-white hover:bg-blue-700"
                            >
                              この単元を学ぶ
                            </button>
                          </details>
                        </li>
                      ))}
                    </ol>
                    <button
                      onClick={() => {
                        if (units.length === 0 || confirm("今の単元構成を作り直しますか？")) plan(m);
                      }}
                      disabled={planning}
                      className="mt-1 rounded border border-gray-300 px-3 py-2 lg:px-2 lg:py-0.5 hover:bg-gray-50 disabled:opacity-40"
                    >
                      {planning ? "作成中…（数十秒かかります）" : units.length === 0 ? "単元構成を作る" : "作り直す"}
                    </button>
                  </>
                )}
              </div>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}
