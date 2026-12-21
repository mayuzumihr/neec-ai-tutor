package jp.neec.aitutor.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

class WavAudioTests {

    /** 16kHz モノラル、振幅 amplitude（0〜1）の 440Hz の正弦波 */
    static byte[] tone(double seconds, double amplitude) {
        int rate = 16000, n = (int) (rate * seconds);
        ByteBuffer b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + n * 2).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2)
                .putShort((short) 16).put("data".getBytes()).putInt(n * 2);
        for (int i = 0; i < n; i++) b.putShort((short) (Math.sin(2 * Math.PI * 440 * i / rate) * amplitude * 32767));
        return b.array();
    }

    @Test
    void measuresLevelAndDetectsSilence() {
        WavAudio voice = WavAudio.parse(tone(1.5, 0.3));
        assertThat(voice.sampleRate()).isEqualTo(16000);
        assertThat(voice.seconds()).isEqualTo(1.5);
        assertThat(voice.peak()).isGreaterThan(0.29);
        assertThat(voice.isSilent()).isFalse();
        assertThat(WavAudio.parse(tone(1, 0)).isSilent()).isTrue();
        assertThat(WavAudio.parse(tone(1, 0.005)).isSilent()).isTrue();
    }

    @Test
    void rejectsNonWav() {
        assertThatThrownBy(() -> WavAudio.parse("not a wav file at all, just some text bytes....".getBytes()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
