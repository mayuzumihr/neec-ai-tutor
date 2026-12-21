package jp.neec.aitutor.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.ConversationTurn.Intent;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 軽量モデルでの分類の当たり具合を少数の例で確かめる（課金あり）。網羅的な例は /evals に置く。
 * 実行: RUN_LLM_TESTS=true ./mvnw test -Dtest=IntentClassifierLiveTests
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class IntentClassifierLiveTests {

    @Autowired
    IntentClassifier classifier;

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ''                                                   | HTTP の GET と POST の違いを教えてください     | LEARNING
            GET は取得、POST は送信です。では PUT は何だと思う？ | 更新ですか？                                     | LEARNING
            ではもう一度、例を変えて説明しますね。               | はい                                             | LEARNING
            ''                                                   | 昨日のサッカーの試合見ましたか？                 | CHITCHAT
            TCP は信頼性重視のプロトコルです。                   | ところで先生はラーメン好きですか？               | CHITCHAT
            ''                                                   | 毎日 1 時間しか勉強できないのですが、どう進めればいいですか | CONSULTATION
            """)
    void classifies(String lastTutor, String learner, Intent expected) {
        long start = System.currentTimeMillis();
        Intent actual = classifier.classify(history(lastTutor), learner);
        System.out.printf("%-12s %4dms  %s%n", actual, System.currentTimeMillis() - start, learner);
        assertThat(actual).isEqualTo(expected);
    }

    private static List<ConversationTurn> history(String lastTutor) {
        if (lastTutor == null || lastTutor.isBlank()) return List.of();
        ConversationTurn t = mock(ConversationTurn.class);
        when(t.getRole()).thenReturn(ConversationTurn.Role.ASSISTANT);
        when(t.getContent()).thenReturn(lastTutor);
        return List.of(t);
    }
}
