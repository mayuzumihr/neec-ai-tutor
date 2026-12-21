package jp.neec.aitutor.evaluation;

import java.time.Instant;
import java.util.List;

/** 評価基準。学習目標ごとに、到達度 0〜maxLevel の説明を持つ。学習者 × 単元ごとに版がある */
public record Rubric(Long id, long userId, Long unitId, int version, String unitTitle, List<Criterion> criteria,
                     int maxLevel, String model, Instant createdAt) {

    public static final int MAX_LEVEL = 3;

    public record Criterion(String id, String objective, List<Level> levels) {
    }

    public record Level(int level, String description) {
    }

    public List<String> objectives() {
        return criteria.stream().map(Criterion::objective).toList();
    }
}
