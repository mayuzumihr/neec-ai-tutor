package jp.neec.aitutor.unit;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** unit（objectives は JSONB）。JdbcTemplate で読み書きする */
@Repository
public class UnitRepository {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() { };

    private final JdbcTemplate jdbc;

    public UnitRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Unit> findByMaterial(long materialId) {
        return jdbc.query("""
                        SELECT id, material_id, position, title, summary, objectives::text, chunk_from, chunk_to,
                               page_from, page_to, model, created_at
                        FROM unit WHERE material_id = ? ORDER BY position
                        """,
                (rs, i) -> new Unit(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getString(4), rs.getString(5),
                        JSON.readValue(rs.getString(6), STRINGS), rs.getInt(7), rs.getInt(8),
                        (Integer) rs.getObject(9), (Integer) rs.getObject(10), rs.getString(11),
                        rs.getTimestamp(12).toInstant()),
                materialId);
    }

    /** 学習者の資料の単元なら返す */
    public java.util.Optional<Unit> findOwned(long unitId, long userId) {
        return jdbc.query("""
                        SELECT u.id, u.material_id, u.position, u.title, u.summary, u.objectives::text, u.chunk_from,
                               u.chunk_to, u.page_from, u.page_to, u.model, u.created_at
                        FROM unit u JOIN material m ON m.id = u.material_id
                        WHERE u.id = ? AND m.user_id = ?
                        """,
                (rs, i) -> new Unit(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getString(4), rs.getString(5),
                        JSON.readValue(rs.getString(6), STRINGS), rs.getInt(7), rs.getInt(8),
                        (Integer) rs.getObject(9), (Integer) rs.getObject(10), rs.getString(11),
                        rs.getTimestamp(12).toInstant()),
                unitId, userId).stream().findFirst();
    }

    /** 既存の単元を消して入れ替える（呼び出し側のトランザクション内で） */
    public void replace(long materialId, List<Unit> units) {
        jdbc.update("DELETE FROM unit WHERE material_id = ?", materialId);
        for (Unit u : units) {
            jdbc.update("""
                            INSERT INTO unit (material_id, position, title, summary, objectives, chunk_from, chunk_to,
                                              page_from, page_to, model)
                            VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?)
                            """,
                    materialId, u.position(), u.title(), u.summary(), JSON.writeValueAsString(u.objectives()),
                    u.chunkFrom(), u.chunkTo(), u.pageFrom(), u.pageTo(), u.model());
        }
    }

}
