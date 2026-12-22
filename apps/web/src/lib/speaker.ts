// 先生の返答の読み上げ。ストリーミング中の返答を文の区切り（。！？ 改行）ごとに /api/voice/speech へ送り、
// 届いた音声を順に再生する。再生中の音量（0〜1）を onLevel で知らせる（口パク用）。
import { apiFetch } from "./api";

const FENCE = /```/g;
const BOUNDARY = /[。！？!?\n]/g;

export class Speaker {
  enabled = false;
  /** 声を決める先生の id（null なら既定の先生） */
  persona: string | null = null;
  onLevel: (level: number) => void = () => {};
  onSpeakingChange: (speaking: boolean) => void = () => {};

  private ctx: AudioContext | null = null;
  private analyser: AnalyserNode | null = null;
  private queue: Promise<Blob | null>[] = [];
  private playing = false;
  private current: HTMLAudioElement | null = null;
  private generation = 0;
  private text = "";
  private spoken = 0;
  private muted = false;

  /** ブラウザの自動再生の制限を外す。クリックなど利用者の操作の中で呼ぶ */
  unlock() {
    if (!this.ctx) {
      this.ctx = new AudioContext();
      this.analyser = this.ctx.createAnalyser();
      this.analyser.fftSize = 512;
      this.analyser.connect(this.ctx.destination);
    }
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
    this.current?.pause();
    this.current = null;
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
    // 取得は先に始めておき、再生は届いた順に行う
    this.queue.push(
      apiFetch("/api/voice/speech", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ text: text.slice(0, 4000), persona }),
      })
        .then((r) => (r.ok && r.status !== 204 ? r.blob() : null))
        .catch(() => null),
    );
    if (!this.playing) void this.playLoop(generation);
  }

  private async playLoop(generation: number) {
    this.setPlaying(true);
    while (this.queue.length > 0 && generation === this.generation) {
      const blob = await this.queue.shift()!;
      if (!blob || generation !== this.generation) continue;
      await this.play(blob, generation);
    }
    if (generation === this.generation) this.setPlaying(false);
  }

  private play(blob: Blob, generation: number): Promise<void> {
    return new Promise((resolve) => {
      const url = URL.createObjectURL(blob);
      const audio = new Audio(url);
      this.current = audio;
      if (this.ctx && this.analyser) this.ctx.createMediaElementSource(audio).connect(this.analyser);
      const data = new Uint8Array(this.analyser?.fftSize ?? 0);
      let raf = 0;
      const meter = () => {
        if (this.analyser) {
          this.analyser.getByteTimeDomainData(data);
          let sum = 0;
          for (const v of data) sum += ((v - 128) / 128) ** 2;
          this.onLevel(Math.min(1, Math.sqrt(sum / data.length) * 4));
        }
        raf = requestAnimationFrame(meter);
      };
      const done = () => {
        cancelAnimationFrame(raf);
        this.onLevel(0);
        URL.revokeObjectURL(url);
        resolve();
      };
      audio.onended = done;
      audio.onerror = done;
      audio.onpause = () => {
        if (generation !== this.generation) done();
      };
      audio.play().then(meter, done);
    });
  }

  private setPlaying(playing: boolean) {
    if (this.playing === playing) return;
    this.playing = playing;
    this.onSpeakingChange(playing);
  }
}
