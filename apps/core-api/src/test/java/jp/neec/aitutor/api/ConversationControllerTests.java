package jp.neec.aitutor.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.ConversationTurnRepository;
import jp.neec.aitutor.guard.IntentClassifier;
import jp.neec.aitutor.material.ChunkRepository;
import jp.neec.aitutor.material.MaterialRetriever;
import jp.neec.aitutor.persona.Personas;
import jp.neec.aitutor.tutor.TutorChatService;
import jp.neec.aitutor.user.AppUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Flux;

/** LLM はモックに差し替え、SSE の流れと DB への保存を確かめる */
@SpringBootTest
@AutoConfigureMockMvc
class ConversationControllerTests {

    @Autowired
    MockMvc mvc;

    @Autowired
    AppUserService users;

    @Autowired
    ConversationTurnRepository turns;

    @MockitoBean
    TutorChatService tutor;

    @MockitoBean
    IntentClassifier classifier;

    @MockitoBean
    MaterialRetriever retriever;

    OidcLoginRequestPostProcessor alice;
    OidcLoginRequestPostProcessor bob;

    @BeforeEach
    void setUp() {
        alice = login("alice");
        bob = login("bob");
        when(classifier.classify(anyList(), any())).thenReturn(ConversationTurn.Intent.LEARNING);
    }

    private OidcLoginRequestPostProcessor login(String name) {
        String sub = "test-" + name + "-" + UUID.randomUUID();
        users.upsertOnLogin(sub, name + "@example.com", name);
        return oidcLogin().idToken(t -> t.subject(sub));
    }

