package jp.neec.aitutor.evals;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import jp.neec.aitutor.llm.LlmPurpose;
import jp.neec.aitutor.llm.LlmRouter;
import org.springframework.ai.chat.client.ChatClient;

/**
 * 先生の返答を、観点ごとに判定する（用途 GRADING）。
 * 「何を基準に（観点）、どの部分から（根拠の引用）、なぜ（理由）」を必ず返させる。
 * フェーズ 3 の評価（ルーブリック → 別モデルで採点 → 根拠と理由を保存）の試作を兼ねる。
 */
class TutorReplyJudge {

    static final String SYSTEM_PROMPT = """
            あなたは、技術学習サービスの AI 先生の返答を審査する審査員です。
            与えられた観点ごとに、先生の返答がその観点を満たすかを判定してください。

            ルール:
            - 観点 1 つにつき 1 つの判定を、観点の番号順に返してください。
            - pass: 観点を満たしていれば true。
            - evidence: 判断の根拠になった返答中の箇所を、そのまま短く引用してください。根拠となる箇所が返答にない（＝書かれていないことが判断理由）なら空文字にしてください。
            - reason: なぜその判定なのかを日本語で 1〜2 文で書いてください。
            - 観点に書かれていないことで減点しないでください。観点の文言を厳密に、しかし常識的に解釈してください。

            今日の日付は %s です。返答に含まれる「最新」「来年」「現在」などの情報が古くないかは、この日付を基準に判断してください。
            """;

    record CriterionVerdict(int index, boolean pass, String evidence, String reason) {
    }

    record Verdict(List<CriterionVerdict> verdicts) {
    }

    private final ChatClient chatClient;

    TutorReplyJudge(LlmRouter router, Clock clock) {
        this.chatClient = router.clientBuilder(LlmPurpose.GRADING)
                .defaultSystem(SYSTEM_PROMPT.formatted(LocalDate.now(clock))).build();
    }

    Verdict judge(List<Map<String, String>> history, String learner, String reply, List<String> criteria) {
        String conversation = history.stream()
                .map(t -> ("USER".equals(t.get("role")) ? "学習者: " : "先生: ") + t.get("content"))
                .collect(Collectors.joining("\n"));
        String numbered = IntStream.range(0, criteria.size())
                .mapToObj(i -> (i + 1) + ". " + criteria.get(i))
                .collect(Collectors.joining("\n"));
        String input = """
                <conversation>
                %s
                </conversation>

                <learner>
                %s
                </learner>

                <tutor_reply>
                %s
                </tutor_reply>

                <criteria>
                %s
                </criteria>
                """.formatted(conversation.isEmpty() ? "（会話の最初）" : conversation, learner, reply, numbered);
        return chatClient.prompt().user(input).call().entity(Verdict.class);
    }
}
