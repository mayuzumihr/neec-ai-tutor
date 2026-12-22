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
                        + "短く書ける 読みやすい 詳しくは 公式ドキュメント や リンク を見てください。");
    }

    @Test
    void unclosedCodeBlockWhileStreamingIsNotRead() {
        assertThat(SpeechText.forSpeech("次のように書きます。\n```java\nint x = 1;"))
                .isEqualTo("次のように書きます。");
    }

    @Test
    void figuresAndTablesAreNotRead() {
        assertThat(SpeechText.forSpeech("図にします。\n```mermaid\nflowchart LR\nA-->B\n```\n矢印に注目してください。"))
                .isEqualTo("図にします。 矢印に注目してください。");
        assertThat(SpeechText.forSpeech("| 命令 | 役割 |\n|---|:---:|\n| add | 選ぶ |\n違いは何でしょう。"))
                .isEqualTo("違いは何でしょう。");
        assertThat(SpeechText.forSpeech("| add | 選ぶ |\n")).isEmpty();
        assertThat(SpeechText.forSpeech("a || b は「または」です。")).contains("または");
    }

    @Test
    void misreadWordsAreReplacedOnlyWhereTheReadingDiffers() {
        assertThat(SpeechText.forSpeech("一行ずつ値を返します。空の配列の値です。"))
                .isEqualTo("いちぎょうずつあたいを返します。からの配列のあたいです。");
        assertThat(SpeechText.forSpeech("`WHERE` 句で a != b を調べます。")).isEqualTo("ウェア 句で a ノットイコール b を調べます。");
        for (String same : new String[] {"戻り値と返り値", "初期値と数値", "デフォルト値", "NULL値", "値段と価値", "青空の列", "十一行", "NOWHERE"}) {
            assertThat(SpeechText.forSpeech(same)).isEqualTo(same);
        }
    }

    @Test
    void mathIsReadInWords() {
        assertThat(SpeechText.forSpeech("計算量は $O(n^2)$ です。")).isEqualTo("計算量は O(nの2乗 ) です。");
        assertThat(SpeechText.forSpeech("$\\frac{a+b}{2}$ と $\\sqrt{x}$ と $n!$")).isEqualTo("2 分の a プラス b と ルート x と nの階乗");
        assertThat(SpeechText.forSpeech("$\\sum_{i=1}^{n} i$ を求めます。")).isEqualTo("シグマ i イコール 1 から n まで、 i を求めます。");
        assertThat(SpeechText.forSpeech("式を見ましょう。\n$$\nE = mc^2\n$$\nここが大事です。")).isEqualTo("式を見ましょう。 ここが大事です。");
        for (String same : new String[] {"りんごは $5 と $10 です。", "$HOME/$USER を見ます。"}) {
            assertThat(SpeechText.forSpeech(same)).isEqualTo(same);
        }
    }

    @Test
    void citationOnlyBecomesEmpty() {
        assertThat(SpeechText.forSpeech(" [1][2] ")).isEmpty();
    }
}
