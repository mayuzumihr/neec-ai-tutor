package jp.neec.aitutor.teacher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import jp.neec.aitutor.conversation.ConversationService;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.Stage;
import jp.neec.aitutor.conversation.UnitSnapshot;
import jp.neec.aitutor.evaluation.Evaluation;
import jp.neec.aitutor.evaluation.EvaluationRepository;
import jp.neec.aitutor.evaluation.Rubric;
import jp.neec.aitutor.evaluation.RubricRepository;
import jp.neec.aitutor.user.AppUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;

/** 教員の画面の API: 権限、評価の経過、根拠、相談の非表示、CSV */
@SpringBootTest(properties = "tutor.teachers.emails=Teacher@Example.com, other-teacher@example.com")
@AutoConfigureMockMvc
class TeacherApiTests {

    @Autowired
    MockMvc mvc;

    @Autowired
    AppUserService users;

    @Autowired
    ConversationService conversations;

    @Autowired
    RubricRepository rubrics;

    @Autowired
    EvaluationRepository evaluations;

    OidcLoginRequestPostProcessor teacher;
    OidcLoginRequestPostProcessor student;
    long studentId;
    String studentName;

    private OidcLoginRequestPostProcessor login(String email, String name, boolean verified) {
        String sub = "test-" + UUID.randomUUID();
        long id = users.upsertOnLogin(sub, email, name).getId();
        if (name.startsWith("=") || name.startsWith("学生")) studentId = id;
        return oidcLogin().idToken(t -> t.subject(sub).claim("email", email).claim("email_verified", verified));
    }

    @BeforeEach
    void setUp() {
        teacher = login("teacher@example.com", "先生", true);
        // 名前が = で始まる（CSV で式として解釈されないことを確かめる）
        studentName = "=学生" + UUID.randomUUID().toString().substring(0, 6);
        student = login("student-" + UUID.randomUUID() + "@example.com", studentName, true);
    }

