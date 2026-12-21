package jp.neec.aitutor.evaluation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class EvaluationRepository {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<List<Long>> IDS = new TypeReference<>() { };

    private final JdbcTemplate jdbc;

    public EvaluationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public long insert(Evaluation e) {
        Long id = jdbc.queryForObject("""
                        INSERT INTO evaluation (conversation_id, rubric_id, rubric_version, model, feedback,
                                                feedback_turn_ids, input_tokens, output_tokens)
                        VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?) RETURNING id
                        """, Long.class,
                e.conversationId(), e.rubricId(), e.rubricVersion(), e.model(), e.feedback(),
                JSON.writeValueAsString(e.feedbackTurnIds()), e.inputTokens(), e.outputTokens());
        for (Evaluation.Item item : e.items()) {
            jdbc.update("""
                            INSERT INTO evaluation_item (evaluation_id, criterion_id, objective, level, max_level, reason,
                                                         evidence_turn_ids)
                            VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                            """,
                    id, item.criterionId(), item.objective(), item.level(), item.maxLevel(), item.reason(),
                    JSON.writeValueAsString(item.evidenceTurnIds()));
        }
        return id;
    }

    /** 評価 1 件（評価項目つき） */
    public java.util.Optional<Evaluation> findById(long id) {
        Long conversationId = jdbc.query("SELECT conversation_id FROM evaluation WHERE id = ?",
                (rs, i) -> rs.getLong(1), id).stream().findFirst().orElse(null);
        if (conversationId == null) return java.util.Optional.empty();
        return findByConversation(conversationId).stream().filter(e -> e.id() == id).findFirst();
    }

    /** 会話の評価を新しい順に */
    public List<Evaluation> findByConversation(long conversationId) {
        Map<Long, Evaluation> byId = new LinkedHashMap<>();
        jdbc.query("""
                        SELECT id, conversation_id, rubric_id, rubric_version, model, feedback, feedback_turn_ids::text,
                               input_tokens, output_tokens, created_at
                        FROM evaluation WHERE conversation_id = ? ORDER BY id DESC
                        """,
                rs -> {
                    byId.put(rs.getLong(1), new Evaluation(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getInt(4),
                            rs.getString(5), rs.getString(6), JSON.readValue(rs.getString(7), IDS),
                            (Integer) rs.getObject(8), (Integer) rs.getObject(9), rs.getTimestamp(10).toInstant(),
                            new ArrayList<>()));
                },
                conversationId);
        if (byId.isEmpty()) return List.of();
        jdbc.query("""
                        SELECT i.evaluation_id, i.criterion_id, i.objective, i.level, i.max_level, i.reason,
                               i.evidence_turn_ids::text
                        FROM evaluation_item i JOIN evaluation e ON e.id = i.evaluation_id
                        WHERE e.conversation_id = ? ORDER BY i.id
                        """,
                rs -> {
                    byId.get(rs.getLong(1)).items().add(new Evaluation.Item(rs.getString(2), rs.getString(3),
                            (Integer) rs.getObject(4), rs.getInt(5), rs.getString(6),
                            JSON.readValue(rs.getString(7), IDS)));
                },
                conversationId);
        return List.copyOf(byId.values());
    }
}
