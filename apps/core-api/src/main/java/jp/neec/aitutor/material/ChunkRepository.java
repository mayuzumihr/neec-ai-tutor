package jp.neec.aitutor.material;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** material_chunk（pgvector）。Hibernate に vector 型を扱わせないため JdbcTemplate で読み書きする */
@Repository
public class ChunkRepository {

    public record NewChunk(int chunkIndex, Integer pageNumber, String content, float[] embedding) {
    }

    public record Hit(long chunkId, long materialId, String filename, Integer pageNumber, String content,
                      double score) {
    }

    private final JdbcTemplate jdbc;

    public ChunkRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertAll(long materialId, String embeddingModel, List<NewChunk> chunks) {
        jdbc.batchUpdate("""
                        INSERT INTO material_chunk (material_id, chunk_index, page_number, content, embedding, embedding_model)
                        VALUES (?, ?, ?, ?, ?::vector, ?)
                        """, chunks, 100, (ps, c) -> {
                    ps.setLong(1, materialId);
                    ps.setInt(2, c.chunkIndex());
                    ps.setObject(3, c.pageNumber());
                    ps.setString(4, c.content());
                    ps.setString(5, toVectorLiteral(c.embedding()));
                    ps.setString(6, embeddingModel);
                });
    }

    public void deleteByMaterial(long materialId) {
        jdbc.update("DELETE FROM material_chunk WHERE material_id = ?", materialId);
    }

    /** チャンクの見出し（番号・ページ・冒頭）。単元構成を作るときに資料の全体像として渡す */
    public record ChunkHead(int chunkIndex, Integer pageNumber, String head) {
    }

    public List<ChunkHead> heads(long materialId, int headChars) {
        return jdbc.query("""
                        SELECT chunk_index, page_number, left(content, ?) FROM material_chunk
                        WHERE material_id = ? ORDER BY chunk_index
                        """,
                (rs, i) -> new ChunkHead(rs.getInt(1), (Integer) rs.getObject(2), rs.getString(3)),
                headChars, materialId);
    }

    /** 検索できる資料があるか（無ければ埋め込みの呼び出しを省く） */
    public boolean hasReadyMaterial(long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM material WHERE user_id = ? AND status = 'READY')", Boolean.class, userId));
    }

    /** 1 つの資料（chunkFrom〜chunkTo が null でなければその範囲）から、クエリに近いチャンクを上位 limit 件 */
    public List<Hit> searchInMaterial(long userId, long materialId, Integer chunkFrom, Integer chunkTo,
                                      float[] query, int limit) {
        String v = toVectorLiteral(query);
        return jdbc.query("""
                        SELECT c.id, c.material_id, m.filename, c.page_number, c.content,
                               1 - (c.embedding <=> ?::vector) AS score
                        FROM material_chunk c JOIN material m ON m.id = c.material_id
                        WHERE m.user_id = ? AND m.status = 'READY' AND m.id = ?
                          AND (?::int IS NULL OR c.chunk_index BETWEEN ?::int AND ?::int)
                        ORDER BY c.embedding <=> ?::vector
                        LIMIT ?
                        """,
                (rs, i) -> new Hit(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getString(5), rs.getDouble(6)),
                v, userId, materialId, chunkFrom, chunkFrom, chunkTo, v, limit);
    }

    /** 学習者の READY な資料から、クエリに近いチャンクを上位 limit 件（score はコサイン類似度） */
    public List<Hit> search(long userId, float[] query, int limit) {
        String v = toVectorLiteral(query);
        return jdbc.query("""
                        SELECT c.id, c.material_id, m.filename, c.page_number, c.content,
                               1 - (c.embedding <=> ?::vector) AS score
                        FROM material_chunk c JOIN material m ON m.id = c.material_id
                        WHERE m.user_id = ? AND m.status = 'READY'
                        ORDER BY c.embedding <=> ?::vector
                        LIMIT ?
                        """,
                (rs, i) -> new Hit(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getString(5), rs.getDouble(6)),
                v, userId, v, limit);
    }

    static String toVectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}
