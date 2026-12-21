package jp.neec.aitutor.teacher;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 教員の画面の読み取り専用クエリ */
@Repository
public class TeacherQueries {

    private final NamedParameterJdbcTemplate jdbc;

    public TeacherQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record StudentRow(long id, String displayName, String email, Instant lastLoginAt, int studies,
                             int evaluations, Instant lastEvaluatedAt) {
    }

    public List<StudentRow> students() {
        return jdbc.query("""
                        SELECT u.id, u.display_name, u.email, u.last_login_at,
                               count(DISTINCT c.id) FILTER (WHERE c.stage IS NOT NULL),
                               count(DISTINCT e.id), max(e.created_at)
                        FROM app_user u
                        LEFT JOIN conversation c ON c.user_id = u.id
                        LEFT JOIN evaluation e ON e.conversation_id = c.id
                        GROUP BY u.id
                        ORDER BY max(e.created_at) DESC NULLS LAST, u.display_name
                        """, Map.of(),
                (rs, i) -> new StudentRow(rs.getLong(1), rs.getString(2), rs.getString(3), ts(rs.getTimestamp(4)),
                        rs.getInt(5), rs.getInt(6), ts(rs.getTimestamp(7))));
    }

    public record StudyRow(long conversationId, long userId, Long unitId, String unitTitle, String filename,
                           String stage, Instant startedAt, Instant updatedAt) {
    }

    /** 学生の単元の学習（会話）。古い順 */
    public List<StudyRow> studies(long userId) {
        return jdbc.query(STUDY_SELECT + " WHERE c.user_id = :userId AND c.stage IS NOT NULL ORDER BY c.created_at, c.id",
                Map.of("userId", userId), TeacherQueries::study);
    }

    /** 全学生の単元の学習（CSV 用） */
    public List<StudyRow> allStudies() {
        return jdbc.query(STUDY_SELECT + " WHERE c.stage IS NOT NULL ORDER BY c.user_id, c.created_at, c.id",
                Map.of(), TeacherQueries::study);
    }

    public java.util.Optional<StudyRow> study(long conversationId) {
        return jdbc.query(STUDY_SELECT + " WHERE c.id = :id AND c.stage IS NOT NULL", Map.of("id", conversationId),
                TeacherQueries::study).stream().findFirst();
    }

    private static final String STUDY_SELECT = """
            SELECT c.id, c.user_id, c.unit_id, c.unit_snapshot->>'title', c.unit_snapshot->>'filename', c.stage,
                   c.created_at, c.updated_at
            FROM conversation c
            """;

    private static StudyRow study(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new StudyRow(rs.getLong(1), rs.getLong(2), (Long) rs.getObject(3), rs.getString(4), rs.getString(5),
                rs.getString(6), ts(rs.getTimestamp(7)), ts(rs.getTimestamp(8)));
    }

    /**
     * 評価の根拠の発言（学習者の発言）と、その直前の先生の発言（問い）。
     * 相談（CONSULTATION）に分類された発言は本文を返さない
     */
    public record EvidenceTurn(long id, String stage, String intent, String content, String question,
                               Instant createdAt) {
    }

    public List<EvidenceTurn> evidence(long conversationId, Collection<Long> turnIds) {
        if (turnIds.isEmpty()) return List.of();
        return jdbc.query("""
                        SELECT t.id, t.stage, t.intent,
                               CASE WHEN t.intent = 'CONSULTATION' THEN NULL ELSE t.content END,
                               (SELECT q.content FROM conversation_turn q
                                WHERE q.conversation_id = t.conversation_id AND q.id < t.id AND q.role = 'ASSISTANT'
                                ORDER BY q.id DESC LIMIT 1),
                               t.created_at
                        FROM conversation_turn t
                        WHERE t.conversation_id = :conversationId AND t.id IN (:ids) AND t.role = 'USER'
                        ORDER BY t.id
                        """, Map.of("conversationId", conversationId, "ids", turnIds),
                (rs, i) -> new EvidenceTurn(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), ts(rs.getTimestamp(6))));
    }

    private static Instant ts(java.sql.Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
