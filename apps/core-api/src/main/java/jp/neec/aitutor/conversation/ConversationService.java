package jp.neec.aitutor.conversation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 会話と発話の保存。所有者以外と、履歴から消した会話へのアクセスは 404（存在も明かさない） */
@Service
public class ConversationService {

    /** LLM に渡す直近の発話数（新しい発話を含まない） */
    static final int HISTORY_LIMIT = 20;

    private final ConversationRepository conversations;
    private final ConversationTurnRepository turns;
    private final TurnSourceRepository sources;

    public ConversationService(ConversationRepository conversations, ConversationTurnRepository turns,
                               TurnSourceRepository sources) {
        this.conversations = conversations;
        this.turns = turns;
        this.sources = sources;
    }

    @Transactional
    public Conversation create(Long userId) {
        return conversations.save(new Conversation(userId));
    }

    @Transactional
    public Conversation createForUnit(Long userId, UnitSnapshot unit, Long rubricId) {
        return conversations.save(Conversation.forUnit(userId, unit, rubricId));
    }

    /** 所有者でなければ 404 */
    @Transactional(readOnly = true)
    public Conversation get(Long conversationId, Long userId) {
        return requireOwned(conversationId, userId);
    }

    @Transactional
    public void moveTo(Long conversationId, Long userId, Stage stage) {
        requireOwned(conversationId, userId).moveTo(stage);
    }

    /**
     * 履歴から消す。ただの会話は発話ごと削除する。
     * 単元の学習は成績とその根拠なので、学習者の画面から隠すだけにする（教員の画面には残る）
     */
    @Transactional
    public void delete(Long conversationId, Long userId) {
        Conversation conversation = requireOwned(conversationId, userId);
        if (conversation.isStudy()) conversation.hide();
        else conversations.delete(conversation);
    }

    /** 相談（人生相談・学習の悩みなど）の発話。新しい順に最大 limit 件 */
    @Transactional(readOnly = true)
    public List<ConversationTurn> consultations(Long userId, int limit) {
        return turns.findByUserAndIntent(userId, ConversationTurn.Intent.CONSULTATION, Limit.of(limit));
    }

    @Transactional(readOnly = true)
    public List<Conversation> list(Long userId) {
        return conversations.findByUserIdAndHiddenAtIsNullOrderByUpdatedAtDesc(userId);
    }

    @Transactional(readOnly = true)
    public List<ConversationTurn> turns(Long conversationId, Long userId) {
        requireOwned(conversationId, userId);
        return turns.findByConversationIdOrderByIdAsc(conversationId);
    }

    /** 直近の履歴（古い順、最大 HISTORY_LIMIT 件）。所有者でなければ 404 */
    @Transactional(readOnly = true)
    public List<ConversationTurn> recentHistory(Long conversationId, Long userId) {
        requireOwned(conversationId, userId);
        List<ConversationTurn> history = new ArrayList<>(
                turns.findByConversationIdOrderByIdDesc(conversationId, Limit.of(HISTORY_LIMIT)));
        Collections.reverse(history);
        return history;
    }

    /** 学習者の発話を保存する（intent は分類できなかったら null） */
    @Transactional
    public ConversationTurn appendUserTurn(Long conversationId, Long userId, String content,
                                           ConversationTurn.Intent intent) {
        Conversation conversation = requireOwned(conversationId, userId);
        ConversationTurn saved = turns.save(
                ConversationTurn.user(conversationId, content, intent).inStage(conversation.getStage()));
        conversation.touch(content);
        return saved;
    }

    /** 返答と並行して分類した結果を、保存済みの学習者の発話に書き込む */
    @Transactional
    public void recordIntent(Long turnId, ConversationTurn.Intent intent) {
        turns.findById(turnId).ifPresent(t -> t.classifyAs(intent));
    }

    /** 先生の返答と、その返答が参照した資料の箇所（出典）を保存する */
    @Transactional
    public ConversationTurn appendAssistantTurn(Long conversationId, String content, ConversationTurn.Status status,
                                                boolean learningNudge, String model, Integer inputTokens,
                                                Integer outputTokens, List<TurnSource> turnSources) {
        return appendAssistantTurn(conversationId, content, status, learningNudge, model, inputTokens, outputTokens,
                turnSources, null);
    }

    /** persona: 返答した先生の id */
    @Transactional
    public ConversationTurn appendAssistantTurn(Long conversationId, String content, ConversationTurn.Status status,
                                                boolean learningNudge, String model, Integer inputTokens,
                                                Integer outputTokens, List<TurnSource> turnSources, String persona) {
        Conversation conversation = conversations.findById(conversationId).orElse(null);
        if (conversation != null) conversation.touch(null);
        ConversationTurn saved = turns.save(ConversationTurn.assistant(conversationId, content, status, learningNudge,
                model, inputTokens, outputTokens, persona).inStage(conversation == null ? null : conversation.getStage()));
        turns.flush();
        sources.insertAll(saved.getId(), turnSources);
        return saved;
    }

    /** 発話 ID → 出典 */
    @Transactional(readOnly = true)
    public java.util.Map<Long, List<TurnSource>> sourcesOf(java.util.Collection<Long> turnIds) {
        return sources.findByTurnIds(turnIds);
    }

    private Conversation requireOwned(Long conversationId, Long userId) {
        return conversations.findByIdAndUserIdAndHiddenAtIsNull(conversationId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
