package jp.neec.aitutor.conversation;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    List<Conversation> findByUserIdAndHiddenAtIsNullOrderByUpdatedAtDesc(Long userId);

    Optional<Conversation> findByIdAndUserIdAndHiddenAtIsNull(Long id, Long userId);
}
