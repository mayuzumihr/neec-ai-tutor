package jp.neec.aitutor.evaluation;

import java.time.Instant;
import java.util.List;

/**
 * 評価。何を基準に（rubricId・rubricVersion）、どの回答から（Item.evidenceTurnIds）、なぜ（Item.reason）を持つ。
 * feedbackTurnIds はフィードバックに反映した相談の発話（評価の到達度には使わない）
 */
public record Evaluation(Long id, long conversationId, long rubricId, int rubricVersion, String model,
                         String feedback, List<Long> feedbackTurnIds, Integer inputTokens, Integer outputTokens,
                         Instant createdAt, List<Item> items) {

    /** level が null なら、根拠となる回答がなく評価できなかった */
    public record Item(String criterionId, String objective, Integer level, int maxLevel, String reason,
                       List<Long> evidenceTurnIds) {
    }
}
