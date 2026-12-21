package jp.neec.aitutor.conversation;

import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationTurnRepository extends JpaRepository<ConversationTurn, Long> {
    List<ConversationTurn> findByConversationIdOrderByIdAsc(Long conversationId);

    /** 新しい順に limit 件（LLM に渡す直近の履歴用。呼び出し側で古い順に並べ直す） */
    List<ConversationTurn> findByConversationIdOrderByIdDesc(Long conversationId, Limit limit);
}
