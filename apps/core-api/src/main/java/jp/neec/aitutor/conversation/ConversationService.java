package jp.neec.aitutor.conversation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 会話と発話の保存。所有者以外のアクセスは 404（存在も明かさない） */
@Service
public class ConversationService {

    /** LLM に渡す直近の発話数（新しい発話を含まない） */
    static final int HISTORY_LIMIT = 20;

    private final ConversationRepository conversations;
    private final ConversationTurnRepository turns;

    public ConversationService(ConversationRepository conversations, ConversationTurnRepository turns) {
        this.conversations = conversations;
        this.turns = turns;
    }

    @Transactional
    public Conversation create(Long userId) {
        return conversations.save(new Conversation(userId));
    }

    @Transactional(readOnly = true)
    public List<Conversation> list(Long userId) {
        return conversations.findByUserIdOrderByUpdatedAtDesc(userId);
    }

    @Transactional(readOnly = true)
    public List<ConversationTurn> turns(Long conversationId, Long userId) {
        requireOwned(conversationId, userId);
        return turns.findByConversationIdOrderByIdAsc(conversationId);
    }

    /** 学習者の発話を保存し、それより前の直近の履歴（古い順）と一緒に返す */
    @Transactional
    public UserTurnSaved appendUserTurn(Long conversationId, Long userId, String content) {
        Conversation conversation = requireOwned(conversationId, userId);
        List<ConversationTurn> history = new ArrayList<>(
                turns.findByConversationIdOrderByIdDesc(conversationId, Limit.of(HISTORY_LIMIT)));
        Collections.reverse(history);
        ConversationTurn saved = turns.save(ConversationTurn.user(conversationId, content));
        conversation.touch(content);
        return new UserTurnSaved(saved, history);
    }

    @Transactional
    public ConversationTurn appendAssistantTurn(Long conversationId, String content, ConversationTurn.Status status,
                                                String model, Integer inputTokens, Integer outputTokens) {
        conversations.findById(conversationId).ifPresent(c -> c.touch(null));
        return turns.save(ConversationTurn.assistant(conversationId, content, status, model, inputTokens, outputTokens));
    }

    private Conversation requireOwned(Long conversationId, Long userId) {
        return conversations.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public record UserTurnSaved(ConversationTurn turn, List<ConversationTurn> history) {
    }
}