    @Test
    void onlyVerifiedTeachersCanAccess() throws Exception {
        mvc.perform(get("/api/teacher/students")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/teacher/students").with(student)).andExpect(status().isForbidden());
        // メールが一覧にあっても、Google が確認していなければ教員としない
        var unverified = login("other-teacher@example.com", "未確認", false);
        mvc.perform(get("/api/teacher/students").with(unverified)).andExpect(status().isForbidden());

        mvc.perform(get("/api/me").with(teacher)).andExpect(jsonPath("$.teacher").value(true));
        mvc.perform(get("/api/me").with(student)).andExpect(jsonPath("$.teacher").value(false));
        String list = mvc.perform(get("/api/teacher/students").with(teacher)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<String> emails = JsonPath.read(list, "$[*].email");
        // 学生は並び、教員（大文字小文字を問わず一覧と一致）は並ばない
        assertThat(emails).anyMatch(e -> e.startsWith("student-")).doesNotContain("teacher@example.com");
    }

    @Test
    void showsEvaluationHistoryWithEvidenceButHidesConsultations() throws Exception {
        UnitSnapshot unit = new UnitSnapshot(null, 0L, "git.md", "Git の基本", "概要",
                List.of("add と commit の違いを説明できる", "履歴を表示できる"), 0, 1);
        List<Rubric.Level> levels = List.of(new Rubric.Level(0, "a"), new Rubric.Level(1, "b"),
                new Rubric.Level(2, "c"), new Rubric.Level(3, "d"));
        Rubric rubric = rubrics.insertNextVersion(studentId, null, unit.title(), List.of(
                new Rubric.Criterion("c1", unit.objectives().get(0), levels),
                new Rubric.Criterion("c2", unit.objectives().get(1), levels)), 3, "m");
        long cid = conversations.createForUnit(studentId, unit, rubric.id()).getId();
        conversations.moveTo(cid, studentId, Stage.CHECK);
        conversations.appendAssistantTurn(cid, "問 1: add と commit の違いは？", ConversationTurn.Status.COMPLETED,
                false, "m", null, null, List.of());
        long answer = conversations.appendUserTurn(cid, studentId, "add は選ぶ、commit は記録",
                ConversationTurn.Intent.LEARNING).getId();
        long consultation = conversations.appendUserTurn(cid, studentId, "実は家庭の事情で悩んでいて",
                ConversationTurn.Intent.CONSULTATION).getId();

        evaluations.insert(new Evaluation(null, cid, rubric.id(), 1, "grader", "1 回目のフィードバック", List.of(), 1, 1,
                null, List.of(new Evaluation.Item("c1", unit.objectives().get(0), 1, 3, "不十分", List.of(answer)),
                new Evaluation.Item("c2", unit.objectives().get(1), null, 3, "根拠なし", List.of()))));
        long second = evaluations.insert(new Evaluation(null, cid, rubric.id(), 1, "grader", "2 回目のフィードバック",
                List.of(consultation), 1, 1, null, List.of(
                new Evaluation.Item("c1", unit.objectives().get(0), 3, 3, "正確", List.of(answer, consultation)),
                new Evaluation.Item("c2", unit.objectives().get(1), 2, 3, "おおむね", List.of(answer)))));

        mvc.perform(get("/api/teacher/students/{id}/studies", studentId).with(teacher))
                .andExpect(jsonPath("$[0].unitTitle").value("Git の基本"))
                .andExpect(jsonPath("$[0].evaluations.length()").value(2))
                .andExpect(jsonPath("$[0].evaluations[0].attempt").value(1))
                .andExpect(jsonPath("$[0].evaluations[0].score").value(1))
                .andExpect(jsonPath("$[0].evaluations[0].unrated").value(1))
                .andExpect(jsonPath("$[0].evaluations[0].latest").value(false))
                .andExpect(jsonPath("$[0].evaluations[1].score").value(5))
                .andExpect(jsonPath("$[0].evaluations[1].maxScore").value(6))
                .andExpect(jsonPath("$[0].evaluations[1].latest").value(true));

        String detail = mvc.perform(get("/api/teacher/evaluations/{id}", second).with(teacher))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.id").value(studentId))
                .andExpect(jsonPath("$.rubric.criteria[0].levels[3].description").value("d"))
                .andExpect(jsonPath("$.feedback").value("2 回目のフィードバック"))
                .andExpect(jsonPath("$.feedbackUsesConsultation").value(true))
                .andExpect(jsonPath("$.items[0].evidence[0].content").value("add は選ぶ、commit は記録"))
                .andExpect(jsonPath("$.items[0].evidence[0].question").value("問 1: add と commit の違いは？"))
                .andExpect(jsonPath("$.items[0].evidence[0].stage").value("CHECK"))
                // 相談の発言は本文を返さない
                .andExpect(jsonPath("$.items[0].evidence[1].intent").value("CONSULTATION"))
                .andExpect(jsonPath("$.items[0].evidence[1].content").isEmpty())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(detail).doesNotContain("家庭の事情");

        String csv = mvc.perform(get("/api/teacher/grades.csv").with(teacher)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\uFEFF学生,メール,単元");
        List<String> rows = csv.lines().filter(l -> l.contains(String.valueOf(cid)) && l.contains("Git の基本")).toList();
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).startsWith("'" + studentName).contains(",1,,1,1,6,1,");
        assertThat(rows.get(1)).contains(",2,○,1,5,6,0,").contains("add と commit の違いを説明できる: 3/3");
        assertThat(csv).doesNotContain("家庭の事情");

        // 学生が履歴から消しても、成績と根拠は教員の画面に残る。学生の画面と、今後の相談の利用からは消える
        mvc.perform(delete("/api/conversations/{id}", cid).with(student).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/conversations").with(student)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/conversations/{id}/evaluations", cid).with(student)).andExpect(status().isNotFound());
        assertThat(conversations.consultations(studentId, 10)).isEmpty();
        mvc.perform(get("/api/teacher/students/{id}/studies", studentId).with(teacher))
                .andExpect(jsonPath("$[0].evaluations.length()").value(2));
        mvc.perform(get("/api/teacher/evaluations/{id}", second).with(teacher)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].evidence[0].content").value("add は選ぶ、commit は記録"));

        // 学生は教員の API を使えない
        mvc.perform(get("/api/teacher/evaluations/{id}", second).with(student)).andExpect(status().isForbidden());
    }

    @Test
    void csvCellEscapesFormulasAndQuotes() {
        assertThat(TeacherService.csvCell("=1+1")).isEqualTo("'=1+1");
        assertThat(TeacherService.csvCell("-3")).isEqualTo("'-3");
        assertThat(TeacherService.csvCell("a,b")).isEqualTo("\"a,b\"");
        assertThat(TeacherService.csvCell("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
    }
}
