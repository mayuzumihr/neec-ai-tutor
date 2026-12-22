package jp.neec.aitutor.voice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SpeechSynthesizerTests {

    private final SpeechSynthesizer s = new SpeechSynthesizer("p", "m", -4);

    @Test
    void readsAudioFromSseLinesOnly() {
        assertThat(s.audioOf("data: {\"candidates\":[{\"content\":{\"parts\":[{\"inlineData\":{\"data\":\"AQID\"}},"
                + "{\"inlineData\":{\"data\":\"BA==\"}}]}}]}")).containsExactly(1, 2, 3, 4);
        assertThat(s.audioOf("data: {\"candidates\":[{\"finishReason\":\"STOP\"}]}")).isEmpty();
        assertThat(s.audioOf("")).isEmpty();
    }

    @Test
    void scalesSamplesAndMakesWav() {
        byte[] half = SpeechSynthesizer.scale(new byte[] {(byte) 0xE8, 0x03, 0x18, (byte) 0xFC}, 0.5); // 1000, -1000
        assertThat(half).containsExactly(0xF4, 0x01, 0x0C, 0xFE); // 500, -500
        WavAudio wav = WavAudio.parse(SpeechSynthesizer.wav(new byte[48000]));
        assertThat(wav.sampleRate()).isEqualTo(24000);
        assertThat(wav.seconds()).isEqualTo(1.0);
    }
}
