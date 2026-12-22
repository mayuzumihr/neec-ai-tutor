// 先生の返答の読み上げ。ストリーミング中の返答を文の区切り（。！？ 改行）ごとに /api/voice/speech/stream へ送り、
// 届いた分から順に再生する（16bit PCM、24kHz モノラル）。
import { apiFetch } from "./api";

const RATE = 24000;
const LEAD_SEC = 0.08; // 最初の音の前に置く余裕（途切れを防ぐ）
const FENCE = /```/g;
const BOUNDARY = /[。！？!?\n]/g;

export class Speaker {
  enabled = false;
  /** 声を決める先生の id（null なら既定の先生） */
  persona: string | null = null;
  onSpeakingChange: (speaking: boolean) => void = () => {};

  private ctx: AudioContext | null = null;
  private queue: Promise<ReadableStream<Uint8Array> | null>[] = [];
  private playing = false;
  private sources = new Set<AudioBufferSourceNode>();
  private nextAt = 0;
  private abort = new AbortController();
  private generation = 0;
  private text = "";
  private spoken = 0;
  private muted = false;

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

  /** 試し聞き。読み上げがオフでも、指定した先生の声で 1 回だけ読む */
  preview(text: string, persona: string) {
    this.begin();
    this.unlock();
    this.enqueue(text, persona);
  }

  stop() {
    this.generation++;
    this.queue = [];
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
    this.spoken += cut;
    if (sentence.trim()) this.enqueue(sentence);
    // 最初の 1 文だけを切り出したときは、届いている続きもすぐに送る
    if (!final && this.spoken === cut) this.flush(false);
  }

  private enqueue(text: string, persona = this.persona) {
    const generation = this.generation;
    // 取得は先に始めておき、再生は送った順に行う
    this.queue.push(
      apiFetch("/api/voice/speech/stream", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ text: text.slice(0, 4000), persona }),
        signal: this.abort.signal,
      })
        .then((r) => (r.ok && r.status !== 204 ? r.body : null))
        .catch(() => null),
    );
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
      const body = await this.queue.shift()!;
      if (body && generation === this.generation) ended = (await this.play(body, generation)) ?? ended;
    }
    if (generation === this.generation) this.setPlaying(false);
  }

  /** 届いた分から順に、前の音のすぐ後ろへ予約する。最後の音が鳴り終わると解決する Promise を返す */
  private async play(body: ReadableStream<Uint8Array>, generation: number): Promise<Promise<void> | null> {
    const ctx = this.ctx;
    if (!ctx) return null;
    const reader = body.getReader();
    let rest = new Uint8Array(0);
    let ended: Promise<void> | null = null;
    try {
      for (;;) {
        const { value, done } = await reader.read();
        if (done || generation !== this.generation) break;
        // 1 サンプル（2 バイト）の途中で切れていたら、次の断片とつなぐ
        const bytes = new Uint8Array(rest.length + value.length);
        bytes.set(rest);
        bytes.set(value, rest.length);
        const samples = bytes.length >> 1;
        rest = bytes.slice(samples * 2);
        if (samples === 0) continue;
        const view = new DataView(bytes.buffer);
        const buffer = ctx.createBuffer(1, samples, RATE);
        const channel = buffer.getChannelData(0);
        for (let i = 0; i < samples; i++) channel[i] = view.getInt16(i * 2, true) / 32768;
        const source = ctx.createBufferSource();
        source.buffer = buffer;
        source.connect(ctx.destination);
        // 間に合わなかったとき（最初の音・通信の遅れ）は、少し余裕を持って鳴らし直す
        if (this.nextAt < ctx.currentTime + 0.02) this.nextAt = ctx.currentTime + LEAD_SEC;
        source.start(this.nextAt);
        this.nextAt += samples / RATE;
        this.sources.add(source);
        ended = new Promise((resolve) => {
          source.onended = () => {
            this.sources.delete(source);
            resolve();
          };
        });
      }
    } catch {
      // 途中で切れたら、届いた分だけ読む
    } finally {
      void reader.cancel().catch(() => {});
    }
    return ended;
  }

  private setPlaying(playing: boolean) {
    if (this.playing === playing) return;
    this.playing = playing;
    this.onSpeakingChange(playing);
  }
}
