// 先生の返答の読み上げ。ストリーミング中の返答を文の区切り（。！？ 改行）ごとに /api/voice/speech/stream へ送り、
// 届いた分から順に再生する（16bit PCM、24kHz モノラル）。
import { apiFetch } from "./api";
import { insideMath } from "./math";
import type { Filler, FillerSet } from "./fillers";

const RATE = 24000;
const LEAD_SEC = 0.08; // 最初の音の前に置く余裕（途切れを防ぐ）
const FILLER_PAUSE_SEC = 0.15; // つなぎの一言と返答の間
const FILLER_WORKERS = 3; // 間の声を同時にいくつ作るか
const SOFT_SEC = 0.7; // この時間、返答の文字が届かなければ、小さな息（しないこともある）
const SOFT_RATE = 0.5; // 息を入れる割合。毎回だとくどい
const WORD_SEC = 5; // 長くかかっているとき、一言だけ
const SILENCE = 0.01; // これより小さい音は無音とみなす
const DUCK_VOLUME = 0.25; // 学習者が話し始めたときの、先生の声の大きさ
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
  private closed = false;
  private fillers = new Map<string, AudioBuffer>();
  private lastFiller = "";
  private soft: { source: AudioBufferSourceNode; gain: GainNode } | null = null;
  private fillerTimers: ReturnType<typeof setTimeout>[] = [];
  private out: GainNode | null = null;

  /** ブラウザの自動再生の制限を外す。クリックなど利用者の操作の中で呼ぶ */
  unlock() {
    // 断片ごとに変換すると継ぎ目で雑音が出るので、音声と同じ周波数で動かす
    this.ctx ??= new AudioContext({ sampleRate: RATE });
    if (!this.out) {
      this.out = this.ctx.createGain();
      this.out.connect(this.ctx.destination);
    }
    void this.ctx.resume();
  }

  /** 学習者が話し始めたかもしれないので、声を小さくする（同時に話すモード）。違ったら戻す */
  duck(on: boolean) {
    if (this.ctx && this.out) this.out.gain.setTargetAtTime(on ? DUCK_VOLUME : 1, this.ctx.currentTime, 0.04);
  }

  /** ここまでに読んだ返答の終わりの方（マイクが拾った先生の声を見分けるため） */
  recentlySpoken(): string {
    const now = this.ctx?.currentTime ?? 0;
    const mark = this.marks.findLast((m) => m.at <= now);
    return mark ? this.text.slice(Math.max(0, mark.from - 200), mark.to) : "";
  }

  /** 返答の最後の文を読んでいるか（ここでの「はい」は、相づちではなく答えのことが多い） */
  inLastSentence(): boolean {
    const now = this.ctx?.currentTime ?? 0;
    return this.queue.length === 0 && this.marks.findLast((m) => m.at <= now) === this.marks.at(-1);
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

  /** 間の声を先に作っておく（使うときにすぐ鳴らせるように）。先頭から少しずつ作る。失敗したものは使わないだけ */
  async prepareFillers(fillers: readonly Filler[]) {
    const persona = this.persona;
    const rest = fillers.filter((f) => !this.fillers.has(`${persona}|${f.text}`));
    const worker = async () => {
      // 先生を替えたら、残りは作らない
      for (let f = rest.shift(); f && persona === this.persona; f = rest.shift()) {
        try {
          const res = await apiFetch("/api/voice/speech/stream", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ text: f.text, persona }),
          });
          if (!res.ok || res.status === 204 || !this.ctx) continue;
          const samples = trimEnd(trimStart(toSamples(new Uint8Array(await res.arrayBuffer()))));
          if (samples.length > 0) this.fillers.set(`${persona}|${f.text}`, this.toBuffer(soften(samples, f)));
        } catch {
          // 間の声なしで続ける
        }
      }
    };
    await Promise.all(Array.from({ length: FILLER_WORKERS }, worker));
  }

  /**
   * 返答を待つ間を取る。すぐには声を出さず、少し間があいたら小さな息、長くかかるときだけ一言。
   * 返答の文字が届いた後は何も足さない。begin の後に呼ぶ
   */
  waitWith(set: FillerSet) {
    if (!this.enabled || !this.ctx) return;
    const later = (sec: number, play: () => void) =>
      this.fillerTimers.push(
        setTimeout(() => {
          if (!this.text && !this.muted) play();
        }, sec * 1000),
      );
    later(SOFT_SEC, () => {
      const buffer = Math.random() < SOFT_RATE ? this.pickFiller(set.soft) : null;
      if (buffer) this.playSoft(buffer);
    });
    later(WORD_SEC, () => {
      const buffer = this.pickFiller(set.words);
      if (!buffer) return;
      void this.schedule(buffer);
      this.nextAt += FILLER_PAUSE_SEC;
    });
  }

  /** 用意できているものから、前回と違うものを選ぶ */
  private pickFiller(fillers: readonly Filler[]): AudioBuffer | null {
    const ready = fillers.filter((f) => this.fillers.has(`${this.persona}|${f.text}`));
    const fresh = ready.filter((f) => f.text !== this.lastFiller);
    const pool = fresh.length > 0 ? fresh : ready;
    if (pool.length === 0) return null;
    this.lastFiller = pool[Math.floor(Math.random() * pool.length)].text;
    return this.fillers.get(`${this.persona}|${this.lastFiller}`)!;
  }

  /** 息。返答の声の順番には入れず、返答が来たら引っ込める（hushSoft） */
  private playSoft(buffer: AudioBuffer) {
    const ctx = this.ctx!;
    const source = ctx.createBufferSource();
    const gain = ctx.createGain();
    source.buffer = buffer;
    source.connect(gain).connect(ctx.destination);
    source.start();
    this.soft = { source, gain };
    this.sources.add(source);
    source.onended = () => {
      this.sources.delete(source);
      if (this.soft?.source === source) this.soft = null;
    };
  }

  private hushSoft() {
    if (!this.soft || !this.ctx) return;
    const now = this.ctx.currentTime;
    this.soft.gain.gain.setTargetAtTime(0, now, 0.02);
    this.soft.source.stop(now + 0.1);
    this.soft = null;
  }

  /** 試し聞き。読み上げがオフでも、指定した先生の声で 1 回だけ読む */
  preview(text: string, persona: string) {
    this.begin();
    this.unlock();
    this.enqueue(text, -1, persona);
  }

  /** 画面を離れた。止めて、この後に届いた分も読まない */
  close() {
    this.closed = true;
    this.stop();
    void this.ctx?.close();
    this.ctx = null;
    this.out = null;
  }

  /** 同じ画面に戻った（開発時の再読み込みなど）。音は次の unlock から出る */
  reopen() {
    this.closed = false;
  }

  stop() {
    this.generation++;
    this.duck(false);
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
        // コードブロックの途中では区切らない（閉じてからまとめて送る。サーバーが読み上げから除く）
        const fences = (this.text.slice(0, this.spoken + end).match(FENCE) ?? []).length;
        if (fences % 2 === 0 && !insideMath(this.text, this.spoken + m.index)) {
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
    if (this.closed) return;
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
    this.hushSoft();
    const source = ctx.createBufferSource();
    source.buffer = buffer;
    source.connect(this.out ?? ctx.destination);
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

/** 間の声を、決めた大きさと長さにする。切るときは、最後の 0.15 秒で小さくしていく */
function soften(samples: Float32Array<ArrayBuffer>, { volume, maxSec }: Filler): Float32Array<ArrayBuffer> {
  const out = samples.slice(0, maxSec * RATE);
  const fade = out.length < samples.length ? RATE * 0.15 : 0;
  for (let i = 0; i < out.length; i++) out[i] *= volume * Math.min(1, fade ? (out.length - i) / fade : 1);
  return out;
}
