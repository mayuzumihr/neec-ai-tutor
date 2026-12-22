package jp.neec.aitutor.material;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 資料の中身（material_content）。同じファイル（sha256）・同じ処理のしかた（recipe）なら、学習者をまたいで共用する。
 * 誰が使えるかは material が持つので、中身を読むときは必ず material を通して所有者を確かめる
 */
@Repository
public class ContentRepository {

    public record Content(long id, boolean ready, Integer pageCount, Integer chunkCount) {
    }

    private final JdbcTemplate jdbc;

    public ContentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Content> find(String sha256, String recipe) {
        return jdbc.query("SELECT id, status, page_count, chunk_count FROM material_content WHERE sha256 = ? AND recipe = ?",
                (rs, i) -> new Content(rs.getLong(1), "READY".equals(rs.getString(2)),
                        (Integer) rs.getObject(3), (Integer) rs.getObject(4)),
                sha256, recipe).stream().findFirst();
    }

    /** 処理の担当になれたら中身の ID を返す。ほかの人が処理中・処理済みなら空。stale より古い処理中は、止まったとみなして引き継ぐ */
    public Optional<Long> claim(String sha256, String recipe, UUID claim, Duration stale) {
        return jdbc.query("""
                        INSERT INTO material_content (sha256, recipe, status, claim) VALUES (?, ?, 'PROCESSING', ?)
                        ON CONFLICT (sha256, recipe) DO UPDATE SET claim = EXCLUDED.claim, claimed_at = now()
                            WHERE material_content.status = 'PROCESSING'
                              AND material_content.claimed_at < now() - make_interval(secs => ?)
                        RETURNING id
                        """,
                (rs, i) -> rs.getLong(1), sha256, recipe, claim, (double) stale.toSeconds()).stream().findFirst();
    }

    /** 処理を終える。担当が引き継がれていたら false（書き込みは取り消すこと） */
    public boolean markReady(long id, UUID claim, Integer pageCount, int chunkCount) {
        return jdbc.update("""
                UPDATE material_content SET status = 'READY', claim = NULL, page_count = ?, chunk_count = ?
                WHERE id = ? AND claim = ? AND status = 'PROCESSING'
                """, pageCount, chunkCount, id, claim) == 1;
    }

    /** 処理に失敗したので担当を降りる（次の人がやり直せるように行ごと消す） */
    public void release(long id, UUID claim) {
        jdbc.update("DELETE FROM material_content WHERE id = ? AND claim = ? AND status = 'PROCESSING'", id, claim);
    }

    /** 使い始める間に消されないように押さえる（トランザクションの終わりまで）。もう無ければ false */
    public boolean lockReady(long id) {
        return !jdbc.queryForList("SELECT id FROM material_content WHERE id = ? AND status = 'READY' FOR SHARE",
                Long.class, id).isEmpty();
    }

    /** 使う資料が 1 つもなければ消す（チャンクも消える）。行を押さえてから、別の文で数え直す */
    public void deleteIfUnused(long id) {
        jdbc.queryForList("SELECT id FROM material_content WHERE id = ? FOR UPDATE", Long.class, id);
        jdbc.update("""
                DELETE FROM material_content c WHERE c.id = ?
                  AND NOT EXISTS (SELECT 1 FROM material m WHERE m.content_id = c.id)
                """, id);
    }
}
