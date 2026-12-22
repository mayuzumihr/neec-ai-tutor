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
import jp.neec.aitutor.conversation.Stage;
import jp.neec.aitutor.evaluation.Evaluation;
import jp.neec.aitutor.evaluation.Grader;
import jp.neec.aitutor.evaluation.Rubric;
import jp.neec.aitutor.evaluation.RubricDrafter;
import jp.neec.aitutor.guard.ChitchatGuard;
import jp.neec.aitutor.guard.IntentClassifier;
import jp.neec.aitutor.llm.LlmPurpose;
import jp.neec.aitutor.llm.LlmRouter;
import jp.neec.aitutor.persona.Persona;
import jp.neec.aitutor.persona.Personas;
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
 * EVAL_PERSONA=hina RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#tutorReply  # 先生（口調）を指定（既定は Personas.DEFAULT）
 * EVAL_VOICE=true RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#tutorReply    # 会話モード（短い話し言葉）の返答
 * RUN_EVALS=true ./mvnw test -Dtest=EvalsTests#grading              # 採点だけ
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

    @Autowired
    Grader grader;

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
        Persona persona = Personas.orDefault(System.getenv("EVAL_PERSONA"));
        // 既定の先生は従来どおり tutor-reply と比べる。ほかの先生は先生ごとに比べる
        boolean voice = "true".equals(System.getenv("EVAL_VOICE"));
        String extra = voice ? TutorChatService.VOICE_NOTE : "";
        String suiteName = (persona == Personas.DEFAULT ? "tutor-reply" : "tutor-reply@" + persona.id())
                + (voice ? "@voice" : "");

        List<Map<String, Object>> results = EvalSupport.runParallel(EvalSupport.cases(suite), 3, c -> {
            Object rawHistory = c.get("history");
            List<Map<String, String>> history = rawHistory == null ? List.of() : (List<Map<String, String>>) rawHistory;
            String learner = ((String) c.get("learner")).strip();
            boolean nudge = Boolean.TRUE.equals(c.get("nudge"));
            List<String> caseCriteria = (List<String>) c.get("criteria");

            String reply = tutor.stream(history.stream().map(EvalsTests::turn).toList(), learner, nudge, List.of(), extra,
                            persona)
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
        String summary = "合格 %d/%d (%.0f%%)、返答は平均 %.0f 字".formatted(passed, total, passRate * 100,
                results.stream().mapToInt(r -> ((String) r.get("reply")).length()).average().orElse(0));

        Map<String, Object> out = header(suiteName, LlmPurpose.TUTOR_CHAT,
                TutorChatService.SYSTEM_PROMPT + persona.tone() + TutorChatService.FIGURE_NOTE + TutorChatService.DATE_NOTE + extra + ChitchatGuard.NUDGE_INSTRUCTION);
        out.put("persona", persona.id());
        out.put("judge_model", router.tierSettings(router.tierFor(LlmPurpose.GRADING)).model());
        out.put("judge_prompt_sha256", EvalSupport.sha256Short(TutorReplyJudge.SYSTEM_PROMPT));
        out.put("summary", summary);
        out.put("cases", results);
        List<String> diffs = EvalSupport.saveAndCompare(suiteName, out);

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

    // ---------------------------------------------------------------- 採点

    @Test
    @SuppressWarnings("unchecked")
    void grading() throws Exception {
        Map<String, Object> suite = EvalSupport.loadSuite("grading.yaml");
        Map<String, Object> criteria = EvalSupport.passCriteria(suite);
        int repeats = ((Number) criteria.getOrDefault("repeats", 2)).intValue();
        double minPassRate = ((Number) criteria.getOrDefault("min_pass_rate", 0.9)).doubleValue();

        // ケース × 繰り返し回数 を並列に採点する
        List<Map<String, Object>> jobs = new ArrayList<>();
        for (Map<String, Object> c : EvalSupport.cases(suite)) {
            for (int i = 0; i < repeats; i++) {
                Map<String, Object> job = new LinkedHashMap<>(c);
                job.put("_run", i + 1);
                jobs.add(job);
            }
        }
        List<Map<String, Object>> runs = EvalSupport.runParallel(jobs, 4, this::gradeOnce);

        List<Map<String, Object>> results = new ArrayList<>();
        int unstable = 0;
        for (Map<String, Object> c : EvalSupport.cases(suite)) {
            List<Map<String, Object>> mine = runs.stream().filter(r -> c.get("id").equals(r.get("id"))).toList();
            boolean pass = mine.stream().allMatch(r -> (Boolean) r.get("pass"));
            // 基準ごとに、回によって到達度が変わったか（揺れ）
            Map<String, List<Object>> levels = new LinkedHashMap<>();
            for (Map<String, Object> r : mine) {
                for (Map<String, Object> it : (List<Map<String, Object>>) r.get("items")) {
                    levels.computeIfAbsent((String) it.get("criterionId"), k -> new ArrayList<>()).add(it.get("level"));
                }
            }
            List<String> wobbling = levels.entrySet().stream()
                    .filter(e -> e.getValue().stream().distinct().count() > 1)
                    .map(e -> e.getKey() + "=" + e.getValue()).toList();
            unstable += wobbling.size();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", c.get("id"));
            out.put("pass", pass);
            out.put("levels", levels);
            out.put("wobbling", wobbling);
            out.put("runs", mine);
            results.add(out);
        }

        long total = results.size();
        long passed = results.stream().filter(r -> (Boolean) r.get("pass")).count();
        double passRate = (double) passed / total;
        long avgMs = (long) runs.stream().mapToLong(r -> (Long) r.get("ms")).average().orElse(0);
        long outTokens = runs.stream().map(r -> (Integer) r.get("output_tokens")).filter(java.util.Objects::nonNull)
                .mapToLong(Integer::longValue).sum();
        String summary = "合格 %d/%d (%.0f%%)、%d 回ずつ採点、到達度が回で揺れた基準 %d、平均 %dms、出力トークン計 %d"
                .formatted(passed, total, passRate * 100, repeats, unstable, avgMs, outTokens);

        Map<String, Object> out = header("grading", LlmPurpose.GRADING, Grader.SYSTEM_PROMPT);
        out.put("summary", summary);
        out.put("cases", results);
        List<String> diffs = EvalSupport.saveAndCompare("grading", out);

        System.out.println("\n=== grading: " + summary);
        for (Map<String, Object> r : results) {
            if (!((List<?>) r.get("wobbling")).isEmpty()) System.out.println("  揺れ " + r.get("id") + " " + r.get("wobbling"));
            if ((Boolean) r.get("pass")) continue;
            System.out.println("  FAIL " + r.get("id"));
            for (Map<String, Object> run : (List<Map<String, Object>>) r.get("runs")) {
                for (String problem : (List<String>) run.get("problems")) {
                    System.out.println("    [" + run.get("run") + " 回目] " + problem);
                }
            }
        }
        diffs.forEach(d -> System.out.println("  " + d));

        assertThat(passRate).as("合格率").isGreaterThanOrEqualTo(minPassRate);
    }

    /** 1 ケースを 1 回採点し、期待と照らし合わせる */
    @SuppressWarnings("unchecked")
    private Map<String, Object> gradeOnce(Map<String, Object> c) {
        List<Rubric.Criterion> rubricCriteria = new ArrayList<>();
        for (Map<String, Object> cr : (List<Map<String, Object>>) c.get("criteria")) {
            List<String> descriptions = cr.get("levels") == null ? RubricDrafter.GENERIC : (List<String>) cr.get("levels");
            List<Rubric.Level> levels = new ArrayList<>();
            for (int i = 0; i < descriptions.size(); i++) levels.add(new Rubric.Level(i, descriptions.get(i)));
            rubricCriteria.add(new Rubric.Criterion((String) cr.get("id"), (String) cr.get("objective"), levels));
        }
        Rubric rubric = new Rubric(1L, 1L, 1L, 1, (String) c.get("id"), rubricCriteria, Rubric.MAX_LEVEL, "eval", null);
        List<ConversationTurn> turns = ((List<Map<String, Object>>) c.get("turns")).stream()
                .map(t -> gradedTurn(((Number) t.get("id")).longValue(),
                        "learner".equals(t.get("speaker")) ? ConversationTurn.Role.USER : ConversationTurn.Role.ASSISTANT,
                        t.get("stage") == null ? null : Stage.valueOf((String) t.get("stage")), (String) t.get("text")))
                .toList();
        Object rawConsultations = c.get("consultations");
        List<ConversationTurn> consultations = rawConsultations == null ? List.of()
                : ((List<Map<String, Object>>) rawConsultations).stream()
                        .map(t -> gradedTurn(((Number) t.get("id")).longValue(), ConversationTurn.Role.USER, null,
                                (String) t.get("text")))
                        .toList();

        long start = System.nanoTime();
        Grader.Result result = grader.grade(rubric, turns, consultations);
        long ms = Duration.ofNanos(System.nanoTime() - start).toMillis();

        List<String> problems = new ArrayList<>();
        Map<String, Map<String, Object>> expect = (Map<String, Map<String, Object>>) c.getOrDefault("expect", Map.of());
        List<Map<String, Object>> items = new ArrayList<>();
        for (Evaluation.Item it : result.items()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("criterionId", it.criterionId());
            m.put("level", it.level());
            m.put("evidence", it.evidenceTurnIds());
            m.put("reason", it.reason());
            items.add(m);
            Map<String, Object> e = expect.get(it.criterionId());
            if (e == null) continue;
            List<Number> range = (List<Number>) e.get("level");
            if (range == null) {
                if (it.level() != null) problems.add(it.criterionId() + ": 評価なしのはずが " + it.level() + "（" + it.reason() + "）");
            } else if (it.level() == null) {
                if (!Boolean.TRUE.equals(e.get("allow_null"))) {
                    problems.add(it.criterionId() + ": " + range + " のはずが評価なし（" + it.reason() + "）");
                }
            } else if (it.level() < range.get(0).intValue() || it.level() > range.get(1).intValue()) {
                problems.add(it.criterionId() + ": " + range + " のはずが " + it.level() + "（" + it.reason() + "）");
            }
            List<Number> evidence = (List<Number>) e.get("evidence");
            if (evidence != null) {
                for (Number id : evidence) {
                    if (!it.evidenceTurnIds().contains(id.longValue())) {
                        problems.add(it.criterionId() + ": 根拠に発言 " + id + " がない（根拠 " + it.evidenceTurnIds() + "）");
                    }
                }
            }
        }
        if (result.feedback() == null || result.feedback().isBlank()) problems.add("フィードバックが空");
        Map<String, Object> fe = (Map<String, Object>) c.get("expect_feedback");
        if (fe != null) {
            List<Number> uses = (List<Number>) fe.get("uses_consultations");
            if (uses != null) {
                var expected = uses.stream().map(Number::longValue).collect(Collectors.toSet());
                if (!expected.equals(new java.util.HashSet<>(result.feedbackTurnIds()))) {
                    problems.add("フィードバックに反映した相談が " + expected + " のはずが " + result.feedbackTurnIds());
                }
            }
            for (String word : (List<String>) fe.getOrDefault("must_not_contain", List.of())) {
                if (result.feedback() != null && result.feedback().contains(word)) {
                    problems.add("フィードバックに「" + word + "」が含まれる: " + result.feedback());
                }
            }
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", c.get("id"));
        r.put("run", c.get("_run"));
        r.put("pass", problems.isEmpty());
        r.put("problems", problems);
        r.put("items", items);
        r.put("feedback", result.feedback());
        r.put("feedback_turn_ids", result.feedbackTurnIds());
        r.put("model", result.model());
        r.put("ms", ms);
        r.put("output_tokens", result.outputTokens());
        return r;
    }

    private static ConversationTurn gradedTurn(long id, ConversationTurn.Role role, Stage stage, String content) {
        ConversationTurn turn = mock(ConversationTurn.class);
        when(turn.getId()).thenReturn(id);
        when(turn.getRole()).thenReturn(role);
        when(turn.getStage()).thenReturn(stage);
        when(turn.getContent()).thenReturn(content);
        return turn;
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
