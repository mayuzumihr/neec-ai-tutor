package jp.neec.aitutor.evaluation;

import java.util.ArrayList;
import java.util.List;
import jp.neec.aitutor.conversation.UnitSnapshot;
import jp.neec.aitutor.llm.LlmPurpose;
import jp.neec.aitutor.llm.LlmRouter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

/**
 * 単元の学習目標から、到達度ごとの説明（ルーブリック）を作る（用途 RUBRIC_DRAFT）。
 * 学習目標そのものは LLM に書き換えさせず、説明だけを作らせる。失敗・欠けは汎用の説明で補う。
 */
@Component
public class RubricDrafter {

    private static final Logger log = LoggerFactory.getLogger(RubricDrafter.class);

    public static final String SYSTEM_PROMPT = """
            あなたは技術教育の評価設計者です。単元の学習目標ごとに、到達度 0〜3 の判断基準を書いてください。
            学習者の回答を読んだ採点者が、どの到達度に当たるかを迷わず判断できるように、具体的に書いてください。

            - 3: 目標を正確に達成している（説明・コードが正しく、根拠や理由も言える）
            - 2: おおむね達成しているが、細部に誤りや不足がある
            - 1: 部分的な理解にとどまる、または重要な誤りがある
            - 0: 目標に関する理解が見られない
            上の枠組みに沿って、その目標の内容に即した説明（それぞれ 1〜2 文）にしてください。
            単元の概要と資料にない知識を要求しないでください。
            objectiveIndex には、与えた学習目標の番号（0 始まり）をそのまま入れてください。
            """;

    public static final List<String> GENERIC = List.of(
            "目標に関する理解が回答から見られない",
            "部分的な理解にとどまる、または重要な誤りがある",
            "おおむね達成しているが、細部に誤りや不足がある",
            "目標を正確に達成している");

    record Draft(List<DraftCriterion> criteria) {
    }

    record DraftCriterion(int objectiveIndex, List<String> levels) {
    }

    public record Result(List<Rubric.Criterion> criteria, String model) {
    }

    private final ChatClient chatClient;

    public RubricDrafter(LlmRouter router) {
        this.chatClient = router.clientBuilder(LlmPurpose.RUBRIC_DRAFT).defaultSystem(SYSTEM_PROMPT).build();
    }

    public Result draft(UnitSnapshot unit) {
        StringBuilder in = new StringBuilder()
                .append("単元: ").append(unit.title()).append('\n')
                .append("概要: ").append(unit.summary()).append('\n')
                .append("学習目標:\n");
        for (int i = 0; i < unit.objectives().size(); i++) {
            in.append(i).append(". ").append(unit.objectives().get(i)).append('\n');
        }
        Draft draft = null;
        String model = null;
        try {
            var response = chatClient.prompt().user(in.toString()).call().responseEntity(Draft.class);
            draft = response.entity();
            if (response.response() != null && response.response().getMetadata() != null) {
                model = response.response().getMetadata().getModel();
            }
        } catch (RuntimeException e) {
            log.warn("rubric draft failed, using generic levels: unit={}", unit.unitId(), e);
        }
        return new Result(assemble(unit.objectives(), draft), model == null ? "generic" : model);
    }

    /** 学習目標の順に基準を並べる。LLM の説明が欠けた・不正な目標は汎用の説明にする */
    static List<Rubric.Criterion> assemble(List<String> objectives, Draft draft) {
        List<Rubric.Criterion> out = new ArrayList<>();
        for (int i = 0; i < objectives.size(); i++) {
            final int index = i;
            List<String> levels = draft == null || draft.criteria() == null ? null : draft.criteria().stream()
                    .filter(c -> c != null && c.objectiveIndex() == index && c.levels() != null
                            && c.levels().size() == Rubric.MAX_LEVEL + 1
                            && c.levels().stream().allMatch(l -> l != null && !l.isBlank()))
                    .map(DraftCriterion::levels).findFirst().orElse(null);
            List<String> chosen = levels == null ? GENERIC : levels;
            List<Rubric.Level> ls = new ArrayList<>();
            for (int l = 0; l <= Rubric.MAX_LEVEL; l++) ls.add(new Rubric.Level(l, chosen.get(l).strip()));
            out.add(new Rubric.Criterion("c" + (i + 1), objectives.get(i), ls));
        }
        return out;
    }
}
