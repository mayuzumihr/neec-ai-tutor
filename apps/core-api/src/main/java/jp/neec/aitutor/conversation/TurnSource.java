package jp.neec.aitutor.conversation;

/**
 * 先生の返答が参照した資料の箇所（出典）。rank は返答中の [1] [2] の番号。
 * chunkId / materialId は資料が削除されると null になる（filename・pageNumber・excerpt は残る）。
 */
public record TurnSource(int rank, Long chunkId, Long materialId, String filename, Integer pageNumber,
                         double score, String excerpt) {
}
