"use client";
import { useEffect, useRef, useState } from "react";
import { apiFetch } from "@/lib/api";
import { readSse } from "@/lib/sse";
import { Speaker } from "@/lib/speaker";
import { VoiceRecorder } from "@/lib/recorder";
import { VoiceActivityListener } from "@/lib/listener";
import { type Mood, moodOfReply } from "@/lib/mood";
import Character from "./character";
import Materials from "./materials";
import StudyPanel, { type Evaluation, type Rubric, type Stage, nextStage, stageLabel } from "./study-panel";

type Conversation = {
  id: number;
  title: string | null;
  updatedAt: string;
  stage: Stage | null; // 単元の学習のときだけ
  unitTitle: string | null;
};
/** 返答が参照した資料の箇所。rank は返答中の [1] [2] の番号 */
type Source = {
  rank: number;
  materialId: number | null;
  filename: string;
  pageNumber: number | null;
};
/** 選べる先生（声・見た目・口調だけが違い、教える内容と評価は同じ） */
type Persona = { id: string; name: string; description: string };
/** 会話モードで返答を待つ間の相づち（画面には出さず、保存もしない）。同意や正解に聞こえる言葉は入れない */
const NEUTRAL_FILLERS = ["はい。"] as const;
const FILLERS = [...NEUTRAL_FILLERS, "なるほど。", "えっと。"] as const;

const PREVIEW_TEXT = "こんにちは！一緒に勉強していきましょう。わからないところは、いつでも聞いてくださいね。";

type Turn = {
  id: number | null; // 送信中・生成中は null
  role: "USER" | "ASSISTANT";
  content: string;
  status: "COMPLETED" | "INTERRUPTED" | "STREAMING";
  sources?: Source[];
  stage?: Stage | null;
};

