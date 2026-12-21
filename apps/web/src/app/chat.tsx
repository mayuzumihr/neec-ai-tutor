"use client";
import { useEffect, useRef, useState } from "react";
import { apiFetch } from "@/lib/api";
import { readSse } from "@/lib/sse";
import Materials from "./materials";

type Conversation = { id: number; title: string | null; updatedAt: string };
/** 返答が参照した資料の箇所。rank は返答中の [1] [2] の番号 */
type Source = {
  rank: number;
  materialId: number | null;
  filename: string;
  pageNumber: number | null;
};
type Turn = {
  id: number | null; // 送信中・生成中は null
  role: "USER" | "ASSISTANT";
  content: string;
  status: "COMPLETED" | "INTERRUPTED" | "STREAMING";
  sources?: Source[];
};

export default function Chat() {
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [currentId, setCurrentId] = useState<number | null>(null);
  const [turns, setTurns] = useState<Turn[]>([]);
  const [input, setInput] = useState("");
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const bottomRef = useRef<HTMLDivElement>(null);

  async function loadConversations() {
    const res = await fetch("/api/conversations");
    if (res.ok) setConversations(await res.json());
  }

  async function openConversation(id: number) {
    setCurrentId(id);
    setError(null);
    const res = await fetch(`/api/conversations/${id}/turns`);
    setTurns(res.ok ? await res.json() : []);
  }

  useEffect(() => {
    fetch("/api/conversations")
      .then((r) => (r.ok ? r.json() : []))
      .then(setConversations);
  }, []);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [turns]);

  function newConversation() {
    setCurrentId(null);
    setTurns([]);
    setError(null);
  }

  // 最後の発話（生成中の先生の返答）だけを書き換える
  function updateLast(f: (t: Turn) => Turn) {
    setTurns((ts) => [...ts.slice(0, -1), f(ts[ts.length - 1])]);
  }

  async function send() {
    const content = input.trim();
    if (!content || sending) return;
    setSending(true);
    setError(null);
    setInput("");
    setTurns((ts) => [
      ...ts,
      { id: null, role: "USER", content, status: "COMPLETED" },
      { id: null, role: "ASSISTANT", content: "", status: "STREAMING" },
    ]);

    try {
      let id = currentId;
      if (id === null) {
        const res = await apiFetch("/api/conversations", { method: "POST" });
        if (!res.ok) throw new Error(`会話を作れませんでした（${res.status}）`);
        id = (await res.json()).id as number;
        setCurrentId(id);
      }

      const res = await apiFetch(`/api/conversations/${id}/messages`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ content }),
      });
      if (!res.ok) throw new Error(`送信に失敗しました（${res.status}）`);

      let finished = false;
      for await (const ev of readSse(res)) {
        const data = JSON.parse(ev.data);
        if (ev.event === "user") {
          setTurns((ts) =>
            ts.map((t, i) =>
              i === ts.length - 2 ? { ...t, id: data.turnId } : t,
            ),
          );
        } else if (ev.event === "sources") {
          updateLast((t) => ({ ...t, sources: data.sources }));
        } else if (ev.event === "delta") {
          updateLast((t) => ({ ...t, content: t.content + data.text }));
        } else if (ev.event === "done") {
          updateLast((t) => ({ ...t, id: data.turnId, status: "COMPLETED" }));
          finished = true;
        } else if (ev.event === "error") {
          throw new Error(data.message);
        }
      }
      if (!finished) throw new Error("返答が途中で途切れました");
    } catch (e) {
      updateLast((t) =>
        t.role === "ASSISTANT" ? { ...t, status: "INTERRUPTED" } : t,
      );
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setSending(false);
      loadConversations();
    }
  }

  return (
    <div className="flex h-[calc(100vh-56px)] min-h-0">
      <aside className="flex w-64 shrink-0 flex-col gap-4 overflow-y-auto border-r border-gray-200 p-3">
        <Materials />
        <div>
          <h2 className="mb-2 text-xs font-semibold text-gray-500">会話</h2>
          <button
            onClick={newConversation}
            className="mb-3 w-full rounded-md border border-gray-300 px-3 py-2 text-sm hover:bg-gray-50"
          >
            ＋ 新しい会話
          </button>
          <ul className="space-y-1">
            {conversations.map((c) => (
              <li key={c.id}>
                <button
                  onClick={() => openConversation(c.id)}
                  className={`w-full truncate rounded-md px-3 py-2 text-left text-sm hover:bg-gray-100 ${
                    c.id === currentId ? "bg-gray-100 font-medium" : ""
                  }`}
                >
                  {c.title ?? "（無題）"}
                </button>
              </li>
            ))}
          </ul>
        </div>
      </aside>

      <section className="flex min-w-0 flex-1 flex-col">
        <div className="flex-1 space-y-4 overflow-y-auto p-6">
          {turns.length === 0 && (
            <p className="text-gray-500">
              先生に、学びたいことや分からないことを話しかけてみましょう。
            </p>
          )}
          {turns.map((t, i) => (
            <div
              key={t.id ?? `pending-${i}`}
              className={t.role === "USER" ? "flex justify-end" : "flex"}
            >
              <div
                className={`max-w-[75%] whitespace-pre-wrap rounded-2xl px-4 py-2 ${
                  t.role === "USER"
                    ? "bg-blue-600 text-white"
                    : "bg-gray-100 text-gray-900"
                }`}
              >
                {t.content || (t.status === "STREAMING" ? "…" : "")}
                {t.sources && t.sources.length > 0 && (
                  <span className="mt-2 block border-t border-gray-200 pt-1 text-xs text-gray-500">
                    出典:{" "}
                    {t.sources.map((s) => (
                      <span key={s.rank} className="mr-2">
                        [{s.rank}] {s.filename}
                        {s.pageNumber ? ` p.${s.pageNumber}` : ""}
                        {s.materialId === null ? "（削除済み）" : ""}
                      </span>
                    ))}
                  </span>
                )}
                {t.status === "INTERRUPTED" && (
                  <span className="mt-1 block text-xs text-red-600">
                    （返答が途中で止まりました）
                  </span>
                )}
              </div>
            </div>
          ))}
          <div ref={bottomRef} />
        </div>

        {error && <p className="px-6 pb-2 text-sm text-red-600">{error}</p>}

        <form
          className="flex gap-2 border-t border-gray-200 p-4"
          onSubmit={(e) => {
            e.preventDefault();
            send();
          }}
        >
          <textarea
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={(e) => {
              // Enter で送信、Shift+Enter で改行（IME 変換中の Enter は送信しない）
              if (
                e.key === "Enter" &&
                !e.shiftKey &&
                !e.nativeEvent.isComposing
              ) {
                e.preventDefault();
                send();
              }
            }}
            rows={2}
            maxLength={4000}
            placeholder="メッセージを入力（Enter で送信、Shift+Enter で改行）"
            className="flex-1 resize-none rounded-md border border-gray-300 px-3 py-2 focus:outline-none focus:ring-2 focus:ring-blue-500"
          />
          <button
            type="submit"
            disabled={sending || !input.trim()}
            className="rounded-md bg-blue-600 px-4 py-2 text-white disabled:opacity-40"
          >
            送信
          </button>
        </form>
      </section>
    </div>
  );
}
