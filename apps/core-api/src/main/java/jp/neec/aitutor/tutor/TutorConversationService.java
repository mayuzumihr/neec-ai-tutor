package jp.neec.aitutor.tutor;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import jp.neec.aitutor.conversation.ConversationService;
import jp.neec.aitutor.conversation.ConversationService.UserTurnSaved;
import jp.neec.aitutor.conversation.ConversationTurn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 学習者の発話を保存 → 先生の返答をストリーミング → 返答を保存、をまとめる。
 * 返答が途中で切れた（切断・LLM エラー）場合も、そこまでの内容を INTERRUPTED として残す。
 */
@Service
public class TutorConversationService {

    private static final Logger log = LoggerFactory.getLogger(TutorConversationService.class);

    private final ConversationService conversations;
    private final TutorChatService tutor;

    public TutorConversationService(ConversationService conversations, TutorChatService tutor) {
        this.conversations = conversations;
        this.tutor = tutor;
    }

    /** ストリームで返すイベント */
    public sealed interface ChatEvent {
        /** 学習者の発話を保存した */
        record UserTurn(Long turnId) implements ChatEvent { }
        /** 返答の断片 */
        record Delta(String text) implements ChatEvent { }
        /** 返答が完了し保存した */
        record Done(Long turnId, String model) implements ChatEvent { }
        /** 返答の生成に失敗した（途中までの返答は保存済み） */
        record Failed(String message) implements ChatEvent { }
    }

    /** 所有者でない会話なら、ストリーム開始前に 404 を投げる */
    public Flux<ChatEvent> send(Long conversationId, Long userId, String content) {
        UserTurnSaved saved = conversations.appendUserTurn(conversationId, userId, content);
        Accumulator acc = new Accumulator(conversationId);

        Flux<ChatEvent> deltas = tutor.stream(saved.history(), content)
                .doOnNext(acc::add)
                .map(TutorConversationService::text)
                .filter(t -> !t.isEmpty())
                .map(ChatEvent.Delta::new);

        Mono<ChatEvent> done = Mono.fromCallable(() -> acc.save(ConversationTurn.Status.COMPLETED))
                .map(turn -> (ChatEvent) new ChatEvent.Done(turn.getId(), turn.getModel()))
                .subscribeOn(Schedulers.boundedElastic());

        return Flux.concat(Mono.just(new ChatEvent.UserTurn(saved.turn().getId())), deltas, done)
                .onErrorResume(e -> {
                    log.warn("tutor reply failed: conversation={}", conversationId, e);
                    return Mono.fromCallable(() -> {
                                acc.saveIfNotYet(ConversationTurn.Status.INTERRUPTED);
                                return (ChatEvent) new ChatEvent.Failed("先生の返答の生成に失敗しました。もう一度送ってください。");
                            })
                            .subscribeOn(Schedulers.boundedElastic());
                })
                // ブラウザが切断した（キャンセル）
                .doOnCancel(() -> Schedulers.boundedElastic().schedule(
                        () -> acc.saveIfNotYet(ConversationTurn.Status.INTERRUPTED)));
    }

    static String text(ChatResponse r) {
        if (r.getResult() == null || r.getResult().getOutput() == null) return "";
        String t = r.getResult().getOutput().getText();
        return t == null ? "" : t;
    }

    /** 出力トークン数。Gemini の思考トークンは completionTokens に含まれないが課金されるので、合計 - 入力 で数える */
    static Integer outputTokens(Usage u) {
        if (u.getTotalTokens() != null && u.getPromptTokens() != null) {
            return u.getTotalTokens() - u.getPromptTokens();
        }
        return u.getCompletionTokens();
    }

    /** ストリームの断片を集め、最後に 1 回だけ保存する */
    private final class Accumulator {
        private final Long conversationId;
        private final StringBuilder text = new StringBuilder();
        private final AtomicReference<String> model = new AtomicReference<>();
        private final AtomicReference<Usage> usage = new AtomicReference<>();
        private final AtomicBoolean saved = new AtomicBoolean(false);

        Accumulator(Long conversationId) {
            this.conversationId = conversationId;
        }

        synchronized void add(ChatResponse r) {
            text.append(text(r));
            if (r.getMetadata() != null) {
                if (r.getMetadata().getModel() != null && !r.getMetadata().getModel().isEmpty()) {
                    model.set(r.getMetadata().getModel());
                }
                Usage u = r.getMetadata().getUsage();
                if (u != null && u.getTotalTokens() != null && u.getTotalTokens() > 0) {
                    usage.set(u);
                }
            }
        }

        ConversationTurn save(ConversationTurn.Status status) {
            if (!saved.compareAndSet(false, true)) {
                throw new IllegalStateException("already saved");
            }
            String content;
            synchronized (this) {
                content = text.toString();
            }
            Usage u = usage.get();
            return conversations.appendAssistantTurn(conversationId, content, status, model.get(),
                    u == null ? null : u.getPromptTokens(), u == null ? null : outputTokens(u));
        }

        void saveIfNotYet(ConversationTurn.Status status) {
            if (saved.get()) return;
            try {
                save(status);
            } catch (IllegalStateException alreadySaved) {
                // 別経路で保存済み
            }
        }
    }
}
