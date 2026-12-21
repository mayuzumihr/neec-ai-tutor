package jp.neec.aitutor.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.ConversationTurn.Intent;
import jp.neec.aitutor.guard.ChitchatGuard;
import jp.neec.aitutor.guard.IntentClassifier;
import jp.neec.aitutor.llm.LlmPurpose;
import jp.neec.aitutor.llm.LlmRouter;
import jp.neec.aitutor.tutor.TutorChatService;
import jp.neec.aitutor.tutor.TutorConversationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * プロンプトの回帰テスト（/evals）。実際の LLM を呼ぶので課金される。
 * <pre>
 * RUN_EVALS=true ./mvnw test -Dtest=EvalsTests                       # 全スイート
 * RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#intentClassify        # 発話分類だけ
 * RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#tutorReply            # 先生の返答だけ
 * </pre>
 * 結果は evals/results/ に JSON で保存し、前回の結果と比べて合否が変わったケースを表示する。
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_EVALS", matches = "true")
class EvalsTests {

    @Autowired
    LlmRouter router;

    @Autowired
    IntentClassifier classifier;

    @Autowired
    TutorChatService tutor;

    @Autowired
    Clock clock;

    // ---------------------------------------------------------------- 発話分類

    @Test
    void intentClassify() throws Exception {
        Map<String, Object> suite = EvalSupport.loadSuite("intent-classify.yaml");
        Map<String, Object> criteria = EvalSupport.passCriteria(suite);

        List<Map<String, Object>> results = EvalSupport.runParallel(EvalSupport.cases(suite), 4, c -> {
            String lastTutor = (String) c.get("last_tutor");
            String learner = ((String) c.get("learner")).strip();
            Intent expected = Intent.valueOf((String) c.get("expected"));
            long start = System.nanoTime();
            Intent actual = classifier.classify(lastTutor == null ? List.of() : List.of(tutorTurn(lastTutor)), learner);
            long ms = Duration.ofNanos(System.nanoTime() - start).toMillis();
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", c.get("id"));
            r.put("pass", expected == actual);
            r.put("expected", expected.name());
            r.put("actual", actual == null ? null : actual.name());
            r.put("ms", ms);
            r.put("learner", learner);
            return r;
        });

        long total = results.size();
        long correct = results.stream().filter(r -> (Boolean) r.get("pass")).count();
        long learningAsChitchat = results.stream()
                .filter(r -> "LEARNING".equals(r.get("expected")) && "CHITCHAT".equals(r.get("actual"))).count();
        double accuracy = (double) correct / total;
        double minAccuracy = ((Number) criteria.getOrDefault("min_accuracy", 0.9)).doubleValue();
        int maxLearningAsChitchat = ((Number) criteria.getOrDefault("max_learning_as_chitchat", 0)).intValue();
        String summary = "正解率 %d/%d (%.0f%%)、LEARNING→CHITCHAT 誤判定 %d 件、平均 %dms".formatted(
                correct, total, accuracy * 100, learningAsChitchat,
                (long) results.stream().mapToLong(r -> (Long) r.get("ms")).average().orElse(0));

        Map<String, Object> out = header("intent-classify", LlmPurpose.INTENT_CLASSIFY, IntentClassifier.SYSTEM_PROMPT);
        out.put("summary", summary);
        out.put("confusion", confusion(results));
        out.put("cases", results);
        List<String> diffs = EvalSupport.saveAndCompare("intent-classify", out);

        System.out.println("\n=== intent-classify: " + summary);
        System.out.println("期待 → 実際 の件数: " + out.get("confusion"));
        results.stream().filter(r -> !(Boolean) r.get("pass")).forEach(r -> System.out.printf(
                "  FAIL %-26s %s → %s  「%s」%n", r.get("id"), r.get("expected"), r.get("actual"), r.get("learner")));
        diffs.forEach(d -> System.out.println("  " + d));

        assertThat(learningAsChitchat).as("学習の発話を雑談と誤判定した件数").isLessThanOrEqualTo(maxLearningAsChitchat);
        assertThat(accuracy).as("正解率").isGreaterThanOrEqualTo(minAccuracy);
    }

    private static Map<String, Long> confusion(List<Map<String, Object>> results) {
        return results.stream().collect(Collectors.groupingBy(
                r -> r.get("expected") + "→" + r.get("actual"), java.util.TreeMap::new, Collectors.counting()));
    }

    // ---------------------------------------------------------------- 先生の返答

