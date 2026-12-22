package jp.neec.aitutor.study;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.ConversationTurnRepository;
import jp.neec.aitutor.conversation.Stage;
import jp.neec.aitutor.evaluation.Evaluation;
import jp.neec.aitutor.evaluation.Grader;
import jp.neec.aitutor.evaluation.Rubric;
import jp.neec.aitutor.evaluation.RubricDrafter;
import jp.neec.aitutor.guard.IntentClassifier;
import jp.neec.aitutor.material.Embedder;
import jp.neec.aitutor.material.MaterialApiTestsSupport;
import jp.neec.aitutor.tutor.TutorChatService;
import jp.neec.aitutor.unit.Unit;
import jp.neec.aitutor.unit.UnitRepository;
import jp.neec.aitutor.user.AppUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Flux;

/** 単元の学習: 開始（評価基準の確定）→ 段階を進める → 確認で回答 → 評価 → 振り返り。LLM はモック */
@SpringBootTest
@AutoConfigureMockMvc
class StudyApiTests {

    @TempDir
    static Path storageDir;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry r) {
        r.add("tutor.storage.gcs-bucket", () -> "");
        r.add("tutor.storage.local-dir", () -> storageDir.toString());
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    AppUserService users;

    @Autowired
    UnitRepository units;

    @Autowired
    ConversationTurnRepository turns;

    @MockitoBean
    Embedder embedder;

    @MockitoBean
    TutorChatService tutor;

    @MockitoBean
    IntentClassifier classifier;

    @MockitoBean
    RubricDrafter drafter;

    @MockitoBean
    Grader grader;

    OidcLoginRequestPostProcessor alice;
    OidcLoginRequestPostProcessor bob;

    static final List<Rubric.Level> LEVELS = List.of(new Rubric.Level(0, "なし"), new Rubric.Level(1, "一部"),
            new Rubric.Level(2, "おおむね"), new Rubric.Level(3, "正確"));

    @BeforeEach
    void setUp() {
        alice = login("alice");
        bob = login("bob");
        when(embedder.modelName()).thenReturn("fake-embedding");
        when(embedder.embedDocuments(anyList())).thenAnswer(i -> ((List<?>) i.getArgument(0)).stream()
                .map(t -> vector()).toList());
        when(embedder.embedQuery(anyString())).thenReturn(vector());
        when(classifier.classify(anyList(), any())).thenReturn(ConversationTurn.Intent.LEARNING);
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any()))
                .thenReturn(Flux.just(reply("先生の発言")));
        when(drafter.draft(any())).thenReturn(new RubricDrafter.Result(List.of(
                new Rubric.Criterion("c1", "変数を宣言できる", LEVELS),
                new Rubric.Criterion("c2", "for 文を書ける", LEVELS)), "draft-model"));
    }

    private static float[] vector() {
        float[] v = new float[768];
        v[0] = 1;
        return v;
    }

    private static ChatResponse reply(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))),
                ChatResponseMetadata.builder().model("tutor-model").build());
    }

    private OidcLoginRequestPostProcessor login(String name) {
        String sub = "test-" + name + "-" + UUID.randomUUID();
        users.upsertOnLogin(sub, name + "@example.com", name);
        return oidcLogin().idToken(t -> t.subject(sub));
    }

    /** 2 ページの資料を取り込み、単元を 1 つ作って ID を返す */
    private long unit(OidcLoginRequestPostProcessor who) throws Exception {
        byte[] pdf = MaterialApiTestsSupport.twoPagePdf("Variables " + UUID.randomUUID(), "Loops and conditions");
        String body = mvc.perform(multipart("/api/materials")
                        .file(new MockMultipartFile("file", "book.pdf", "application/pdf", pdf))
                        .with(who).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        long materialId = ((Number) JsonPath.read(body, "$.id")).longValue();
        units.replace(materialId, List.of(new Unit(null, materialId, 1, "変数とループ", "基本",
                List.of("変数を宣言できる", "for 文を書ける"), 0, 1, 1, 2, "plan-model", null)));
        return units.findByMaterial(materialId).getFirst().id();
    }

    private long start(OidcLoginRequestPostProcessor who, long unitId) throws Exception {
        String body = mvc.perform(post("/api/conversations").param("unitId", String.valueOf(unitId))
                        .with(who).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stage").value("PRESENT"))
                .andExpect(jsonPath("$.unitTitle").value("変数とループ"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private String sse(MvcResult started) throws Exception {
        started.getAsyncResult(10_000);
        return started.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String openStage(long id, String stage) throws Exception {
        return sse(mvc.perform(post("/api/conversations/{id}/stage", id).with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stage\":\"" + stage + "\"}"))
                .andExpect(request().asyncStarted()).andReturn());
    }

    private String send(long id, String content) throws Exception {
        return sse(mvc.perform(post("/api/conversations/{id}/messages", id).with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"" + content + "\"}"))
                .andExpect(request().asyncStarted()).andReturn());
    }

    @Test
    void walksThroughStagesAndEvaluatesWithEvidence() throws Exception {
        long id = start(alice, unit(alice));

        // 評価基準は開始時に確定し、学習者が見られる
        mvc.perform(get("/api/conversations/{id}/rubric", id).with(alice))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.criteria[1].objective").value("for 文を書ける"))
                .andExpect(jsonPath("$.criteria[1].levels[3].description").value("正確"));

        // 提示: 先生が先に話す。学習者の発話は保存しない
        String present = openStage(id, "PRESENT");
        assertThat(present).contains("event:stage", "\"stage\":\"PRESENT\"", "event:sources", "event:done");
        ArgumentCaptor<String> study = ArgumentCaptor.forClass(String.class);
        verify(tutor).stream(anyList(), eq(jp.neec.aitutor.tutor.StudyPrompts.opening(Stage.PRESENT)), eq(false),
                anyList(), study.capture(), any());
        assertThat(study.getValue()).contains("【学習中の単元】", "変数とループ", "- for 文を書ける", "【今の段階: 提示】");
        assertThat(turns.findByConversationIdOrderByIdAsc(id)).extracting(ConversationTurn::getRole, ConversationTurn::getStage)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(ConversationTurn.Role.ASSISTANT, Stage.PRESENT));

        // 飛ばして確認へは進めない。始め直しもできない（もう発話がある）
        mvc.perform(post("/api/conversations/{id}/stage", id).with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stage\":\"CHECK\"}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/conversations/{id}/stage", id).with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stage\":\"PRESENT\"}"))
                .andExpect(status().isConflict());
        // 確認の前は評価できない
        mvc.perform(post("/api/conversations/{id}/evaluations", id).with(alice).with(csrf()))
                .andExpect(status().isConflict());

        openStage(id, "LECTURE");
        openStage(id, "EXERCISE");
        openStage(id, "CHECK");
        send(id, "int x = 1; です");
        long answerId = turns.findByConversationIdOrderByIdAsc(id).stream()
                .filter(t -> t.getRole() == ConversationTurn.Role.USER).findFirst().orElseThrow().getId();
        assertThat(turns.findById(answerId).orElseThrow().getStage()).isEqualTo(Stage.CHECK);

        when(grader.grade(any(), anyList(), anyList())).thenReturn(new Grader.Result(List.of(
                new Evaluation.Item("c1", "変数を宣言できる", 3, 3, "int x = 1; と正しく宣言した", List.of(answerId)),
                new Evaluation.Item("c2", "for 文を書ける", null, 3, "根拠となる回答がない", List.of())),
                "変数はよくできています。", List.of(), "grader-model", 1000, 300));

        mvc.perform(post("/api/conversations/{id}/evaluations", id).with(alice).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rubricVersion").value(1))
                .andExpect(jsonPath("$.model").value("grader-model"))
                .andExpect(jsonPath("$.items[0].level").value(3))
                .andExpect(jsonPath("$.items[0].evidenceTurnIds[0]").value(answerId))
                .andExpect(jsonPath("$.items[1].level").isEmpty());
        mvc.perform(get("/api/conversations/{id}", id).with(alice)).andExpect(jsonPath("$.stage").value("DONE"));
        mvc.perform(get("/api/conversations/{id}/evaluations", id).with(alice))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].feedback").value("変数はよくできています。"));

        // 採点モデルには確認の段階の回答が段階付きで渡る
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ConversationTurn>> graded = ArgumentCaptor.forClass(List.class);
        verify(grader).grade(any(), graded.capture(), anyList());
        assertThat(graded.getValue()).anySatisfy(t -> {
            assertThat(t.getId()).isEqualTo(answerId);
            assertThat(t.getStage()).isEqualTo(Stage.CHECK);
        });

        // 振り返りでは評価結果が先生の指示に入る
        send(id, "for 文が分かりません");
        verify(tutor, times(1)).stream(anyList(), eq("for 文が分かりません"), anyBoolean(), anyList(),
                org.mockito.ArgumentMatchers.argThat((String s) -> s.contains("【今の段階: 振り返り】")
                        && s.contains("変数を宣言できる: 3/3") && s.contains("for 文を書ける: 評価なし")), any());
    }

    @Test
    void reusesRubricWhileObjectivesAreSameAndHidesFromOthers() throws Exception {
        long unitId = unit(alice);
        long first = start(alice, unitId);
        long second = start(alice, unitId);
        String r1 = mvc.perform(get("/api/conversations/{id}/rubric", first).with(alice))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String r2 = mvc.perform(get("/api/conversations/{id}/rubric", second).with(alice))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat((Integer) JsonPath.read(r1, "$.id")).isEqualTo(JsonPath.read(r2, "$.id"));
        verify(drafter, times(1)).draft(any());

        mvc.perform(post("/api/conversations").param("unitId", String.valueOf(unitId)).with(bob).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/conversations/{id}/rubric", first).with(bob)).andExpect(status().isNotFound());
        mvc.perform(post("/api/conversations/{id}/evaluations", first).with(bob).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void plainConversationHasNoStages() throws Exception {
        String body = mvc.perform(post("/api/conversations").with(alice).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stage").isEmpty())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        mvc.perform(post("/api/conversations/{id}/stage", id).with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stage\":\"LECTURE\"}"))
                .andExpect(status().isConflict());
    }
}
