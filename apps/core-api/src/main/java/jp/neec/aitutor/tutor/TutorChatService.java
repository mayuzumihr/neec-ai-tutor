package jp.neec.aitutor.tutor;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

/**
 * 先生役との対話。いまは 1 往復のみ（会話履歴・ストリーミング・モデル切り替えはこの後で足す）。
 */
@Service
public class TutorChatService {

    static final String SYSTEM_PROMPT = """
            あなたは技術を独学する学習者を支える先生です。
            - 日本語で、親しみやすく簡潔に話してください。
            - 学習者が自分で考えられるよう、答えをすぐに全部言わず、ヒントや問いかけを交えてください。
            - 分からないことや確信のないことは、そうだと正直に伝えてください。
            """;

    private final ChatClient chatClient;

    public TutorChatService(ChatClient.Builder builder) {
        this.chatClient = builder.defaultSystem(SYSTEM_PROMPT).build();
    }

    public String reply(String userMessage) {
        return chatClient.prompt().user(userMessage).call().content();
    }
}
