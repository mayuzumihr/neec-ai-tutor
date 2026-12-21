package jp.neec.aitutor.material;

import java.util.List;
import jp.neec.aitutor.conversation.ConversationTurn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 先生の返答の前に、学習者の資料から関係しそうな箇所を探す（RAG）。
 * 類似度が min-score 未満のものは渡さない（無関係な資料で返答を歪めないため）。失敗しても会話は止めない。
 */
@Component
public class MaterialRetriever {

    private static final Logger log = LoggerFactory.getLogger(MaterialRetriever.class);

    /** これより短い発話（「はい」「なぜ？」など）は、直前の先生の発話と合わせて検索する */
    static final int SHORT_MESSAGE = 20;

    private final ChunkRepository chunks;
    private final Embedder embedder;
    private final int topK;
    private final double minScore;

    public MaterialRetriever(ChunkRepository chunks, Embedder embedder,
                             @Value("${tutor.rag.top-k:4}") int topK,
                             @Value("${tutor.rag.min-score:0.6}") double minScore) {
        this.chunks = chunks;
        this.embedder = embedder;
        this.topK = topK;
        this.minScore = minScore;
    }

    public List<ChunkRepository.Hit> retrieve(Long userId, List<ConversationTurn> history, String userMessage) {
        try {
            if (!chunks.hasReadyMaterial(userId)) return List.of();
            String query = queryFor(history, userMessage);
            return chunks.search(userId, embedder.embedQuery(query), topK).stream()
                    .filter(h -> h.score() >= minScore)
                    .toList();
        } catch (RuntimeException e) {
            log.warn("material retrieval failed: user={}", userId, e);
            return List.of();
        }
    }

    /**
     * 単元の学習中の検索。単元の資料に限る。
     * 段階の始まり（学習者の発話なし）は単元の範囲から閾値なしで、発話への返答は資料全体から閾値ありで探す
     */
    public List<ChunkRepository.Hit> retrieveForUnit(Long userId, jp.neec.aitutor.conversation.UnitSnapshot unit,
                                                     List<ConversationTurn> history, String userMessage) {
        try {
            if (userMessage == null) {
                String query = unit.title() + "\n" + unit.summary() + "\n" + String.join("\n", unit.objectives());
                return chunks.searchInMaterial(userId, unit.materialId(), unit.chunkFrom(), unit.chunkTo(),
                        embedder.embedQuery(query), topK);
            }
            return chunks.searchInMaterial(userId, unit.materialId(), null, null,
                            embedder.embedQuery(queryFor(history, userMessage)), topK).stream()
                    .filter(h -> h.score() >= minScore)
                    .toList();
        } catch (RuntimeException e) {
            log.warn("unit retrieval failed: user={} material={}", userId, unit.materialId(), e);
            return List.of();
        }
    }

    static String queryFor(List<ConversationTurn> history, String userMessage) {
        if (userMessage.strip().length() >= SHORT_MESSAGE) return userMessage;
        String lastTutor = history.reversed().stream()
                .filter(t -> t.getRole() == ConversationTurn.Role.ASSISTANT)
                .map(ConversationTurn::getContent).findFirst().orElse("");
        if (lastTutor.isBlank()) return userMessage;
        String tail = lastTutor.length() > 300 ? lastTutor.substring(lastTutor.length() - 300) : lastTutor;
        return tail + "\n" + userMessage;
    }
}
