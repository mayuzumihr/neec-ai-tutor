package jp.neec.aitutor.evaluation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class RubricRepository {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<List<Rubric.Criterion>> CRITERIA = new TypeReference<>() { };
    private static final String COLUMNS =
            "id, user_id, unit_id, version, unit_title, criteria::text, max_level, model, created_at";

    private final JdbcTemplate jdbc;

    public RubricRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Rubric> findById(long id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM rubric WHERE id = ?", RubricRepository::map, id)
                .stream().findFirst();
    }

    /** 学習者 × 単元の最新版 */
    public Optional<Rubric> latest(long userId, long unitId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM rubric WHERE user_id = ? AND unit_id = ? ORDER BY version DESC LIMIT 1",
                RubricRepository::map, userId, unitId).stream().findFirst();
    }

    /** 次の版として保存する */
    public Rubric insertNextVersion(long userId, Long unitId, String unitTitle, List<Rubric.Criterion> criteria,
                                    int maxLevel, String model) {
        Long id = jdbc.queryForObject("""
                        INSERT INTO rubric (user_id, unit_id, version, unit_title, criteria, max_level, model)
                        VALUES (?, ?, (SELECT coalesce(max(version), 0) + 1 FROM rubric WHERE user_id = ? AND unit_id = ?),
                                ?, ?::jsonb, ?, ?)
                        RETURNING id
                        """, Long.class,
                userId, unitId, userId, unitId, unitTitle, JSON.writeValueAsString(criteria), maxLevel, model);
        return findById(id).orElseThrow();
    }

    private static Rubric map(ResultSet rs, int i) throws SQLException {
        return new Rubric(rs.getLong(1), rs.getLong(2), (Long) rs.getObject(3), rs.getInt(4), rs.getString(5),
                JSON.readValue(rs.getString(6), CRITERIA), rs.getInt(7), rs.getString(8),
                rs.getTimestamp(9).toInstant());
    }
}
