package jp.neec.aitutor.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import jp.neec.aitutor.conversation.Conversation;
import jp.neec.aitutor.conversation.ConversationService;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.Stage;
import jp.neec.aitutor.evaluation.Evaluation;
import jp.neec.aitutor.evaluation.EvaluationService;
import jp.neec.aitutor.evaluation.Rubric;
import jp.neec.aitutor.study.StudyService;
import jakarta.validation.constraints.NotNull;
import jp.neec.aitutor.tutor.TutorConversationService;
import jp.neec.aitutor.tutor.TutorConversationService.ChatEvent;
import jp.neec.aitutor.user.AppUserService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationService conversations;
    private final TutorConversationService tutorConversation;
    private final AppUserService users;
    private final StudyService study;
    private final EvaluationService evaluations;

    public ConversationController(ConversationService conversations, TutorConversationService tutorConversation,
                                  AppUserService users, StudyService study, EvaluationService evaluations) {
        this.conversations = conversations;
        this.tutorConversation = tutorConversation;
        this.users = users;
        this.study = study;
        this.evaluations = evaluations;
    }

    /** 単元の学習を始める（評価基準を確定するため数秒かかる）。続けて POST /{id}/stage {stage: PRESENT} で先生が話し始める */
    @PostMapping(params = "unitId")
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationResponse startStudy(@RequestParam Long unitId, @AuthenticationPrincipal OidcUser principal) {
        return ConversationResponse.of(study.start(unitId, userId(principal)));
    }

    @GetMapping("/{id}")
    public ConversationResponse get(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        return ConversationResponse.of(conversations.get(id, userId(principal)));
    }

    /** 履歴から消す（単元の学習は学習者の画面から隠すだけで、成績は残る） */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        conversations.delete(id, userId(principal));
    }

    /**
     * 単元の学習の段階を始める（次の段階へ進む）。先生が最初に話す。
     * イベント: stage {stage} →（資料があれば）sources → delta ×n → done（失敗時は error）
     */
    @PostMapping(path = "/{id}/stage", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<Flux<ServerSentEvent<ChatEvent>>> openStage(@PathVariable Long id, @Valid @RequestBody StageRequest request,
                                                      @AuthenticationPrincipal OidcUser principal) {
        return sse(tutorConversation.openStage(id, userId(principal), request.stage(), Boolean.TRUE.equals(request.voice())));
    }

    /** 評価基準（何を基準に評価するか）。学習者が学習中にいつでも見られる */
    @GetMapping("/{id}/rubric")
    public Rubric rubric(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        return evaluations.rubricOf(id, userId(principal));
    }

    /** 確認の段階の回答を評価する（高性能モデルで数十秒かかる）。評価後は振り返りの段階になる */
    @PostMapping("/{id}/evaluations")
    @ResponseStatus(HttpStatus.CREATED)
    public Evaluation evaluate(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        return evaluations.evaluate(id, userId(principal));
    }

    @GetMapping("/{id}/evaluations")
    public List<Evaluation> evaluations(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        return evaluations.list(id, userId(principal));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationResponse create(@AuthenticationPrincipal OidcUser principal) {
        return ConversationResponse.of(conversations.create(userId(principal)));
    }

    @GetMapping
    public List<ConversationResponse> list(@AuthenticationPrincipal OidcUser principal) {
        return conversations.list(userId(principal)).stream().map(ConversationResponse::of).toList();
    }

    @GetMapping("/{id}/turns")
    public List<TurnResponse> turns(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        List<ConversationTurn> turns = conversations.turns(id, userId(principal));
        var sources = conversations.sourcesOf(turns.stream().map(ConversationTurn::getId).toList());
        return turns.stream().map(t -> TurnResponse.of(t, sources.getOrDefault(t.getId(), List.of()))).toList();
    }

    /**
     * 発話を送り、先生の返答を SSE で返す。
     * イベント: user {turnId} →（資料があれば）sources {sources} → delta {text} ×n → done {turnId, model}（失敗時は error {message}）
     */
    @PostMapping(path = "/{id}/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<Flux<ServerSentEvent<ChatEvent>>> send(@PathVariable Long id, @Valid @RequestBody SendRequest request,
                                                 @AuthenticationPrincipal OidcUser principal) {
        return sse(tutorConversation.send(id, userId(principal), request.content().strip(),
                        Boolean.TRUE.equals(request.voice())));
    }

    /**
     * no-transform は必須。ないと web（Next.js）の中継が gzip で圧縮するために返答を最後までためてしまい、
     * 少しずつ届かない（文字の表示も、1 文目からの読み上げも遅れる）
     */
    private static ResponseEntity<Flux<ServerSentEvent<ChatEvent>>> sse(Flux<ChatEvent> events) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().noTransform())
                .body(events.map(e -> ServerSentEvent.<ChatEvent>builder(e).event(eventName(e)).build()));
    }

    private static String eventName(ChatEvent e) {
        return switch (e) {
            case ChatEvent.StageChanged s -> "stage";
            case ChatEvent.UserTurn u -> "user";
            case ChatEvent.Sources s -> "sources";
            case ChatEvent.Delta d -> "delta";
            case ChatEvent.Done d -> "done";
            case ChatEvent.Failed f -> "error";
        };
    }

    private Long userId(OidcUser principal) {
        return users.getByGoogleSub(principal.getSubject()).getId();
    }

    /** voice: 会話モード（声だけの会話）。省略なら false */
    public record SendRequest(@NotBlank @Size(max = 4000) String content, Boolean voice) {
    }

    public record StageRequest(@NotNull Stage stage, Boolean voice) {
    }

    /** stage・unitTitle・objectives は単元の学習のときだけ（ただの会話は null） */
    public record ConversationResponse(Long id, String title, Instant updatedAt, Stage stage, String unitTitle,
                                       List<String> objectives) {
        static ConversationResponse of(Conversation c) {
            var unit = c.getUnitSnapshot();
            return new ConversationResponse(c.getId(), c.getTitle(), c.getUpdatedAt(), c.getStage(),
                    unit == null ? null : unit.title(), unit == null ? null : unit.objectives());
        }
    }

    /** intent は学習者の発話の分類、learningNudge は先生が学習へ戻るよう促した返答か（雑談ガード） */
    public record TurnResponse(Long id, String role, String content, String status, String intent,
                               boolean learningNudge, List<TutorConversationService.SourceView> sources,
                               Stage stage, Instant createdAt) {
        static TurnResponse of(ConversationTurn t, List<jp.neec.aitutor.conversation.TurnSource> sources) {
            return new TurnResponse(t.getId(), t.getRole().name(), t.getContent(), t.getStatus().name(),
                    t.getIntent() == null ? null : t.getIntent().name(), t.isLearningNudge(),
                    sources.stream().map(TutorConversationService.SourceView::of).toList(), t.getStage(),
                    t.getCreatedAt());
        }
    }
}