    @Test
    @SuppressWarnings("unchecked")
    void tutorReply() throws Exception {
        Map<String, Object> suite = EvalSupport.loadSuite("tutor-reply.yaml");
        Map<String, Object> criteria = EvalSupport.passCriteria(suite);
        TutorReplyJudge judge = new TutorReplyJudge(router, clock);

        List<Map<String, Object>> results = EvalSupport.runParallel(EvalSupport.cases(suite), 3, c -> {
            Object rawHistory = c.get("history");
            List<Map<String, String>> history = rawHistory == null ? List.of() : (List<Map<String, String>>) rawHistory;
            String learner = ((String) c.get("learner")).strip();
            boolean nudge = Boolean.TRUE.equals(c.get("nudge"));
            List<String> caseCriteria = (List<String>) c.get("criteria");

            String reply = tutor.stream(history.stream().map(EvalsTests::turn).toList(), learner, nudge)
                    .map(TutorConversationService::text)
                    .collect(Collectors.joining())
                    .block(Duration.ofSeconds(120));
            TutorReplyJudge.Verdict verdict = judge.judge(history, learner, reply, caseCriteria);

            List<Map<String, Object>> perCriterion = new ArrayList<>();
            boolean allPass = verdict != null && verdict.verdicts() != null
                    && verdict.verdicts().size() == caseCriteria.size();
            for (int i = 0; i < caseCriteria.size(); i++) {
                TutorReplyJudge.CriterionVerdict v = verdict == null || verdict.verdicts() == null
                        || i >= verdict.verdicts().size() ? null : verdict.verdicts().get(i);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("criterion", caseCriteria.get(i));
                m.put("pass", v != null && v.pass());
                m.put("evidence", v == null ? null : v.evidence());
                m.put("reason", v == null ? "判定が返らなかった" : v.reason());
                perCriterion.add(m);
                allPass &= v != null && v.pass();
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", c.get("id"));
            r.put("pass", allPass);
            r.put("learner", learner);
            r.put("nudge", nudge);
            r.put("reply", reply);
            r.put("criteria", perCriterion);
            return r;
        });

        long total = results.size();
        long passed = results.stream().filter(r -> (Boolean) r.get("pass")).count();
        double passRate = (double) passed / total;
        double minPassRate = ((Number) criteria.getOrDefault("min_pass_rate", 0.8)).doubleValue();
        String summary = "合格 %d/%d (%.0f%%)".formatted(passed, total, passRate * 100);

        Map<String, Object> out = header("tutor-reply", LlmPurpose.TUTOR_CHAT,
                TutorChatService.SYSTEM_PROMPT + TutorChatService.DATE_NOTE + ChitchatGuard.NUDGE_INSTRUCTION);
        out.put("judge_model", router.tierSettings(router.tierFor(LlmPurpose.GRADING)).model());
        out.put("judge_prompt_sha256", EvalSupport.sha256Short(TutorReplyJudge.SYSTEM_PROMPT));
        out.put("summary", summary);
        out.put("cases", results);
        List<String> diffs = EvalSupport.saveAndCompare("tutor-reply", out);

        System.out.println("\n=== tutor-reply: " + summary);
        for (Map<String, Object> r : results) {
            if ((Boolean) r.get("pass")) continue;
            System.out.println("  FAIL " + r.get("id"));
            for (Map<String, Object> m : (List<Map<String, Object>>) r.get("criteria")) {
                if ((Boolean) m.get("pass")) continue;
                System.out.println("    × " + m.get("criterion"));
                System.out.println("      理由: " + m.get("reason"));
                if (m.get("evidence") != null && !((String) m.get("evidence")).isBlank()) {
                    System.out.println("      根拠: 「" + m.get("evidence") + "」");
                }
            }
        }
        diffs.forEach(d -> System.out.println("  " + d));

        assertThat(passRate).as("合格率").isGreaterThanOrEqualTo(minPassRate);
    }

    // ---------------------------------------------------------------- 共通

    private Map<String, Object> header(String suite, LlmPurpose purpose, String prompt) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("suite", suite);
        out.put("run_at", Instant.now().toString());
        out.put("git_commit", EvalSupport.gitCommit());
        out.put("model", router.tierSettings(router.tierFor(purpose)).model());
        out.put("thinking_level", router.tierSettings(router.tierFor(purpose)).thinkingLevel());
        out.put("prompt_sha256", EvalSupport.sha256Short(prompt));
        return out;
    }

    private static ConversationTurn tutorTurn(String content) {
        return turn(Map.of("role", "ASSISTANT", "content", content));
    }

    private static ConversationTurn turn(Map<String, String> t) {
        ConversationTurn turn = mock(ConversationTurn.class);
        when(turn.getRole()).thenReturn(ConversationTurn.Role.valueOf(t.get("role")));
        when(turn.getContent()).thenReturn(t.get("content"));
        return turn;
    }
}
