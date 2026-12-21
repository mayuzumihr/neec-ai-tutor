package jp.neec.aitutor.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import jp.neec.aitutor.material.Embedder;
import jp.neec.aitutor.user.AppUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** 単元構成の API。LLM（UnitPlanner）と埋め込みはモックに差し替える */
@SpringBootTest
@AutoConfigureMockMvc
class UnitApiTests {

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
    JdbcTemplate jdbc;

    @MockitoBean
    Embedder embedder;

    @MockitoBean
    UnitPlanner planner;

    OidcLoginRequestPostProcessor alice;
    OidcLoginRequestPostProcessor bob;

    @BeforeEach
    void setUp() {
        alice = login("alice");
        bob = login("bob");
        when(embedder.modelName()).thenReturn("fake-embedding");
        when(embedder.embedDocuments(anyList())).thenAnswer(i -> ((List<?>) i.getArgument(0)).stream()
                .map(t -> { float[] v = new float[768]; v[0] = 1; return v; }).toList());
    }

    private OidcLoginRequestPostProcessor login(String name) {
        String sub = "test-" + name + "-" + UUID.randomUUID();
        users.upsertOnLogin(sub, name + "@example.com", name);
        return oidcLogin().idToken(t -> t.subject(sub));
    }

    /** 2 ページの PDF（1 ページ = 1 チャンク）を取り込み、資料 ID を返す */
    private long uploadTwoPagePdf(OidcLoginRequestPostProcessor who) throws Exception {
        byte[] pdf = jp.neec.aitutor.material.MaterialApiTestsSupport.twoPagePdf(
                "Chapter one: variables and types " + UUID.randomUUID(), "Chapter two: loops and conditions");
        String body = mvc.perform(multipart("/api/materials")
                        .file(new MockMultipartFile("file", "book.pdf", "application/pdf", pdf))
                        .with(who).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat((Integer) JsonPath.read(body, "$.chunkCount")).isEqualTo(2);
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    @Test
    void generatesUnitsWithPageRangesAndReplacesOnRegenerate() throws Exception {
        long id = uploadTwoPagePdf(alice);
        when(planner.plan(anyString(), anyList())).thenReturn(new UnitPlanner.Result(List.of(
                new UnitPlanner.PlannedUnit("変数と型", "変数の基本", List.of("変数を宣言できる", "型を説明できる"), 0, 0),
                new UnitPlanner.PlannedUnit("繰り返しと条件", "制御構文", List.of("for 文を書ける"), 1, 1)),
                "test-model"));

        mvc.perform(post("/api/materials/{id}/units", id).with(alice).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].position").value(1))
                .andExpect(jsonPath("$[0].title").value("変数と型"))
                .andExpect(jsonPath("$[0].objectives[1]").value("型を説明できる"))
                .andExpect(jsonPath("$[0].pageFrom").value(1))
                .andExpect(jsonPath("$[1].pageFrom").value(2))
                .andExpect(jsonPath("$[1].model").value("test-model"));

        // 作り直すと置き換わる
        when(planner.plan(anyString(), anyList())).thenReturn(new UnitPlanner.Result(List.of(
                new UnitPlanner.PlannedUnit("全体", "まとめ", List.of("全体を説明できる"), 0, 1)), "test-model"));
        mvc.perform(post("/api/materials/{id}/units", id).with(alice).with(csrf()))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/materials/{id}/units", id).with(alice))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].pageFrom").value(1))
                .andExpect(jsonPath("$[0].pageTo").value(2));
    }

    @Test
    void emptyPlanIsReportedAsError() throws Exception {
        long id = uploadTwoPagePdf(alice);
        when(planner.plan(anyString(), anyList())).thenReturn(new UnitPlanner.Result(List.of(), "test-model"));
        mvc.perform(post("/api/materials/{id}/units", id).with(alice).with(csrf()))
                .andExpect(status().isBadGateway());
    }

    @Test
    void materialNotReadyIsConflict() throws Exception {
        long id = uploadTwoPagePdf(alice);
        jdbc.update("UPDATE material SET status = 'FAILED' WHERE id = ?", id);
        mvc.perform(post("/api/materials/{id}/units", id).with(alice).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void otherUsersMaterialIsNotFound() throws Exception {
        long id = uploadTwoPagePdf(alice);
        mvc.perform(get("/api/materials/{id}/units", id).with(bob)).andExpect(status().isNotFound());
        mvc.perform(post("/api/materials/{id}/units", id).with(bob).with(csrf())).andExpect(status().isNotFound());
        org.mockito.Mockito.verify(planner, org.mockito.Mockito.never()).plan(any(), any());
    }
}
