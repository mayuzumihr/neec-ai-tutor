package jp.neec.aitutor.conversation;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TurnSourceRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public TurnSourceRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 返答の生成中に資料が削除されていても保存に失敗しないよう、存在しない chunk / material は NULL にする */
    void insertAll(long turnId, List<TurnSource> sources) {
        for (TurnSource s : sources) {
            jdbc.update("""
                    INSERT INTO conversation_turn_source
                        (turn_id, rank, chunk_id, material_id, filename, page_number, score, excerpt)
                    VALUES (:turnId, :rank,
                            (SELECT id FROM material_chunk WHERE id = :chunkId),
                            (SELECT id FROM material WHERE id = :materialId),
                            :filename, :pageNumber, :score, :excerpt)
                    """, new MapSqlParameterSource()
                    .addValue("turnId", turnId).addValue("rank", s.rank())
                    .addValue("chunkId", s.chunkId()).addValue("materialId", s.materialId())
                    .addValue("filename", s.filename()).addValue("pageNumber", s.pageNumber())
                    .addValue("score", s.score()).addValue("excerpt", s.excerpt()));
        }
    }

    /** 発話 ID → 出典（rank 順） */
    public Map<Long, List<TurnSource>> findByTurnIds(Collection<Long> turnIds) {
        Map<Long, List<TurnSource>> out = new LinkedHashMap<>();
        if (turnIds.isEmpty()) return out;
        jdbc.query("""
                SELECT turn_id, rank, chunk_id, material_id, filename, page_number, score, excerpt
                FROM conversation_turn_source WHERE turn_id IN (:ids) ORDER BY turn_id, rank
                """, Map.of("ids", turnIds), rs -> {
            out.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new TurnSource(
                    rs.getInt(2), (Long) rs.getObject(3), (Long) rs.getObject(4), rs.getString(5),
                    (Integer) rs.getObject(6), rs.getDouble(7), rs.getString(8)));
        });
        return out;
    }
}