    private static ChatResponse chunk(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static ChatResponse lastChunk(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))),
                ChatResponseMetadata.builder().model("test-model").usage(new DefaultUsage(12, 7, 19)).build());
    }

    private long createConversation(OidcLoginRequestPostProcessor who) throws Exception {
        String body = mvc.perform(post("/api/conversations").with(who).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private String send(OidcLoginRequestPostProcessor who, long conversationId, String content) throws Exception {
        MvcResult started = mvc.perform(post("/api/conversations/{id}/messages", conversationId)
                        .with(who).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + content + "\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();
        started.getAsyncResult(10_000);
        // web の中継が圧縮のために返答をためないように
        assertThat(started.getResponse().getHeader("Cache-Control")).contains("no-transform");
        return started.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void deletingPlainConversationRemovesTurns() throws Exception {
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any())).thenReturn(Flux.just(lastChunk("はい")));
        long id = createConversation(alice);
        send(alice, id, "消す会話");

        // ほかの人の会話は消せない（存在も明かさない）
        mvc.perform(delete("/api/conversations/{id}", id).with(bob).with(csrf())).andExpect(status().isNotFound());
        assertThat(turns.findByConversationIdOrderByIdAsc(id)).hasSize(2);

        mvc.perform(delete("/api/conversations/{id}", id).with(alice).with(csrf())).andExpect(status().isNoContent());
        assertThat(turns.findByConversationIdOrderByIdAsc(id)).isEmpty();
        mvc.perform(get("/api/conversations").with(alice)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/conversations/{id}/turns", id).with(alice)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/conversations/{id}", id).with(alice).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void streamsReplyAndSavesBothTurns() throws Exception {
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any())).thenReturn(Flux.just(chunk("こんにちは"), chunk("、"), lastChunk("どうぞ")));
        long id = createConversation(alice);

        String sse = send(alice, id, "GET と POST の違いは？");

        assertThat(sse).contains("event:user", "event:delta", "event:done")
                .contains("\"text\":\"こんにちは\"").contains("\"model\":\"test-model\"");
        List<ConversationTurn> saved = turns.findByConversationIdOrderByIdAsc(id);
        assertThat(saved).extracting(ConversationTurn::getRole)
                .containsExactly(ConversationTurn.Role.USER, ConversationTurn.Role.ASSISTANT);
        ConversationTurn reply = saved.get(1);
        assertThat(reply.getContent()).isEqualTo("こんにちは、どうぞ");
        assertThat(reply.getStatus()).isEqualTo(ConversationTurn.Status.COMPLETED);
        assertThat(reply.getModel()).isEqualTo("test-model");
        assertThat(reply.getInputTokens()).isEqualTo(12);
        assertThat(reply.getOutputTokens()).isEqualTo(7);

        // タイトルは最初の発話から付く
        mvc.perform(get("/api/conversations").with(alice))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].title").value("GET と POST の違いは？"));
    }

    /** 選んだ先生の口調で返答し、返答した先生を残す。一覧・未知の先生・他人への影響も確かめる */
    @Test
    void chosenPersonaIsUsedAndRecorded() throws Exception {
        mvc.perform(get("/api/personas").with(alice))
                .andExpect(jsonPath("$[0].id").value(Personas.DEFAULT.id()))
                .andExpect(jsonPath("$.length()").value(Personas.ALL.size()));
        mvc.perform(get("/api/me").with(alice)).andExpect(jsonPath("$.persona").value(Personas.DEFAULT.id()));
        mvc.perform(put("/api/me/persona").with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"persona\":\"nobody\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/me/persona").with(alice)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"persona\":\"hina\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/me/persona").with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"persona\":\"hina\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.persona").value("hina"));
        mvc.perform(get("/api/me").with(bob)).andExpect(jsonPath("$.persona").value(Personas.DEFAULT.id()));

        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any())).thenReturn(Flux.just(lastChunk("やったね")));
        long id = createConversation(alice);
        send(alice, id, "できました");

        verify(tutor).stream(anyList(), eq("できました"), anyBoolean(), anyList(), anyString(), eq(Personas.HINA));
        List<ConversationTurn> saved = turns.findByConversationIdOrderByIdAsc(id);
        assertThat(saved).extracting(ConversationTurn::getPersona).containsExactly(null, "hina");
    }

    /** 会話モード（voice）のときだけ、短い話し言葉の指示を足す */
    @Test
    void voiceModeAddsSpokenStyleInstruction() throws Exception {
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any())).thenReturn(Flux.just(lastChunk("はい")));
        long id = createConversation(alice);
        send(alice, id, "文字の発言");
        MvcResult started = mvc.perform(post("/api/conversations/{id}/messages", id).with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"声の発言\",\"voice\":true}"))
                .andExpect(request().asyncStarted()).andReturn();
        started.getAsyncResult(10_000);

        verify(tutor).stream(anyList(), eq("文字の発言"), anyBoolean(), anyList(), eq(""), any());
        verify(tutor).stream(anyList(), eq("声の発言"), anyBoolean(), anyList(), eq(TutorChatService.VOICE_NOTE), any());
    }

    @SuppressWarnings("unchecked")
    @Test
    void passesPreviousTurnsAsHistory() throws Exception {
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any())).thenReturn(Flux.just(lastChunk("1 回目の返答")));
        long id = createConversation(alice);
        send(alice, id, "1 回目");

        when(tutor.stream(anyList(), eq("2 回目"), anyBoolean(), anyList(), anyString(), any())).thenReturn(Flux.just(lastChunk("2 回目の返答")));
        send(alice, id, "2 回目");

        ArgumentCaptor<List<ConversationTurn>> history = ArgumentCaptor.forClass(List.class);
        verify(tutor).stream(history.capture(), eq("2 回目"), eq(false), anyList(), anyString(), any());
        assertThat(history.getValue()).extracting(ConversationTurn::getContent)
                .containsExactly("1 回目", "1 回目の返答");
    }

    @Test
    void llmFailureSendsErrorEventAndKeepsPartialReply() throws Exception {
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any()))
                .thenReturn(Flux.concat(Flux.just(chunk("途中まで")), Flux.error(new RuntimeException("boom"))));
        long id = createConversation(alice);

        String sse = send(alice, id, "質問");

        assertThat(sse).contains("event:error").doesNotContain("event:done");
        ConversationTurn reply = turns.findByConversationIdOrderByIdAsc(id).get(1);
        assertThat(reply.getContent()).isEqualTo("途中まで");
        assertThat(reply.getStatus()).isEqualTo(ConversationTurn.Status.INTERRUPTED);
    }

    @Test
    void otherUsersConversationIsNotFound() throws Exception {
        long id = createConversation(alice);

        mvc.perform(get("/api/conversations/{id}/turns", id).with(bob)).andExpect(status().isNotFound());
        mvc.perform(post("/api/conversations/{id}/messages", id).with(bob).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"hi\"}"))
                .andExpect(status().isNotFound());
        assertThat(turns.findByConversationIdOrderByIdAsc(id)).isEmpty();
    }

    @Test
    void blankMessageIsRejected() throws Exception {
        long id = createConversation(alice);
        mvc.perform(post("/api/conversations/{id}/messages", id).with(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"  \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void savesIntentAndNudgesOnThirdConsecutiveChitchat() throws Exception {
        when(classifier.classify(anyList(), any())).thenReturn(ConversationTurn.Intent.CHITCHAT);
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any())).thenReturn(Flux.just(lastChunk("返答")));
        long id = createConversation(alice);

        send(alice, id, "雑談1");
        awaitIntentsClassified(id, 1);   // 1・2 回目は返答と並行して分類される
        send(alice, id, "雑談2");
        awaitIntentsClassified(id, 2);
        send(alice, id, "雑談3");        // 3 回目は分類を待ってから促す
        verify(tutor).stream(anyList(), eq("雑談1"), eq(false), anyList(), anyString(), any());
        verify(tutor).stream(anyList(), eq("雑談2"), eq(false), anyList(), anyString(), any());
        verify(tutor).stream(anyList(), eq("雑談3"), eq(true), anyList(), anyString(), any());

        List<ConversationTurn> saved = turns.findByConversationIdOrderByIdAsc(id);
        assertThat(saved).filteredOn(t -> t.getRole() == ConversationTurn.Role.USER)
                .extracting(ConversationTurn::getIntent).containsOnly(ConversationTurn.Intent.CHITCHAT);
        assertThat(saved).filteredOn(t -> t.getRole() == ConversationTurn.Role.ASSISTANT)
                .extracting(ConversationTurn::isLearningNudge).containsExactly(false, false, true);
        mvc.perform(get("/api/conversations/{id}/turns", id).with(alice))
                .andExpect(jsonPath("$[0].intent").value("CHITCHAT"))
                .andExpect(jsonPath("$[5].learningNudge").value(true));
    }

    /** 並行して行う分類の保存を待つ */
    private void awaitIntentsClassified(long conversationId, int count) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            long classified = turns.findByConversationIdOrderByIdAsc(conversationId).stream()
                    .filter(t -> t.getIntent() != null).count();
            if (classified >= count) return;
            Thread.sleep(50);
        }
        throw new AssertionError("intent was not recorded");
    }

    @Test
    void classifierFailureDoesNotBlockConversation() throws Exception {
        when(classifier.classify(anyList(), any())).thenReturn(null);
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any())).thenReturn(Flux.just(lastChunk("返答")));
        long id = createConversation(alice);

        String sse = send(alice, id, "質問");

        assertThat(sse).contains("event:done");
        assertThat(turns.findByConversationIdOrderByIdAsc(id).get(0).getIntent()).isNull();
    }

    @Test
    void otherUsersConversationIsRejectedBeforeClassification() throws Exception {
        long id = createConversation(alice);
        mvc.perform(post("/api/conversations/{id}/messages", id).with(bob).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"hi\"}"))
                .andExpect(status().isNotFound());
        org.mockito.Mockito.verifyNoInteractions(classifier);
    }

    @Test
    void sendsSourcesBeforeReplyAndSavesThemWithTheTurn() throws Exception {
        var hits = List.of(
                new ChunkRepository.Hit(0L, 0L, "network.pdf", 2, "UDP はコネクションレスのプロトコルです。", 0.82),
                new ChunkRepository.Hit(0L, 0L, "notes.md", null, "TCP は信頼性重視です。", 0.71));
        when(retriever.retrieve(any(), anyList(), any())).thenReturn(hits);
        when(tutor.stream(anyList(), any(), anyBoolean(), anyList(), anyString(), any()))
                .thenReturn(Flux.just(lastChunk("UDP はコネクションレスです [1]。")));
        long id = createConversation(alice);

        // 出典の chunk / material の ID 0 は存在しない（＝返答中に資料が削除された状況）。それでも返答は保存される
        String sse = send(alice, id, "UDP って何ですか");

        assertThat(sse).contains("event:done");
        assertThat(sse.indexOf("event:sources")).isGreaterThan(sse.indexOf("event:user"))
                .isLessThan(sse.indexOf("event:delta"));
        assertThat(sse).contains("\"filename\":\"network.pdf\"", "\"pageNumber\":2", "\"rank\":2");
        verify(tutor).stream(anyList(), eq("UDP って何ですか"), eq(false), eq(hits), anyString(), any());
        mvc.perform(get("/api/conversations/{id}/turns", id).with(alice))
                .andExpect(jsonPath("$[0].sources").isEmpty())
                .andExpect(jsonPath("$[1].sources[0].rank").value(1))
                .andExpect(jsonPath("$[1].sources[0].filename").value("network.pdf"))
                .andExpect(jsonPath("$[1].sources[0].pageNumber").value(2))
                .andExpect(jsonPath("$[1].sources[1].filename").value("notes.md"));
    }
}
