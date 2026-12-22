package jp.neec.aitutor.voice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 実際の Cloud Text-to-Speech で WAV が返り、音割れしないか（課金あり、ごく少額）。RUN_LLM_TESTS=true のときだけ */
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class SpeechSynthesizerLiveTests {

    @Test
    void synthesizesJapaneseWavWithoutClippingAndCaches() {
        SpeechSynthesizer s = new SpeechSynthesizer(-4);
        try {
            long t = System.nanoTime();
            byte[] wav = s.synthesize("こんにちは。今日はリスト内包表記を学びましょう。", "ja-JP-Chirp3-HD-Kore", 1.1);
            long first = (System.nanoTime() - t) / 1_000_000;
            t = System.nanoTime();
            byte[] again = s.synthesize("こんにちは。今日はリスト内包表記を学びましょう。", "ja-JP-Chirp3-HD-Kore", 1.1);
            long cached = (System.nanoTime() - t) / 1_000_000;
            System.out.printf("bytes=%d first=%dms cached=%dms%n", wav.length, first, cached);
            assertThat(wav.length).isGreaterThan(5_000);
            WavAudio info = WavAudio.parse(wav);
            System.out.printf("rate=%d seconds=%.2f peak=%.3f%n", info.sampleRate(), info.seconds(), info.peak());
            assertThat(info.sampleRate()).isEqualTo(24000);
            assertThat(info.peak()).isLessThan(0.97); // 振り切れていない
            assertThat(again).isSameAs(wav);
        } finally {
            s.close();
        }
    }
}
