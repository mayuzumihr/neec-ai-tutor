package jp.neec.aitutor.material;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 埋め込みモデルが実際に応答し、設定した次元のベクトルを返すか（課金あり）。
 * 実行: RUN_LLM_TESTS=true ./mvnw test -Dtest=EmbeddingLiveTests
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class EmbeddingLiveTests {

    @Autowired
    Embedder embedder;

    private static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / Math.sqrt(na * nb);
    }

    @Test
    void returnsConfiguredDimensionsAndRanksRelevantDocumentHigher() {
        float[] query = embedder.embedQuery("HTTP の GET と POST の違いは？");
        List<float[]> docs = embedder.embedDocuments(List.of(
                "GET はリソースの取得、POST はデータの送信に使う HTTP メソッドです。",
                "味噌ラーメンは北海道の札幌で生まれたと言われています。"));
        float[] relevant = docs.get(0);
        float[] unrelated = docs.get(1);

        double rel = cosine(query, relevant);
        double unrel = cosine(query, unrelated);
        System.out.printf("model=" + embedder.modelName() + " dims=%d relevant=%.3f unrelated=%.3f%n", query.length, rel, unrel);
        assertThat(query).hasSize(768);
        assertThat(rel).isGreaterThan(unrel);
    }
}
