package jp.neec.aitutor.voice;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 16bit PCM の WAV を読み、音量を測る。無音を書き起こしモデルに渡すと、話していない文を作ってしまうため
 * （実測: 1 秒の無音から「Git でファイルを削除するには…」が返った）、声の大きさが足りない音声は送らない
 */
public record WavAudio(int sampleRate, int channels, double seconds, double rms, double peak) {

    /** これより小さい音声は無音とみなす（-40 dBFS 前後。静かな部屋の環境音はこれより小さい） */
    public static final double MIN_RMS = 0.01;
    public static final double MIN_PEAK = 0.05;

    public boolean isSilent() {
        return rms < MIN_RMS || peak < MIN_PEAK;
    }

    /** 16bit PCM の WAV でなければ IllegalArgumentException */
    public static WavAudio parse(byte[] bytes) {
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.length < 44 || b.getInt(0) != 0x46464952 /* RIFF */ || b.getInt(8) != 0x45564157 /* WAVE */) {
            throw new IllegalArgumentException("WAV ではありません");
        }
        int pos = 12, channels = 0, rate = 0, bits = 0, dataStart = -1, dataLen = 0;
        boolean pcm = false;
        while (pos + 8 <= bytes.length) {
            int id = b.getInt(pos), len = b.getInt(pos + 4);
            if (len < 0) break;
            if (id == 0x20746d66 /* fmt  */ && pos + 24 <= bytes.length) {
                pcm = b.getShort(pos + 8) == 1;
                channels = b.getShort(pos + 10);
                rate = b.getInt(pos + 12);
                bits = b.getShort(pos + 22);
            } else if (id == 0x61746164 /* data */) {
                dataStart = pos + 8;
                dataLen = Math.min(len, bytes.length - dataStart);
                break;
            }
            pos += 8 + len + (len & 1);
        }
        if (!pcm || bits != 16 || channels < 1 || rate <= 0 || dataStart < 0) {
            throw new IllegalArgumentException("16bit PCM の WAV ではありません");
        }
        int samples = dataLen / 2;
        double sum = 0, peak = 0;
        for (int i = 0; i < samples; i++) {
            double v = b.getShort(dataStart + i * 2) / 32768.0;
            sum += v * v;
            peak = Math.max(peak, Math.abs(v));
        }
        double rms = samples == 0 ? 0 : Math.sqrt(sum / samples);
        return new WavAudio(rate, channels, (double) samples / channels / rate, rms, peak);
    }
}
