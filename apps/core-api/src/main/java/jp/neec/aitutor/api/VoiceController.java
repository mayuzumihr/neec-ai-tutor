package jp.neec.aitutor.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jp.neec.aitutor.voice.SpeechSynthesizer;
import jp.neec.aitutor.voice.SpeechText;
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

/** 先生の返答の読み上げ。web は返答を文ごとに区切って送り、届いた順に再生する */
@RestController
@RequestMapping("/api/voice")
public class VoiceController {

    private static final Logger log = LoggerFactory.getLogger(VoiceController.class);

    private final SpeechSynthesizer synthesizer;

    public VoiceController(SpeechSynthesizer synthesizer) {
        this.synthesizer = synthesizer;
    }

    /** text は Markdown のままでよい（コード・出典番号・記号はサーバーで読み上げ用に直す）。読む文がなければ 204 */
    @PostMapping("/speech")
    public ResponseEntity<byte[]> speech(@Valid @RequestBody SpeechRequest request) {
        String text = SpeechText.forSpeech(request.text());
        if (text.isEmpty()) return ResponseEntity.noContent().build();
        if (text.length() > SpeechText.MAX_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "読み上げは 1 回 " + SpeechText.MAX_CHARS + " 字までです");
        }
        try {
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/mpeg"))
                    .cacheControl(CacheControl.noStore())
                    .body(synthesizer.synthesize(text));
        } catch (RuntimeException e) {
            log.warn("speech synthesis failed: voice={} chars={}", synthesizer.voice(), text.length(), e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "読み上げに失敗しました");
        }
    }

    public record SpeechRequest(@NotBlank @Size(max = 4000) String text) {
    }
}
