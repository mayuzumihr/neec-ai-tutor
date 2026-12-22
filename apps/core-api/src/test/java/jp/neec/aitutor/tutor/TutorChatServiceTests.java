package jp.neec.aitutor.tutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import jp.neec.aitutor.common.TimeConfig;
import jp.neec.aitutor.guard.ChitchatGuard;
import jp.neec.aitutor.llm.LlmPurpose;
import jp.neec.aitutor.llm.LlmRouter;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

class TutorChatServiceTests {

    private static TutorChatService serviceAt(String instant) {
        return serviceWith(mock(ChatModel.class), instant);
    }

    private static TutorChatService serviceWith(ChatModel model, String instant) {
        LlmRouter router = mock(LlmRouter.class);
        when(router.clientBuilder(any(LlmPurpose.class))).thenReturn(ChatClient.builder(model));
        return new TutorChatService(router, Clock.fixed(Instant.parse(instant), TimeConfig.ZONE));
    }

    /** 学習者が貼るコードには { } が多い。テンプレートとして解釈されず、そのまま LLM に届くこと */
    @Test
    void codeWithBracesIsSentVerbatim() {
        ChatModel model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(org.springframework.ai.chat.prompt.ChatOptions.builder().build());
        when(model.stream(any(org.springframework.ai.chat.prompt.Prompt.class))).thenReturn(
                reactor.core.publisher.Flux.just(new org.springframework.ai.chat.model.ChatResponse(java.util.List.of(
                        new org.springframework.ai.chat.model.Generation(
                                new org.springframework.ai.chat.messages.AssistantMessage("返答"))))));
        String code = "public class A { void f() { String s = \"{name}\"; } } これはなぜ動かない？";
        var history = java.util.List.of(turn(jp.neec.aitutor.conversation.ConversationTurn.Role.ASSISTANT, "Map<String, {K}> の例です"));

        serviceWith(model, "2026-12-21T00:00:00Z").stream(history, code, false).blockLast();

        var captor = org.mockito.ArgumentCaptor.forClass(org.springframework.ai.chat.prompt.Prompt.class);
        org.mockito.Mockito.verify(model).stream(captor.capture());
        var messages = captor.getValue().getInstructions();
        assertThat(messages.get(messages.size() - 1).getText()).isEqualTo(code);
        assertThat(messages).anyMatch(m -> "Map<String, {K}> の例です".equals(m.getText()));
    }

    private static jp.neec.aitutor.conversation.ConversationTurn turn(
            jp.neec.aitutor.conversation.ConversationTurn.Role role, String content) {
        var t = mock(jp.neec.aitutor.conversation.ConversationTurn.class);
        when(t.getRole()).thenReturn(role);
        when(t.getContent()).thenReturn(content);
        return t;
    }

    @Test
    void systemPromptContainsTodayInTokyo() {
        // UTC では 12/20 だが、東京では 12/21
        String prompt = serviceAt("2026-12-20T16:00:00Z").systemPrompt(false);
        assertThat(prompt).startsWith(TutorChatService.SYSTEM_PROMPT)
                .contains("【今日の日付】2026年12月21日")
                .contains("断定しないでください")
                .doesNotContain(ChitchatGuard.NUDGE_INSTRUCTION.strip());
    }

    @Test
    void nudgeInstructionIsAddedOnlyWhenRequested() {
        assertThat(serviceAt("2026-12-21T00:00:00Z").systemPrompt(true))
                .contains("【今日の日付】")
                .endsWith(ChitchatGuard.NUDGE_INSTRUCTION);
    }

    @Test
    void personaToneFollowsBasePromptAndDefaultIsAoi() {
        TutorChatService service = serviceAt("2026-12-21T00:00:00Z");
        String hina = service.systemPrompt(false, java.util.List.of(), "", jp.neec.aitutor.persona.Personas.HINA);
        assertThat(hina).startsWith(TutorChatService.SYSTEM_PROMPT + jp.neec.aitutor.persona.Personas.HINA.tone())
                .contains("「ヒナ」", "変えるのは話し方だけです");
        assertThat(service.systemPrompt(false)).contains("「アオイ」").doesNotContain("「ヒナ」");
    }

    @Test
    void personaIdsAreUniqueAndUnknownFallsBackToDefault() {
        var ids = jp.neec.aitutor.persona.Personas.ALL.stream().map(jp.neec.aitutor.persona.Persona::id).toList();
        assertThat(ids).doesNotHaveDuplicates().allMatch(id -> id.length() <= 32);
        assertThat(jp.neec.aitutor.persona.Personas.orDefault("nobody")).isEqualTo(jp.neec.aitutor.persona.Personas.DEFAULT);
        assertThat(jp.neec.aitutor.persona.Personas.orDefault(null)).isEqualTo(jp.neec.aitutor.persona.Personas.DEFAULT);
    }
}
