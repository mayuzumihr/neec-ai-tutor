package jp.neec.aitutor.teacher;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import jp.neec.aitutor.common.TimeConfig;
import jp.neec.aitutor.evaluation.Evaluation;
import jp.neec.aitutor.evaluation.EvaluationRepository;
import jp.neec.aitutor.evaluation.Rubric;
import jp.neec.aitutor.evaluation.RubricRepository;
import jp.neec.aitutor.security.TeacherAccess;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 教員の画面: 全学生の成績（正式な評価）を一元的に見る。
 * 学生は再評価できるので、各学習の最初から最新までの評価の経過をすべて返し、最新を代表とする。
 * 見せるのは到達度・理由・根拠の回答・フィードバックまで。相談の発言そのものは返さない
 */
@Service
public class TeacherService {

    private final TeacherQueries queries;
    private final EvaluationRepository evaluations;
    private final RubricRepository rubrics;
    private final TeacherAccess teachers;

    public TeacherService(TeacherQueries queries, EvaluationRepository evaluations, RubricRepository rubrics,
                          TeacherAccess teachers) {
        this.queries = queries;
        this.evaluations = evaluations;
        this.rubrics = rubrics;
        this.teachers = teachers;
    }

    /** 評価の要約。score は到達度の合計（評価なしは 0 として数えず unrated に数える） */
    public record EvaluationSummary(long id, int attempt, boolean latest, Instant createdAt, int rubricVersion,
                                    String model, int score, int maxScore, int unrated) {
        static EvaluationSummary of(Evaluation e, int attempt, boolean latest) {
            int score = e.items().stream().map(Evaluation.Item::level).filter(Objects::nonNull).mapToInt(i -> i).sum();
            int max = e.items().stream().mapToInt(Evaluation.Item::maxLevel).sum();
            int unrated = (int) e.items().stream().filter(i -> i.level() == null).count();
            return new EvaluationSummary(e.id(), attempt, latest, e.createdAt(), e.rubricVersion(), e.model(), score,
                    max, unrated);
        }
    }

    public record Study(long conversationId, Long unitId, String unitTitle, String filename, String stage,
                        Instant startedAt, Instant updatedAt, List<EvaluationSummary> evaluations) {
    }

    public record Student(long id, String displayName, String email, Instant lastLoginAt, int studies,
                          int evaluations, Instant lastEvaluatedAt) {
    }

    public List<Student> students() {
        return queries.students().stream()
                .filter(s -> !teachers.isTeacherEmail(s.email()))
                .map(s -> new Student(s.id(), s.displayName(), s.email(), s.lastLoginAt(), s.studies(), s.evaluations(),
                        s.lastEvaluatedAt()))
                .toList();
    }

    public List<Study> studies(long userId) {
        return queries.studies(userId).stream().map(this::withEvaluations).toList();
    }

    private Study withEvaluations(TeacherQueries.StudyRow s) {
        List<Evaluation> evs = evaluations.findByConversation(s.conversationId()).reversed();  // 古い順
        List<EvaluationSummary> summaries = new ArrayList<>();
        for (int i = 0; i < evs.size(); i++) summaries.add(EvaluationSummary.of(evs.get(i), i + 1, i == evs.size() - 1));
        return new Study(s.conversationId(), s.unitId(), s.unitTitle(), s.filename(), s.stage(), s.startedAt(),
                s.updatedAt(), summaries);
    }

    public record Item(String criterionId, String objective, Integer level, int maxLevel, String reason,
                       List<TeacherQueries.EvidenceTurn> evidence) {
    }

    /** 評価の詳細。feedbackUsesConsultation: フィードバックに相談を反映したか（相談の中身は返さない） */
    public record EvaluationDetail(long id, Student student, Study study, EvaluationSummary summary, Rubric rubric,
                                   List<Item> items, String feedback, boolean feedbackUsesConsultation) {
    }

    public EvaluationDetail evaluation(long evaluationId) {
        Evaluation e = evaluations.findById(evaluationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        TeacherQueries.StudyRow row = queries.study(e.conversationId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Study study = withEvaluations(row);
        EvaluationSummary summary = study.evaluations().stream().filter(s -> s.id() == evaluationId).findFirst()
                .orElseThrow();
        Student student = students().stream().filter(s -> s.id() == row.userId()).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        e.items().forEach(i -> ids.addAll(i.evidenceTurnIds()));
        Map<Long, TeacherQueries.EvidenceTurn> turns = queries.evidence(e.conversationId(), ids).stream()
                .collect(Collectors.toMap(TeacherQueries.EvidenceTurn::id, Function.identity()));
        List<Item> items = e.items().stream()
                .map(i -> new Item(i.criterionId(), i.objective(), i.level(), i.maxLevel(), i.reason(),
                        i.evidenceTurnIds().stream().map(turns::get).filter(Objects::nonNull).toList()))
                .toList();
        Rubric rubric = rubrics.findById(e.rubricId()).orElseThrow();
        return new EvaluationDetail(e.id(), student, study, summary, rubric, items, e.feedback(),
                !e.feedbackTurnIds().isEmpty());
    }

    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(TimeConfig.ZONE);

    /** 全学生の全評価を 1 評価 1 行で。Excel で文字化けしないよう BOM 付き UTF-8 */
    public String gradesCsv() {
        Map<Long, Student> students = students().stream().collect(Collectors.toMap(Student::id, Function.identity()));
        StringBuilder sb = new StringBuilder("\uFEFF");
        row(sb, List.of("学生", "メール", "単元", "資料", "学習ID", "学習開始", "段階", "評価ID", "評価日時", "評価回", "代表（最新）",
                "評価基準の版", "得点", "満点", "評価なしの基準数", "基準ごとの到達度", "採点モデル"));
        for (TeacherQueries.StudyRow r : queries.allStudies()) {
            Student st = students.get(r.userId());
            if (st == null) continue;  // 教員自身の学習は含めない
            List<Evaluation> evs = evaluations.findByConversation(r.conversationId()).reversed();
            for (int i = 0; i < evs.size(); i++) {
                Evaluation e = evs.get(i);
                EvaluationSummary s = EvaluationSummary.of(e, i + 1, i == evs.size() - 1);
                String levels = e.items().stream()
                        .map(it -> it.objective() + ": " + (it.level() == null ? "評価なし" : it.level() + "/" + it.maxLevel()))
                        .collect(Collectors.joining(" / "));
                row(sb, List.of(nz(st.displayName()), nz(st.email()), nz(r.unitTitle()), nz(r.filename()),
                        String.valueOf(r.conversationId()), CSV_TIME.format(r.startedAt()), nz(r.stage()),
                        String.valueOf(e.id()), CSV_TIME.format(e.createdAt()), String.valueOf(s.attempt()),
                        s.latest() ? "○" : "", String.valueOf(s.rubricVersion()), String.valueOf(s.score()),
                        String.valueOf(s.maxScore()), String.valueOf(s.unrated()), levels, nz(e.model())));
            }
        }
        return sb.toString();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static void row(StringBuilder sb, List<String> cells) {
        sb.append(cells.stream().map(TeacherService::csvCell).collect(Collectors.joining(","))).append("\r\n");
    }

    /** CSV のセル。Excel で式として解釈されないよう、= + - @ で始まる値には ' を前置する */
    static String csvCell(String v) {
        String s = v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
