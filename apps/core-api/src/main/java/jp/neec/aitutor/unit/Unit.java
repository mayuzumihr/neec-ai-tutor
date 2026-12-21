package jp.neec.aitutor.unit;

import java.time.Instant;
import java.util.List;

/** 単元。chunkFrom〜chunkTo は material_chunk.chunk_index の範囲、pageFrom〜pageTo は PDF のページ範囲 */
public record Unit(Long id, long materialId, int position, String title, String summary, List<String> objectives,
                   int chunkFrom, int chunkTo, Integer pageFrom, Integer pageTo, String model, Instant createdAt) {
}
