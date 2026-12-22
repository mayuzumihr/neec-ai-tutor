package jp.neec.aitutor.unit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import jp.neec.aitutor.material.ChunkRepository;
import jp.neec.aitutor.material.Material;
import jp.neec.aitutor.material.MaterialRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** 資料の単元構成の生成と取得。所有者以外は 404 */
@Service
public class UnitService {

    /** 同じ資料の単元をほかの人が作っているときに待つ長さと、止まったとみなすまでの長さ */
    private static final Duration WAIT = Duration.ofMinutes(4);
    private static final Duration STALE = Duration.ofMinutes(6);

    /** 見出しとして渡す冒頭の文字数（チャンクが多い資料は短くして入力を抑える） */
    static int headChars(int chunkCount) {
        return chunkCount <= 300 ? 300 : chunkCount <= 1000 ? 150 : 80;
    }

    private final MaterialRepository materials;
    private final ChunkRepository chunks;
    private final UnitRepository units;
    private final UnitPlanner planner;
    private final TransactionTemplate tx;

    public UnitService(MaterialRepository materials, ChunkRepository chunks, UnitRepository units,
                       UnitPlanner planner, TransactionTemplate tx) {
        this.materials = materials;
        this.chunks = chunks;
        this.units = units;
        this.planner = planner;
        this.tx = tx;
    }

    public List<Unit> list(Long materialId, Long userId) {
        requireOwned(materialId, userId);
        return units.findByMaterial(materialId);
    }

    /**
     * 単元構成を作る。まだ無ければ、同じ資料（中身とファイル名が同じ）でほかの人が作ったものを写す。
     * ファイル名も条件にするのは、LLM に渡していて、別の人の付けた名前が題名などに混ざりうるため。
     * すでにあれば作り直す（自分の単元だけを置き換える。ほかの人には影響しない）
     */
    public List<Unit> generate(Long materialId, Long userId) {
        Material m = requireOwned(materialId, userId);
        if (m.getStatus() != Material.Status.READY) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "取り込みが終わっていない資料です");
        }
        if (m.getContentId() == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "資料にテキストがありません");
        if (!units.findByMaterial(materialId).isEmpty()) return plan(m);

        long deadline = System.nanoTime() + WAIT.toNanos();
        UUID claim = UUID.randomUUID();
        while (true) {
            List<Unit> mine = units.findByMaterial(materialId); // 続けて押したとき、前の要求が作り終えている
            if (!mine.isEmpty()) return mine;
            if (units.copyShared(materialId, m.getContentId(), m.getFilename()) > 0) return units.findByMaterial(materialId);
            if (units.claimPlan(m.getContentId(), m.getFilename(), claim, STALE)) {
                try {
                    // 写せないことを確かめてから担当になるまでの間に、前の担当が作り終えていることがある
                    if (units.copyShared(materialId, m.getContentId(), m.getFilename()) > 0) return units.findByMaterial(materialId);
                    return plan(m);
                } finally {
                    units.releasePlan(m.getContentId(), m.getFilename(), claim);
                }
            }
            if (System.nanoTime() > deadline) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "混み合っています。少し待ってからもう一度試してください");
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private List<Unit> plan(Material m) {
        Long materialId = m.getId();
        Integer chunkCount = m.getChunkCount();
        List<ChunkRepository.ChunkHead> heads = chunks.heads(m.getContentId(), headChars(chunkCount == null ? 0 : chunkCount));
        if (heads.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "資料にテキストがありません");

        UnitPlanner.Result result = planner.plan(m.getFilename(), heads);
        if (result.units().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "単元構成を作れませんでした。もう一度試してください");
        }
        List<Unit> planned = new ArrayList<>();
        int position = 1;
        for (UnitPlanner.PlannedUnit u : result.units()) {
            List<Integer> pages = heads.subList(u.chunkFrom(), u.chunkTo() + 1).stream()
                    .map(ChunkRepository.ChunkHead::pageNumber).filter(Objects::nonNull).toList();
            planned.add(new Unit(null, materialId, position++, truncate(u.title(), 255), u.summary(), u.objectives(),
                    u.chunkFrom(), u.chunkTo(),
                    pages.isEmpty() ? null : pages.stream().min(Integer::compare).get(),
                    pages.isEmpty() ? null : pages.stream().max(Integer::compare).get(),
                    result.model() == null ? "unknown" : result.model(), null));
        }
        tx.executeWithoutResult(s -> units.replace(materialId, planned));
        return units.findByMaterial(materialId);
    }

    private Material requireOwned(Long materialId, Long userId) {
        return materials.findByIdAndUserId(materialId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
