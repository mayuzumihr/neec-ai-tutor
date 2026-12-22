package jp.neec.aitutor.voice;

import jp.neec.aitutor.persona.Persona;
import com.google.auth.oauth2.GoogleCredentials;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 先生の声を作る（Gemini の読み上げモデル、16bit PCM 24kHz モノラル）。できた分から順に返す。
 * 声は「日本語（東京）の話者」として作られたもの（ja-jp-…）を先生ごとに使う。以前の Chirp3-HD は元が英語の声で、抑揚が不自然だった。
 * 同じ声・同じ文（決まり文句・試し聞き）は小さなキャッシュから返す。
 * Spring AI は話し方の指定・声の ID にまだ対応していないので、REST を直接呼ぶ
 */
@Service
public class SpeechSynthesizer {

    public static final int SAMPLE_RATE = 24000;
    static final int CACHE_ENTRIES = 100; // 1 文 100〜400KB
    private static final int ATTEMPTS = 2; // 混雑（429）・一時的な失敗は 1 回だけやり直す

    private final String endpoint;
    private final double gain;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile GoogleCredentials credentials;
    private final Map<String, byte[]> cache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > CACHE_ENTRIES;
        }
    };

    public SpeechSynthesizer(@Value("${spring.ai.google.genai.project-id}") String project,
                             @Value("${tutor.voice.tts-model:gemini-3.8-flash-lite-tts}") String model,
                             @Value("${tutor.voice.tts-volume-gain-db:-4}") double volumeGainDb) {
        // 声のライブラリは global が最も早く音が出た（us・eu より 0.3〜0.5 秒。実測）
        this.endpoint = "https://aiplatform.googleapis.com/v1/projects/" + project
                + "/locations/global/publishers/google/models/" + model + ":streamGenerateContent?alt=sse";
        this.gain = Math.pow(10, volumeGainDb / 20);
    }

    /** 読み上げの音声。next() が null を返したら終わり。途中でやめるときは close する */
    public interface Speech extends Closeable {
        byte[] next() throws IOException;

        @Override
        void close() throws IOException;
    }

    /** text は読み上げ用に直した文（{@link SpeechText#forSpeech}）。最初の音が届くまで待って返す（失敗なら例外） */
    public Speech open(String text, Persona persona) throws IOException {
        String key = persona.voice() + '|' + persona.speechStyle() + '|' + persona.pitch() + '|' + text;
        byte[] hit;
        synchronized (cache) {
            hit = cache.get(key);
        }
        if (hit != null) return cached(hit);
        IOException last = null;
        for (int i = 0; i < ATTEMPTS; i++) {
            try {
                return new Stream(key, request(text, persona), new PitchRaiser(persona.pitch()));
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    /** 全部できてから WAV で返す（まとめて受け取る画面用） */
    public byte[] synthesize(String text, Persona persona) throws IOException {
        try (Speech speech = open(text, persona)) {
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            for (byte[] b = speech.next(); b != null; b = speech.next()) pcm.write(b);
            return wav(pcm.toByteArray());
        }
    }

    private HttpResponse<java.io.InputStream> request(String text, Persona persona) throws IOException {
        Map<String, Object> part = new LinkedHashMap<>(Map.of("text", text));
        if (persona.speechStyle() != null) part.put("speechMetadata", Map.of("style", persona.speechStyle()));
        String body = json.writeValueAsString(Map.of(
                "contents", List.of(Map.of("role", "user", "parts", List.of(part))),
                "generationConfig", Map.of("responseModalities", List.of("AUDIO"),
                        "speechConfig", Map.of("languageCode", "ja-JP", "voiceConfig", Map.of("voice", persona.voice())))));
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + token()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            HttpResponse<java.io.InputStream> res = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) {
                try (var in = res.body()) {
                    throw new IOException("読み上げモデルが " + res.statusCode() + " を返しました: "
                            + new String(in.readNBytes(500), StandardCharsets.UTF_8));
                }
            }
            return res;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("読み上げが中断されました", e);
        }
    }

    private String token() throws IOException {
        GoogleCredentials c = credentials;
        if (c == null) {
            c = GoogleCredentials.getApplicationDefault().createScoped("https://www.googleapis.com/auth/cloud-platform");
            credentials = c;
        }
        c.refreshIfExpired();
        return c.getAccessToken().getTokenValue();
    }

    /** SSE の 1 行から音声を取り出す（音声がなければ空） */
    byte[] audioOf(String line) {
        if (!line.startsWith("data:")) return new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (JsonNode part : json.readTree(line.substring(5)).path("candidates").path(0).path("content").path("parts")) {
            String data = part.path("inlineData").path("data").asString("");
            if (!data.isEmpty()) out.writeBytes(Base64.getDecoder().decode(data));
        }
        return out.toByteArray();
    }

    /** 音量を下げる（16bit リトルエンディアン） */
    static byte[] scale(byte[] pcm, double gain) {
        ByteBuffer in = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        while (in.remaining() >= 2) {
            out.putShort((short) Math.clamp(Math.round(in.getShort() * gain), Short.MIN_VALUE, Short.MAX_VALUE));
        }
        return out.array();
    }

    static byte[] wav(byte[] pcm) {
        return ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + pcm.length)
                .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort((short) 2).putShort((short) 16)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcm.length).put(pcm).array();
    }

    private static Speech cached(byte[] pcm) {
        return new Speech() {
            private boolean done;

            @Override
            public byte[] next() {
                if (done) return null;
                done = true;
                return pcm;
            }

            @Override
            public void close() {
            }
        };
    }

    /** モデルの応答を読みながら渡す。最後まで読めたものだけキャッシュする */
    private final class Stream implements Speech {
        private final String key;
        private final PitchRaiser pitch;
        private final BufferedReader reader;
        private final ByteArrayOutputStream all = new ByteArrayOutputStream();
        private byte[] first;
        private byte[] odd = new byte[0];

        Stream(String key, HttpResponse<java.io.InputStream> res, PitchRaiser pitch) throws IOException {
            this.key = key;
            this.pitch = pitch;
            this.reader = new BufferedReader(new InputStreamReader(res.body(), StandardCharsets.UTF_8));
            try {
                first = read();
            } catch (IOException | RuntimeException e) {
                close();
                throw e;
            }
            if (first == null) {
                close();
                throw new IOException("読み上げモデルが音声を返しませんでした");
            }
        }

        @Override
        public byte[] next() throws IOException {
            if (first != null) {
                byte[] b = first;
                first = null;
                return b;
            }
            return read();
        }

        private byte[] read() throws IOException {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                byte[] b = audioOf(line);
                if (b.length == 0) continue;
                // 1 サンプル（2 バイト）の途中で切れていたら、次の断片とつなぐ
                byte[] joined = ByteBuffer.allocate(odd.length + b.length).put(odd).put(b).array();
                int even = joined.length & ~1;
                odd = java.util.Arrays.copyOfRange(joined, even, joined.length);
                if (even == 0) continue;
                byte[] out = pitch.apply(scale(java.util.Arrays.copyOf(joined, even), gain));
                if (out.length == 0) continue;
                all.writeBytes(out);
                return out;
            }
            if (all.size() > 0) {
                synchronized (cache) {
                    cache.put(key, all.toByteArray());
                }
            }
            return null;
        }

        @Override
        public void close() throws IOException {
            reader.close();
        }
    }
}
