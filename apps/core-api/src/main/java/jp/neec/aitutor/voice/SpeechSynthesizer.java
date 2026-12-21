package jp.neec.aitutor.voice;

import com.google.cloud.texttospeech.v1.AudioConfig;
import com.google.cloud.texttospeech.v1.AudioEncoding;
import com.google.cloud.texttospeech.v1.SynthesisInput;
import com.google.cloud.texttospeech.v1.TextToSpeechClient;
import com.google.cloud.texttospeech.v1.VoiceSelectionParams;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 先生の声を作る（Cloud Text-to-Speech、WAV = LINEAR16 24kHz モノラル）。
 * MP3（約 32kbps）は Bluetooth イヤホンでさらに圧縮されて雑音が目立ったため、非圧縮にしている。
 * Chirp3-HD は音量が大きくピークが振り切れる（音割れ）ので、volumeGainDb で下げる。
 * 同じ文（決まり文句・読み直し）は小さなキャッシュから返す。クライアントは最初に使うときに作る
 */
@Service
public class SpeechSynthesizer {

    static final int CACHE_ENTRIES = 100; // WAV は 1 文 100〜300KB

    private final String voice;
    private final double speakingRate;
    private final double volumeGainDb;
    private volatile TextToSpeechClient client;
    private final Map<String, byte[]> cache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > CACHE_ENTRIES;
        }
    };

    public SpeechSynthesizer(@Value("${tutor.voice.tts-voice:ja-JP-Chirp3-HD-Kore}") String voice,
                             @Value("${tutor.voice.tts-speaking-rate:1.1}") double speakingRate,
                             @Value("${tutor.voice.tts-volume-gain-db:-4}") double volumeGainDb) {
        this.voice = voice;
        this.speakingRate = speakingRate;
        this.volumeGainDb = volumeGainDb;
    }

    public String voice() {
        return voice;
    }

    /** text は読み上げ用に直した文（{@link SpeechText#forSpeech}） */
    public byte[] synthesize(String text) {
        synchronized (cache) {
            byte[] hit = cache.get(text);
            if (hit != null) return hit;
        }
        byte[] audio = client().synthesizeSpeech(
                SynthesisInput.newBuilder().setText(text).build(),
                VoiceSelectionParams.newBuilder().setLanguageCode(voice.substring(0, 5)).setName(voice).build(),
                AudioConfig.newBuilder().setAudioEncoding(AudioEncoding.LINEAR16)
                        .setSpeakingRate(speakingRate).setVolumeGainDb(volumeGainDb).build())
                .getAudioContent().toByteArray();
        synchronized (cache) {
            cache.put(text, audio);
        }
        return audio;
    }

    private TextToSpeechClient client() {
        TextToSpeechClient c = client;
        if (c == null) {
            synchronized (this) {
                if (client == null) {
                    try {
                        client = TextToSpeechClient.create();
                    } catch (IOException e) {
                        throw new IllegalStateException("Text-to-Speech に接続できません", e);
                    }
                }
                c = client;
            }
        }
        return c;
    }

    @PreDestroy
    void close() {
        if (client != null) client.close();
    }
}
