package jp.neec.aitutor.voice;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class PitchRaiserTests {

    private static byte[] tone(double hz, int samples) {
        ByteBuffer b = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < samples; i++) b.putShort((short) (8000 * Math.sin(2 * Math.PI * hz * i / 24000)));
        return b.array();
    }

    @Test
    void raisesPitchTheSameWayHoweverTheAudioIsSplit() {
        byte[] in = tone(200, 24000);
        byte[] whole = new PitchRaiser(1.5).apply(in);
        for (int size : new int[] {2, 6, 1000, 4802}) {
            PitchRaiser p = new PitchRaiser(1.5);
            ByteArrayOutputStream parts = new ByteArrayOutputStream();
            for (int i = 0; i < in.length; i += size) {
                parts.writeBytes(p.apply(Arrays.copyOfRange(in, i, Math.min(i + size, in.length))));
            }
            assertThat(parts.toByteArray()).isEqualTo(whole);
        }
        double hz = 200 * Math.pow(2, 1.5 / 12);
        byte[] expected = tone(hz, whole.length / 2);
        ByteBuffer a = ByteBuffer.wrap(whole).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer e = ByteBuffer.wrap(expected).order(ByteOrder.LITTLE_ENDIAN);
        while (a.hasRemaining()) assertThat((int) a.getShort()).isBetween(e.getShort(e.position()) - 20, e.getShort() + 20);
    }

    @Test
    void zeroLeavesAudioUntouched() {
        byte[] in = tone(200, 100);
        assertThat(new PitchRaiser(0).apply(in)).isSameAs(in);
    }
}
