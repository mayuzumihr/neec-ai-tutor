package jp.neec.aitutor.conversation;

import java.util.List;

/** 学習を始めた時点の単元の写し。単元構成を作り直しても、学習中の会話と評価の根拠が変わらないようにする */
public record UnitSnapshot(Long unitId, long materialId, String filename, String title, String summary,
                           List<String> objectives, int chunkFrom, int chunkTo) {
}
