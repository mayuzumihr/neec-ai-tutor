package jp.neec.aitutor.conversation;

import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationTurnRepository extends JpaRepository<ConversationTurn, Long> {
    List<ConversationTurn> findByConversationIdOrderByIdAsc(Long conversationId);

    /** 新しい順に limit 件（LLM に渡す直近の履歴用。呼び出し側で古い順に並べ直す） */
    List<ConversationTurn> findByConversationIdOrderByIdDesc(Long conversationId, Limit limit);

    /** 学習者の全会話（履歴から消したものを除く）から、指定した分類の発話を新しい順に */
    @Query("""
            SELECT t FROM ConversationTurn t, Conversation c
            WHERE t.conversationId = c.id AND c.userId = :userId AND c.hiddenAt IS NULL AND t.intent = :intent
            ORDER BY t.id DESC
            """)
    List<ConversationTurn> findByUserAndIntent(@Param("userId") Long userId,
                                               @Param("intent") ConversationTurn.Intent intent, Limit limit);
}
