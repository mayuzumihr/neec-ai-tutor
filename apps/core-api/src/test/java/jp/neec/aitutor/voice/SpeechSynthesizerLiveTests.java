package jp.neec.aitutor.voice;

import static org.assertj.core.api.Assertions.assertThat;

import jp.neec.aitutor.persona.Persona;
import jp.neec.aitutor.persona.Personas;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 実際の読み上げモデルで、全員の声が音割れせずに返るか（課金あり、ごく少額）。RUN_LLM_TESTS=true のときだけ */
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class SpeechSynthesizerLiveTests {

    @Test
    void everyPersonaSpeaksAndSecondTimeIsCached() throws Exception {
        String project = System.getenv().getOrDefault("GOOGLE_CLOUD_PROJECT", "neec-ai-tutor-proto-aa");
        SpeechSynthesizer s = new SpeechSynthesizer(project, "gemini-3.8-flash-lite-tts", -4);
        String text = "いい質問ですね。今日はリスト内包表記を学びましょう。";
        for (Persona p : Personas.ALL) {
            long t = System.nanoTime();
            long first;
            int chunks = 0;
            try (var speech = s.open(text, p.voice())) {
                first = (System.nanoTime() - t) / 1_000_000;
                while (speech.next() != null) chunks++;
            }
            long total = (System.nanoTime() - t) / 1_000_000;
            t = System.nanoTime();
            WavAudio wav = WavAudio.parse(s.synthesize(text, p.voice()));
            long cached = (System.nanoTime() - t) / 1_000_000;
            System.out.printf("%s 最初 %dms 全部 %dms（%d 個） 2 回目 %dms %.1f 秒 ピーク %.2f%n",
                    p.id(), first, total, chunks, cached, wav.seconds(), wav.peak());
            assertThat(wav.sampleRate()).isEqualTo(24000);
            assertThat(wav.seconds()).isBetween(2.0, 12.0);
            assertThat(wav.peak()).isLessThan(0.7);
            assertThat(cached).isLessThan(100);
        }
    }
}
