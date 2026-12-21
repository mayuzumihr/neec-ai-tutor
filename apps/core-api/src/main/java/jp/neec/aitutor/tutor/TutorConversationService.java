package jp.neec.aitutor.tutor;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import jp.neec.aitutor.conversation.ConversationService;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.guard.ChitchatGuard;
import jp.neec.aitutor.guard.IntentClassifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 発話を分類（雑談ガード）→ 学習者の発話を保存 → 先生の返答をストリーミング → 返答を保存、をまとめる。
 * 返答が途中で切れた（切断・LLM エラー）場合も、そこまでの内容を INTERRUPTED として残す。
 */
@Service
public class TutorConversationService {

    private static final Logger log = LoggerFactory.getLogger(TutorConversationService.class);

    private final ConversationService conversations;
    private final TutorChatService tutor;
    private final IntentClassifier classifier;
    private final ChitchatGuard guard;

    public TutorConversationService(ConversationService conversations, TutorChatService tutor,
                                    IntentClassifier classifier, ChitchatGuard guard) {
        this.conversations = conversations;
        this.tutor = tutor;
        this.classifier = classifier;
        this.guard = guard;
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

    /** 所有者でない会話なら、分類・ストリーム開始前に 404 を投げる */
    public Flux<ChatEvent> send(Long conversationId, Long userId, String content) {
        List<ConversationTurn> history = conversations.recentHistory(conversationId, userId);
        boolean nudge;
        ConversationTurn userTurn;
        if (guard.mayNudge(history)) {
            // この発話が雑談なら促す → 分類を待ってから返答を作る（軽量モデルで約 1 秒）
            ConversationTurn.Intent intent = classifier.classify(history, content);
            nudge = guard.shouldNudge(history, intent);
            userTurn = conversations.appendUserTurn(conversationId, userId, content, intent);
        } else {
            // 促すことはない → 返答をすぐ始め、分類は並行して行い後から保存する
            nudge = false;
            userTurn = conversations.appendUserTurn(conversationId, userId, content, null);
            classifyInBackground(userTurn.getId(), history, content);
        }
        Accumulator acc = new Accumulator(conversationId, nudge);

        Flux<ChatEvent> deltas = tutor.stream(history, content, nudge)
                .doOnNext(acc::add)
                .map(TutorConversationService::text)
                .filter(t -> !t.isEmpty())
                .map(ChatEvent.Delta::new);

        Mono<ChatEvent> done = Mono.fromCallable(() -> acc.save(ConversationTurn.Status.COMPLETED))
                .map(turn -> (ChatEvent) new ChatEvent.Done(turn.getId(), turn.getModel()))
                .subscribeOn(Schedulers.boundedElastic());

        return Flux.concat(Mono.just(new ChatEvent.UserTurn(userTurn.getId())), deltas, done)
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

    private void classifyInBackground(Long turnId, List<ConversationTurn> history, String content) {
        Mono.fromRunnable(() -> {
                    ConversationTurn.Intent intent = classifier.classify(history, content);
                    if (intent != null) conversations.recordIntent(turnId, intent);
                })
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(null, e -> log.warn("recording intent failed: turn={}", turnId, e));
    }

    /** ストリームの 1 断片から本文を取り出す（無ければ空文字） */
    public static String text(ChatResponse r) {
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
        private final boolean learningNudge;
        private final StringBuilder text = new StringBuilder();
        private final AtomicReference<String> model = new AtomicReference<>();
        private final AtomicReference<Usage> usage = new AtomicReference<>();
        private final AtomicBoolean saved = new AtomicBoolean(false);

        Accumulator(Long conversationId, boolean learningNudge) {
            this.conversationId = conversationId;
            this.learningNudge = learningNudge;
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
            return conversations.appendAssistantTurn(conversationId, content, status, learningNudge, model.get(),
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
