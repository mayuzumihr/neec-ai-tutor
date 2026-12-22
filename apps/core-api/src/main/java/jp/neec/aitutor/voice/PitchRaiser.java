package jp.neec.aitutor.voice;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 声を少し高くする（16bit リトルエンディアン）。波形を詰めるので、声が若くなり、同じ割合だけ速くもなる。
 * 断片をまたいで続きから計算する（つなぎ目で雑音を出さない）ので、読み上げ 1 回ごとに作る
 */
final class PitchRaiser {

    private final double step; // 出力 1 サンプルごとに、入力を何サンプル進めるか
    private double pos;        // 次に作るサンプルの位置（rest の先頭から）
    private short[] rest = new short[0];

    PitchRaiser(double semitones) {
        if (semitones < 0) throw new IllegalArgumentException("声を低くすることはできません: " + semitones);
        this.step = Math.pow(2, semitones / 12);
    }

    byte[] apply(byte[] pcm) {
        if (step == 1) return pcm;
        short[] in = java.util.Arrays.copyOf(rest, rest.length + pcm.length / 2);
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(in, rest.length, pcm.length / 2);
        ByteBuffer out = ByteBuffer.allocate(2 * (int) (in.length / step + 2)).order(ByteOrder.LITTLE_ENDIAN);
        // 前後 2 点ずつを通る曲線（Catmull-Rom）で補間する
        for (; (int) pos + 2 < in.length; pos += step) {
            int i = (int) pos;
            double t = pos - i;
            double a = in[Math.max(i - 1, 0)];
            double b = in[i];
            double c = in[i + 1];
            double d = in[i + 2];
            double v = b + 0.5 * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (3 * (b - c) + d - a)));
            out.putShort((short) Math.clamp(Math.round(v), Short.MIN_VALUE, Short.MAX_VALUE));
        }
        int from = Math.min(Math.max((int) pos - 1, 0), in.length);
        rest = java.util.Arrays.copyOfRange(in, from, in.length);
        pos -= from;
        return java.util.Arrays.copyOf(out.array(), out.position());
    }
}
