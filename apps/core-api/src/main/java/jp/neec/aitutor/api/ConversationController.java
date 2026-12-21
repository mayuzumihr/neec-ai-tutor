package jp.neec.aitutor.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import jp.neec.aitutor.conversation.Conversation;
import jp.neec.aitutor.conversation.ConversationService;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.tutor.TutorConversationService;
import jp.neec.aitutor.tutor.TutorConversationService.ChatEvent;
import jp.neec.aitutor.user.AppUserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

    public ConversationController(ConversationService conversations, TutorConversationService tutorConversation,
                                  AppUserService users) {
        this.conversations = conversations;
        this.tutorConversation = tutorConversation;
        this.users = users;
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
    public Flux<ServerSentEvent<ChatEvent>> send(@PathVariable Long id, @Valid @RequestBody SendRequest request,
                                                 @AuthenticationPrincipal OidcUser principal) {
        return tutorConversation.send(id, userId(principal), request.content().strip())
                .map(e -> ServerSentEvent.<ChatEvent>builder(e).event(eventName(e)).build());
    }

    private static String eventName(ChatEvent e) {
        return switch (e) {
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

    public record SendRequest(@NotBlank @Size(max = 4000) String content) {
    }

    public record ConversationResponse(Long id, String title, Instant updatedAt) {
        static ConversationResponse of(Conversation c) {
            return new ConversationResponse(c.getId(), c.getTitle(), c.getUpdatedAt());
        }
    }

    /** intent は学習者の発話の分類、learningNudge は先生が学習へ戻るよう促した返答か（雑談ガード） */
    public record TurnResponse(Long id, String role, String content, String status, String intent,
                               boolean learningNudge, List<TutorConversationService.SourceView> sources,
                               Instant createdAt) {
        static TurnResponse of(ConversationTurn t, List<jp.neec.aitutor.conversation.TurnSource> sources) {
            return new TurnResponse(t.getId(), t.getRole().name(), t.getContent(), t.getStatus().name(),
                    t.getIntent() == null ? null : t.getIntent().name(), t.isLearningNudge(),
                    sources.stream().map(TutorConversationService.SourceView::of).toList(), t.getCreatedAt());
        }
    }
}
