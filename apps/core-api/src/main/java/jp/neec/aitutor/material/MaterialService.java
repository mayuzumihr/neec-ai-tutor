package jp.neec.aitutor.material;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 資料の一覧・削除・検索。所有者以外は 404 */
@Service
public class MaterialService {

    private final MaterialRepository materials;
    private final ChunkRepository chunks;
    private final ContentRepository contents;
    private final MaterialStorage storage;
    private final Embedder embedder;

    public MaterialService(MaterialRepository materials, ChunkRepository chunks, ContentRepository contents,
                           MaterialStorage storage, Embedder embedder) {
        this.materials = materials;
        this.chunks = chunks;
        this.contents = contents;
        this.storage = storage;
        this.embedder = embedder;
    }

    @Transactional(readOnly = true)
    public List<Material> list(Long userId) {
        return materials.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional
    public void delete(Long materialId, Long userId) {
        Material m = materials.findByIdAndUserId(materialId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        materials.delete(m);
        materials.flush();
        // 中身はほかの学習者も使っていることがある。最後の 1 人が消したときだけ消す
        if (m.getContentId() != null) contents.deleteIfUnused(m.getContentId());
        storage.delete(m.getStorageUri());
    }

    /** 学習者の資料から、クエリに近いチャンクを探す */
    public List<ChunkRepository.Hit> search(Long userId, String query, int limit) {
        return chunks.search(userId, embedder.embedQuery(query), limit);
    }
}
