// 会話モードのマイク。音量で「話し始め」と「話し終わり」を見分け、1 回分の発話を 16kHz WAV で渡す。
// 話し始めの直前（0.4 秒）も含めるので、語頭が切れない。
import { pcmToWav } from "./recorder";

/** listening: 発話を待つ / speaking: 先生が話している（割り込みだけ拾う。基準を厳しく） / paused: 拾わない */
export type ListenMode = "listening" | "speaking" | "paused";

const RATE = 16000;
const PREROLL_SEC = 0.4;
const ONSET_SEC = 0.15; // これだけ続いたら話し始め
const ONSET_SEC_WHILE_SPEAKING = 0.3;
const END_SILENCE_SEC = 0.9; // これだけ静かなら話し終わり
const EARLY_SILENCE_SEC = 0.5; // これだけ静かなら、話し終わりと決まる前に書き起こしを始めておく
const MIN_SPEECH_SEC = 0.4; // これより短い音（咳・物音）は捨てる
const MAX_SPEECH_SEC = 60;
const RESUME_HOLD_SEC = 0.7; // 止めていた状態から聞き始めた直後は、先生の声の残響を拾わないよう無視する

const WORKLET = `
class Tap extends AudioWorkletProcessor {
  constructor() { super(); this.buf = new Float32Array(1024); this.n = 0; }
  process(inputs) {
    const ch = inputs[0] && inputs[0][0];
    if (ch) for (let i = 0; i < ch.length; i++) {
      this.buf[this.n++] = ch[i];
      if (this.n === this.buf.length) { this.port.postMessage(this.buf.slice(0)); this.n = 0; }
    }
    return true;
  }
}
registerProcessor("tap", Tap);
`;

export class VoiceActivityListener {
  onSpeechStart: () => void = () => {};
  onUtterance: (wav: Blob) => void = () => {};
  /** 話し終わりかもしれない。このまま静かなら、同じ音声で onUtterance が呼ばれる */
  onEarlyUtterance: (wav: Blob) => void = () => {};
  /** 話が続いた（または聞くのをやめた）ので、onEarlyUtterance の音声は使わない */
  onEarlyDiscard: () => void = () => {};
  onLevel: (level: number) => void = () => {};

  private mode: ListenMode = "listening";
  private ctx: AudioContext | null = null;
  private stream: MediaStream | null = null;
  private node: AudioWorkletNode | null = null;
  private noise = 0.01;
  private preroll: Float32Array[] = [];
  private speech: Float32Array[] = [];
  private inSpeech = false;
  private loud = 0;
  private quiet = 0;
  private speechSec = 0;
  private hold = 0;
  private early = false;

  async start() {
    this.stream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true, channelCount: 1 },
    });
    this.ctx = new AudioContext();
    const url = URL.createObjectURL(new Blob([WORKLET], { type: "text/javascript" }));
    try {
      await this.ctx.audioWorklet.addModule(url);
    } finally {
      URL.revokeObjectURL(url);
    }
    this.node = new AudioWorkletNode(this.ctx, "tap");
    this.node.port.onmessage = (e: MessageEvent<Float32Array>) => this.chunk(e.data);
    this.ctx.createMediaStreamSource(this.stream).connect(this.node);
  }

  setMode(mode: ListenMode) {
    if (mode === this.mode) return;
    // 割り込みで話している途中なら、そのまま聞き続ける
    if (mode === "listening" && !this.inSpeech) this.hold = RESUME_HOLD_SEC;
    this.mode = mode;
    if (mode === "paused") {
      this.reset();
      this.preroll = []; // 止める前の音（先生の声など）を次の発話に混ぜない
    }
  }

  stop() {
    this.node?.disconnect();
    this.stream?.getTracks().forEach((t) => t.stop());
    void this.ctx?.close();
    this.node = null;
    this.stream = null;
    this.ctx = null;
    this.reset();
  }

  private discardEarly() {
    if (!this.early) return;
    this.early = false;
    this.onEarlyDiscard();
  }

  /** ここまでの発話。末尾の無音は 0.2 秒だけ残して切る（書き起こしを短くする） */
  private utterance(sec: number, rate: number): Blob {
    const trim = Math.max(0, Math.floor((this.quiet - 0.2) / sec));
    return pcmToWav(resample(this.speech.slice(0, this.speech.length - trim), rate));
  }

  private reset() {
    this.discardEarly();
    this.inSpeech = false;
    this.speech = [];
    this.loud = 0;
    this.quiet = 0;
    this.speechSec = 0;
  }

  private chunk(data: Float32Array) {
    if (!this.ctx) return;
    const sec = data.length / this.ctx.sampleRate;
    let sum = 0;
    for (const v of data) sum += v * v;
    const rms = Math.sqrt(sum / data.length);
    this.onLevel(Math.min(1, rms * 8));
    if (this.mode === "paused") return;
    if (this.hold > 0) {
      this.hold -= sec;
      return;
    }

    const speaking = this.mode === "speaking";
    const threshold = speaking ? Math.max(0.04, this.noise * 5) : Math.max(0.015, this.noise * 3);

    if (!this.inSpeech) {
      this.preroll.push(data);
      while (this.preroll.length * data.length > PREROLL_SEC * this.ctx.sampleRate) this.preroll.shift();
      if (rms > threshold) {
        this.loud += sec;
        if (this.loud >= (speaking ? ONSET_SEC_WHILE_SPEAKING : ONSET_SEC)) {
          this.inSpeech = true;
          this.speech = [...this.preroll];
          this.speechSec = this.preroll.length * sec;
          this.quiet = 0;
          this.onSpeechStart();
        }
      } else {
        // 音節の間の短い切れ目では話し始めの判定を捨てない（ゆっくり減らす）
        this.loud = Math.max(0, this.loud - sec * 0.5);
        // 静かなときに周りの音の大きさを学ぶ
        if (!speaking) this.noise = this.noise * 0.97 + rms * 0.03;
      }
      return;
    }

    this.speech.push(data);
    this.speechSec += sec;
    this.quiet = rms < threshold * 0.7 ? this.quiet + sec : 0;
    if (this.quiet === 0) this.discardEarly();
    const longEnough = this.speechSec - this.quiet >= MIN_SPEECH_SEC;
    if (this.quiet >= END_SILENCE_SEC || this.speechSec >= MAX_SPEECH_SEC) {
      const wav = longEnough ? this.utterance(sec, this.ctx.sampleRate) : null;
      this.early = false; // 先に渡した音声はそのまま使われる
      this.reset();
      if (wav) this.onUtterance(wav);
    } else if (!this.early && longEnough && this.quiet >= EARLY_SILENCE_SEC) {
      this.early = true;
      this.onEarlyUtterance(this.utterance(sec, this.ctx.sampleRate));
    }
  }
}

/** 複数の断片をつなぎ、16kHz に間引く（区間の平均） */
function resample(chunks: Float32Array[], from: number): Float32Array {
  const total = chunks.reduce((n, c) => n + c.length, 0);
  const joined = new Float32Array(total);
  let o = 0;
  for (const c of chunks) {
    joined.set(c, o);
    o += c.length;
  }
  const ratio = from / RATE;
  const out = new Float32Array(Math.floor(total / ratio));
  for (let i = 0; i < out.length; i++) {
    const start = Math.floor(i * ratio);
    const end = Math.min(total, Math.floor((i + 1) * ratio));
    let s = 0;
    for (let j = start; j < end; j++) s += joined[j];
    out[i] = end > start ? s / (end - start) : 0;
  }
  return out;
}
