package jp.neec.aitutor.material;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import jp.neec.aitutor.user.AppUserService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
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

/** 埋め込みは偽物（単語が重なるほど近いベクトル）に差し替え、取り込み → 検索 → 削除をローカル DB で確かめる */
@SpringBootTest
@AutoConfigureMockMvc
class MaterialApiTests {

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

    OidcLoginRequestPostProcessor alice;
    OidcLoginRequestPostProcessor bob;

    /** 単語（空白区切り・小文字）ごとに次元を立てる袋型ベクトル */
    static float[] fakeEmbedding(String text) {
        float[] v = new float[768];
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!w.isEmpty()) v[Math.floorMod(w.hashCode(), 768)] += 1;
        }
        v[767] += 0.01f; // ゼロベクトルを避ける
        return v;
    }

    @BeforeEach
    void setUp() {
        alice = login("alice");
        bob = login("bob");
        when(embedder.modelName()).thenReturn("fake-embedding");
        when(embedder.embedQuery(anyString())).thenAnswer(i -> fakeEmbedding(i.getArgument(0)));
        when(embedder.embedDocuments(anyList())).thenAnswer(i ->
                ((List<String>) i.getArgument(0)).stream().map(MaterialApiTests::fakeEmbedding).toList());
    }

    private OidcLoginRequestPostProcessor login(String name) {
        String sub = "test-" + name + "-" + UUID.randomUUID();
        users.upsertOnLogin(sub, name + "@example.com", name);
        return oidcLogin().idToken(t -> t.subject(sub));
    }

    private String upload(OidcLoginRequestPostProcessor who, String filename, String type, byte[] content)
            throws Exception {
        return mvc.perform(multipart("/api/materials")
                        .file(new MockMultipartFile("file", filename, type, content))
                        .with(who).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** 1 ページ目と 2 ページ目に別の話題を書いた PDF */
    static byte[] twoPagePdf(String page1, String page2) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String text : List.of(page1, page2)) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(50, 700);
                    cs.showText(text);
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void ingestsMarkdownAndFindsItBySearch() throws Exception {
        String md = """
                # HTTP の基本

                HTTP method GET retrieves a resource. POST sends data to the server.
                ステータスコード 200 は成功、404 は見つからないことを表します。
                """;
        String body = upload(alice, "http.md", "text/markdown", md.getBytes(StandardCharsets.UTF_8));

        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("READY");
        assertThat((Integer) JsonPath.read(body, "$.chunkCount")).isGreaterThanOrEqualTo(1);
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        try (var files = Files.walk(storageDir)) {
            assertThat(files.filter(Files::isRegularFile)).anyMatch(p -> p.getFileName().toString().equals("http.md"));
        }

        mvc.perform(get("/api/materials/search").param("q", "POST sends data").with(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].materialId").value(id))
                .andExpect(jsonPath("$[0].filename").value("http.md"));
    }

    @Test
    void pdfChunksKeepPageNumbersForCitations() throws Exception {
        byte[] pdf = twoPagePdf("TCP is a reliable connection oriented protocol.",
                "UDP is a connectionless protocol used for streaming video.");
        String body = upload(alice, "network.pdf", "application/pdf", pdf);

        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("READY");
        assertThat((Integer) JsonPath.read(body, "$.pageCount")).isEqualTo(2);
        mvc.perform(get("/api/materials/search").param("q", "UDP streaming video").param("limit", "1").with(alice))
                .andExpect(jsonPath("$[0].pageNumber").value(2))
                .andExpect(jsonPath("$[0].content").value(org.hamcrest.Matchers.containsString("UDP")));
    }

    @Test
    void sameFileIsNotIngestedTwice() throws Exception {
        byte[] content = ("duplicate check " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        String first = upload(alice, "a.txt", "text/plain", content);
        String second = upload(alice, "a-copy.txt", "text/plain", content);
        assertThat((Object) JsonPath.read(second, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
    }

    @Test
    void pdfWithoutTextFailsWithExplanation() throws Exception {
        byte[] blank;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(out);
            blank = out.toByteArray();
        }
        String body = upload(alice, "scan.pdf", "application/pdf", blank);
        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("FAILED");
        assertThat((String) JsonPath.read(body, "$.error")).contains("テキストを取り出せませんでした");
    }

    @Test
    void embeddingFailureMarksFailedAndRetryRecovers() throws Exception {
        byte[] content = ("retry check " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        when(embedder.embedDocuments(anyList())).thenThrow(new RuntimeException("vertex down"));
        String failed = upload(alice, "r.txt", "text/plain", content);
        assertThat((String) JsonPath.read(failed, "$.status")).isEqualTo("FAILED");

        org.mockito.Mockito.doAnswer(i ->
                ((List<String>) i.getArgument(0)).stream().map(MaterialApiTests::fakeEmbedding).toList())
                .when(embedder).embedDocuments(anyList());
        String retried = upload(alice, "r.txt", "text/plain", content);
        assertThat((String) JsonPath.read(retried, "$.status")).isEqualTo("READY");
        assertThat((Object) JsonPath.read(retried, "$.id")).isEqualTo(JsonPath.read(failed, "$.id"));
    }

    @Test
    void otherUsersCannotSeeSearchOrDelete() throws Exception {
        String secret = "kubernetes secret word " + UUID.randomUUID();
        String body = upload(alice, "k8s.txt", "text/plain", secret.getBytes(StandardCharsets.UTF_8));
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        mvc.perform(get("/api/materials").with(bob)).andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
        mvc.perform(get("/api/materials/search").param("q", secret).with(bob))
                .andExpect(jsonPath("$[?(@.materialId == " + id + ")]").isEmpty());
        mvc.perform(delete("/api/materials/{id}", id).with(bob).with(csrf())).andExpect(status().isNotFound());
    }

    private static long id(String body) {
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    @Test
    void sameFileOfAnotherUserIsProcessedOnceButListedSeparately() throws Exception {
        String word = "shared" + UUID.randomUUID().toString().replace("-", "");
        byte[] content = ("photosynthesis lecture " + word).getBytes(StandardCharsets.UTF_8);
        long a = id(upload(alice, "alice-name.txt", "text/plain", content));
        String bobs = upload(bob, "bob-name.txt", "text/plain", content);
        long b = id(bobs);

        assertThat(b).isNotEqualTo(a);
        assertThat((String) JsonPath.read(bobs, "$.status")).isEqualTo("READY");
        assertThat((String) JsonPath.read(bobs, "$.filename")).isEqualTo("bob-name.txt");
        org.mockito.Mockito.verify(embedder, org.mockito.Mockito.times(1)).embedDocuments(anyList());

        // 検索は自分の登録だけを、自分の付けた名前で返す
        mvc.perform(get("/api/materials/search").param("q", word).with(bob))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].materialId").value(b))
                .andExpect(jsonPath("$[0].filename").value("bob-name.txt"));

        // 1 人が消しても、もう 1 人は使い続けられる
        mvc.perform(delete("/api/materials/{id}", a).with(alice).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/materials/search").param("q", word).with(alice)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/materials/search").param("q", word).with(bob)).andExpect(jsonPath("$[0].materialId").value(b));
    }

    @Test
    void simultaneousUploadsOfTheSameFileAreProcessedOnce() throws Exception {
        org.mockito.Mockito.doAnswer(i -> {
            Thread.sleep(1200);
            return ((List<String>) i.getArgument(0)).stream().map(MaterialApiTests::fakeEmbedding).toList();
        }).when(embedder).embedDocuments(anyList());
        byte[] content = ("whole class " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        var students = java.util.stream.IntStream.range(0, 12).mapToObj(i -> login("s" + i)).toList();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(12)) {
            var results = pool.invokeAll(students.stream()
                    .map(s -> (java.util.concurrent.Callable<String>) () -> upload(s, "class.txt", "text/plain", content)).toList());
            for (var r : results) assertThat((String) JsonPath.read(r.get(), "$.status")).isEqualTo("READY");
        }
        org.mockito.Mockito.verify(embedder, org.mockito.Mockito.times(1)).embedDocuments(anyList());
    }

    @Test
    void abandonedProcessingIsTakenOver() throws Exception {
        byte[] content = ("abandoned " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        jdbc.update("""
                INSERT INTO material_content (sha256, recipe, status, claim, claimed_at)
                VALUES (?, 'v1|text|fake-embedding', 'PROCESSING', gen_random_uuid(), now() - interval '10 minutes')
                """, MaterialIngestionService.sha256(content));
        assertThat((String) JsonPath.read(upload(alice, "x.txt", "text/plain", content), "$.status")).isEqualTo("READY");
    }

    @Test
    void deleteRemovesChunksAndFile() throws Exception {
        String body = upload(alice, "del.txt", "text/plain",
                ("to be deleted " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8));
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        Long contentId = jdbc.queryForObject("SELECT content_id FROM material WHERE id = ?", Long.class, id);

        mvc.perform(delete("/api/materials/{id}", id).with(alice).with(csrf())).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM material_content WHERE id = ?", Long.class, contentId))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM material_chunk WHERE content_id = ?", Long.class, contentId))
                .isZero();
        try (var files = Files.walk(storageDir)) {
            assertThat(files.filter(Files::isRegularFile)).noneMatch(p -> p.getFileName().toString().equals("del.txt"));
        }
    }
}