export default function Chat() {
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [currentId, setCurrentId] = useState<number | null>(null);
  const [turns, setTurns] = useState<Turn[]>([]);
  const [input, setInput] = useState("");
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const bottomRef = useRef<HTMLDivElement>(null);
  const [current, setCurrent] = useState<Conversation | null>(null);
  const [rubric, setRubric] = useState<Rubric | null>(null);
  const [evaluation, setEvaluation] = useState<Evaluation | null>(null);
  const [busyNote, setBusyNote] = useState<string | null>(null);

  // 先生の選択
  const [personas, setPersonas] = useState<Persona[]>([]);
  const [persona, setPersona] = useState<string | null>(null);
  const [pickerOpen, setPickerOpen] = useState(false);
  useEffect(() => {
    void Promise.all([
      fetch("/api/personas").then((r) => (r.ok ? r.json() : [])),
      fetch("/api/me").then((r) => (r.ok ? r.json() : null)),
    ]).then(([list, me]: [Persona[], { persona?: string } | null]) => {
      setPersonas(list);
      setPersona(me?.persona ?? list[0]?.id ?? null);
    });
  }, []);
  const currentPersona = personas.find((p) => p.id === persona);
  async function choosePersona(id: string) {
    const prev = persona;
    setPersona(id);
    setPickerOpen(false);
    const res = await apiFetch("/api/me/persona", {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ persona: id }),
    }).catch(() => null);
    if (!res?.ok) {
      setPersona(prev);
      setError("先生を変更できませんでした。もう一度お試しください。");
    }
  }

  // 読み上げ
  const speakerRef = useRef<Speaker | null>(null);
  const [ttsOn, setTtsOn] = useState(() => localStorage.getItem("ttsOn") === "true");
  const [speaking, setSpeaking] = useState(false);
  function speaker() {
    if (!speakerRef.current) {
      const s = new Speaker();
      s.onSpeakingChange = setSpeaking;
      speakerRef.current = s;
    }
    speakerRef.current.enabled = ttsOn;
    speakerRef.current.persona = persona;
    return speakerRef.current;
  }
  function toggleTts() {
    const next = !ttsOn;
    setTtsOn(next);
    localStorage.setItem("ttsOn", String(next));
    const s = speaker();
    s.enabled = next;
    if (next) s.unlock();
    else s.stop();
  }
  const last = turns[turns.length - 1];
  const streaming = sending && last?.role === "ASSISTANT" && last.status === "STREAMING";
  // 先生の表情。評価の直後は結果に合わせ、次の発話が増えたら会話に合わせる
  const [evalMood, setEvalMood] = useState<{ id: number; turns: number; mood: Mood } | null>(null);
  const replyMood = last?.role === "ASSISTANT" ? moodOfReply(last.content) : null;
  const mood: Mood =
    busyNote || (streaming && !last?.content)
      ? "think"
      : evalMood && evalMood.id === currentId && evalMood.turns === turns.length
        ? evalMood.mood
        : (replyMood ?? (streaming || speaking ? "explain" : "neutral"));
  useEffect(() => () => speakerRef.current?.stop(), []);

  // 音声入力: 録音 → 書き起こし → 入力欄へ（送信は学習者が確かめてから）
  const MAX_RECORD_SECONDS = 60;
  const recorderRef = useRef<VoiceRecorder | null>(null);
  const autoStopRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const [mic, setMic] = useState<"idle" | "recording" | "transcribing">("idle");
  const [recSeconds, setRecSeconds] = useState(0);
  useEffect(() => {
    if (mic !== "recording") return;
    const timer = setInterval(() => setRecSeconds((s) => s + 1), 1000);
    return () => clearInterval(timer);
  }, [mic]);
  useEffect(
    () => () => {
      recorderRef.current?.cancel();
      if (autoStopRef.current) clearTimeout(autoStopRef.current);
    },
    [],
  );

  // 会話モード: 話し始め・話し終わりを音量で見分け、書き起こして自動で送る。先生が話し終えたらまた聞く。
  // 先生の読み上げ中に話し始めたら読み上げを止める（割り込み）
  const listenerRef = useRef<VoiceActivityListener | null>(null);
  const [convOn, setConvOn] = useState(false);
  // 先生の読み上げ中の割り込み。スピーカーだと先生の声を拾って読み上げが途中で止まる（実測）ので、既定はオフ（イヤホン向け）
  const [bargeIn, setBargeIn] = useState(false);
  function toggleBargeIn() {
    setBargeIn((on) => {
      localStorage.setItem("tutor.bargeIn", on ? "off" : "on");
      return !on;
    });
  }

  const [convPhase, setConvPhase] = useState<"listening" | "hearing" | "transcribing">("listening");
  const [micLevel, setMicLevel] = useState(0);
  const pendingRef = useRef<string | null>(null);

  async function toggleConversation() {
    if (convOn) {
      listenerRef.current?.stop();
      listenerRef.current = null;
      setConvOn(false);
      return;
    }
    setError(null);
    setBargeIn(localStorage.getItem("tutor.bargeIn") === "on");
    // 会話モードは読み上げが前提
    if (!ttsOn) toggleTts();
    else speaker().unlock();
    const listener = new VoiceActivityListener();
    listener.onLevel = setMicLevel;
    listener.onSpeechStart = () => utteranceHandlers.current.start();
    listener.onUtterance = (wav) => void utteranceHandlers.current.end(wav);
    listener.onEarlyUtterance = (wav) => utteranceHandlers.current.early(wav);
    listener.onEarlyDiscard = discardEarly;
    try {
      await listener.start();
    } catch {
      setError("マイクを使えませんでした。ブラウザのアドレスバーからマイクの使用を許可してください。");
      return;
    }
    listenerRef.current = listener;
    setConvPhase("listening");
    setConvOn(true);
  }

  /** 声での操作（単元の学習中だけ）。短い発話が「次に進みます」「評価してください」なら、ボタンと同じことをする */
  function voiceCommand(text: string): boolean {
    if (!current?.stage) return false;
    const t = text.replace(/[。、，．！!？?\s]/g, "");
    if (t.length > 20) return false;
    const next = nextStage(current.stage);
    if (next && /(次|つぎ)(の段階)?(へ|に)?(進|すす)|先に進/.test(t)) {
      void advance(next);
      return true;
    }
    if ((current.stage === "CHECK" || current.stage === "DONE") && /評価(して|する|を?お願い)/.test(t)) {
      void evaluate();
      return true;
    }
    return false;
  }

  /** 音声を書き起こす。直前の先生の発言を手がかりに渡す（用語の聞き取りがよくなる） */
  async function transcribe(wav: Blob, signal?: AbortSignal) {
    const form = new FormData();
    form.append("audio", wav, "voice.wav");
    const lastTutor = [...turns].reverse().find((t) => t.role === "ASSISTANT")?.content;
    if (lastTutor) form.append("context", lastTutor.slice(-500));
    const res = await apiFetch("/api/voice/transcription", { method: "POST", body: form, signal });
    if (!res.ok) throw new Error(`書き起こしに失敗しました（${res.status}）`);
    return (await res.json()) as { text: string; silent: boolean };
  }

  // 話し終わりと決まる前に始めた書き起こし（待ち時間を縮める）。話が続いたら捨てる
  const earlyRef = useRef<{ result: ReturnType<typeof transcribe>; abort: AbortController } | null>(null);
  function startEarly(wav: Blob) {
    const abort = new AbortController();
    const result = transcribe(wav, abort.signal);
    result.catch(() => {}); // 失敗は使うときに扱う（捨てたものは無視する）
    earlyRef.current = { result, abort };
  }
  function discardEarly() {
    earlyRef.current?.abort.abort();
    earlyRef.current = null;
  }

  async function onUtterance(wav: Blob) {
    setConvPhase("transcribing");
    const early = earlyRef.current;
    earlyRef.current = null;
    try {
      // 先に始めた分が失敗していたら、もう一度書き起こす
      const { text } = await (early ? early.result.catch(() => transcribe(wav)) : transcribe(wav));
      if (!text) return; // 物音などは黙って捨てる
      if (voiceCommand(text)) return;
      // 先生の返答の生成中に割り込んだ発話は、生成が終わってから送る
      if (sending) pendingRef.current = text;
      else void send(text);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setConvPhase("listening");
    }
  }

  // リスナーのコールバックから、いつも最新の状態を見る関数を呼ぶ
  const utteranceHandlers = useRef<{
    start: () => void;
    early: (wav: Blob) => void;
    end: (wav: Blob) => Promise<void>;
  }>({
    start: () => {},
    early: () => {},
    end: async () => {},
  });
  useEffect(() => {
    utteranceHandlers.current = {
      start: () => {
        if (speakerRef.current && speaking) speakerRef.current.interrupt();
        setConvPhase("hearing");
      },
      early: startEarly,
      end: onUtterance,
    };
  });
  // 返答の生成中・書き起こし中・読み上げ直後は聞かない。読み上げ中は割り込みを許すときだけ聞く（判定は厳しめ）
  useEffect(() => {
    listenerRef.current?.setMode(
      convPhase === "transcribing" || (sending && !speaking)
        ? "paused"
        : speaking
          ? bargeIn
            ? "speaking"
            : "paused"
          : "listening",
    );
  }, [convPhase, sending, speaking, bargeIn, convOn]);
  useEffect(() => {
    if (sending || !pendingRef.current) return;
    const text = pendingRef.current;
    pendingRef.current = null;
    void send(text);
  });
  useEffect(() => () => listenerRef.current?.stop(), []);

  // 会話モードの間は、選んでいる先生の声で相づちを用意しておく
  useEffect(() => {
    if (convOn && speakerRef.current) {
      speakerRef.current.persona = persona;
      void speakerRef.current.prepareFillers(FILLERS);
    }
  }, [convOn, persona]);

  const convStatus = !convOn
    ? ""
    : convPhase === "hearing"
      ? "聞いています…"
      : convPhase === "transcribing"
        ? "聞き取っています…"
        : speaking
          ? bargeIn
            ? "話しています（話しかけると止まります）"
            : "話しています（話し終わったら聞きます）"
          : sending
            ? "考えています…"
            : "どうぞ話してください";

  async function startRecording() {
    setError(null);
    speakerRef.current?.stop(); // 先生の声を拾わないように
    const recorder = new VoiceRecorder();
    try {
      await recorder.start();
    } catch {
      setError("マイクを使えませんでした。ブラウザのアドレスバーからマイクの使用を許可してください。");
      return;
    }
    recorderRef.current = recorder;
    setRecSeconds(0);
    setMic("recording");
    autoStopRef.current = setTimeout(() => void stopRecording(), MAX_RECORD_SECONDS * 1000);
  }

  async function stopRecording() {
    const recorder = recorderRef.current;
    if (!recorder) return;
    recorderRef.current = null;
    if (autoStopRef.current) clearTimeout(autoStopRef.current);
    setMic("transcribing");
    try {
      const wav = await recorder.stop();
      const { text, silent } = await transcribe(wav);
      if (silent || !text) {
        setError("声が聞き取れませんでした。マイクに近づいて、もう一度話してください。");
      } else {
        setInput((v) => (v.trim() ? v.trimEnd() + " " : "") + text);
        inputRef.current?.focus();
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setMic("idle");
    }
  }

  /** 単元の学習なら、評価基準と最新の評価を読み込む */
  async function loadStudy(c: Conversation) {
    setCurrent(c);
    setRubric(null);
    setEvaluation(null);
    if (!c.stage) return;
    const [r, e] = await Promise.all([
      fetch(`/api/conversations/${c.id}/rubric`),
      fetch(`/api/conversations/${c.id}/evaluations`),
    ]);
    if (r.ok) setRubric(await r.json());
    if (e.ok) setEvaluation(((await e.json()) as Evaluation[])[0] ?? null);
  }

  async function loadConversations() {
    const res = await fetch("/api/conversations");
    if (res.ok) setConversations(await res.json());
  }

  async function openConversation(id: number) {
    setCurrentId(id);
    setError(null);
    const [res, conv] = await Promise.all([
      fetch(`/api/conversations/${id}/turns`),
      fetch(`/api/conversations/${id}`),
    ]);
    setTurns(res.ok ? await res.json() : []);
    if (conv.ok) await loadStudy(await conv.json());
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
    setCurrent(null);
    setTurns([]);
    setError(null);
  }

  /** 単元の学習を始める: 会話を作り（評価基準を確定）、提示の段階を先生から始める */
  async function startUnit(unitId: number) {
    if (sending) return;
    if (ttsOn) speaker().unlock();
    setError(null);
    setSending(true);
    setBusyNote("学習の準備中です（評価基準を作っています）…");
    try {
      const res = await apiFetch(`/api/conversations?unitId=${unitId}`, { method: "POST" });
      if (!res.ok) throw new Error(`学習を始められませんでした（${res.status}）`);
      const c: Conversation = await res.json();
      setCurrentId(c.id);
      setTurns([]);
      await loadStudy(c);
      setBusyNote(null);
      await streamTurn(c.id, `/api/conversations/${c.id}/stage`, { stage: "PRESENT", voice: convOn }, false);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusyNote(null);
      setSending(false);
      loadConversations();
    }
  }

  async function advance(stage: Stage) {
    if (currentId === null || sending) return;
    if (ttsOn) speaker().unlock();
    setError(null);
    setSending(true);
    try {
      await streamTurn(currentId, `/api/conversations/${currentId}/stage`, { stage, voice: convOn }, false);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setSending(false);
      loadConversations();
    }
  }

  async function evaluate() {
    if (currentId === null || sending) return;
    setError(null);
    setSending(true);
    setBusyNote("評価しています（1 分ほどかかります）…");
    try {
      const res = await apiFetch(`/api/conversations/${currentId}/evaluations`, { method: "POST" });
      if (!res.ok) throw new Error(`評価に失敗しました（${res.status}）`);
      const result: Evaluation = await res.json();
      setEvaluation(result);
      const good = result.items.every((i) => i.level !== null && i.level >= i.maxLevel - 1);
      setEvalMood({ id: currentId, turns: turns.length, mood: good ? "praise" : "encourage" });
      if (convOn) {
        const v = speaker();
        v.begin();
        v.push("評価が終わりました。画面で結果を確認してください。分からなかったところを、一緒に振り返りましょう。");
        v.end();
      }
      setCurrent((c) => (c ? { ...c, stage: "DONE" } : c));
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusyNote(null);
      setSending(false);
    }
  }

  // 最後の発話（生成中の先生の返答）だけを書き換える
  function updateLast(f: (t: Turn) => Turn) {
    setTurns((ts) => [...ts.slice(0, -1), f(ts[ts.length - 1])]);
  }

  /** text を渡すと入力欄ではなくその文を送る（会話モード） */
  async function send(text?: string) {
    const content = (text ?? input).trim();
    if (!content || sending) return;
    if (ttsOn) speaker().unlock();
    setSending(true);
    setError(null);
    if (text === undefined) setInput("");
    try {
      let id = currentId;
      if (id === null) {
        const res = await apiFetch("/api/conversations", { method: "POST" });
        if (!res.ok) throw new Error(`会話を作れませんでした（${res.status}）`);
        id = (await res.json()).id as number;
        setCurrentId(id);
      }

      await streamTurn(id, `/api/conversations/${id}/messages`, { content, voice: convOn }, true);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setSending(false);
      loadConversations();
    }
  }

  /**
   * 先生の返答を SSE で受けて表示する。withUser なら学習者の発話も並べる（段階の始まりは先生だけ）
   */
  async function streamTurn(id: number, url: string, payload: object, withUser: boolean) {
    const content = withUser ? (payload as { content: string }).content : "";
    setTurns((ts) => [
      ...ts,
      ...(withUser ? [{ id: null, role: "USER" as const, content, status: "COMPLETED" as const }] : []),
      { id: null, role: "ASSISTANT", content: "", status: "STREAMING" },
    ]);
    const voice = speaker();
    voice.begin();
    // 会話モードでは、返答を待つ間に短い相づちを返す。確認の段階では正誤に聞こえない「はい。」だけにする
    if (withUser && convOn) voice.filler(current?.stage === "CHECK" ? NEUTRAL_FILLERS : FILLERS);
    try {
      const res = await apiFetch(url, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      if (!res.ok) {
        const detail = await res.json().catch(() => null);
        throw new Error(detail?.detail ?? `送信に失敗しました（${res.status}）`);
      }

      let finished = false;
      for await (const ev of readSse(res)) {
        const data = JSON.parse(ev.data);
        if (ev.event === "stage") {
          setCurrent((c) => (c && c.id === id ? { ...c, stage: data.stage } : c));
        } else if (ev.event === "user") {
          setTurns((ts) =>
            ts.map((t, i) =>
              i === ts.length - 2 ? { ...t, id: data.turnId } : t,
            ),
          );
        } else if (ev.event === "sources") {
          updateLast((t) => ({ ...t, sources: data.sources }));
        } else if (ev.event === "delta") {
          updateLast((t) => ({ ...t, content: t.content + data.text }));
          voice.push(data.text);
        } else if (ev.event === "done") {
          updateLast((t) => ({ ...t, id: data.turnId, status: "COMPLETED" }));
          voice.end();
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
      throw e;
    }
  }

  return (
    <div className="flex h-[calc(100vh-56px)] min-h-0">
      <aside className="flex w-64 shrink-0 flex-col gap-4 overflow-y-auto border-r border-gray-200 p-3">
        <Materials onStartUnit={startUnit} />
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
                  {c.stage ? "📘 " : ""}
                  {c.title ?? "（無題）"}
                </button>
              </li>
            ))}
          </ul>
        </div>
      </aside>

      <section className="flex min-w-0 flex-1 flex-col">
        {current?.stage && current.id === currentId && (
          <StudyPanel
            unitTitle={current.unitTitle ?? ""}
            stage={current.stage}
            busy={sending}
            rubric={rubric}
            evaluation={evaluation}
            onNext={advance}
            onEvaluate={evaluate}
          />
        )}
        <div className="flex-1 space-y-4 overflow-y-auto p-6">
          {turns.length === 0 && !current?.stage && (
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
                id={t.id ? `turn-${t.id}` : undefined}
                title={t.id && t.role === "USER" ? `回答 #${t.id}${t.stage ? `（${stageLabel(t.stage)}）` : ""}` : undefined}
                className={`max-w-[75%] transition-shadow whitespace-pre-wrap rounded-2xl px-4 py-2 ${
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
          {busyNote && <p className="text-sm text-gray-500">{busyNote}</p>}
          <div ref={bottomRef} />
        </div>

        {error && <p className="px-6 pb-2 text-sm text-red-600">{error}</p>}
        {convOn && (
          <p className="flex items-center gap-2 px-6 pb-2 text-sm text-green-800">
            <span
              className="inline-block h-2 rounded bg-green-500 transition-all"
              style={{ width: `${8 + micLevel * 60}px` }}
              aria-hidden
            />
            {convStatus}
            {current?.stage && (
              <span className="text-xs text-gray-500">（「次に進みます」「評価してください」と言っても操作できます）</span>
            )}
          </p>
        )}

        <form
          className="flex gap-2 border-t border-gray-200 p-4"
          onSubmit={(e) => {
            e.preventDefault();
            send();
          }}
        >
          <button
            type="button"
            onClick={toggleConversation}
            title="ボタンを押さずに、声だけで会話する"
            aria-pressed={convOn}
            className={`shrink-0 rounded-md border px-3 py-2 text-sm ${
              convOn ? "border-green-600 bg-green-50 text-green-800" : "border-gray-300 hover:bg-gray-50"
            }`}
          >
            {convOn ? "🗣 会話中（終了）" : "🗣 会話モード"}
          </button>
          {convOn && (
            <label
              className="flex shrink-0 items-center gap-1 text-xs text-gray-600"
              title="先生が話している途中でも、話しかけると止めて聞きます。スピーカーだと先生の声を拾ってしまうので、イヤホンで使ってください"
            >
              <input type="checkbox" checked={bargeIn} onChange={toggleBargeIn} />
              割り込み可
              <br />
              （イヤホン）
            </label>
          )}
          <button
            type="button"
            onClick={() => (mic === "recording" ? stopRecording() : startRecording())}
            disabled={mic === "transcribing" || sending || convOn}
            title={mic === "recording" ? "押して録音を終える" : "押して話す（最長 1 分）"}
            aria-label={mic === "recording" ? "録音を終える" : "音声で入力する"}
            className={`shrink-0 rounded-md border px-3 py-2 text-sm disabled:opacity-40 ${
              mic === "recording"
                ? "animate-pulse border-red-500 bg-red-50 text-red-700"
                : "border-gray-300 hover:bg-gray-50"
            }`}
          >
            {mic === "recording"
              ? `⏺ ${Math.floor(recSeconds / 60)}:${String(recSeconds % 60).padStart(2, "0")} 終了`
              : mic === "transcribing"
                ? "書き起こし中…"
                : "🎤"}
          </button>
          <textarea
            ref={inputRef}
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
            placeholder="メッセージを入力（Enter で送信、Shift+Enter で改行。🎤 で音声入力）"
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

      <aside className="hidden w-72 shrink-0 flex-col items-center gap-3 overflow-y-auto border-l border-gray-200 p-4 lg:flex">
        <Character
          mood={mood}
          persona={persona}
          label={currentPersona?.name}
        />
        {currentPersona && <p className="text-sm font-semibold">{currentPersona.name}</p>}
        <button
          onClick={() => setPickerOpen((o) => !o)}
          disabled={sending}
          className="w-full rounded-md border border-gray-300 px-3 py-1.5 text-sm hover:bg-gray-50 disabled:opacity-40"
          aria-expanded={pickerOpen}
        >
          先生を選ぶ
        </button>
        {pickerOpen && (
          <ul className="w-full space-y-2">
            {personas.map((p) => (
              <li
                key={p.id}
                className={`rounded-md border p-2 text-xs ${p.id === persona ? "border-blue-500 bg-blue-50" : "border-gray-200"}`}
              >
                <div className="flex items-center gap-2">
                  <div className="w-14 shrink-0">
                    <Character thumbnail persona={p.id} label={p.name} />
                  </div>
                  <div>
                    <p className="font-semibold">{p.name}</p>
                    <p className="text-gray-500">{p.description}</p>
                  </div>
                </div>
                <div className="mt-2 flex gap-2">
                  <button
                    onClick={() => speaker().preview(PREVIEW_TEXT, p.id)}
                    className="flex-1 rounded border border-gray-300 px-2 py-1 hover:bg-gray-50"
                  >
                    ▶ 声を聞く
                  </button>
                  <button
                    onClick={() => void choosePersona(p.id)}
                    disabled={p.id === persona}
                    className="flex-1 rounded bg-blue-600 px-2 py-1 text-white disabled:opacity-40"
                  >
                    {p.id === persona ? "選択中" : "この先生にする"}
                  </button>
                </div>
              </li>
            ))}
            <li className="text-[11px] leading-snug text-gray-500">
              先生によって変わるのは声・見た目・話し方だけで、教える内容と評価は同じです。
            </li>
          </ul>
        )}
        <p className="h-4 text-xs text-gray-500">
          {convOn ? convStatus : speaking ? "話しています…" : streaming ? (last?.content ? "" : "考えています…") : ""}
        </p>
        <button
          onClick={toggleTts}
          className="w-full rounded-md border border-gray-300 px-3 py-1.5 text-sm hover:bg-gray-50"
          aria-pressed={ttsOn}
        >
          {ttsOn ? "🔊 読み上げ オン" : "🔇 読み上げ オフ"}
        </button>
        {speaking && (
          <button
            onClick={() => speaker().stop()}
            className="w-full rounded-md border border-gray-300 px-3 py-1.5 text-sm hover:bg-gray-50"
          >
            ⏹ 読み上げを止める
          </button>
        )}
      </aside>
    </div>
  );
}
