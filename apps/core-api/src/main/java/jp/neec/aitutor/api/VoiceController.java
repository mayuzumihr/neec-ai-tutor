package jp.neec.aitutor.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jp.neec.aitutor.persona.Persona;
import jp.neec.aitutor.persona.Personas;
import jp.neec.aitutor.voice.SpeechSynthesizer;
import jp.neec.aitutor.voice.SpeechText;
import jp.neec.aitutor.voice.Transcriber;
import jp.neec.aitutor.voice.WavAudio;
import java.io.IOException;
import java.util.Set;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** 先生の返答の読み上げ。web は返答を文ごとに区切って送り、届いた順に再生する */
@RestController
@RequestMapping("/api/voice")
public class VoiceController {

    private static final Logger log = LoggerFactory.getLogger(VoiceController.class);

    private final SpeechSynthesizer synthesizer;
    private final Transcriber transcriber;

    /** 受け付ける音声の形式。web は録音を 16kHz モノラルの 16bit PCM WAV に変換して送る（無音の判定に使う） */
    static final Set<String> AUDIO_TYPES = Set.of("audio/wav", "audio/x-wav", "audio/wave");

    public VoiceController(SpeechSynthesizer synthesizer, Transcriber transcriber) {
        this.synthesizer = synthesizer;
        this.transcriber = transcriber;
    }

    /** 音声入力: 学習者の音声を書き起こして返す（送信はしない。学習者が確かめてから送る） */
    @PostMapping("/transcription")
    public TranscriptionResponse transcribe(@RequestParam("audio") MultipartFile audio,
                                            @RequestParam(value = "context", required = false) String context)
            throws IOException {
        String type = audio.getContentType() == null ? "" : audio.getContentType().split(";")[0].strip().toLowerCase();
        if (!AUDIO_TYPES.contains(type)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "対応していない音声の形式です: " + type);
        }
        if (audio.isEmpty() || audio.getSize() > Transcriber.MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "音声が空か、長すぎます（2 分程度まで）");
        }
        WavAudio wav;
        try {
            wav = WavAudio.parse(audio.getBytes());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.getMessage());
        }
        // 無音・小さすぎる声はモデルに渡さない（話していない文を作ってしまうため）
        if (wav.isSilent()) return new TranscriptionResponse("", true);
        String ctx = context == null ? null : context.length() > 500 ? context.substring(context.length() - 500) : context;
        try {
            return new TranscriptionResponse(transcriber.transcribe(audio.getBytes(), "audio/wav", ctx), false);
        } catch (RuntimeException e) {
            log.warn("transcription failed: bytes={} type={}", audio.getSize(), type, e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "音声の書き起こしに失敗しました");
        }
    }

    /** silent: 声が聞き取れる大きさでなかった（text は空） */
    public record TranscriptionResponse(String text, boolean silent) {
    }

    /**
     * text は Markdown のままでよい（コード・出典番号・記号はサーバーで読み上げ用に直す）。読む文がなければ 204。
     * persona は声を決める先生の id（省略なら既定の先生。試し聞きでは選ぶ前の先生も指定する）
     */
    @PostMapping("/speech")
    public ResponseEntity<byte[]> speech(@Valid @RequestBody SpeechRequest request) {
        Persona persona = persona(request);
        String text = textOf(request);
        if (text.isEmpty()) return ResponseEntity.noContent().build();
        try {
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/wav"))
                    .cacheControl(CacheControl.noStore())
                    .body(synthesizer.synthesize(text, persona.voice()));
        } catch (IOException | RuntimeException e) {
            throw failed(persona, text, e);
        }
    }

    /**
     * 読み上げを、できた分から順に返す（ヘッダーなしの 16bit PCM、24kHz モノラル）。話し始めを早くするため。
     * 最初の音が届くまでに失敗したら 502。途中で失敗したら、そこで本文が終わる
     */
    @PostMapping("/speech/stream")
    public ResponseEntity<StreamingResponseBody> speechStream(@Valid @RequestBody SpeechRequest request) {
        Persona persona = persona(request);
        String text = textOf(request);
        if (text.isEmpty()) return ResponseEntity.noContent().build();
        SpeechSynthesizer.Speech speech;
        try {
            speech = synthesizer.open(text, persona.voice());
        } catch (IOException | RuntimeException e) {
            throw failed(persona, text, e);
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).cacheControl(CacheControl.noStore())
                .body(out -> {
                    try (speech) {
                        for (byte[] b = speech.next(); b != null; b = speech.next()) {
                            out.write(b);
                            out.flush();
                        }
                    }
                });
    }

    private static Persona persona(SpeechRequest request) {
        return request.persona() == null ? Personas.DEFAULT : Personas.find(request.persona())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "先生が見つかりません"));
    }

    private static String textOf(SpeechRequest request) {
        String text = SpeechText.forSpeech(request.text());
        if (text.length() > SpeechText.MAX_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "読み上げは 1 回 " + SpeechText.MAX_CHARS + " 字までです");
        }
        return text;
    }

    private static ResponseStatusException failed(Persona persona, String text, Exception e) {
        log.warn("speech synthesis failed: voice={} chars={}", persona.voice(), text.length(), e);
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "読み上げに失敗しました");
    }

    public record SpeechRequest(@NotBlank @Size(max = 4000) String text, String persona) {
    }
}
