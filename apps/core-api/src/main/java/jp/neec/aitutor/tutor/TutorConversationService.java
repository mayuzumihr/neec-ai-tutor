package jp.neec.aitutor.tutor;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import jp.neec.aitutor.conversation.Conversation;
import jp.neec.aitutor.conversation.ConversationService;
import jp.neec.aitutor.conversation.Stage;
import jp.neec.aitutor.evaluation.EvaluationRepository;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.TurnSource;
import jp.neec.aitutor.guard.ChitchatGuard;
import jp.neec.aitutor.guard.IntentClassifier;
import jp.neec.aitutor.material.ChunkRepository;
import jp.neec.aitutor.material.MaterialRetriever;
import jp.neec.aitutor.persona.Persona;
import jp.neec.aitutor.user.AppUserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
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
    private final MaterialRetriever retriever;
    private final EvaluationRepository evaluations;
    private final AppUserService users;

    /** 出典として保存する抜粋の長さ */
    static final int EXCERPT_CHARS = 500;

    public TutorConversationService(ConversationService conversations, TutorChatService tutor,
                                    IntentClassifier classifier, ChitchatGuard guard, MaterialRetriever retriever,
                                    EvaluationRepository evaluations, AppUserService users) {
        this.evaluations = evaluations;
        this.users = users;
        this.conversations = conversations;
        this.tutor = tutor;
        this.classifier = classifier;
        this.guard = guard;
        this.retriever = retriever;
    }

    /** ストリームで返すイベント */
    public sealed interface ChatEvent {
        /** 単元の学習の段階が変わった（段階の始まりの返答の前に送る） */
        record StageChanged(Stage stage) implements ChatEvent { }
        /** 学習者の発話を保存した */
        record UserTurn(Long turnId) implements ChatEvent { }
        /** 返答の前に、参照する資料の箇所（出典）を知らせる。返答中の [rank] と対応する */
        record Sources(List<SourceView> sources) implements ChatEvent { }
        /** 返答の断片 */
        record Delta(String text) implements ChatEvent { }
        /** 返答が完了し保存した */
        record Done(Long turnId, String model) implements ChatEvent { }
        /** 返答の生成に失敗した（途中までの返答は保存済み） */
        record Failed(String message) implements ChatEvent { }
    }

    public record SourceView(int rank, Long materialId, String filename, Integer pageNumber) {
        public static SourceView of(TurnSource s) {
            return new SourceView(s.rank(), s.materialId(), s.filename(), s.pageNumber());
        }
    }

    /** 所有者でない会話なら、分類・ストリーム開始前に 404 を投げる。voice: 会話モード（声だけの会話）なら短い話し言葉で返す */
    public Flux<ChatEvent> send(Long conversationId, Long userId, String content, boolean voice) {
        Conversation conversation = conversations.get(conversationId, userId);
        List<ConversationTurn> history = conversations.recentHistory(conversationId, userId);
        // 資料の検索は分類と並行して行う。単元の学習中は単元の資料から探す
        CompletableFuture<List<ChunkRepository.Hit>> retrieval = Mono
                .fromCallable(() -> conversation.isStudy()
                        ? retriever.retrieveForUnit(userId, conversation.getUnitSnapshot(), history, content)
                        : retriever.retrieve(userId, history, content))
                .subscribeOn(Schedulers.boundedElastic()).toFuture();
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
        List<ChunkRepository.Hit> hits = retrieval.join();
        return reply(conversationId, Flux.just(new ChatEvent.UserTurn(userTurn.getId())), history, content, nudge,
                hits, instructions(conversation, conversation.getStage(), voice), users.personaOf(userId));
    }

    /**
     * 単元の学習の段階を始める。先生が最初に話す（学習者の発話は保存しない）。
     * 進めるのは次の段階へだけ。今の段階を始め直せるのは、まだ発話がないとき（学習の開始直後）だけ
     */
    public Flux<ChatEvent> openStage(Long conversationId, Long userId, Stage target, boolean voice) {
        Conversation conversation = conversations.get(conversationId, userId);
        if (!conversation.isStudy()) throw new ResponseStatusException(HttpStatus.CONFLICT, "単元の学習ではありません");
        Stage current = conversation.getStage();
        boolean fresh = conversations.recentHistory(conversationId, userId).isEmpty();
        if (!(target == current && fresh) && target != current.next()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "「" + current.label() + "」から「" + target.label() + "」へは進めません");
        }
        if (target != current) conversations.moveTo(conversationId, userId, target);
        List<ConversationTurn> history = conversations.recentHistory(conversationId, userId);
        List<ChunkRepository.Hit> hits = retriever.retrieveForUnit(userId, conversation.getUnitSnapshot(), history, null);
        return reply(conversationId, Flux.just(new ChatEvent.StageChanged(target)), history,
                StudyPrompts.opening(target), false, hits, instructions(conversation, target, voice),
                users.personaOf(userId));
    }

    /** 単元の学習の指示と、会話モードの話し方の指示 */
    private String instructions(Conversation conversation, Stage stage, boolean voice) {
        return studyBlock(conversation, stage) + (voice ? TutorChatService.VOICE_NOTE : "");
    }

    private String studyBlock(Conversation conversation, Stage stage) {
        if (!conversation.isStudy()) return "";
        var latest = stage == Stage.DONE
                ? evaluations.findByConversation(conversation.getId()).stream().findFirst().orElse(null) : null;
        return StudyPrompts.block(conversation.getUnitSnapshot(), stage, latest);
    }

    /** 先生の返答をストリーミングし、完了・中断時に保存する。first は返答の前に送るイベント */
    private Flux<ChatEvent> reply(Long conversationId, Flux<ChatEvent> first, List<ConversationTurn> history,
                                  String message, boolean nudge, List<ChunkRepository.Hit> hits, String study,
                                  Persona persona) {
        List<TurnSource> sources = toSources(hits);
        Accumulator acc = new Accumulator(conversationId, nudge, sources, persona.id());

        Flux<ChatEvent> deltas = tutor.stream(history, message, nudge, hits, study, persona)
                .doOnNext(acc::add)
                .map(TutorConversationService::text)
                .filter(t -> !t.isEmpty())
                .map(ChatEvent.Delta::new);

        Mono<ChatEvent> done = Mono.fromCallable(() -> acc.save(ConversationTurn.Status.COMPLETED))
                .map(turn -> (ChatEvent) new ChatEvent.Done(turn.getId(), turn.getModel()))
                .subscribeOn(Schedulers.boundedElastic());

        Flux<ChatEvent> head = sources.isEmpty() ? first
                : first.concatWith(Flux.just(new ChatEvent.Sources(sources.stream().map(SourceView::of).toList())));
        return Flux.concat(head, deltas, done)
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

    static List<TurnSource> toSources(List<ChunkRepository.Hit> hits) {
        java.util.ArrayList<TurnSource> out = new java.util.ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            ChunkRepository.Hit h = hits.get(i);
            String excerpt = h.content().length() > EXCERPT_CHARS ? h.content().substring(0, EXCERPT_CHARS) + "…" : h.content();
            out.add(new TurnSource(i + 1, h.chunkId(), h.materialId(), h.filename(), h.pageNumber(), h.score(), excerpt));
        }
        return out;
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
        private final List<TurnSource> sources;
        private final String persona;
        private final StringBuilder text = new StringBuilder();
        private final AtomicReference<String> model = new AtomicReference<>();
        private final AtomicReference<Usage> usage = new AtomicReference<>();
        private final AtomicBoolean saved = new AtomicBoolean(false);

        Accumulator(Long conversationId, boolean learningNudge, List<TurnSource> sources, String persona) {
            this.persona = persona;
            this.conversationId = conversationId;
            this.learningNudge = learningNudge;
            this.sources = sources;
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
                    u == null ? null : u.getPromptTokens(), u == null ? null : outputTokens(u), sources, persona);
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
