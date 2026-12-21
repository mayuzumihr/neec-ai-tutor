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

const ACCEPT = ".pdf,.md,.markdown,.txt,.html,.htm,.docx,.pptx,.xlsx,.csv";
const MAX_BYTES = 20 * 1024 * 1024;

/** 資料のアップロード・一覧・削除。先生は会話のたびにここの資料から関係する箇所を探して答える */
export default function Materials() {
  const [materials, setMaterials] = useState<Material[]>([]);
  const [uploading, setUploading] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const inputRef = useRef<HTMLInputElement>(null);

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
          className="rounded border border-gray-300 px-2 py-0.5 text-xs hover:bg-gray-50 disabled:opacity-40"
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
          <li key={m.id} className="group flex items-center gap-1 text-xs">
            <span className="flex-1 truncate" title={m.error ?? m.filename}>
              {m.status === "FAILED" ? "⚠ " : ""}
              {m.filename}
            </span>
            <span className="shrink-0 text-gray-400">
              {m.status === "READY" ? (m.pageCount ? `${m.pageCount}p` : "") : m.status === "FAILED" ? "失敗" : "処理中"}
            </span>
            <button
              onClick={() => remove(m)}
              className="shrink-0 text-gray-400 opacity-0 hover:text-red-600 group-hover:opacity-100"
              aria-label={`${m.filename} を削除`}
            >
              ×
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}
