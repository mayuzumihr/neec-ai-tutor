// 先生の返答の読み上げ。ストリーミング中の返答を文の区切り（。！？ 改行）ごとに /api/voice/speech/stream へ送り、
// 届いた分から順に再生する（16bit PCM、24kHz モノラル）。
import { apiFetch } from "./api";
import type { FillerSet } from "./fillers";

const RATE = 24000;
const LEAD_SEC = 0.08; // 最初の音の前に置く余裕（途切れを防ぐ）
const FILLER_PAUSE_SEC = 0.25; // 相づちと返答の間
const FILLER_WORKERS = 3; // 相づちの声を同時にいくつ作るか
const THINK_SEC = 2; // この時間、返答の文字が届かなければ、つなぎの言葉を足す
const WAIT_SEC = 6; // さらに待たせているとき
const RECENT_FILLERS = 6; // 続けて使わないように覚えておく数
const SILENCE = 0.01; // これより小さい音は無音とみなす
const CHARS_PER_SEC = 7; // 読む速さの目安（文の声が届き終わるまでの位置の見積もり）
const FENCE = /```/g;
const BOUNDARY = /[。！？!?\n]/g;

export class Speaker {
  enabled = false;
  /** 声を決める先生の id（null なら既定の先生） */
  persona: string | null = null;
  onSpeakingChange: (speaking: boolean) => void = () => {};

  private ctx: AudioContext | null = null;
  private queue: { body: Promise<ReadableStream<Uint8Array> | null>; from: number; to: number }[] = [];
  // 声と文字の対応。at 秒から、返答の from〜to 文字目を読む（seconds は届き終わると決まる）
  private marks: { at: number; from: number; to: number; seconds: number | null }[] = [];
  private playing = false;
  private sources = new Set<AudioBufferSourceNode>();
  private nextAt = 0;
  private abort = new AbortController();
  private generation = 0;
  private text = "";
  private spoken = 0;
  private muted = false;
  private fillers = new Map<string, AudioBuffer>();
  private recentFillers: string[] = [];
  private fillerTimers: ReturnType<typeof setTimeout>[] = [];
  private sourceFound = false;

  /** ブラウザの自動再生の制限を外す。クリックなど利用者の操作の中で呼ぶ */
  unlock() {
    // 断片ごとに変換すると継ぎ目で雑音が出るので、音声と同じ周波数で動かす
    this.ctx ??= new AudioContext({ sampleRate: RATE });
    void this.ctx.resume();
  }

  /** 新しい返答の読み上げを始める（前の読み上げは止める） */
  begin() {
    this.stop();
    this.text = "";
    this.spoken = 0;
    this.muted = false;
  }

  /** 学習者が話し始めた（割り込み）。この返答の残りは読み上げない */
  interrupt() {
    this.stop();
    this.muted = true;
  }

  /** 返答の断片を足す。文の区切りまで届いた分から読み上げる */
  push(delta: string) {
    this.text += delta;
    if (this.enabled) this.flush(false);
  }

  /** 返答が終わった。残りを読み上げる */
  end() {
    if (this.enabled) this.flush(true);
  }

  /** いま返答の何文字目を読んでいるか（メッセージ枠を声に合わせて進めるため）。読んでいなければ null */
  position(): number | null {
    const now = this.ctx?.currentTime ?? 0;
    const mark = this.marks.findLast((m) => m.at <= now);
    if (!this.playing || !mark) return null;
    const length = mark.to - mark.from;
    const read = (now - mark.at) * (mark.seconds ? length / mark.seconds : CHARS_PER_SEC);
    return mark.from + Math.min(length - 1, Math.floor(read));
  }

  /** 返答ではない案内を読む（position は動かさない） */
  say(text: string) {
    this.begin();
    if (this.enabled) this.enqueue(text, -1);
  }

  /** 相づちの声を先に作っておく（使うときにすぐ鳴らせるように）。先頭から少しずつ作る。失敗したものは使わないだけ */
  async prepareFillers(texts: readonly string[]) {
    const persona = this.persona;
    const rest = texts.filter((text) => !this.fillers.has(`${persona}|${text}`));
    const worker = async () => {
      // 先生を替えたら、残りは作らない
      for (let text = rest.shift(); text && persona === this.persona; text = rest.shift()) {
        try {
          const res = await apiFetch("/api/voice/speech/stream", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ text, persona }),
          });
          if (!res.ok || res.status === 204 || !this.ctx) continue;
          const samples = trimEnd(trimStart(toSamples(new Uint8Array(await res.arrayBuffer()))));
          if (samples.length > 0) this.fillers.set(`${persona}|${text}`, this.toBuffer(samples));
        } catch {
          // 相づちなしで続ける
        }
      }
    };
    await Promise.all(Array.from({ length: FILLER_WORKERS }, worker));
  }

  /**
   * 返答を待つ間の相づち。すぐに短く返し、返答の文字がまだ届かなければ、つなぎの言葉を足す。
   * 文字が届いた後は足さない（返答の声を待たせないため）。begin の後に呼ぶ
   */
  waitWith(set: FillerSet) {
    if (!this.enabled || !this.ctx) return;
    this.sourceFound = false;
    this.playFiller(set.ack);
    const later = (sec: number, texts: () => readonly string[]) =>
      this.fillerTimers.push(
        setTimeout(() => {
          if (!this.text && !this.muted) this.playFiller(texts());
        }, sec * 1000),
      );
    later(THINK_SEC, () => (this.sourceFound && set.source.length > 0 ? set.source : set.think));
    later(WAIT_SEC, () => set.wait);
  }

  /** 参考にする資料が見つかった（つなぎの言葉を資料のものにする） */
  noteSource() {
    this.sourceFound = true;
  }

  /** 用意できているものから、最近使っていないものを選んで鳴らす */
  private playFiller(texts: readonly string[]) {
    const ready = texts.filter((t) => this.fillers.has(`${this.persona}|${t}`));
    if (ready.length === 0) return;
    const fresh = ready.filter((t) => !this.recentFillers.includes(t));
    // 全部使ったばかりなら、いちばん前に使ったもの
    const text =
      fresh.length > 0
        ? fresh[Math.floor(Math.random() * fresh.length)]
        : this.recentFillers.find((t) => ready.includes(t))!;
    this.recentFillers = [...this.recentFillers.filter((t) => t !== text), text].slice(-RECENT_FILLERS);
    this.schedule(this.fillers.get(`${this.persona}|${text}`)!);
    this.nextAt += FILLER_PAUSE_SEC;
  }

  /** 試し聞き。読み上げがオフでも、指定した先生の声で 1 回だけ読む */
  preview(text: string, persona: string) {
    this.begin();
    this.unlock();
    this.enqueue(text, -1, persona);
  }

  stop() {
    this.generation++;
    this.fillerTimers.forEach(clearTimeout);
    this.fillerTimers = [];
    this.queue = [];
    this.marks = [];
    this.abort.abort(); // 読まない分の生成も止める
    this.abort = new AbortController();
    for (const source of this.sources) source.stop();
    this.sources.clear();
    this.nextAt = 0;
    this.setPlaying(false);
  }

  private flush(final: boolean) {
    if (this.muted) return;
    const rest = this.text.slice(this.spoken);
    let cut = final ? rest.length : 0;
    if (!final) {
      for (const m of rest.matchAll(BOUNDARY)) {
        const end = m.index + 1;
        // コードブロックの途中では区切らない（閉じてからまとめて送る。サーバーが「画面で確認」に置き換える）
        const fences = (this.text.slice(0, this.spoken + end).match(FENCE) ?? []).length;
        if (fences % 2 === 0) {
          cut = end;
          // 最初の 1 文は短く切って先に送る（声は文が長いほど作るのに時間がかかり、話し始めが遅れるため）
          if (this.spoken === 0 && rest.slice(0, end).trim()) break;
        }
      }
    }
    if (cut <= 0) return;
    const sentence = rest.slice(0, cut);
    const from = this.spoken + (sentence.length - sentence.trimStart().length);
    this.spoken += cut;
    if (sentence.trim()) this.enqueue(sentence, from);
    // 最初の 1 文だけを切り出したときは、届いている続きもすぐに送る
    if (!final && this.spoken === cut) this.flush(false);
  }

  /** from は返答の中での位置。返答ではない文は -1 */
  private enqueue(text: string, from: number, persona = this.persona) {
    const generation = this.generation;
    // 取得は先に始めておき、再生は送った順に行う
    this.queue.push({
      from,
      to: from + text.trim().length,
      body: apiFetch("/api/voice/speech/stream", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ text: text.slice(0, 4000), persona }),
        signal: this.abort.signal,
      })
        .then((r) => (r.ok && r.status !== 204 ? r.body : null))
        .catch(() => null),
    });
    if (!this.playing) void this.playLoop(generation);
  }

  private async playLoop(generation: number) {
    this.setPlaying(true);
    let ended: Promise<void> = Promise.resolve();
    while (generation === this.generation) {
      if (this.queue.length === 0) {
        // 予約した音が鳴り終わるまで「話している」とし、その間に続きが届けば読み続ける
        await ended;
        if (this.queue.length === 0) break;
        continue;
      }
      const { body: pending, from, to } = this.queue.shift()!;
      const body = await pending;
      if (body && generation === this.generation) ended = (await this.play(body, generation, from, to)) ?? ended;
    }
    if (generation === this.generation) this.setPlaying(false);
  }

  /** 届いた分から順に、前の音のすぐ後ろへ予約する。最後の音が鳴り終わると解決する Promise を返す */
  private async play(
    body: ReadableStream<Uint8Array>,
    generation: number,
    from: number,
    to: number,
  ): Promise<Promise<void> | null> {
    const ctx = this.ctx;
    if (!ctx) return null;
    const reader = body.getReader();
    let rest = new Uint8Array(0);
    let ended: Promise<void> | null = null;
    let mark: (typeof this.marks)[number] | null = null;
    // 話し始めは、音声の冒頭の無音（約 0.2 秒）を詰めて早く聞こえるようにする。続きの文では自然な間として残す
    let trimming = this.nextAt < ctx.currentTime;
    try {
      for (;;) {
        const { value, done } = await reader.read();
        if (done || generation !== this.generation) break;
        // 1 サンプル（2 バイト）の途中で切れていたら、次の断片とつなぐ
        const bytes = new Uint8Array(rest.length + value.length);
        bytes.set(rest);
        bytes.set(value, rest.length);
        rest = bytes.slice(bytes.length & ~1);
        let samples = toSamples(bytes);
        if (trimming) {
          samples = trimStart(samples);
          if (samples.length > 0) trimming = false;
        }
        if (samples.length === 0) continue;
        const buffer = this.toBuffer(samples);
        ended = this.schedule(buffer);
        if (from >= 0 && !mark) {
          mark = { at: this.nextAt - buffer.duration, from, to, seconds: null };
          this.marks.push(mark);
        }
      }
      if (mark && generation === this.generation) mark.seconds = this.nextAt - mark.at;
    } catch {
      // 途中で切れたら、届いた分だけ読む
    } finally {
      void reader.cancel().catch(() => {});
    }
    return ended;
  }

  /** 前の音のすぐ後ろへ予約する。鳴り終わると解決する Promise を返す */
  private schedule(buffer: AudioBuffer): Promise<void> {
    const ctx = this.ctx!;
    const source = ctx.createBufferSource();
    source.buffer = buffer;
    source.connect(ctx.destination);
    // 間に合わなかったとき（最初の音・通信の遅れ）は、少し余裕を持って鳴らし直す
    if (this.nextAt < ctx.currentTime + 0.02) this.nextAt = ctx.currentTime + LEAD_SEC;
    source.start(this.nextAt);
    this.nextAt += buffer.duration;
    this.sources.add(source);
    return new Promise((resolve) => {
      source.onended = () => {
        this.sources.delete(source);
        resolve();
      };
    });
  }

  private toBuffer(samples: Float32Array<ArrayBuffer>): AudioBuffer {
    const buffer = this.ctx!.createBuffer(1, samples.length, RATE);
    buffer.copyToChannel(samples, 0);
    return buffer;
  }

  private setPlaying(playing: boolean) {
    if (this.playing === playing) return;
    this.playing = playing;
    this.onSpeakingChange(playing);
  }
}

/** 16bit PCM（リトルエンディアン）を -1〜1 の値にする。端数の 1 バイトは無視する */
function toSamples(bytes: Uint8Array): Float32Array<ArrayBuffer> {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const out = new Float32Array(bytes.length >> 1);
  for (let i = 0; i < out.length; i++) out[i] = view.getInt16(i * 2, true) / 32768;
  return out;
}

/** 冒頭の無音を除く（語頭が切れないよう 0.03 秒残す）。全部無音なら空 */
function trimStart(samples: Float32Array<ArrayBuffer>): Float32Array<ArrayBuffer> {
  const first = samples.findIndex((v) => Math.abs(v) > SILENCE);
  return first < 0 ? new Float32Array(0) : samples.slice(Math.max(0, first - RATE * 0.03));
}

/** 末尾の無音を除く（余韻が切れないよう 0.05 秒残す） */
function trimEnd(samples: Float32Array<ArrayBuffer>): Float32Array<ArrayBuffer> {
  const last = samples.findLastIndex((v) => Math.abs(v) > SILENCE);
  return samples.slice(0, last + 1 + RATE * 0.05);
}
