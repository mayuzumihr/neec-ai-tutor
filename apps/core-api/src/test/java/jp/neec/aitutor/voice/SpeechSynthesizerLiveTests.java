package jp.neec.aitutor.voice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 実際の Cloud Text-to-Speech で MP3 が返るか（課金あり、ごく少額）。RUN_LLM_TESTS=true のときだけ */
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class SpeechSynthesizerLiveTests {

    @Test
    void synthesizesJapaneseMp3AndCaches() {
        SpeechSynthesizer s = new SpeechSynthesizer("ja-JP-Chirp3-HD-Kore", 1.1);
        try {
            long t = System.nanoTime();
            byte[] mp3 = s.synthesize("こんにちは。今日はリスト内包表記を学びましょう。");
            long first = (System.nanoTime() - t) / 1_000_000;
            t = System.nanoTime();
            byte[] again = s.synthesize("こんにちは。今日はリスト内包表記を学びましょう。");
            long cached = (System.nanoTime() - t) / 1_000_000;
            System.out.printf("bytes=%d first=%dms cached=%dms%n", mp3.length, first, cached);
            assertThat(mp3.length).isGreaterThan(5_000);
            // MP3（ID3 タグかフレーム同期）
            assertThat((mp3[0] == 'I' && mp3[1] == 'D' && mp3[2] == '3') || (mp3[0] & 0xFF) == 0xFF).isTrue();
            assertThat(again).isSameAs(mp3);
        } finally {
            s.close();
        }
    }
}
