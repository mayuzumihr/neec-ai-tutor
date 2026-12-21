package jp.neec.aitutor.voice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SpeechTextTests {

    @Test
    void stripsMarkdownCodeAndCitations() {
        String md = """
                ## リスト内包表記
                **とても便利**です [1]。たとえば `[x * 2 for x in nums]` のように書きます。

                ```python
                squares = [x ** 2 for x in range(5)]
                ```

                - 短く書ける
                1. 読みやすい
                > 詳しくは [公式ドキュメント](https://docs.python.org/) や https://example.com を見てください。
                """;
        assertThat(SpeechText.forSpeech(md)).isEqualTo(
                "リスト内包表記 とても便利です。たとえば [x * 2 for x in nums] のように書きます。 "
                        + SpeechText.CODE_PLACEHOLDER
                        + " 短く書ける 読みやすい 詳しくは 公式ドキュメント や リンク を見てください。");
    }

    @Test
    void unclosedCodeBlockWhileStreamingIsReplacedToo() {
        assertThat(SpeechText.forSpeech("次のように書きます。\n```java\nint x = 1;"))
                .isEqualTo("次のように書きます。 " + SpeechText.CODE_PLACEHOLDER);
    }

    @Test
    void citationOnlyBecomesEmpty() {
        assertThat(SpeechText.forSpeech(" [1][2] ")).isEmpty();
    }
}
