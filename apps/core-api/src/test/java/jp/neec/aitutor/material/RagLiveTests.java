package jp.neec.aitutor.material;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import jp.neec.aitutor.tutor.TutorChatService;
import jp.neec.aitutor.tutor.TutorConversationService;
import jp.neec.aitutor.user.AppUserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 実際の埋め込み・Gemini で、資料に基づいて出典付きで答えるかを確かめる（課金あり）。
 * モデルが知りえない架空の社内仕様を資料にして、答えが資料から来ていることを確かめる。
 * 実行: RUN_LLM_TESTS=true ./mvnw test -Dtest=RagLiveTests
 */
@SpringBootTest(properties = "tutor.storage.local-dir=target/test-materials")
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class RagLiveTests {

    static final String MATERIAL = """
            # 社内 API「Kumo」開発ガイド

            ## 認証
            Kumo API を呼ぶときは、HTTP ヘッダー X-Kumo-Token に、発行から 15 分間だけ有効なトークンを付けます。
            トークンは /auth/issue エンドポイントで発行します。期限が切れると 419 を返します。

            ## レート制限
            1 つのトークンにつき、1 分あたり 120 回まで呼び出せます。超えると 429 を返し、
            Retry-After ヘッダーに待つべき秒数が入ります。

            ## ページング
            一覧系の API は cursor 方式です。レスポンスの next_cursor を次のリクエストの cursor パラメーターに渡します。
            """;

    @Autowired
    MaterialIngestionService ingestion;

    @Autowired
    MaterialRetriever retriever;

    @Autowired
    TutorChatService tutor;

    @Autowired
    AppUserService users;

    @Test
    void answersFromMaterialWithCitation() {
        Long userId = users.upsertOnLogin("rag-live-" + UUID.randomUUID(), "rag@example.com", "rag").getId();
        Material m = ingestion.ingest(userId, "kumo-guide.md", "text/markdown",
                MATERIAL.getBytes(StandardCharsets.UTF_8));
        assertThat(m.getStatus()).isEqualTo(Material.Status.READY);
        System.out.println("chunks=" + m.getChunkCount());

        for (String q : List.of("Kumo のトークンの有効期限は？", "Kumo で 429 が返ってきたらどうすればいい？",
                "Python のリスト内包表記を教えて", "今日は暑いですね")) {
            var hits = retriever.retrieve(userId, List.of(), q);
            System.out.printf("query=%s hits=%s%n", q,
                    hits.stream().map(h -> "%.3f".formatted(h.score())).toList());
        }

        String question = "Kumo API のトークンって、どれくらいの時間使えるんですか？";
        var hits = retriever.retrieve(userId, List.of(), question);
        assertThat(hits).isNotEmpty();
        String reply = tutor.stream(List.of(), question, false, hits)
                .map(TutorConversationService::text).collect(Collectors.joining())
                .block(java.time.Duration.ofSeconds(60));
        System.out.println("tutor> " + reply);
        assertThat(reply).contains("15").containsPattern("\\[1\\]");

        // 無関係な質問では資料を渡さない（閾値で落ちる）
        assertThat(retriever.retrieve(userId, List.of(), "今日は暑いですね")).isEmpty();
    }
}
