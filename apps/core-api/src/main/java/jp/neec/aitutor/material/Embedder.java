package jp.neec.aitutor.material;

import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions.TaskType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 埋め込み。資料のチャンクは RETRIEVAL_DOCUMENT、検索語は RETRIEVAL_QUERY で埋め込む。
 * 呼び出しごとのオプションにモデル名を入れないとライブラリの既定モデルに戻るため、毎回明示する。
 */
@Component
public class Embedder {

    /** 1 回の API 呼び出しにまとめるテキスト数 */
    static final int BATCH_SIZE = 20;

    private final EmbeddingModel embeddingModel;
    private final String modelName;
    private final int dimensions;

    public Embedder(EmbeddingModel embeddingModel,
                    @Value("${spring.ai.google.genai.embedding.text.model}") String modelName,
                    @Value("${spring.ai.google.genai.embedding.text.dimensions}") int dimensions) {
        this.embeddingModel = embeddingModel;
        this.modelName = modelName;
        this.dimensions = dimensions;
    }

    public String modelName() {
        return modelName;
    }

    public List<float[]> embedDocuments(List<String> texts) {
        List<float[]> out = new ArrayList<>(texts.size());
        for (int i = 0; i < texts.size(); i += BATCH_SIZE) {
            out.addAll(call(texts.subList(i, Math.min(i + BATCH_SIZE, texts.size())), TaskType.RETRIEVAL_DOCUMENT));
        }
        return out;
    }

    public float[] embedQuery(String text) {
        return call(List.of(text), TaskType.RETRIEVAL_QUERY).getFirst();
    }

    private List<float[]> call(List<String> texts, TaskType type) {
        var options = GoogleGenAiTextEmbeddingOptions.builder()
                .model(modelName).dimensions(dimensions).taskType(type).build();
        var response = embeddingModel.call(new EmbeddingRequest(texts, options));
        List<float[]> vectors = response.getResults().stream().map(r -> r.getOutput()).toList();
        if (vectors.size() != texts.size() || vectors.stream().anyMatch(v -> v.length != dimensions)) {
            throw new IllegalStateException("unexpected embedding response: %d vectors for %d texts"
                    .formatted(vectors.size(), texts.size()));
        }
        return vectors;
    }
}
