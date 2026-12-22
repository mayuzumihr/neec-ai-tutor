package jp.neec.aitutor.tutor;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import reactor.core.publisher.Flux;

/** モデルが何も返さなかったときに、作り直すか案内を返す */
class EmptyReplyTests {

    private final AtomicInteger calls = new AtomicInteger();

    /** 呼ぶたびに、次の返答（断片の一覧）を返す */
    @SafeVarargs
    private String reply(List<String>... attempts) {
        Queue<List<String>> rest = new ArrayDeque<>(List.of(attempts));
        Flux<ChatResponse> model = Flux.defer(() -> {
            calls.incrementAndGet();
            return Flux.fromIterable(rest.remove())
                    .map(t -> new ChatResponse(List.of(new Generation(new AssistantMessage(t)))));
        });
        return TutorChatService.ensureText(model).map(TutorConversationService::text).collect(Collectors.joining()).block();
    }

    @Test
    void keepsNormalReply() {
        assertThat(reply(List.of("こんに", "ちは"))).isEqualTo("こんにちは");
        assertThat(calls).hasValue(1);
    }

    @Test
    void retriesOnceWhenEmpty() {
        assertThat(reply(List.of("", "\n"), List.of("できません。"))).endsWith("できません。");
        assertThat(calls).hasValue(2);
    }

    @Test
    void fallsBackWhenStillEmpty() {
        assertThat(reply(List.of(), List.of(""))).isEqualTo(TutorChatService.EMPTY_REPLY);
        assertThat(calls).hasValue(2);
    }
}
